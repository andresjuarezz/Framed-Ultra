package com.andres.framedultra.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LeicaFocalPresetTest {

    @Test
    fun `focal presets cover Xiaomi 15 Ultra 14mm to 200mm range`() {
        val focalMms = LeicaFocalPreset.entries.map { it.focalMm }
        assertEquals(listOf(14, 23, 35, 70, 100, 200), focalMms)

        val ratios = LeicaFocalPreset.entries.map { it.nominalZoomRatio }
        assertEquals(listOf(0.6f, 1.0f, 1.5f, 3.0f, 4.3f, 8.6f), ratios)
    }

    @Test
    fun `zoom clamping strictly respects hardware zoom bounds`() {
        val clampedHigh = LeicaOpticsMath.zoomForPreset(
            preset = LeicaFocalPreset.SUPER_TELE_200,
            minZoom = 0.6f,
            maxZoom = 5.0f
        )
        assertEquals(5.0f, clampedHigh, 0.001f)

        val clampedLow = LeicaOpticsMath.zoomForPreset(
            preset = LeicaFocalPreset.ULTRA_WIDE_14,
            minZoom = 1.0f,
            maxZoom = 10.0f
        )
        assertEquals(1.0f, clampedLow, 0.001f)
    }

    @Test
    fun `sensor fov calculation returns realistic 1-inch 23mm field of view`() {
        val profile = LeicaOpticsMath.computeSensorFov(
            sensorWidthMm = 13.2f,
            sensorHeightMm = 8.8f,
            physicalFocalMm = 8.72f
        )
        assertTrue(profile.horizontalFovDeg in 70f..78f)
        assertTrue(profile.verticalFovDeg in 50f..57f)
    }

    @Test
    fun `shutter formatter prints fractions and seconds cleanly`() {
        assertEquals("1/1000s", LeicaOpticsMath.formatShutterSpeed(1_000_000L))
        assertEquals("1/125s", LeicaOpticsMath.formatShutterSpeed(8_000_000L))
        assertEquals("0.5s", LeicaOpticsMath.formatShutterSpeed(500_000_000L))
        assertEquals("--", LeicaOpticsMath.formatShutterSpeed(null))
    }
}
