package com.andres.framedultra.ai

import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Base64
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

data class CompressedFrame(
    val jpegBytes: ByteArray,
    val base64Jpeg: String,
    val width: Int,
    val height: Int
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CompressedFrame) return false
        return width == other.width && height == other.height && jpegBytes.contentEquals(other.jpegBytes)
    }

    override fun hashCode(): Int {
        var result = jpegBytes.contentHashCode()
        result = 31 * result + width
        result = 31 * result + height
        return result
    }
}

object FrameCompressor {
    const val MAX_DIMENSION_PX = 1024
    const val JPEG_QUALITY = 82

    fun computeTargetDimensions(
        srcWidth: Int,
        srcHeight: Int,
        rotationDegrees: Int,
        maxDimension: Int = MAX_DIMENSION_PX
    ): Pair<Int, Int> {
        val normalizedRot = ((rotationDegrees % 360) + 360) % 360
        val rotatedW = if (normalizedRot == 90 || normalizedRot == 270) srcHeight else srcWidth
        val rotatedH = if (normalizedRot == 90 || normalizedRot == 270) srcWidth else srcHeight
        val longest = max(rotatedW, rotatedH).coerceAtLeast(1)
        if (longest <= maxDimension) {
            return rotatedW.coerceAtLeast(1) to rotatedH.coerceAtLeast(1)
        }
        val scale = maxDimension.toFloat() / longest.toFloat()
        return (rotatedW * scale).roundToInt().coerceAtLeast(1) to
            (rotatedH * scale).roundToInt().coerceAtLeast(1)
    }

    fun compressFrame(
        source: Bitmap,
        rotationDegrees: Int,
        maxDimension: Int = MAX_DIMENSION_PX,
        quality: Int = JPEG_QUALITY
    ): CompressedFrame {
        val normalizedRot = ((rotationDegrees % 360) + 360) % 360
        val longestSrc = max(source.width, source.height).coerceAtLeast(1)
        val scale = if (longestSrc > maxDimension) maxDimension.toFloat() / longestSrc.toFloat() else 1f

        val transformed = if (scale < 1f || normalizedRot != 0) {
            val matrix = Matrix().apply {
                if (scale < 1f) postScale(scale, scale)
                if (normalizedRot != 0) postRotate(normalizedRot.toFloat())
            }
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        } else {
            source
        }

        val out = ByteArrayOutputStream(96 * 1024)
        transformed.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(10, 100), out)
        val bytes = out.toByteArray()
        val width = transformed.width
        val height = transformed.height
        if (transformed !== source) {
            transformed.recycle()
        }

        val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        return CompressedFrame(
            jpegBytes = bytes,
            base64Jpeg = base64,
            width = width,
            height = height
        )
    }
}
