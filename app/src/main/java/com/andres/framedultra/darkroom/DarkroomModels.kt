package com.andres.framedultra.darkroom

import android.graphics.Bitmap
import android.graphics.RuntimeShader
import android.net.Uri
import com.andres.framedultra.camera.ExifSnapshot

data class DarkroomParams(
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val saturation: Float = 0f,
    val fade: Float = 0f,
    val grain: Float = 0f,
    val halation: Float = 0f,
    val vignette: Float = 0f,
    val lutIntensity: Float = 1f
)

enum class DarkroomPreset(
    val displayName: String,
    val defaultParams: DarkroomParams
) {
    RAW_CLEAN(
        displayName = "RAW Clean",
        defaultParams = DarkroomParams()
    ),
    OBSIDIAN_MONO(
        displayName = "Obsidian Mono",
        defaultParams = DarkroomParams(
            exposure = 0.05f,
            contrast = 0.34f,
            highlights = -0.22f,
            shadows = 0.12f,
            saturation = -1.0f,
            fade = 0.08f,
            grain = 0.32f,
            vignette = 0.38f
        )
    ),
    PORTRA_WARM(
        displayName = "Portra Warm",
        defaultParams = DarkroomParams(
            exposure = 0.12f,
            contrast = 0.08f,
            highlights = -0.26f,
            shadows = 0.28f,
            warmth = 0.24f,
            tint = 0.05f,
            saturation = 0.08f,
            fade = 0.14f,
            grain = 0.22f,
            halation = 0.12f,
            vignette = 0.14f
        )
    ),
    CINESTILL_NIGHT(
        displayName = "CineStill Night",
        defaultParams = DarkroomParams(
            exposure = -0.05f,
            contrast = 0.26f,
            highlights = -0.15f,
            shadows = 0.18f,
            warmth = -0.18f,
            tint = -0.06f,
            saturation = 0.12f,
            fade = 0.10f,
            grain = 0.28f,
            halation = 0.65f,
            vignette = 0.32f
        )
    ),
    CLASSIC_CHROME(
        displayName = "Classic Chrome",
        defaultParams = DarkroomParams(
            exposure = 0.0f,
            contrast = 0.24f,
            highlights = -0.18f,
            shadows = -0.08f,
            warmth = 0.08f,
            tint = -0.04f,
            saturation = -0.22f,
            fade = 0.12f,
            grain = 0.18f,
            vignette = 0.22f
        )
    )
}

enum class EditorialFrameStyle(val displayName: String) {
    NONE("None"),
    GALLERY_WHITE("Gallery White"),
    OBSIDIAN_FOLIO("Obsidian Folio")
}

interface DarkroomEngine {
    fun buildAgslRuntimeShader(
        params: DarkroomParams,
        width: Float,
        height: Float,
        seed: Float = 1f,
        activeLut: CubeLut3D? = null
    ): RuntimeShader

    suspend fun loadCubeLut(uri: Uri): Result<CubeLut3D>

    suspend fun renderPreview(
        source: Bitmap,
        params: DarkroomParams,
        activeLut: CubeLut3D? = null
    ): Bitmap

    suspend fun exportFullResolution(
        sourceUri: Uri,
        params: DarkroomParams,
        activeLut: CubeLut3D? = null,
        frameStyle: EditorialFrameStyle = EditorialFrameStyle.NONE,
        exifOverride: ExifSnapshot? = null
    ): Result<Uri>
}
