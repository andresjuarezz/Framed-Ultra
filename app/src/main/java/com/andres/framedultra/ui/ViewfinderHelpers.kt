package com.andres.framedultra.ui

import com.andres.framedultra.ai.FramingCategory
import com.andres.framedultra.ai.NormalizedBox
import com.andres.framedultra.camera.LeicaExtensionMode
import java.util.Locale

enum class ModelTierBadge(val label: String) {
    FAST("Rápido · Hydrogen/Neon"),
    PRECISE("Máxima precisión · Carbon"),
    STANDARD("Estándar")
}

data class ScreenBoxRect(
    val leftPx: Float,
    val topPx: Float,
    val rightPx: Float,
    val bottomPx: Float
) {
    val widthPx: Float get() = (rightPx - leftPx).coerceAtLeast(1f)
    val heightPx: Float get() = (bottomPx - topPx).coerceAtLeast(1f)
}

object ViewfinderHelpers {

    fun mapNormalizedBoxToViewport(
        box: NormalizedBox,
        viewportWidthPx: Float,
        viewportHeightPx: Float
    ): ScreenBoxRect {
        val left = (box.xmin / 1000f) * viewportWidthPx
        val top = (box.ymin / 1000f) * viewportHeightPx
        val right = (box.xmax / 1000f) * viewportWidthPx
        val bottom = (box.ymax / 1000f) * viewportHeightPx
        return ScreenBoxRect(
            leftPx = left.coerceIn(0f, viewportWidthPx),
            topPx = top.coerceIn(0f, viewportHeightPx),
            rightPx = right.coerceIn(left + 8f, viewportWidthPx),
            bottomPx = bottom.coerceIn(top + 8f, viewportHeightPx)
        )
    }

    fun shortCategoryTag(category: String): String {
        return when (category.uppercase(Locale.US)) {
            FramingCategory.TELEPHOTO_COMPRESSION.name -> "Tele"
            FramingCategory.GEOMETRIC_ISOLATION.name -> "Geom"
            FramingCategory.LIGHT_AND_SHADOW.name -> "Luz"
            FramingCategory.HUMAN_SUBJECT.name -> "Sujeto"
            FramingCategory.MINIMALIST_DETAIL.name -> "Minimal"
            else -> category.take(8).replaceFirstChar { it.uppercase() }
        }
    }

    fun shortModelTag(modelId: String): String {
        val lower = modelId.lowercase(Locale.US)
        return when {
            lower.contains("4") && lower.contains("pro") -> "G4 PRO"
            lower.contains("4") && lower.contains("carbon") -> "G4 CARBON"
            lower.contains("4") && lower.contains("neon") -> "G4 NEON"
            lower.contains("4") && lower.contains("hydrogen") -> "G4 HYDROGEN"
            lower.contains("4") && lower.contains("flash") -> "G4 FLASH"
            lower.contains("4") -> "GEMINI 4"
            lower.contains("3") -> "GEMINI 3"
            else -> modelId.uppercase(Locale.US).take(12)
        }
    }

    fun classifyModelBadge(modelId: String, displayName: String = ""): ModelTierBadge {
        val combined = "$modelId $displayName".lowercase(Locale.US)
        return when {
            combined.contains("hydrogen") ||
                combined.contains("neon") ||
                combined.contains("flash") ||
                combined.contains("lite") -> ModelTierBadge.FAST
            combined.contains("carbon") ||
                combined.contains("pro") ||
                combined.contains("ultra") -> ModelTierBadge.PRECISE
            else -> ModelTierBadge.STANDARD
        }
    }

    fun extensionLabel(mode: LeicaExtensionMode): String {
        return when (mode) {
            LeicaExtensionMode.NONE -> "Directo"
            LeicaExtensionMode.AUTO -> "Auto"
            LeicaExtensionMode.HDR -> "HDR"
            LeicaExtensionMode.NIGHT -> "Noche"
        }
    }
}
