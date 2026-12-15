package com.andres.framedultra.spatial

import com.andres.framedultra.ai.FramingCandidate
import com.andres.framedultra.ai.NormalizedBox
import com.andres.framedultra.camera.SensorFovProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialGuidanceTest {

    private val defaultFov = SensorFovProfile(
        horizontalFovDeg = 74.2f,
        verticalFovDeg = 53.5f
    )

    private fun testCandidate(
        cx: Int = 500,
        cy: Int = 500,
        recommendedZoom: Float = 4.3f
    ): FramingCandidate {
        return FramingCandidate(
            id = "test-1",
            box = NormalizedBox(
                ymin = (cy - 100).coerceAtLeast(0),
                xmin = (cx - 100).coerceAtLeast(0),
                ymax = (cy + 100).coerceAtMost(1000),
                xmax = (cx + 100).coerceAtMost(1000)
            ),
            title = "Target",
            category = "GEOMETRIC_ISOLATION",
            reason = "Test",
            compositionRule = "Center",
            recommendedZoom = recommendedZoom,
            focalMm = 100,
            evSuggestion = 0f
        )
    }

    @Test
    fun `identity quaternion preserves vectors and rotation around Y rotates optical axis accurately`() {
        val identity = Quaternion.IDENTITY
        val unchanged = identity.rotateVector(0.3f, -0.4f, -0.8f)
        assertEquals(0.3f, unchanged[0], 1e-5f)
        assertEquals(-0.4f, unchanged[1], 1e-5f)
        assertEquals(-0.8f, unchanged[2], 1e-5f)

        val q = Quaternion.fromAxisAngle(0f, 1f, 0f, 90f)
        // Rotating -Z by +90 deg around +Y maps (0, 0, -1) -> (-1, 0, 0)
        val rotated = q.rotateVector(0f, 0f, -1f)
        assertEquals(-1f, rotated[0], 1e-4f)
        assertEquals(0f, rotated[1], 1e-4f)
        assertEquals(0f, rotated[2], 1e-4f)
        assertEquals(q, identity * q)
    }

    @Test
    fun `quaternion rotation and slerp preserve unit norm without gimbal lock at 90 deg pitch`() {
        val pitch89 = Quaternion.fromAxisAngle(1f, 0f, 0f, 89f)
        val pitch90 = Quaternion.fromAxisAngle(1f, 0f, 0f, 90f)
        val pitch91 = Quaternion.fromAxisAngle(1f, 0f, 0f, 91f)
        val mid = pitch89.slerp(pitch91, 0.5f)
        assertEquals(1f, mid.normSquared(), 1e-4f)
        assertTrue(pitch89.angularDistanceDeg(pitch91) in 1.9f..2.1f)

        // Ensure tracker evaluates cleanly straight at zenith (+90 deg pitch) with zero NaN
        val tracker = SpatialAnchorTracker()
        tracker.anchorCandidate(
            candidate = testCandidate(cx = 500, cy = 500),
            scanOrientation = pitch90,
            scanZoomRatio = 1.0f,
            baseSensorFov = defaultFov
        )
        val state = tracker.evaluate(pitch90, timestampMs = 500L)
        assertFalse(state.deltaYawDeg.isNaN())
        assertFalse(state.deltaPitchDeg.isNaN())
        assertFalse(state.rollDeg.isNaN())
        assertTrue(state.angularErrorDeg < 0.2f)
    }

    @Test
    fun `centered candidate locks only after holding inside 1_8 deg and 2_0 deg roll for 350ms`() {
        val tracker = SpatialAnchorTracker()
        // Upright phone facing horizon: +90 deg around X maps camera -Z to horizontal world +Y, world +Z up to device +Y
        val levelOrientation = Quaternion.fromAxisAngle(1f, 0f, 0f, 90f)

        tracker.anchorCandidate(
            candidate = testCandidate(cx = 500, cy = 500),
            scanOrientation = levelOrientation,
            scanZoomRatio = 1.0f,
            baseSensorFov = defaultFov
        )

        val t0 = tracker.evaluate(levelOrientation, timestampMs = 1000L)
        assertEquals(LockState.STABILIZING, t0.lockState)
        assertTrue(t0.angularErrorDeg < 0.2f)
        assertTrue(kotlin.math.abs(t0.rollDeg) < 0.2f)

        val t200 = tracker.evaluate(levelOrientation, timestampMs = 1200L)
        assertEquals(LockState.STABILIZING, t200.lockState)

        val t360 = tracker.evaluate(levelOrientation, timestampMs = 1360L)
        assertEquals(LockState.LOCKED, t360.lockState)
        assertTrue(t360.lockHoldMs >= 350L)

        // Tilting horizon by 5 deg (> 2.0 deg) breaks lock immediately
        val tilted = levelOrientation * Quaternion.fromAxisAngle(0f, 0f, 1f, 5f)
        val broken = tracker.evaluate(tilted, timestampMs = 1400L)
        assertFalse(broken.lockState == LockState.LOCKED)
    }

    @Test
    fun `off-center target triggers offscreen arrow when rotated far away`() {
        val tracker = SpatialAnchorTracker()
        val scanOri = Quaternion.fromAxisAngle(1f, 0f, 0f, 90f)
        tracker.anchorCandidate(
            candidate = testCandidate(cx = 500, cy = 500),
            scanOrientation = scanOri,
            scanZoomRatio = 1.0f,
            baseSensorFov = defaultFov
        )

        val pannedAway = scanOri * Quaternion.fromAxisAngle(0f, 1f, 0f, 40f)
        val state = tracker.evaluate(pannedAway, timestampMs = 2000L)

        assertFalse(state.isOnScreen)
        assertTrue(state.offscreenArrow.visible)
        assertEquals(LockState.SEARCHING, state.lockState)
        assertTrue(state.angularErrorDeg > 35f)
    }

    @Test
    fun `progressive auto-zoom ramps smoothly as angular error narrows`() {
        val tracker = SpatialAnchorTracker()
        val scanOri = Quaternion.fromAxisAngle(1f, 0f, 0f, 90f)
        tracker.anchorCandidate(
            candidate = testCandidate(cx = 500, cy = 500, recommendedZoom = 4.3f),
            scanOrientation = scanOri,
            scanZoomRatio = 1.0f,
            baseSensorFov = defaultFov
        )

        val farState = tracker.evaluate(
            scanOri * Quaternion.fromAxisAngle(0f, 1f, 0f, 22f),
            timestampMs = 100L
        )
        assertTrue(farState.recommendedLiveZoom < 1.3f)

        var nearZoom = 1.0f
        for (i in 1..20) {
            nearZoom = tracker.evaluate(scanOri, timestampMs = 200L + i * 16L).recommendedLiveZoom
        }
        assertTrue(nearZoom > 3.8f)
    }
}
