package com.andres.framedultra.darkroom

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.andres.framedultra.camera.ExifSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

class AndroidDarkroomEngine(
    context: Context
) : DarkroomEngine {

    private val appContext = context.applicationContext
    private var cachedLutRef: CubeLut3D? = null
    private var cachedLutStrip: Bitmap? = null

    private fun getOrBuildLutStrip(activeLut: CubeLut3D?): Bitmap? {
        if (activeLut == null) return null
        val existing = cachedLutStrip
        if (cachedLutRef === activeLut && existing != null && !existing.isRecycled) {
            return existing
        }
        val built = activeLut.to2DStripBitmap()
        cachedLutRef = activeLut
        cachedLutStrip = built
        return built
    }

    override fun buildAgslRuntimeShader(
        params: DarkroomParams,
        width: Float,
        height: Float,
        seed: Float,
        activeLut: CubeLut3D?
    ): RuntimeShader {
        val lutStrip = getOrBuildLutStrip(activeLut)
        return AgslDarkroomShader.createShader(
            params = params,
            width = width,
            height = height,
            seed = seed,
            lutStripBitmap = lutStrip,
            lutSize = activeLut?.size ?: 0
        )
    }

    override suspend fun loadCubeLut(uri: Uri): Result<CubeLut3D> = withContext(Dispatchers.IO) {
        try {
            val stream = appContext.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IOException("Unable to open LUT stream for $uri"))
            stream.use { CubeLutParser.parse(it) }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun renderPreview(
        source: Bitmap,
        params: DarkroomParams,
        activeLut: CubeLut3D?
    ): Bitmap = withContext(Dispatchers.Default) {
        renderWithAgslGpu(source, params, activeLut)
    }

    override suspend fun exportFullResolution(
        sourceUri: Uri,
        params: DarkroomParams,
        activeLut: CubeLut3D?,
        frameStyle: EditorialFrameStyle,
        exifOverride: ExifSnapshot?
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val sourceBitmap = decodeOrientedBitmap(sourceUri)
                ?: throw IOException("Failed to decode source bitmap from $sourceUri")
            val sourceExif = readExifSnapshot(sourceUri) ?: exifOverride

            val developed = renderWithAgslGpu(sourceBitmap, params, activeLut)
            if (developed !== sourceBitmap) {
                sourceBitmap.recycle()
            }

            val framed = EditorialFrameRenderer.applyFrame(developed, frameStyle, sourceExif)
            if (framed !== developed) {
                developed.recycle()
            }

            val timestamp = System.currentTimeMillis()
            val displayName = "FRAMED_EDIT_${timestamp}.jpg"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, EXPORTS_RELATIVE_PATH)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }

            val resolver = appContext.contentResolver
            val exportUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Failed to insert export MediaStore record")

            try {
                resolver.openOutputStream(exportUri)?.use { out ->
                    if (!framed.compress(Bitmap.CompressFormat.JPEG, 98, out)) {
                        throw IOException("JPEG compression failed")
                    }
                } ?: throw IOException("Failed to open output stream")

                writeExportExif(exportUri, sourceExif)

                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(exportUri, values, null, null)
            } catch (e: Throwable) {
                resolver.delete(exportUri, null, null)
                throw e
            } finally {
                framed.recycle()
            }

            exportUri
        }
    }

    private fun renderWithAgslGpu(
        source: Bitmap,
        params: DarkroomParams,
        activeLut: CubeLut3D?
    ): Bitmap {
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        val lutStrip = activeLut?.to2DStripBitmap()
        var imageReader: ImageReader? = null
        var renderer: android.graphics.HardwareRenderer? = null

        return try {
            val shader = AgslDarkroomShader.createShader(
                params = params,
                width = w.toFloat(),
                height = h.toFloat(),
                seed = 1.0f,
                lutStripBitmap = lutStrip,
                lutSize = activeLut?.size ?: 0
            )
            val effect = RenderEffect.createRuntimeShaderEffect(shader, "src")
            val renderNode = RenderNode("DarkroomExportNode").apply {
                setPosition(0, 0, w, h)
                setRenderEffect(effect)
                val canvas = beginRecording()
                canvas.drawBitmap(source, 0f, 0f, null)
                endRecording()
            }

            imageReader = ImageReader.newInstance(
                w,
                h,
                PixelFormat.RGBA_8888,
                1,
                HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
            )
            renderer = android.graphics.HardwareRenderer().apply {
                setSurface(imageReader.surface)
                setContentRoot(renderNode)
                createRenderRequest().setWaitForPresent(true).syncAndDraw()
            }

            val image = imageReader.acquireLatestImage()
            val resultBitmap = if (image != null) {
                try {
                    val hwBuffer = image.hardwareBuffer
                    if (hwBuffer != null) {
                        val wrapped = Bitmap.wrapHardwareBuffer(
                            hwBuffer,
                            source.colorSpace
                        )
                        val softCopy = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                        wrapped?.recycle()
                        hwBuffer.close()
                        softCopy
                    } else {
                        null
                    }
                } finally {
                    image.close()
                }
            } else {
                null
            }

            resultBitmap ?: source.copy(Bitmap.Config.ARGB_8888, false)
        } catch (_: Throwable) {
            source.copy(Bitmap.Config.ARGB_8888, false)
        } finally {
            runCatching { renderer?.destroy() }
            runCatching { imageReader?.close() }
            runCatching { if (lutStrip != null && !lutStrip.isRecycled) lutStrip.recycle() }
        }
    }

    private fun decodeOrientedBitmap(uri: Uri): Bitmap? {
        val orientation = appContext.contentResolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL

        val raw = appContext.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream)
        } ?: return null

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return raw
        }

        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (rotated !== raw) raw.recycle()
        return rotated
    }

    private fun readExifSnapshot(uri: Uri): ExifSnapshot? {
        return try {
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                val exposureSec = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, -1.0)
                val shutterStr = if (exposureSec > 0.0) {
                    if (exposureSec >= 0.4) {
                        String.format(java.util.Locale.US, "%.1fs", exposureSec)
                    } else {
                        "1/${(1.0 / exposureSec).toInt().coerceAtLeast(1)}s"
                    }
                } else {
                    "--"
                }
                ExifSnapshot(
                    make = exif.getAttribute(ExifInterface.TAG_MAKE) ?: "Xiaomi",
                    model = exif.getAttribute(ExifInterface.TAG_MODEL) ?: "Xiaomi 15 Ultra",
                    focalMmEquivalent = exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 23),
                    apertureFNumber = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, -1.0)
                        .toFloat().takeIf { it > 0f },
                    shutterFormatted = shutterStr,
                    iso = exif.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, -1)
                        .takeIf { it > 0 }
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun writeExportExif(uri: Uri, snapshot: ExifSnapshot?) {
        try {
            appContext.contentResolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                val exif = ExifInterface(pfd.fileDescriptor)
                exif.setAttribute(ExifInterface.TAG_SOFTWARE, "Framed Ultra Darkroom")
                if (snapshot != null) {
                    exif.setAttribute(ExifInterface.TAG_MAKE, snapshot.make)
                    exif.setAttribute(ExifInterface.TAG_MODEL, snapshot.model)
                    exif.setAttribute(
                        ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
                        snapshot.focalMmEquivalent.toString()
                    )
                    snapshot.apertureFNumber?.let {
                        exif.setAttribute(ExifInterface.TAG_F_NUMBER, it.toString())
                    }
                    snapshot.iso?.let {
                        exif.setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, it.toString())
                    }
                }
                exif.saveAttributes()
            }
        } catch (_: Exception) {
            // Non-fatal EXIF metadata write error
        }
    }

    private companion object {
        const val EXPORTS_RELATIVE_PATH = "DCIM/FramedUltra/Exports"
    }
}
