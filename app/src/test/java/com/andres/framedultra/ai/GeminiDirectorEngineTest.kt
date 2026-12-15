package com.andres.framedultra.ai

import com.andres.framedultra.data.DirectorStyle
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GeminiDirectorEngineTest {

    private lateinit var server: MockWebServer
    private lateinit var client: GeminiRestClient
    private lateinit var engine: Gemini4DirectorEngine

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = GeminiRestClient(baseUrl = server.url("/v1beta").toString())
        engine = Gemini4DirectorEngine(restClient = client)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `discoverModels filters generateContent and prioritizes Gemini 4 family`() = runTest {
        val mockJson = """
            {
              "models": [
                {
                  "name": "models/embedding-001",
                  "displayName": "Embedding 001",
                  "supportedGenerationMethods": ["embedContent"]
                },
                {
                  "name": "models/gemini-2.5-flash",
                  "displayName": "Gemini 2.5 Flash",
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemini-4.0-flash",
                  "displayName": "Gemini 4.0 Flash",
                  "supportedGenerationMethods": ["generateContent"],
                  "inputTokenLimit": 1048576
                },
                {
                  "name": "models/gemini-4.0-pro",
                  "displayName": "Gemini 4.0 Pro",
                  "supportedGenerationMethods": ["generateContent"],
                  "inputTokenLimit": 2097152
                },
                {
                  "name": "models/gemini-3.5-pro",
                  "displayName": "Gemini 3.5 Pro",
                  "supportedGenerationMethods": ["generateContent"]
                }
              ]
            }
        """.trimIndent()

        server.enqueue(MockResponse().setResponseCode(200).setBody(mockJson))

        val result = engine.discoverModels("test-key-from-datastore")
        assertTrue(result.isSuccess)
        val models = result.getOrThrow()

        assertEquals(4, models.size)
        assertFalse(models.any { it.id == "embedding-001" })
        assertTrue(models[0].isGemini4Family)
        assertTrue(models[1].isGemini4Family)
        assertEquals("gemini-4.0-pro", models[0].id)
        assertEquals("gemini-4.0-flash", models[1].id)

        val recorded = server.takeRequest()
        assertEquals("test-key-from-datastore", recorded.getHeader("x-goog-api-key"))
    }

    @Test
    fun `parseAndNormalizeCandidates produces 3 clamped frames calibrated to hardware max zoom`() {
        val rawModelOutput = """
            ```json
            [
              {
                "box_2d": [-10, 120, 480, 560],
                "title": "Amber Silhouette",
                "category": "LIGHT_AND_SHADOW",
                "reason": "Backlit walker framed between brutalist columns.",
                "compositionRule": "Rule of Thirds",
                "recommendedZoom": 4.3,
                "focalMm": 100,
                "evSuggestion": -0.7
              },
              {
                "box_2d": [300, 600, 720, 980],
                "title": "Distant Wire Lines",
                "category": "TELEPHOTO_COMPRESSION",
                "reason": "Periscope compression stacks geometric roof lines.",
                "compositionRule": "Leading Lines",
                "recommendedZoom": 12.0,
                "focalMm": 200,
                "evSuggestion": 0.3
              },
              {
                "box_2d": [500, 150, 920, 510],
                "title": "Quiet Reflection",
                "category": "MINIMALIST_DETAIL",
                "reason": "Minimalist puddle reflection with negative space.",
                "compositionRule": "Negative Space",
                "recommendedZoom": 3.0,
                "focalMm": 70,
                "evSuggestion": -3.5
              }
            ]
            ```
        """.trimIndent()

        val candidates = engine.parseAndNormalizeCandidates(
            rawJson = rawModelOutput,
            maxZoomRatio = 8.6f
        )

        assertEquals(3, candidates.size)
        assertEquals(0, candidates[0].box.ymin)
        assertEquals(8.6f, candidates[1].recommendedZoom, 0.001f)
        assertEquals(200, candidates[1].focalMm)
        assertEquals(-2.0f, candidates[2].evSuggestion, 0.001f)
    }

    @Test
    fun `offline fallback director produces 3 valid frames without network or API key`() {
        val fallback = OfflineFallbackDirector.generateFallbackCandidates(
            frameBitmap = null,
            currentZoomRatio = 1.0f,
            maxZoomRatio = 8.6f,
            style = DirectorStyle.LEICA_STREET
        )

        assertEquals(3, fallback.size)
        assertTrue(fallback.all { it.isOfflineFallback })
        assertTrue(fallback.all { it.recommendedZoom in 0.6f..8.6f })
        assertTrue(fallback.all { it.focalMm in 14..200 })
    }

    @Test
    fun `generateFramingJson sends inline jpeg and returns strict json text`() = runTest {
        val mockResponse = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      {
                        "text": "[{\"box_2d\":[100,200,500,600],\"title\":\"Edge Line\",\"category\":\"GEOMETRIC_ISOLATION\",\"reason\":\"Strong diagonal\",\"compositionRule\":\"Leading Lines\",\"recommendedZoom\":3.0,\"focalMm\":70,\"evSuggestion\":-0.3},{\"box_2d\":[200,300,600,700],\"title\":\"Light Pocket\",\"category\":\"LIGHT_AND_SHADOW\",\"reason\":\"Warm highlight\",\"compositionRule\":\"Chiaroscuro\",\"recommendedZoom\":4.3,\"focalMm\":100,\"evSuggestion\":-0.7},{\"box_2d\":[350,350,650,650],\"title\":\"Tele Detail\",\"category\":\"TELEPHOTO_COMPRESSION\",\"reason\":\"Tight texture\",\"compositionRule\":\"Minimalism\",\"recommendedZoom\":8.6,\"focalMm\":200,\"evSuggestion\":0.0}]"
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(mockResponse))

        val rawResult = client.generateFramingJson(
            apiKey = "test-key-from-datastore",
            modelId = "gemini-4.0-flash",
            systemPrompt = "system",
            userPrompt = "user",
            base64Jpeg = "ZmFrZWpwZWc="
        )

        assertTrue(rawResult.isSuccess)
        val parsed = engine.parseAndNormalizeCandidates(rawResult.getOrThrow(), maxZoomRatio = 8.6f)
        assertEquals(3, parsed.size)
        assertEquals(70, parsed[0].focalMm)
        assertEquals(100, parsed[1].focalMm)
        assertEquals(200, parsed[2].focalMm)

        val request = server.takeRequest()
        assertTrue(request.path!!.contains("/models/gemini-4.0-flash:generateContent"))
        assertEquals("test-key-from-datastore", request.getHeader("x-goog-api-key"))
    }

    @Test
    fun `handles HTTP 401 unauthorized cleanly with Spanish message and offline fallback`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{\"error\":{\"code\":401}}"))

        val result = engine.analyzeCompressedScene(
            base64Jpeg = "ZmFrZQ==",
            currentZoomRatio = 1.0f,
            maxZoomRatio = 8.6f,
            settings = com.andres.framedultra.data.AppSettings(
                apiKey = "invalid-key-value",
                selectedModelId = "gemini-4.0-flash"
            )
        )

        assertTrue(result.usedOfflineFallback)
        assertEquals(3, result.candidates.size)
        assertTrue(result.warningMessage!!.contains("401"))
        assertTrue(result.warningMessage!!.contains("API key inválida", ignoreCase = true))
    }

    @Test
    fun `handles HTTP 429 quota exceeded cleanly with Spanish message and offline fallback`() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setBody("{\"error\":{\"code\":429}}"))

        val result = engine.analyzeCompressedScene(
            base64Jpeg = "ZmFrZQ==",
            currentZoomRatio = 1.0f,
            maxZoomRatio = 8.6f,
            settings = com.andres.framedultra.data.AppSettings(
                apiKey = "valid-key-quota-hit",
                selectedModelId = "gemini-4.0-flash"
            )
        )

        assertTrue(result.usedOfflineFallback)
        assertEquals(3, result.candidates.size)
        assertTrue(result.warningMessage!!.contains("429"))
        assertTrue(result.warningMessage!!.contains("Cuota", ignoreCase = true))
    }

    @Test
    fun `frame compressor respects 1024px longest edge with 90 degree rotation`() {
        val (w, h) = FrameCompressor.computeTargetDimensions(
            srcWidth = 4000,
            srcHeight = 3000,
            rotationDegrees = 90
        )
        assertEquals(768, w)
        assertEquals(1024, h)
    }
}
