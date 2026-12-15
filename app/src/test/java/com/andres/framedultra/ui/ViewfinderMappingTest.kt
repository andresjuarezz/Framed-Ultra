package com.andres.framedultra.ui

import com.andres.framedultra.ai.FramingCategory
import com.andres.framedultra.ai.NormalizedBox
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewfinderMappingTest {

    @Test
    fun `maps normalized 0-1000 box accurately across multiple aspect ratios`() {
        val box = NormalizedBox(ymin = 200, xmin = 100, ymax = 700, xmax = 600)

        // 9:20 Xiaomi 15 Ultra tall viewfinder
        val rectTall = ViewfinderHelpers.mapNormalizedBoxToViewport(box, 1080f, 2400f)
        assertEquals(108f, rectTall.leftPx, 0.01f)
        assertEquals(480f, rectTall.topPx, 0.01f)
        assertEquals(648f, rectTall.rightPx, 0.01f)
        assertEquals(1680f, rectTall.bottomPx, 0.01f)

        // 3:4 full-sensor photographic preview
        val rectFourThree = ViewfinderHelpers.mapNormalizedBoxToViewport(box, 1200f, 1600f)
        assertEquals(120f, rectFourThree.leftPx, 0.01f)
        assertEquals(320f, rectFourThree.topPx, 0.01f)
        assertEquals(720f, rectFourThree.rightPx, 0.01f)
        assertEquals(1120f, rectFourThree.bottomPx, 0.01f)

        // 16:9 widescreen preview
        val rectWide = ViewfinderHelpers.mapNormalizedBoxToViewport(box, 1920f, 1080f)
        assertEquals(192f, rectWide.leftPx, 0.01f)
        assertEquals(216f, rectWide.topPx, 0.01f)
        assertEquals(1152f, rectWide.rightPx, 0.01f)
        assertEquals(756f, rectWide.bottomPx, 0.01f)
    }

    @Test
    fun `classifies Hydrogen and Neon as fast and Carbon as precision`() {
        assertEquals(
            ModelTierBadge.FAST,
            ViewfinderHelpers.classifyModelBadge("gemini-4.0-neon", "Gemini 4 Neon")
        )
        assertEquals(
            ModelTierBadge.FAST,
            ViewfinderHelpers.classifyModelBadge("gemini-4.0-hydrogen", "Gemini 4 Hydrogen")
        )
        assertEquals(
            ModelTierBadge.PRECISE,
            ViewfinderHelpers.classifyModelBadge("gemini-4.0-carbon", "Gemini 4 Carbon")
        )
        assertEquals("G4 NEON", ViewfinderHelpers.shortModelTag("gemini-4.0-neon"))
        assertEquals("Minimal", ViewfinderHelpers.shortCategoryTag(FramingCategory.MINIMALIST_DETAIL.name))
    }
}
