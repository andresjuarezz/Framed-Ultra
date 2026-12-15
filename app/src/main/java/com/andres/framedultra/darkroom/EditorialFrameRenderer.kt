package com.andres.framedultra.darkroom

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.andres.framedultra.camera.ExifSnapshot
import kotlin.math.roundToInt

object EditorialFrameRenderer {

    fun applyFrame(
        photo: Bitmap,
        style: EditorialFrameStyle,
        exif: ExifSnapshot?
    ): Bitmap {
        if (style == EditorialFrameStyle.NONE) {
            return photo
        }

        val w = photo.width.coerceAtLeast(1)
        val h = photo.height.coerceAtLeast(1)
        val shortEdge = minOf(w, h).toFloat()

        val sidePad = (shortEdge * 0.055f).roundToInt().coerceAtLeast(24)
        val topPad = (shortEdge * 0.055f).roundToInt().coerceAtLeast(24)
        val bottomBar = (shortEdge * 0.145f).roundToInt().coerceAtLeast(72)

        val outW = w + sidePad * 2
        val outH = h + topPad + bottomBar
        val framed = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(framed)

        val isGalleryWhite = style == EditorialFrameStyle.GALLERY_WHITE
        val bgColor = if (isGalleryWhite) Color.parseColor("#FAF9F6") else Color.parseColor("#0D0D0F")
        val primaryTextColor = if (isGalleryWhite) Color.parseColor("#141518") else Color.parseColor("#EFECE6")
        val secondaryTextColor = if (isGalleryWhite) Color.parseColor("#5D6168") else Color.parseColor("#9A9D9E")
        val accentLineColor = if (isGalleryWhite) Color.parseColor("#D94B38") else Color.parseColor("#D4A857")

        canvas.drawColor(bgColor)
        canvas.drawBitmap(photo, sidePad.toFloat(), topPad.toFloat(), null)

        // Subtle inner keyline
        val keylinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = (shortEdge * 0.0014f).coerceAtLeast(1.5f)
            color = if (isGalleryWhite) Color.argb(40, 20, 21, 24) else Color.argb(64, 239, 236, 230)
        }
        canvas.drawRect(
            sidePad.toFloat(),
            topPad.toFloat(),
            (sidePad + w).toFloat(),
            (topPad + h).toFloat(),
            keylinePaint
        )

        val titleText = buildString {
            append((exif?.make ?: "XIAOMI").uppercase())
            append("  ")
            append((exif?.model ?: "15 ULTRA").uppercase())
            append("  •  LEICA OPTICS")
        }

        val techParts = buildList {
            exif?.focalMmEquivalent?.let { add("${it}mm") }
            exif?.apertureFNumber?.let {
                add(String.format(java.util.Locale.US, "f/%.2f", it))
            }
            exif?.shutterFormatted?.takeIf { it != "--" && it.isNotBlank() }?.let { add(it) }
            exif?.iso?.let { add("ISO $it") }
        }
        val techLine = if (techParts.isNotEmpty()) techParts.joinToString("   ") else "FRAMED ULTRA DARKROOM"

        val baseY = (topPad + h).toFloat()
        val footerCenterY = baseY + bottomBar * 0.52f

        val titleSize = (shortEdge * 0.022f).coerceAtLeast(18f)
        val techSize = (shortEdge * 0.018f).coerceAtLeast(14f)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryTextColor
            textSize = titleSize
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        val techPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondaryTextColor
            textSize = techSize
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            letterSpacing = 0.04f
        }
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentLineColor
            strokeWidth = (shortEdge * 0.0025f).coerceAtLeast(2f)
        }

        val accentX = sidePad.toFloat()
        val accentLen = (shortEdge * 0.028f).coerceAtLeast(16f)
        canvas.drawLine(accentX, footerCenterY - titleSize * 0.6f, accentX + accentLen, footerCenterY - titleSize * 0.6f, accentPaint)
        canvas.drawText(titleText, accentX, footerCenterY + titleSize * 0.15f, titlePaint)
        canvas.drawText(techLine, accentX, footerCenterY + titleSize * 0.15f + techSize * 1.45f, techPaint)

        return framed
    }
}
