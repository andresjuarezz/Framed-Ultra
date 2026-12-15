package com.andres.framedultra.darkroom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class CubeLutParserTest {

    @Test
    fun `parses valid 2x2x2 cube LUT and performs exact trilinear interpolation`() {
        val cubeContent = """
            # Test Identity LUT
            TITLE "Neutral Identity"
            LUT_3D_SIZE 2
            DOMAIN_MIN 0.0 0.0 0.0
            DOMAIN_MAX 1.0 1.0 1.0

            0.0 0.0 0.0
            1.0 0.0 0.0
            0.0 1.0 0.0
            1.0 1.0 0.0
            0.0 0.0 1.0
            1.0 0.0 1.0
            0.0 1.0 1.0
            1.0 1.0 1.0
        """.trimIndent()

        val result = CubeLutParser.parse(ByteArrayInputStream(cubeContent.toByteArray()))
        assertTrue(result.isSuccess)
        val lut = result.getOrThrow()

        assertEquals("Neutral Identity", lut.title)
        assertEquals(2, lut.size)

        val mid = lut.sample(0.25f, 0.50f, 0.75f)
        assertEquals(0.25f, mid[0], 0.001f)
        assertEquals(0.50f, mid[1], 0.001f)
        assertEquals(0.75f, mid[2], 0.001f)
    }

    @Test
    fun `rejects 1D LUT files cleanly`() {
        val invalidCube = """
            LUT_1D_SIZE 2
            0.0 0.0 0.0
            1.0 1.0 1.0
        """.trimIndent()

        val result = CubeLutParser.parse(ByteArrayInputStream(invalidCube.toByteArray()))
        assertTrue(result.isFailure)
    }

    @Test
    fun `all 5 darkroom presets define distinct valid photographic signatures`() {
        assertEquals(5, DarkroomPreset.entries.size)
        assertEquals(-1.0f, DarkroomPreset.OBSIDIAN_MONO.defaultParams.saturation, 0.001f)
        assertTrue(DarkroomPreset.CINESTILL_NIGHT.defaultParams.halation >= 0.5f)
        assertEquals(0f, DarkroomPreset.RAW_CLEAN.defaultParams.grain, 0.001f)
    }
}
