package com.andres.framedultra.darkroom

import android.graphics.Bitmap
import android.graphics.Color
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import kotlin.math.floor

class CubeLut3D(
    val title: String,
    val size: Int,
    val domainMin: FloatArray = floatArrayOf(0f, 0f, 0f),
    val domainMax: FloatArray = floatArrayOf(1f, 1f, 1f),
    val rgbData: FloatArray
) {
    init {
        require(size in 2..128) { "LUT_3D_SIZE must be between 2 and 128, got $size" }
        require(rgbData.size == size * size * size * 3) {
            "Expected ${size * size * size * 3} floats, got ${rgbData.size}"
        }
    }

    /**
     * Trilinear interpolation in Adobe .cube index order: R varies fastest, then G, then B.
     */
    fun sample(r: Float, g: Float, b: Float): FloatArray {
        val nr = normalizeToDomain(r, domainMin[0], domainMax[0])
        val ng = normalizeToDomain(g, domainMin[1], domainMax[1])
        val nb = normalizeToDomain(b, domainMin[2], domainMax[2])

        val maxIdx = (size - 1).toFloat()
        val rx = nr * maxIdx
        val gy = ng * maxIdx
        val bz = nb * maxIdx

        val r0 = floor(rx).toInt().coerceIn(0, size - 1)
        val g0 = floor(gy).toInt().coerceIn(0, size - 1)
        val b0 = floor(bz).toInt().coerceIn(0, size - 1)

        val r1 = (r0 + 1).coerceAtMost(size - 1)
        val g1 = (g0 + 1).coerceAtMost(size - 1)
        val b1 = (b0 + 1).coerceAtMost(size - 1)

        val fr = rx - r0
        val fg = gy - g0
        val fb = bz - b0

        val out = FloatArray(3)
        for (c in 0..2) {
            val c000 = at(r0, g0, b0, c)
            val c100 = at(r1, g0, b0, c)
            val c010 = at(r0, g1, b0, c)
            val c110 = at(r1, g1, b0, c)
            val c001 = at(r0, g0, b1, c)
            val c101 = at(r1, g0, b1, c)
            val c011 = at(r0, g1, b1, c)
            val c111 = at(r1, g1, b1, c)

            val c00 = c000 + (c100 - c000) * fr
            val c10 = c010 + (c110 - c010) * fr
            val c01 = c001 + (c101 - c001) * fr
            val c11 = c011 + (c111 - c011) * fr

            val c0 = c00 + (c10 - c00) * fg
            val c1 = c01 + (c11 - c01) * fg

            out[c] = (c0 + (c1 - c0) * fb).coerceIn(0f, 1f)
        }
        return out
    }

    /**
     * Packs the 3D LUT into a 2D texture strip of dimensions (size * size) x size
     * for GPU sampling inside AGSL RuntimeShader.
     */
    fun to2DStripBitmap(): Bitmap {
        val width = size * size
        val height = size
        val pixels = IntArray(width * height)
        for (b in 0 until size) {
            for (g in 0 until size) {
                for (r in 0 until size) {
                    val idx = ((b * size + g) * size + r) * 3
                    val red = (rgbData[idx].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                    val green = (rgbData[idx + 1].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                    val blue = (rgbData[idx + 2].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                    val px = b * size + r
                    val py = g
                    pixels[py * width + px] = Color.rgb(red, green, blue)
                }
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun at(r: Int, g: Int, b: Int, channel: Int): Float {
        val index = ((b * size + g) * size + r) * 3 + channel
        return rgbData[index]
    }

    private fun normalizeToDomain(value: Float, minVal: Float, maxVal: Float): Float {
        val span = maxVal - minVal
        if (span <= 1e-6f) return value.coerceIn(0f, 1f)
        return ((value - minVal) / span).coerceIn(0f, 1f)
    }
}

object CubeLutParser {
    fun parse(inputStream: InputStream): Result<CubeLut3D> = runCatching {
        val reader = BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8))
        var title = "Custom LUT"
        var lutSize = -1
        val domainMin = floatArrayOf(0f, 0f, 0f)
        val domainMax = floatArrayOf(1f, 1f, 1f)
        val values = ArrayList<Float>(33 * 33 * 33 * 3)

        reader.useLines { lines ->
            lines.forEach { rawLine ->
                val line = rawLine.substringBefore('#').trim()
                if (line.isEmpty()) return@forEach

                when {
                    line.startsWith("TITLE", ignoreCase = true) -> {
                        title = line.substringAfter(' ', "Custom LUT")
                            .trim()
                            .trim('"')
                            .ifBlank { "Custom LUT" }
                    }
                    line.startsWith("LUT_3D_SIZE", ignoreCase = true) -> {
                        lutSize = line.substringAfter(' ').trim().toInt()
                    }
                    line.startsWith("LUT_1D_SIZE", ignoreCase = true) -> {
                        throw IllegalArgumentException("1D LUTs are not supported; expected LUT_3D_SIZE")
                    }
                    line.startsWith("DOMAIN_MIN", ignoreCase = true) -> {
                        val parts = line.split(WHITESPACE_REGEX)
                        if (parts.size >= 4) {
                            domainMin[0] = parts[1].toFloat()
                            domainMin[1] = parts[2].toFloat()
                            domainMin[2] = parts[3].toFloat()
                        }
                    }
                    line.startsWith("DOMAIN_MAX", ignoreCase = true) -> {
                        val parts = line.split(WHITESPACE_REGEX)
                        if (parts.size >= 4) {
                            domainMax[0] = parts[1].toFloat()
                            domainMax[1] = parts[2].toFloat()
                            domainMax[2] = parts[3].toFloat()
                        }
                    }
                    else -> {
                        val parts = line.split(WHITESPACE_REGEX)
                        if (parts.size >= 3) {
                            val r = parts[0].toFloatOrNull()
                            val g = parts[1].toFloatOrNull()
                            val b = parts[2].toFloatOrNull()
                            if (r != null && g != null && b != null) {
                                values.add(r)
                                values.add(g)
                                values.add(b)
                            }
                        }
                    }
                }
            }
        }

        require(lutSize in 2..128) { "Missing or invalid LUT_3D_SIZE: $lutSize" }
        val expectedFloats = lutSize * lutSize * lutSize * 3
        require(values.size == expectedFloats) {
            "LUT entry count mismatch: expected ${expectedFloats / 3} triplets, got ${values.size / 3}"
        }

        CubeLut3D(
            title = title,
            size = lutSize,
            domainMin = domainMin,
            domainMax = domainMax,
            rgbData = values.toFloatArray()
        )
    }

    private val WHITESPACE_REGEX = Regex("\\s+")
}
