package com.andres.framedultra.ai

import android.graphics.Bitmap
import com.andres.framedultra.data.AppSettings
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class NormalizedBox(
    val ymin: Int,
    val xmin: Int,
    val ymax: Int,
    val xmax: Int
) {
    val centerXNorm: Float get() = (xmin + xmax) / 2000f
    val centerYNorm: Float get() = (ymin + ymax) / 2000f
    val widthNorm: Float get() = (xmax - xmin) / 1000f
    val heightNorm: Float get() = (ymax - ymin) / 1000f

    companion object {
        fun fromList(coords: List<Int>): NormalizedBox {
            val rawYMin = coords.getOrElse(0) { 250 }.coerceIn(0, 990)
            val rawXMin = coords.getOrElse(1) { 250 }.coerceIn(0, 990)
            val rawYMax = coords.getOrElse(2) { 750 }.coerceIn(rawYMin + 10, 1000)
            val rawXMax = coords.getOrElse(3) { 750 }.coerceIn(rawXMin + 10, 1000)
            return NormalizedBox(
                ymin = rawYMin,
                xmin = rawXMin,
                ymax = rawYMax,
                xmax = rawXMax
            )
        }
    }
}

@Serializable
enum class FramingCategory {
    TELEPHOTO_COMPRESSION,
    GEOMETRIC_ISOLATION,
    LIGHT_AND_SHADOW,
    HUMAN_SUBJECT,
    MINIMALIST_DETAIL
}

@Serializable
data class HiddenFrameSuggestion(
    @SerialName("box_2d")
    val box2d: List<Int> = listOf(250, 250, 750, 750),
    val title: String = "",
    val category: String = FramingCategory.GEOMETRIC_ISOLATION.name,
    val reason: String = "",
    val compositionRule: String = "",
    val recommendedZoom: Float = 1.5f,
    val focalMm: Int = 35,
    val evSuggestion: Float = 0f
)

data class FramingCandidate(
    val id: String,
    val box: NormalizedBox,
    val title: String,
    val category: String,
    val reason: String,
    val compositionRule: String,
    val recommendedZoom: Float,
    val focalMm: Int,
    val evSuggestion: Float,
    val isOfflineFallback: Boolean = false
)

data class GeminiModelDescriptor(
    val id: String,
    val displayName: String,
    val description: String,
    val isGemini4Family: Boolean,
    val inputTokenLimit: Int
)

data class DirectorScanResult(
    val candidates: List<FramingCandidate>,
    val modelUsed: String,
    val usedOfflineFallback: Boolean,
    val latencyMs: Long,
    val warningMessage: String? = null
)

interface GeminiDirectorEngine {
    suspend fun discoverModels(apiKey: String): Result<List<GeminiModelDescriptor>>
    suspend fun analyzeScene(
        frameBitmap: Bitmap,
        rotationDegrees: Int,
        currentZoomRatio: Float,
        maxZoomRatio: Float,
        settings: AppSettings
    ): DirectorScanResult
}
