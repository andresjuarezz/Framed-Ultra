package com.andres.framedultra.spatial

import com.andres.framedultra.ai.FramingCandidate
import com.andres.framedultra.camera.SensorFovProfile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pure Kotlin 3D ray-anchoring and progressive auto-zoom state machine.
 * Operates free of Android framework classes so every kinematic transition is unit-testable on JVM.
 */
class SpatialAnchorTracker {

    private var anchoredCandidate: FramingCandidate? = null
    private var worldTargetRay: FloatArray? = null
    private var sensorFov: SensorFovProfile = SensorFovProfile()
    private var liveZoomRatio: Float = 1.0f
    private var targetAutoZoom: Float = 1.0f
    private var currentRecommendedZoom: Float = 1.0f
    private var acquisitionZoomRatio: Float = 1.0f

    private var stableSinceMs: Long? = null
    private var lastAutoZoomErrorDeg: Float = 180f

    fun anchorCandidate(
        candidate: FramingCandidate,
        scanOrientation: Quaternion,
        scanZoomRatio: Float,
        baseSensorFov: SensorFovProfile
    ) {
        anchoredCandidate = candidate
        sensorFov = baseSensorFov
        val safeScanZoom = scanZoomRatio.coerceAtLeast(0.5f)
        liveZoomRatio = safeScanZoom
        acquisitionZoomRatio = safeScanZoom
        targetAutoZoom = candidate.recommendedZoom.coerceAtLeast(0.6f)
        currentRecommendedZoom = safeScanZoom
        stableSinceMs = null
        lastAutoZoomErrorDeg = 180f

        val (tanHalfPortraitH, tanHalfPortraitV) = portraitHalfTanFov(baseSensorFov, safeScanZoom)
        val ndcX = (candidate.box.centerXNorm - 0.5f) * 2f
        val ndcY = (0.5f - candidate.box.centerYNorm) * 2f

        val vx = ndcX * tanHalfPortraitH
        val vy = ndcY * tanHalfPortraitV
        val vz = -1f
        val invLen = 1f / sqrt(vx * vx + vy * vy + vz * vz)

        worldTargetRay = scanOrientation.normalized().rotateVector(
            vx * invLen,
            vy * invLen,
            vz * invLen
        )
    }

    fun clearAnchor() {
        anchoredCandidate = null
        worldTargetRay = null
        stableSinceMs = null
    }

    fun updateLiveZoom(zoomRatio: Float) {
        liveZoomRatio = zoomRatio.coerceAtLeast(0.5f)
    }

    fun evaluate(currentOrientation: Quaternion, timestampMs: Long): GuidanceState {
        val candidate = anchoredCandidate
        val targetWorld = worldTargetRay
        if (candidate == null || targetWorld == null) {
            return GuidanceState(active = false, lockState = LockState.IDLE)
        }

        val vLocal = currentOrientation.normalized().conjugate()
            .rotateVector(targetWorld[0], targetWorld[1], targetWorld[2])
        val lx = vLocal[0]
        val ly = vLocal[1]
        val lz = vLocal[2]

        val forwardDot = (-lz).coerceIn(-1f, 1f)
        val angularErrorDeg = (acos(forwardDot) * 180.0 / PI).toFloat()

        // Safe against zenith/nadir singularities because atan2 handles lz near 0 smoothly
        val deltaYawDeg = (atan2(lx.toDouble(), (-lz).toDouble()) * 180.0 / PI).toFloat()
        val deltaPitchDeg = (atan2(ly.toDouble(), (-lz).toDouble()) * 180.0 / PI).toFloat()

        // World +Z up vector projected into camera XY plane gives true horizon roll
        val upLocal = currentOrientation.normalized().conjugate().rotateVector(0f, 0f, 1f)
        val upPlaneLen = hypot(upLocal[0].toDouble(), upLocal[1].toDouble()).toFloat()
        val rollDeg = if (upPlaneLen > 0.12f) {
            (atan2(upLocal[0].toDouble(), upLocal[1].toDouble()) * 180.0 / PI).toFloat()
        } else {
            0f
        }

        val (tanHalfH, tanHalfV) = portraitHalfTanFov(sensorFov, liveZoomRatio)
        val isInFront = lz < -0.05f
        val projXNorm = if (isInFront) {
            0.5f + 0.5f * (lx / (-lz * tanHalfH))
        } else {
            if (lx >= 0f) 1.5f else -0.5f
        }
        val projYNorm = if (isInFront) {
            0.5f - 0.5f * (ly / (-lz * tanHalfV))
        } else {
            if (ly >= 0f) -0.5f else 1.5f
        }

        val isOnScreen = isInFront &&
            projXNorm in 0.04f..0.96f &&
            projYNorm in 0.04f..0.96f

        val arrow = if (isOnScreen) {
            OffscreenArrow(visible = false, angleRad = 0f, edgeXNorm = 0.5f, edgeYNorm = 0.5f)
        } else {
            val dirX = lx
            val dirY = -ly // screen Y increases downward
            val angle = atan2(dirY.toDouble(), dirX.toDouble()).toFloat()
            val edgeX = (0.5f + 0.44f * kotlin.math.cos(angle)).coerceIn(0.06f, 0.94f)
            val edgeY = (0.5f + 0.44f * kotlin.math.sin(angle)).coerceIn(0.06f, 0.94f)
            OffscreenArrow(
                visible = true,
                angleRad = angle,
                edgeXNorm = edgeX,
                edgeYNorm = edgeY
            )
        }

        val inAlignmentGate = angularErrorDeg < LOCK_ANGLE_THRESHOLD_DEG &&
            abs(rollDeg) < LOCK_ROLL_THRESHOLD_DEG

        val lockHoldMs: Long
        val lockState: LockState
        if (inAlignmentGate) {
            val start = stableSinceMs ?: timestampMs.also { stableSinceMs = it }
            lockHoldMs = (timestampMs - start).coerceAtLeast(0L)
            lockState = if (lockHoldMs >= LOCK_HOLD_DURATION_MS) {
                LockState.LOCKED
            } else {
                LockState.STABILIZING
            }
        } else {
            stableSinceMs = null
            lockHoldMs = 0L
            lockState = if (angularErrorDeg < APPROACHING_ANGLE_DEG) {
                LockState.APPROACHING
            } else {
                LockState.SEARCHING
            }
        }

        val angleScore = (1f - (angularErrorDeg / 18f)).coerceIn(0f, 1f)
        val rollScore = (1f - (abs(rollDeg) / 10f)).coerceIn(0f, 1f)
        val alignmentProgress = (angleScore * 0.8f + rollScore * 0.2f).coerceIn(0f, 1f)

        val autoZoom = computeProgressiveZoomWithHysteresis(angularErrorDeg)

        return GuidanceState(
            active = true,
            deltaYawDeg = deltaYawDeg,
            deltaPitchDeg = deltaPitchDeg,
            rollDeg = rollDeg,
            angularErrorDeg = angularErrorDeg,
            projectedXNorm = projXNorm.coerceIn(-0.5f, 1.5f),
            projectedYNorm = projYNorm.coerceIn(-0.5f, 1.5f),
            isOnScreen = isOnScreen,
            offscreenArrow = arrow,
            alignmentProgress = alignmentProgress,
            lockState = lockState,
            lockHoldMs = lockHoldMs,
            recommendedLiveZoom = autoZoom
        )
    }

    private fun computeProgressiveZoomWithHysteresis(angularErrorDeg: Float): Float {
        // Hysteresis deadband prevents zoom hunting during hand micro-tremors
        val effectiveError = if (abs(angularErrorDeg - lastAutoZoomErrorDeg) < ZOOM_HYSTERESIS_DEG) {
            lastAutoZoomErrorDeg
        } else {
            lastAutoZoomErrorDeg = angularErrorDeg
            angularErrorDeg
        }

        val rampProgress = ((ZOOM_RAMP_START_DEG - effectiveError) /
            (ZOOM_RAMP_START_DEG - ZOOM_RAMP_END_DEG)).coerceIn(0f, 1f)
        // Exponential zoom progression looks optically linear across 14mm -> 200mm
        val desiredZoom = (acquisitionZoomRatio *
            (targetAutoZoom / acquisitionZoomRatio).toDouble().pow(rampProgress.toDouble())).toFloat()

        // Smooth slew-rate cap per frame
        currentRecommendedZoom += (desiredZoom - currentRecommendedZoom) * 0.25f
        return currentRecommendedZoom
    }

    private fun portraitHalfTanFov(fov: SensorFovProfile, zoomRatio: Float): Pair<Float, Float> {
        val safeZoom = zoomRatio.coerceAtLeast(0.5f)
        // Portrait screen width corresponds to shorter sensor edge (verticalFovDeg in landscape sensor coords)
        val portraitHFovDeg = minOf(fov.horizontalFovDeg, fov.verticalFovDeg)
        val portraitVFovDeg = maxOf(fov.horizontalFovDeg, fov.verticalFovDeg)
        val tanH = (tan(portraitHFovDeg * PI / 360.0) / safeZoom).toFloat()
        val tanV = (tan(portraitVFovDeg * PI / 360.0) / safeZoom).toFloat()
        return tanH to tanV
    }

    companion object {
        const val LOCK_ANGLE_THRESHOLD_DEG = 1.8f
        const val LOCK_ROLL_THRESHOLD_DEG = 2.0f
        const val LOCK_HOLD_DURATION_MS = 350L
        const val APPROACHING_ANGLE_DEG = 8.0f
        private const val ZOOM_RAMP_START_DEG = 18.0f
        private const val ZOOM_RAMP_END_DEG = 2.2f
        private const val ZOOM_HYSTERESIS_DEG = 1.2f
    }
}
