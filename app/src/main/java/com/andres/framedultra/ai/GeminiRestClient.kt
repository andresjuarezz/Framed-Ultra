package com.andres.framedultra.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class GeminiApiException(
    val httpCode: Int? = null,
    val isNetworkError: Boolean = false,
    override val message: String
) : IOException(message)

@Serializable
internal data class GeminiModelsResponse(
    val models: List<GeminiModelItem> = emptyList()
)

@Serializable
internal data class GeminiModelItem(
    val name: String = "",
    val displayName: String = "",
    val description: String = "",
    val inputTokenLimit: Int = 0,
    val supportedGenerationMethods: List<String> = emptyList()
)

@Serializable
internal data class GenerateContentRequest(
    val systemInstruction: GeminiContent? = null,
    val contents: List<GeminiContent>,
    val generationConfig: GeminiGenerationConfig
)

@Serializable
internal data class GeminiContent(
    val role: String? = null,
    val parts: List<GeminiPart>
)

@Serializable
internal data class GeminiPart(
    val text: String? = null,
    @SerialName("inline_data")
    val inlineData: GeminiInlineData? = null
)

@Serializable
internal data class GeminiInlineData(
    @SerialName("mime_type")
    val mimeType: String,
    val data: String
)

@Serializable
internal data class GeminiGenerationConfig(
    val temperature: Float = 0.35f,
    val responseMimeType: String = "application/json",
    val maxOutputTokens: Int = 1400
)

@Serializable
internal data class GenerateContentResponse(
    val candidates: List<GeminiResponseCandidate> = emptyList()
)

@Serializable
internal data class GeminiResponseCandidate(
    val content: GeminiContent? = null
)

class GeminiRestClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val httpClient: OkHttpClient = defaultOkHttpClient()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }

    suspend fun listGenerateModels(apiKey: String): Result<List<GeminiModelDescriptor>> =
        withContext(Dispatchers.IO) {
            val cleanKey = apiKey.trim()
            if (cleanKey.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("API key is empty"))
            }

            val url = "${baseUrl.trimEnd('/')}/models?pageSize=100"
            val request = Request.Builder()
                .url(url)
                .get()
                .addHeader("x-goog-api-key", cleanKey)
                .build()

            try {
                httpClient.newCall(request).execute().use { response ->
                    val bodyString = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(
                            GeminiApiException(
                                httpCode = response.code,
                                isNetworkError = false,
                                message = "Gemini models API returned HTTP ${response.code}"
                            )
                        )
                    }
                    val parsed = json.decodeFromString<GeminiModelsResponse>(bodyString)
                    val filtered = parsed.models
                        .filter { it.supportedGenerationMethods.contains("generateContent") }
                        .map { item ->
                            val cleanId = item.name.removePrefix("models/")
                            val isGen4 = cleanId.contains("gemini-4", ignoreCase = true) ||
                                item.displayName.contains("Gemini 4", ignoreCase = true)
                            GeminiModelDescriptor(
                                id = cleanId,
                                displayName = item.displayName.ifBlank { cleanId },
                                description = item.description,
                                isGemini4Family = isGen4,
                                inputTokenLimit = item.inputTokenLimit
                            )
                        }
                        .sortedWith(modelPriorityComparator())
                    Result.success(filtered)
                }
            } catch (e: IOException) {
                Result.failure(
                    GeminiApiException(
                        httpCode = null,
                        isNetworkError = true,
                        message = e.message ?: "Network I/O error"
                    )
                )
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun generateFramingJson(
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        userPrompt: String,
        base64Jpeg: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("API key is empty"))
        }
        val cleanModelId = modelId.trim().removePrefix("models/")
        val url = "${baseUrl.trimEnd('/')}/models/$cleanModelId:generateContent"

        val payload = GenerateContentRequest(
            systemInstruction = GeminiContent(
                parts = listOf(GeminiPart(text = systemPrompt))
            ),
            contents = listOf(
                GeminiContent(
                    role = "user",
                    parts = listOf(
                        GeminiPart(text = userPrompt),
                        GeminiPart(
                            inlineData = GeminiInlineData(
                                mimeType = "image/jpeg",
                                data = base64Jpeg
                            )
                        )
                    )
                )
            ),
            generationConfig = GeminiGenerationConfig(
                temperature = 0.35f,
                responseMimeType = "application/json",
                maxOutputTokens = 1400
            )
        )

        val bodyJson = json.encodeToString(GenerateContentRequest.serializer(), payload)
        val request = Request.Builder()
            .url(url)
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .addHeader("x-goog-api-key", cleanKey)
            .addHeader("Content-Type", "application/json")
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        GeminiApiException(
                            httpCode = response.code,
                            isNetworkError = false,
                            message = "Gemini generateContent HTTP ${response.code}"
                        )
                    )
                }
                val parsed = json.decodeFromString<GenerateContentResponse>(bodyString)
                val text = parsed.candidates
                    .firstOrNull()
                    ?.content
                    ?.parts
                    ?.firstOrNull { !it.text.isNullOrBlank() }
                    ?.text
                    ?: return@withContext Result.failure(
                        IllegalStateException("Empty Gemini response content")
                    )
                Result.success(text)
            }
        } catch (e: IOException) {
            Result.failure(
                GeminiApiException(
                    httpCode = null,
                    isNetworkError = true,
                    message = e.message ?: "Network I/O error"
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()

        internal fun modelPriorityComparator(): Comparator<GeminiModelDescriptor> =
            Comparator { a, b ->
                when {
                    a.isGemini4Family != b.isGemini4Family -> if (a.isGemini4Family) -1 else 1
                    else -> {
                        val scoreA = familyRankScore(a.id)
                        val scoreB = familyRankScore(b.id)
                        if (scoreA != scoreB) scoreB.compareTo(scoreA)
                        else a.id.compareTo(b.id)
                    }
                }
            }

        private fun familyRankScore(id: String): Int {
            val lower = id.lowercase()
            val genScore = when {
                lower.contains("gemini-4") -> 400
                lower.contains("gemini-3") -> 300
                lower.contains("gemini-2.5") -> 250
                lower.contains("gemini-2") -> 200
                lower.contains("gemini-1.5") -> 150
                else -> 50
            }
            val tierScore = when {
                lower.contains("ultra") -> 40
                lower.contains("pro") -> 30
                lower.contains("flash") && !lower.contains("lite") -> 20
                lower.contains("flash-lite") -> 10
                else -> 5
            }
            return genScore + tierScore
        }
    }
}
