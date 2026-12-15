package com.andres.framedultra.ai

import android.graphics.Bitmap
import android.graphics.Color
import com.andres.framedultra.camera.LeicaOpticsMath
import com.andres.framedultra.data.DirectorStyle

object OfflineFallbackDirector {

    fun generateFallbackCandidates(
        frameBitmap: Bitmap?,
        currentZoomRatio: Float,
        maxZoomRatio: Float,
        style: DirectorStyle
    ): List<FramingCandidate> {
        val focalBias = estimateSalientQuadrant(frameBitmap)
        val safeMax = maxZoomRatio.coerceAtLeast(1.0f)

        val zoomStreet = LeicaOpticsMath.clampZoomToHardware(
            maxOf(currentZoomRatio, 1.5f),
            0.6f,
            safeMax
        )
        val zoomTele = LeicaOpticsMath.clampZoomToHardware(
            maxOf(currentZoomRatio * 1.6f, 3.0f),
            0.6f,
            safeMax
        )
        val zoomSuperTele = LeicaOpticsMath.clampZoomToHardware(
            minOf(safeMax, 6.0f).coerceAtLeast(zoomTele),
            0.6f,
            safeMax
        )

        val (cx, cy) = focalBias
        val y1 = (cy - 180).coerceIn(80, 620)
        val x1 = (cx - 180).coerceIn(80, 620)

        return listOf(
            FramingCandidate(
                id = "offline-1",
                box = NormalizedBox(ymin = 160, xmin = 140, ymax = 820, xmax = 820),
                title = "${style.displayName} Anchor",
                category = FramingCategory.GEOMETRIC_ISOLATION.name,
                reason = "Offline compositional anchor framing balanced thirds across the active scene.",
                compositionRule = "Rule of Thirds",
                recommendedZoom = zoomStreet,
                focalMm = LeicaOpticsMath.equivalentFocalMmFromZoom(zoomStreet).coerceAtMost(200),
                evSuggestion = -0.3f,
                isOfflineFallback = true
            ),
            FramingCandidate(
                id = "offline-2",
                box = NormalizedBox(ymin = y1, xmin = x1, ymax = y1 + 300, xmax = x1 + 300),
                title = "Telephoto Subject Compression",
                category = FramingCategory.TELEPHOTO_COMPRESSION.name,
                reason = "Isolates the highest-contrast quadrant at medium telephoto compression.",
                compositionRule = "Golden Ratio",
                recommendedZoom = zoomTele,
                focalMm = LeicaOpticsMath.equivalentFocalMmFromZoom(zoomTele).coerceAtMost(200),
                evSuggestion = 0.0f,
                isOfflineFallback = true
            ),
            FramingCandidate(
                id = "offline-3",
                box = NormalizedBox(ymin = 340, xmin = 340, ymax = 660, xmax = 660),
                title = "Minimalist Center Detail",
                category = FramingCategory.MINIMALIST_DETAIL.name,
                reason = "Tight central crop extracting texture and graphic contrast without network access.",
                compositionRule = "Central Symmetry",
                recommendedZoom = zoomSuperTele,
                focalMm = LeicaOpticsMath.equivalentFocalMmFromZoom(zoomSuperTele).coerceAtMost(200),
                evSuggestion = -0.5f,
                isOfflineFallback = true
            )
        )
    }

    private fun estimateSalientQuadrant(bitmap: Bitmap?): Pair<Int, Int> {
        if (bitmap == null || bitmap.width < 8 || bitmap.height < 8) {
            return 500 to 460
        }
        return try {
            val cols = 4
            val rows = 4
            var bestScore = -1.0
            var bestCol = 1
            var bestRow = 1
            val w = bitmap.width
            val h = bitmap.height

            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val px = ((c + 0.5f) / cols * w).toInt().coerceIn(0, w - 1)
                    val py = ((r + 0.5f) / rows * h).toInt().coerceIn(0, h - 1)
                    val pixel = bitmap.getPixel(px, py)
                    val lum = 0.2126 * Color.red(pixel) +
                        0.7152 * Color.green(pixel) +
                        0.0722 * Color.blue(pixel)
                    // Favor well-lit mid-highlight contrast near center over edges
                    val centerBonus = 1.0 - (kotlin.math.abs(c - 1.5) + kotlin.math.abs(r - 1.5)) * 0.12
                    val score = lum * centerBonus
                    if (score > bestScore) {
                        bestScore = score
                        bestCol = c
                        bestRow = r
                    }
                }
            }
            val cx = (((bestCol + 0.5f) / cols) * 1000f).toInt().coerceIn(220, 780)
            val cy = (((bestRow + 0.5f) / rows) * 1000f).toInt().coerceIn(220, 780)
            cx to cy
        } catch (_: Throwable) {
            500 to 460
        }
    }
}
