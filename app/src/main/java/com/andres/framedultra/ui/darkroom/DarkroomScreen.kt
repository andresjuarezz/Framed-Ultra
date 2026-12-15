package com.andres.framedultra.ui.darkroom

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.RenderEffect
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.andres.framedultra.camera.ExifSnapshot
import com.andres.framedultra.darkroom.CubeLut3D
import com.andres.framedultra.darkroom.DarkroomEngine
import com.andres.framedultra.darkroom.DarkroomParams
import com.andres.framedultra.darkroom.DarkroomPreset
import com.andres.framedultra.darkroom.EditorialFrameRenderer
import com.andres.framedultra.darkroom.EditorialFrameStyle
import com.andres.framedultra.ui.theme.FramedColors
import com.andres.framedultra.ui.theme.FramedTypography
import com.andres.framedultra.ui.theme.SmokedGlassPill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

private enum class DarkroomTab(val label: String) {
    FILM("Película"),
    LIGHT("Luz"),
    FRAME("Marco")
}

@Composable
fun DarkroomScreen(
    photoUri: Uri,
    initialExif: ExifSnapshot?,
    darkroomEngine: DarkroomEngine,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var previewBitmap by remember(photoUri) { mutableStateOf<Bitmap?>(null) }
    var resolvedExif by remember(photoUri) { mutableStateOf(initialExif) }
    var activePreset by remember { mutableStateOf(DarkroomPreset.RAW_CLEAN) }
    var params by remember { mutableStateOf(DarkroomPreset.RAW_CLEAN.defaultParams) }
    var frameStyle by remember { mutableStateOf(EditorialFrameStyle.NONE) }
    var activeTab by remember { mutableStateOf(DarkroomTab.FILM) }

    val importedLuts = remember { mutableStateListOf<CubeLut3D>() }
    var activeLut by remember { mutableStateOf<CubeLut3D?>(null) }

    var isComparingOriginal by remember { mutableStateOf(false) }
    var previewRenderSize by remember { mutableStateOf(IntSize.Zero) }
    var isExporting by remember { mutableStateOf(false) }
    var statusFeedback by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(photoUri) {
        val loaded = withContext(Dispatchers.IO) {
            decodePreviewBitmap(context, photoUri, maxEdgePx = 1440)
        }
        previewBitmap = loaded.first
        if (resolvedExif == null) {
            resolvedExif = loaded.second
        }
    }

    val cubePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { lutUri ->
        if (lutUri != null) {
            scope.launch {
                darkroomEngine.loadCubeLut(lutUri)
                    .onSuccess { lut ->
                        importedLuts.add(lut)
                        activeLut = lut
                        statusFeedback = "LUT cargado: ${lut.title}"
                    }
                    .onFailure { err ->
                        statusFeedback = "LUT inválido: ${err.message ?: "formato .cube requerido"}"
                    }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FramedColors.ObsidianBg)
            .safeDrawingPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Top Action Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SmokedGlassPill(
                modifier = Modifier.clickable(onClick = onBack)
            ) {
                Text(
                    text = "← Visor",
                    style = FramedTypography.InstrumentLabel,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmokedGlassPill(
                    modifier = Modifier.clickable(enabled = !isExporting && previewBitmap != null) {
                        val bmp = previewBitmap ?: return@clickable
                        scope.launch {
                            isExporting = true
                            val shareResult = shareDevelopedImage(
                                context = context,
                                previewBitmap = bmp,
                                params = params,
                                activeLut = activeLut,
                                frameStyle = frameStyle,
                                exif = resolvedExif,
                                darkroomEngine = darkroomEngine
                            )
                            isExporting = false
                            shareResult.onSuccess { shareIntent ->
                                context.startActivity(Intent.createChooser(shareIntent, "Compartir Framed Ultra"))
                            }.onFailure { err ->
                                statusFeedback = "Error al compartir: ${err.message}"
                            }
                        }
                    }
                ) {
                    Text(
                        text = "Compartir",
                        style = FramedTypography.InstrumentLabel,
                        color = FramedColors.BoneWhite,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isExporting) FramedColors.LeicaAmber.copy(alpha = 0.5f) else FramedColors.LeicaAmber,
                    modifier = Modifier.clickable(enabled = !isExporting) {
                        scope.launch {
                            isExporting = true
                            statusFeedback = "Revelando resolución completa..."
                            darkroomEngine.exportFullResolution(
                                sourceUri = photoUri,
                                params = params,
                                activeLut = activeLut,
                                frameStyle = frameStyle,
                                exifOverride = resolvedExif
                            ).onSuccess {
                                statusFeedback = "Guardado en DCIM/FramedUltra/Exports"
                            }.onFailure { err ->
                                statusFeedback = "Error al exportar: ${err.message ?: "reintenta"}"
                            }
                            isExporting = false
                        }
                    }
                ) {
                    Text(
                        text = if (isExporting) "Revelando..." else "Guardar",
                        style = FramedTypography.InstrumentLabel,
                        color = FramedColors.ObsidianBg,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }

        statusFeedback?.let { feedback ->
            SmokedGlassPill(
                modifier = Modifier.align(Alignment.CenterHorizontally),
                borderColor = FramedColors.LeicaAmber.copy(alpha = 0.45f)
            ) {
                Text(
                    text = feedback,
                    style = FramedTypography.TabularMicro,
                    color = FramedColors.LeicaAmber,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }

        // Live AGSL + Frame Preview with Press-and-Hold Before/After
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF060607))
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        isComparingOriginal = true
                        waitForUpOrCancellation()
                        isComparingOriginal = false
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            val bmp = previewBitmap
            if (bmp != null) {
                val aspect = (bmp.width.toFloat() / bmp.height.toFloat().coerceAtLeast(1f))
                    .coerceIn(0.45f, 2.2f)
                LiveEditorialPreviewContainer(
                    frameStyle = frameStyle,
                    exif = resolvedExif,
                    isComparingOriginal = isComparingOriginal
                ) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Vista previa Darkroom",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(aspect)
                            .onSizeChanged { previewRenderSize = it }
                            .graphicsLayer {
                                if (!isComparingOriginal &&
                                    previewRenderSize.width > 0 &&
                                    previewRenderSize.height > 0
                                ) {
                                    val shader = darkroomEngine.buildAgslRuntimeShader(
                                        params = params,
                                        width = previewRenderSize.width.toFloat(),
                                        height = previewRenderSize.height.toFloat(),
                                        seed = 1f,
                                        activeLut = activeLut
                                    )
                                    renderEffect = RenderEffect
                                        .createRuntimeShaderEffect(shader, "src")
                                        .asComposeRenderEffect()
                                } else {
                                    renderEffect = null
                                }
                            }
                    )
                }

                if (isComparingOriginal) {
                    SmokedGlassPill(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp),
                        borderColor = FramedColors.BoneWhite.copy(alpha = 0.5f)
                    ) {
                        Text(
                            text = "ORIGINAL",
                            style = FramedTypography.TabularMicro,
                            color = FramedColors.BoneWhite,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            } else {
                Text(
                    text = "Decodificando negativo...",
                    style = FramedTypography.TabularMicro,
                    color = FramedColors.MutedSilver
                )
            }
        }

        // Clean Tabs (Película, Luz, Marco)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DarkroomTab.entries.forEach { tab ->
                val selected = tab == activeTab
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) FramedColors.LeicaAmber.copy(alpha = 0.16f) else FramedColors.SmokedGlass,
                    border = BorderStroke(
                        1.dp,
                        if (selected) FramedColors.LeicaAmber else FramedColors.GlassBorder
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .clickable { activeTab = tab }
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tab.label,
                            style = FramedTypography.InstrumentLabel,
                            color = if (selected) FramedColors.LeicaAmber else FramedColors.MutedSilver
                        )
                    }
                }
            }
        }

        // Tab Controls Panel
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = FramedColors.SmokedGlass,
            border = BorderStroke(1.dp, FramedColors.GlassBorder),
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
        ) {
            when (activeTab) {
                DarkroomTab.FILM -> FilmTabContent(
                    activePreset = activePreset,
                    importedLuts = importedLuts,
                    activeLut = activeLut,
                    params = params,
                    onSelectPreset = { preset ->
                        activePreset = preset
                        params = preset.defaultParams.copy(lutIntensity = params.lutIntensity)
                    },
                    onSelectLut = { lut -> activeLut = if (activeLut === lut) null else lut },
                    onImportCube = { cubePickerLauncher.launch(arrayOf("*/*")) },
                    onParamsChange = { params = it }
                )

                DarkroomTab.LIGHT -> LightTabContent(
                    params = params,
                    onParamsChange = { params = it }
                )

                DarkroomTab.FRAME -> FrameTabContent(
                    selectedStyle = frameStyle,
                    onSelectStyle = { frameStyle = it }
                )
            }
        }
    }
}

@Composable
private fun LiveEditorialPreviewContainer(
    frameStyle: EditorialFrameStyle,
    exif: ExifSnapshot?,
    isComparingOriginal: Boolean,
    content: @Composable () -> Unit
) {
    if (frameStyle == EditorialFrameStyle.NONE || isComparingOriginal) {
        content()
        return
    }

    val isGallery = frameStyle == EditorialFrameStyle.GALLERY_WHITE
    val bg = if (isGallery) FramedColors.GalleryWhite else FramedColors.ObsidianFolio
    val titleColor = if (isGallery) Color(0xFF141518) else Color(0xFFEFECE6)
    val subColor = if (isGallery) Color(0xFF5D6168) else Color(0xFF9A9D9E)
    val accent = if (isGallery) Color(0xFFD94B38) else FramedColors.LeicaAmber

    Column(
        modifier = Modifier
            .padding(8.dp)
            .background(bg, RoundedCornerShape(4.dp))
            .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier.border(
                0.75.dp,
                if (isGallery) Color(0x26141518) else Color(0x33EFECE6)
            )
        ) {
            content()
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Box(
                modifier = Modifier
                    .width(22.dp)
                    .height(1.5.dp)
                    .background(accent)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${(exif?.make ?: "XIAOMI").uppercase()}  ${(exif?.model ?: "15 ULTRA").uppercase()}  •  LEICA OPTICS",
                color = titleColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
            val techParts = buildList {
                exif?.focalMmEquivalent?.let { add("${it}mm") }
                exif?.apertureFNumber?.let { add(String.format(Locale.US, "f/%.2f", it)) }
                exif?.shutterFormatted?.takeIf { it != "--" }?.let { add(it) }
                exif?.iso?.let { add("ISO $it") }
            }
            Text(
                text = if (techParts.isNotEmpty()) techParts.joinToString("   ") else "FRAMED ULTRA DARKROOM",
                color = subColor,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun FilmTabContent(
    activePreset: DarkroomPreset,
    importedLuts: List<CubeLut3D>,
    activeLut: CubeLut3D?,
    params: DarkroomParams,
    onSelectPreset: (DarkroomPreset) -> Unit,
    onSelectLut: (CubeLut3D) -> Unit,
    onImportCube: () -> Unit,
    onParamsChange: (DarkroomParams) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DarkroomPreset.entries.forEach { preset ->
                val selected = preset == activePreset
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) FramedColors.LeicaAmber.copy(alpha = 0.18f) else Color(0xFF141519),
                    border = BorderStroke(
                        1.dp,
                        if (selected) FramedColors.LeicaAmber else FramedColors.GlassBorder
                    ),
                    modifier = Modifier.clickable { onSelectPreset(preset) }
                ) {
                    Text(
                        text = if (preset == DarkroomPreset.RAW_CLEAN) "RAW" else preset.displayName,
                        style = FramedTypography.TabularMicro,
                        color = if (selected) FramedColors.LeicaAmber else FramedColors.BoneWhite,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            importedLuts.forEach { lut ->
                val selected = activeLut === lut
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) FramedColors.LockEmerald.copy(alpha = 0.18f) else Color(0xFF141519),
                    border = BorderStroke(
                        1.dp,
                        if (selected) FramedColors.LockEmerald else FramedColors.GlassBorder
                    ),
                    modifier = Modifier.clickable { onSelectLut(lut) }
                ) {
                    Text(
                        text = lut.title,
                        style = FramedTypography.TabularMicro,
                        color = if (selected) FramedColors.LockEmerald else FramedColors.BoneWhite,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xFF141519),
                border = BorderStroke(1.dp, FramedColors.LeicaAmber.copy(alpha = 0.55f)),
                modifier = Modifier.clickable(onClick = onImportCube)
            ) {
                Text(
                    text = "+ Importar .cube",
                    style = FramedTypography.TabularMicro,
                    color = FramedColors.LeicaAmber,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        if (activeLut != null) {
            OpticalRulerSlider(
                label = "Intensidad LUT",
                value = params.lutIntensity,
                min = 0f,
                max = 1f,
                defaultValue = 1f,
                onValueChange = { onParamsChange(params.copy(lutIntensity = it)) }
            )
        }
        OpticalRulerSlider(
            label = "Grano orgánico",
            value = params.grain,
            min = 0f,
            max = 1f,
            onValueChange = { onParamsChange(params.copy(grain = it)) }
        )
        OpticalRulerSlider(
            label = "Halación cálida",
            value = params.halation,
            min = 0f,
            max = 1f,
            onValueChange = { onParamsChange(params.copy(halation = it)) }
        )
        OpticalRulerSlider(
            label = "Fade mate",
            value = params.fade,
            min = 0f,
            max = 1f,
            onValueChange = { onParamsChange(params.copy(fade = it)) }
        )
        OpticalRulerSlider(
            label = "Viñeta óptica",
            value = params.vignette,
            min = 0f,
            max = 1f,
            onValueChange = { onParamsChange(params.copy(vignette = it)) }
        )
    }
}

@Composable
private fun LightTabContent(
    params: DarkroomParams,
    onParamsChange: (DarkroomParams) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OpticalRulerSlider(
            label = "Exposición",
            value = params.exposure,
            min = -2f,
            max = 2f,
            onValueChange = { onParamsChange(params.copy(exposure = it)) }
        )
        OpticalRulerSlider(
            label = "Contraste",
            value = params.contrast,
            min = -1f,
            max = 1f,
            onValueChange = { onParamsChange(params.copy(contrast = it)) }
        )
        OpticalRulerSlider(
            label = "Altas luces",
            value = params.highlights,
            min = -1f,
            max = 1f,
            onValueChange = { onParamsChange(params.copy(highlights = it)) }
        )
        OpticalRulerSlider(
            label = "Sombras",
            value = params.shadows,
            min = -1f,
            max = 1f,
            onValueChange = { onParamsChange(params.copy(shadows = it)) }
        )
        OpticalRulerSlider(
            label = "Calidez",
            value = params.warmth,
            min = -1f,
            max = 1f,
            onValueChange = { onParamsChange(params.copy(warmth = it)) }
        )
        OpticalRulerSlider(
            label = "Tinte",
            value = params.tint,
            min = -1f,
            max = 1f,
            onValueChange = { onParamsChange(params.copy(tint = it)) }
        )
        OpticalRulerSlider(
            label = "Saturación",
            value = params.saturation,
            min = -1f,
            max = 1f,
            onValueChange = { onParamsChange(params.copy(saturation = it)) }
        )
    }
}

@Composable
private fun FrameTabContent(
    selectedStyle: EditorialFrameStyle,
    onSelectStyle: (EditorialFrameStyle) -> Unit
) {
    val descriptions = mapOf(
        EditorialFrameStyle.NONE to "Imagen pura a sangre sin márgenes.",
        EditorialFrameStyle.GALLERY_WHITE to "Paspartú marfil editorial con ficha técnica EXIF.",
        EditorialFrameStyle.OBSIDIAN_FOLIO to "Folio oscuro de museo con filete fino y tipografía ámbar."
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        EditorialFrameStyle.entries.forEach { style ->
            val selected = style == selectedStyle
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (selected) FramedColors.LeicaAmber.copy(alpha = 0.14f) else Color(0xFF141519),
                border = BorderStroke(
                    1.dp,
                    if (selected) FramedColors.LeicaAmber else FramedColors.GlassBorder
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectStyle(style) }
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = when (style) {
                            EditorialFrameStyle.NONE -> "Sin marco"
                            EditorialFrameStyle.GALLERY_WHITE -> "Galería Blanco"
                            EditorialFrameStyle.OBSIDIAN_FOLIO -> "Folio Obsidiana"
                        },
                        style = FramedTypography.InstrumentLabel,
                        color = if (selected) FramedColors.LeicaAmber else FramedColors.BoneWhite
                    )
                    Text(
                        text = descriptions[style].orEmpty(),
                        style = FramedTypography.TabularMicro,
                        color = FramedColors.MutedSilver
                    )
                }
            }
        }
    }
}

private fun decodePreviewBitmap(
    context: Context,
    uri: Uri,
    maxEdgePx: Int
): Pair<Bitmap?, ExifSnapshot?> {
    val resolver = context.contentResolver
    val exif = runCatching {
        resolver.openInputStream(uri)?.use { stream ->
            val e = ExifInterface(stream)
            val exp = e.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, -1.0)
            val shutter = if (exp > 0.0) {
                if (exp >= 0.4) String.format(Locale.US, "%.1fs", exp)
                else "1/${(1.0 / exp).toInt().coerceAtLeast(1)}s"
            } else "--"
            ExifSnapshot(
                make = e.getAttribute(ExifInterface.TAG_MAKE) ?: "Xiaomi",
                model = e.getAttribute(ExifInterface.TAG_MODEL) ?: "Xiaomi 15 Ultra",
                focalMmEquivalent = e.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 23),
                apertureFNumber = e.getAttributeDouble(ExifInterface.TAG_F_NUMBER, -1.0)
                    .toFloat().takeIf { it > 0f },
                shutterFormatted = shutter,
                iso = e.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, -1)
                    .takeIf { it > 0 }
            )
        }
    }.getOrNull()

    val orientation = runCatching {
        resolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }
    }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val longest = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
    var sampleSize = 1
    while (longest / sampleSize > maxEdgePx * 2) {
        sampleSize *= 2
    }

    val decoded = resolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(
            stream,
            null,
            BitmapFactory.Options().apply { inSampleSize = sampleSize }
        )
    } ?: return null to exif

    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
    }
    val oriented = if (!matrix.isIdentity) {
        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
            if (it !== decoded) decoded.recycle()
        }
    } else {
        decoded
    }
    return oriented to exif
}

private suspend fun shareDevelopedImage(
    context: Context,
    previewBitmap: Bitmap,
    params: DarkroomParams,
    activeLut: CubeLut3D?,
    frameStyle: EditorialFrameStyle,
    exif: ExifSnapshot?,
    darkroomEngine: DarkroomEngine
): Result<Intent> = withContext(Dispatchers.IO) {
    runCatching {
        val developed = darkroomEngine.renderPreview(previewBitmap, params, activeLut)
        val framed = EditorialFrameRenderer.applyFrame(developed, frameStyle, exif)
        if (framed !== developed) developed.recycle()

        val shareDir = File(context.cacheDir, "shared_exports").apply { mkdirs() }
        val shareFile = File(shareDir, "FRAMED_SHARE_${System.currentTimeMillis()}.jpg")
        FileOutputStream(shareFile).use { out ->
            framed.compress(Bitmap.CompressFormat.JPEG, 95, out)
        }
        if (framed !== previewBitmap) framed.recycle()

        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            shareFile
        )
        Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
