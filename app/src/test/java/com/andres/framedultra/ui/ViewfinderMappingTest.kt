package com.andres.framedultra.ui

import com.andres.framedultra.ai.FramingCategory
import com.andres.framedultra.ai.NormalizedBox
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewfinderMappingTest {

    @Test
    fun `maps normalized 0-1000 box accurately to PreviewView pixel bounds`() {
        val box = NormalizedBox(ymin = 200, xmin = 100, ymax = 700, xmax = 600)
        val rect = ViewfinderHelpers.mapNormalizedBoxToViewport(
            box = box,
            viewportWidthPx = 1080f,
            viewportHeightPx = 2400f
        )
        assertEquals(108f, rect.leftPx, 0.01f)
        assertEquals(480f, rect.topPx, 0.01f)
        assertEquals(648f, rect.rightPx, 0.01f)
        assertEquals(1680f, rect.bottomPx, 0.01f)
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
