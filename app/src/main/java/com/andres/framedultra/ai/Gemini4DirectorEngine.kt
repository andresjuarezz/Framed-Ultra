package com.andres.framedultra.ai

import android.graphics.Bitmap
import com.andres.framedultra.camera.LeicaOpticsMath
import com.andres.framedultra.data.AppSettings
import com.andres.framedultra.data.DirectorStyle
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class FramingResponseWrapper(
    val framings: List<HiddenFrameSuggestion> = emptyList(),
    val candidates: List<HiddenFrameSuggestion> = emptyList(),
    val frames: List<HiddenFrameSuggestion> = emptyList()
)

class Gemini4DirectorEngine(
    private val restClient: GeminiRestClient = GeminiRestClient()
) : GeminiDirectorEngine {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }

    override suspend fun discoverModels(apiKey: String): Result<List<GeminiModelDescriptor>> {
        return restClient.listGenerateModels(apiKey)
    }

    override suspend fun analyzeScene(
        frameBitmap: Bitmap,
        rotationDegrees: Int,
        currentZoomRatio: Float,
        maxZoomRatio: Float,
        settings: AppSettings
    ): DirectorScanResult {
        val startMs = System.currentTimeMillis()
        if (settings.apiKey.isBlank()) {
            val fallback = OfflineFallbackDirector.generateFallbackCandidates(
                frameBitmap = frameBitmap,
                currentZoomRatio = currentZoomRatio,
                maxZoomRatio = maxZoomRatio,
                style = settings.directorStyle
            )
            return DirectorScanResult(
                candidates = fallback,
                modelUsed = "offline-director",
                usedOfflineFallback = true,
                latencyMs = System.currentTimeMillis() - startMs,
                warningMessage = "API key vacía: pega tu llave en Ajustes. Mostrando guías sin conexión."
            )
        }

        val compressed = FrameCompressor.compressFrame(frameBitmap, rotationDegrees)
        return analyzeCompressedScene(
            base64Jpeg = compressed.base64Jpeg,
            currentZoomRatio = currentZoomRatio,
            maxZoomRatio = maxZoomRatio,
            settings = settings,
            fallbackBitmap = frameBitmap,
            startMs = startMs
        )
    }

    internal suspend fun analyzeCompressedScene(
        base64Jpeg: String,
        currentZoomRatio: Float,
        maxZoomRatio: Float,
        settings: AppSettings,
        fallbackBitmap: Bitmap? = null,
        startMs: Long = System.currentTimeMillis()
    ): DirectorScanResult {
        val modelToUse = settings.effectiveModelId
        if (settings.apiKey.isBlank()) {
            val fallback = OfflineFallbackDirector.generateFallbackCandidates(
                frameBitmap = fallbackBitmap,
                currentZoomRatio = currentZoomRatio,
                maxZoomRatio = maxZoomRatio,
                style = settings.directorStyle
            )
            return DirectorScanResult(
                candidates = fallback,
                modelUsed = "offline-director",
                usedOfflineFallback = true,
                latencyMs = System.currentTimeMillis() - startMs,
                warningMessage = "API key vacía: pega tu llave en Ajustes. Mostrando guías sin conexión."
            )
        }

        val systemPrompt = buildSystemPrompt(settings.directorStyle)
        val userPrompt = buildUserPrompt(currentZoomRatio, maxZoomRatio, settings.directorStyle)

        val apiResult = restClient.generateFramingJson(
            apiKey = settings.apiKey,
            modelId = modelToUse,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            base64Jpeg = base64Jpeg
        )

        val rawJson = apiResult.getOrElse { error ->
            val fallback = OfflineFallbackDirector.generateFallbackCandidates(
                frameBitmap = fallbackBitmap,
                currentZoomRatio = currentZoomRatio,
                maxZoomRatio = maxZoomRatio,
                style = settings.directorStyle
            )
            return DirectorScanResult(
                candidates = fallback,
                modelUsed = modelToUse,
                usedOfflineFallback = true,
                latencyMs = System.currentTimeMillis() - startMs,
                warningMessage = formatSpanishError(error)
            )
        }

        val parsedCandidates = parseAndNormalizeCandidates(
            rawJson = rawJson,
            maxZoomRatio = maxZoomRatio,
            fallbackBitmap = fallbackBitmap,
            currentZoomRatio = currentZoomRatio,
            style = settings.directorStyle
        )

        return DirectorScanResult(
            candidates = parsedCandidates,
            modelUsed = modelToUse,
            usedOfflineFallback = false,
            latencyMs = System.currentTimeMillis() - startMs
        )
    }

    companion object {
        const val REQUIRED_FRAMING_COUNT = 3

        fun formatSpanishError(error: Throwable): String {
            if (error is GeminiApiException) {
                return when {
                    error.httpCode == 401 || error.httpCode == 403 ->
                        "API key inválida o sin permiso (HTTP ${error.httpCode}). Revísala en Ajustes."
                    error.httpCode == 429 ->
                        "Cuota de Gemini agotada (HTTP 429). Espera unos segundos o cambia de modelo."
                    error.httpCode != null ->
                        "Error del servidor Gemini (HTTP ${error.httpCode}). Usando modo sin conexión."
                    error.isNetworkError ->
                        "Sin conexión a internet. Usando Director sin conexión."
                    else -> "Error al consultar Gemini. Usando Director sin conexión."
                }
            }
            return "Sin conexión a internet o error de red. Usando Director sin conexión."
        }
    }

    internal fun parseAndNormalizeCandidates(
        rawJson: String,
        maxZoomRatio: Float,
        fallbackBitmap: Bitmap? = null,
        currentZoomRatio: Float = 1.0f,
        style: DirectorStyle = DirectorStyle.LEICA_STREET
    ): List<FramingCandidate> {
        val cleaned = extractJsonBlock(rawJson)
        val suggestions: List<HiddenFrameSuggestion> = runCatching {
            if (cleaned.startsWith("[")) {
                json.decodeFromString<List<HiddenFrameSuggestion>>(cleaned)
            } else {
                val wrapper = json.decodeFromString<FramingResponseWrapper>(cleaned)
                when {
                    wrapper.framings.isNotEmpty() -> wrapper.framings
                    wrapper.candidates.isNotEmpty() -> wrapper.candidates
                    else -> wrapper.frames
                }
            }
        }.getOrDefault(emptyList())

        val safeMaxZoom = maxZoomRatio.coerceAtLeast(1.0f)
        val normalized = suggestions.take(REQUIRED_FRAMING_COUNT).mapIndexed { index, item ->
            val box = NormalizedBox.fromList(item.box2d)
            val clampedZoom = LeicaOpticsMath.clampZoomToHardware(
                requestedZoom = item.recommendedZoom.takeIf { it.isFinite() && it > 0f }
                    ?: (item.focalMm / LeicaOpticsMath.BASE_MAIN_EQUIVALENT_MM),
                minZoom = 0.6f,
                maxZoom = safeMaxZoom
            )
            val calibratedFocalMm = item.focalMm
                .takeIf { it in 14..200 }
                ?: LeicaOpticsMath.equivalentFocalMmFromZoom(clampedZoom).coerceIn(14, 200)

            FramingCandidate(
                id = "gemini-${index + 1}",
                box = box,
                title = item.title.ifBlank { "Hidden Frame ${index + 1}" },
                category = item.category.ifBlank { FramingCategory.GEOMETRIC_ISOLATION.name },
                reason = item.reason.ifBlank { "Balanced optical geometry within scene." },
                compositionRule = item.compositionRule.ifBlank { "Rule of Thirds" },
                recommendedZoom = clampedZoom,
                focalMm = calibratedFocalMm,
                evSuggestion = item.evSuggestion.coerceIn(-2.0f, 2.0f),
                isOfflineFallback = false
            )
        }

        if (normalized.size == REQUIRED_FRAMING_COUNT) {
            return normalized
        }

        val fallback = OfflineFallbackDirector.generateFallbackCandidates(
            frameBitmap = fallbackBitmap,
            currentZoomRatio = currentZoomRatio,
            maxZoomRatio = safeMaxZoom,
            style = style
        )
        return (normalized + fallback).take(REQUIRED_FRAMING_COUNT)
    }

    private fun extractJsonBlock(raw: String): String {
        val trimmed = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val firstBracket = trimmed.indexOf('[')
        val firstBrace = trimmed.indexOf('{')
        return when {
            firstBracket in 0 until firstBrace || (firstBracket >= 0 && firstBrace < 0) -> {
                val lastBracket = trimmed.lastIndexOf(']')
                if (lastBracket > firstBracket) trimmed.substring(firstBracket, lastBracket + 1) else trimmed
            }
            firstBrace >= 0 -> {
                val lastBrace = trimmed.lastIndexOf('}')
                if (lastBrace > firstBrace) trimmed.substring(firstBrace, lastBrace + 1) else trimmed
            }
            else -> trimmed
        }
    }

    private fun buildSystemPrompt(style: DirectorStyle): String = """
        You are Framed Ultra's Leica Master Photography Director calibrated for the Xiaomi 15 Ultra optical system (14mm 0.6x ultra-wide, 23mm 1.0x 1-inch main, 35mm 1.5x, 70mm 3.0x floating tele, 100mm 4.3x periscope, and 200mm 8.6x super-telephoto).
        Style directive: ${style.displayName} — ${style.systemPromptHint}
        Inspect the scene and return STRICT JSON ONLY (a JSON array of exactly 3 objects, no markdown).
        Find 3 hidden sub-compositions inside the frame, especially favoring telephoto compression (70mm-200mm) and quiet geometric isolations that an average photographer misses.
        Coordinates use normalized 0..1000 integer format [ymin, xmin, ymax, xmax] where ymin < ymax and xmin < xmax.
        Each object must contain exact keys:
        - "box_2d": [ymin, xmin, ymax, xmax]
        - "title": short poetic title (2-4 words)
        - "category": one of TELEPHOTO_COMPRESSION, GEOMETRIC_ISOLATION, LIGHT_AND_SHADOW, HUMAN_SUBJECT, MINIMALIST_DETAIL
        - "reason": concise artistic rationale (1 sentence)
        - "compositionRule": e.g. "Rule of Thirds", "Leading Lines", "Telephoto Compression", "Negative Space", "Golden Spiral"
        - "recommendedZoom": float zoom ratio between 0.6 and 8.6
        - "focalMm": integer equivalent focal length between 14 and 200
        - "evSuggestion": float exposure bias between -2.0 and +2.0
    """.trimIndent()

    private fun buildUserPrompt(
        currentZoomRatio: Float,
        maxZoomRatio: Float,
        style: DirectorStyle
    ): String = """
        Current optical zoom ratio: ${String.format(java.util.Locale.US, "%.2f", currentZoomRatio)}x (hardware max: ${String.format(java.util.Locale.US, "%.2f", maxZoomRatio)}x).
        Director style: ${style.displayName}.
        Return exactly 3 hidden framing objects in strict JSON array format.
    """.trimIndent()
}
