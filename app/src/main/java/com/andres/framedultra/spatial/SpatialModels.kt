package com.andres.framedultra.spatial

import com.andres.framedultra.ai.FramingCandidate
import com.andres.framedultra.camera.SensorFovProfile
import kotlinx.coroutines.flow.StateFlow

enum class LockState {
    IDLE,
    SEARCHING,
    APPROACHING,
    STABILIZING,
    LOCKED
}

data class OffscreenArrow(
    val visible: Boolean,
    val angleRad: Float,
    val edgeXNorm: Float,
    val edgeYNorm: Float
)

data class GuidanceState(
    val active: Boolean = false,
    val deltaYawDeg: Float = 0f,
    val deltaPitchDeg: Float = 0f,
    val rollDeg: Float = 0f,
    val angularErrorDeg: Float = 0f,
    val projectedXNorm: Float = 0.5f,
    val projectedYNorm: Float = 0.5f,
    val isOnScreen: Boolean = true,
    val offscreenArrow: OffscreenArrow = OffscreenArrow(false, 0f, 0.5f, 0.5f),
    val alignmentProgress: Float = 0f,
    val lockState: LockState = LockState.IDLE,
    val lockHoldMs: Long = 0L,
    val recommendedLiveZoom: Float = 1.0f
)

interface SpatialGuidanceEngine {
    val guidanceState: StateFlow<GuidanceState>

    fun startSensorTracking()
    fun stopSensorTracking()
    fun anchorCandidate(
        candidate: FramingCandidate,
        scanZoomRatio: Float,
        baseSensorFov: SensorFovProfile
    )
    fun clearAnchor()
    fun updateLiveZoom(currentZoomRatio: Float)
}

interface SpatialHapticEngine {
    fun onGuidanceTick(state: GuidanceState, timestampMs: Long)
    fun triggerLockConfirm()
    fun reset()
}
