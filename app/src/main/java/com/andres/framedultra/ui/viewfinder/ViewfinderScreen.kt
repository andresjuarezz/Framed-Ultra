package com.andres.framedultra.ui.viewfinder

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.andres.framedultra.camera.CameraTelemetry
import com.andres.framedultra.camera.LeicaExtensionMode
import com.andres.framedultra.camera.LeicaFocalPreset
import com.andres.framedultra.spatial.GuidanceState
import com.andres.framedultra.ui.FramedAppViewModel
import com.andres.framedultra.ui.ViewfinderHelpers
import com.andres.framedultra.ui.ViewfinderMode
import com.andres.framedultra.ui.theme.FramedColors
import com.andres.framedultra.ui.theme.FramedTypography
import com.andres.framedultra.ui.theme.SmokedGlassPill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

@Composable
fun ViewfinderScreen(
    viewModel: FramedAppViewModel,
    hasCameraPermission: Boolean,
    onRequestCameraPermission: () -> Unit,
    onOpenAppSettings: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val availableExtensions by viewModel.availableExtensions.collectAsStateWithLifecycle()
    val uiState by viewModel.viewfinderState.collectAsStateWithLifecycle()

    // 120 Hz snapshot state read only inside Canvas DrawScopes -> 0 composable recompositions per sensor frame
    val guidanceSnapshot = remember { mutableStateOf(GuidanceState()) }
    LaunchedEffect(viewModel) {
        viewModel.guidanceState.collect { guidanceSnapshot.value = it }
    }

    DisposableEffect(Unit) {
        viewModel.spatialGuidanceEngine.startSensorTracking()
        onDispose {
            viewModel.spatialGuidanceEngine.stopSensorTracking()
        }
    }

    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var focusPointNorm by remember { mutableStateOf<Offset?>(null) }
    var focusToken by remember { mutableStateOf(0L) }
    var evDraft by remember { mutableFloatStateOf(0f) }
    var showShutterFlash by remember { mutableStateOf(false) }

    LaunchedEffect(telemetry.evValue) {
        if (focusPointNorm == null) {
            evDraft = telemetry.evValue
        }
    }

    LaunchedEffect(focusToken) {
        if (focusToken > 0L) {
            delay(2800L)
            focusPointNorm = null
        }
    }

    LaunchedEffect(uiState.shutterFlashToken) {
        if (uiState.shutterFlashToken > 0L) {
            showShutterFlash = true
            delay(80L)
            showShutterFlash = false
        }
    }

    LaunchedEffect(uiState.statusBanner) {
        if (uiState.statusBanner != null) {
            delay(3200L)
            viewModel.clearBanner()
        }
    }

    val lastThumbnail by rememberLastThumbnail(
        uri = uiState.lastCapture?.uri,
        context = context
    )

    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { pickedUri ->
        if (pickedUri != null) {
            viewModel.openDarkroom(pickedUri, null)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(FramedColors.ObsidianBg)
    ) {
        if (hasCameraPermission) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { viewportSize = it }
                    .pointerInput(uiState.mode) {
                        detectTapGestures { tapOffset ->
                            if (uiState.mode == ViewfinderMode.FREE && viewportSize.width > 0 && viewportSize.height > 0) {
                                val nx = (tapOffset.x / viewportSize.width).coerceIn(0f, 1f)
                                val ny = (tapOffset.y / viewportSize.height).coerceIn(0f, 1f)
                                focusPointNorm = Offset(nx, ny)
                                focusToken++
                                evDraft = telemetry.evValue
                                viewModel.tapToFocus(nx, ny, viewportSize.width, viewportSize.height)
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectVerticalDragGestures { _, dragAmount ->
                            if (focusPointNorm != null && uiState.mode == ViewfinderMode.FREE) {
                                val deltaEv = -dragAmount / 180f
                                evDraft = (evDraft + deltaEv).coerceIn(-2.0f, 2.0f)
                                focusToken++
                                viewModel.adjustExposureEv(evDraft)
                            }
                        }
                    }
            ) {
                AndroidView(
                    factory = { ctx ->
                        PreviewView(ctx).apply {
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
                        }.also { pv ->
                            previewViewRef = pv
                            viewModel.cameraController.bindToLifecycle(lifecycleOwner, pv)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                when (uiState.mode) {
                    ViewfinderMode.FREE -> {
                        HorizonAndGridCanvas(
                            showGrid = uiState.showGrid,
                            rollDegProvider = { guidanceSnapshot.value.rollDeg }
                        )
                        FocusEvIndicatorOverlay(
                            focusPointNorm = focusPointNorm,
                            evValue = evDraft
                        )
                    }
                    ViewfinderMode.SCANNING -> {
                        OpticalScanSweepOverlay()
                    }
                    ViewfinderMode.SELECTION -> {
                        SelectionBoxesOverlay(
                            candidates = uiState.candidates,
                            selectedId = uiState.selectedCandidate?.id,
                            onSelect = { viewModel.selectCandidate(it) }
                        )
                    }
                    ViewfinderMode.GUIDANCE -> {
                        TacticalReticle3DCanvas(
                            guidanceProvider = { guidanceSnapshot.value }
                        )
                    }
                }
            }
        } else {
            CameraPermissionFallback(
                onGrantClick = onRequestCameraPermission,
                onOpenSystemSettings = onOpenAppSettings,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        if (showShutterFlash) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            )
        }

        // Top HUD + active framing pill
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .safeDrawingPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TopTelemetryBar(
                activeModelLabel = ViewfinderHelpers.shortModelTag(settings.effectiveModelId),
                telemetry = telemetry,
                availableExtensions = availableExtensions,
                autoShootEnabled = settings.autoShootEnabled,
                showGrid = uiState.showGrid,
                onSelectExtension = { viewModel.setExtensionMode(it) },
                onToggleAutoShoot = { viewModel.toggleAutoShoot() },
                onToggleGrid = { viewModel.toggleGrid() },
                onOpenSettings = { viewModel.navigateToSettings() }
            )

            val selected = uiState.selectedCandidate
            if (selected != null && (uiState.mode == ViewfinderMode.SELECTION || uiState.mode == ViewfinderMode.GUIDANCE)) {
                SelectedFramingTopPill(
                    title = selected.title,
                    reason = selected.reason,
                    focalMm = selected.focalMm,
                    onClose = { viewModel.cancelAiFlow() }
                )
            }

            uiState.statusBanner?.let { banner ->
                SmokedGlassPill(
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                    borderColor = FramedColors.LeicaAmber.copy(alpha = 0.45f)
                ) {
                    Text(
                        text = banner,
                        style = FramedTypography.TabularMicro,
                        color = FramedColors.BoneWhite,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Bottom Tactical Deck
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .safeDrawingPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            FocalPresetRail(
                currentZoom = telemetry.zoomRatio,
                minZoom = telemetry.minZoomRatio,
                maxZoom = telemetry.maxZoomRatio,
                onSelectPreset = { preset ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    viewModel.selectFocalPreset(preset)
                }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Last photo thumbnail -> opens Darkroom (or gallery picker if none yet)
                LastPhotoThumbnailButton(
                    thumbnail = lastThumbnail,
                    onClick = {
                        val last = uiState.lastCapture
                        if (last != null) {
                            viewModel.openDarkroom(last.uri, last.exifSnapshot)
                        } else {
                            galleryPicker.launch("image/*")
                        }
                    }
                )

                // Double-ring Leica circular shutter
                LeicaShutterButton(
                    isCapturing = uiState.isCapturing,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        viewModel.triggerCapture()
                    }
                )

                // ✨ AI Director Scan / Cancel button
                AiScanActionButton(
                    mode = uiState.mode,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (uiState.mode == ViewfinderMode.FREE) {
                            viewModel.startAiScan(previewViewRef?.bitmap)
                        } else {
                            viewModel.cancelAiFlow()
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun TopTelemetryBar(
    activeModelLabel: String,
    telemetry: CameraTelemetry,
    availableExtensions: Set<LeicaExtensionMode>,
    autoShootEnabled: Boolean,
    showGrid: Boolean,
    onSelectExtension: (LeicaExtensionMode) -> Unit,
    onToggleAutoShoot: () -> Unit,
    onToggleGrid: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var extMenuExpanded by remember { mutableStateOf(false) }

    val apertureStr = telemetry.apertureFNumber?.let {
        String.format(Locale.US, "f/%.1f", it)
    } ?: "f/--"
    val isoStr = telemetry.iso?.let { "ISO $it" } ?: "ISO --"
    val telemetryLine = "${telemetry.equivalentFocalMm}mm · $apertureStr · ${telemetry.shutterFormatted} · $isoStr"

    SmokedGlassPill(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(FramedColors.LeicaAmber)
                    )
                    Text(
                        text = activeModelLabel,
                        style = FramedTypography.TabularMicro,
                        color = FramedColors.LeicaAmber,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Text(
                    text = telemetryLine,
                    style = FramedTypography.TabularTelemetry,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0x22FFFFFF),
                        border = BorderStroke(1.dp, FramedColors.GlassBorder),
                        modifier = Modifier.clickable { extMenuExpanded = true }
                    ) {
                        Text(
                            text = "IA Óptica: ${ViewfinderHelpers.extensionLabel(telemetry.activeExtension)}",
                            style = FramedTypography.TabularMicro,
                            color = FramedColors.BoneWhite,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = extMenuExpanded,
                        onDismissRequest = { extMenuExpanded = false },
                        containerColor = Color(0xFF16171B)
                    ) {
                        listOf(
                            LeicaExtensionMode.AUTO,
                            LeicaExtensionMode.HDR,
                            LeicaExtensionMode.NIGHT,
                            LeicaExtensionMode.NONE
                        ).forEach { mode ->
                            val supported = availableExtensions.contains(mode)
                            DropdownMenuItem(
                                enabled = supported,
                                text = {
                                    Text(
                                        text = if (supported) {
                                            ViewfinderHelpers.extensionLabel(mode)
                                        } else {
                                            "${ViewfinderHelpers.extensionLabel(mode)} (N/D)"
                                        },
                                        style = FramedTypography.InstrumentLabel,
                                        color = if (mode == telemetry.activeExtension) {
                                            FramedColors.LeicaAmber
                                        } else if (supported) {
                                            FramedColors.BoneWhite
                                        } else {
                                            FramedColors.MutedSilver.copy(alpha = 0.45f)
                                        }
                                    )
                                },
                                onClick = {
                                    extMenuExpanded = false
                                    onSelectExtension(mode)
                                }
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (showGrid) FramedColors.LeicaAmber.copy(alpha = 0.16f) else Color.Transparent,
                        border = BorderStroke(
                            1.dp,
                            if (showGrid) FramedColors.LeicaAmber else FramedColors.GlassBorder
                        ),
                        modifier = Modifier.clickable(onClick = onToggleGrid)
                    ) {
                        Text(
                            text = "3×3",
                            style = FramedTypography.TabularMicro,
                            color = if (showGrid) FramedColors.LeicaAmber else FramedColors.MutedSilver,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (autoShootEnabled) FramedColors.LockEmerald.copy(alpha = 0.18f) else Color.Transparent,
                        border = BorderStroke(
                            1.dp,
                            if (autoShootEnabled) FramedColors.LockEmerald else FramedColors.GlassBorder
                        ),
                        modifier = Modifier.clickable(onClick = onToggleAutoShoot)
                    ) {
                        Text(
                            text = if (autoShootEnabled) "AUTO ON" else "AUTO OFF",
                            style = FramedTypography.TabularMicro,
                            color = if (autoShootEnabled) FramedColors.LockEmerald else FramedColors.MutedSilver,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0x18FFFFFF),
                        border = BorderStroke(1.dp, FramedColors.GlassBorder),
                        modifier = Modifier.clickable(onClick = onOpenSettings)
                    ) {
                        Text(
                            text = "Ajustes",
                            style = FramedTypography.TabularMicro,
                            color = FramedColors.BoneWhite,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectedFramingTopPill(
    title: String,
    reason: String,
    focalMm: Int,
    onClose: () -> Unit
) {
    SmokedGlassPill(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        borderColor = FramedColors.LeicaAmber.copy(alpha = 0.55f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "$title · ${focalMm}mm",
                    style = FramedTypography.InstrumentLabel,
                    color = FramedColors.LeicaAmber,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = reason,
                    style = FramedTypography.TabularMicro,
                    color = FramedColors.BoneWhite,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "✕",
                color = FramedColors.MutedSilver,
                fontSize = 16.sp,
                modifier = Modifier
                    .clickable(onClick = onClose)
                    .padding(6.dp)
            )
        }
    }
}

@Composable
private fun FocalPresetRail(
    currentZoom: Float,
    minZoom: Float,
    maxZoom: Float,
    onSelectPreset: (LeicaFocalPreset) -> Unit
) {
    val activePreset = remember(currentZoom) {
        LeicaFocalPreset.entries.minByOrNull { abs(it.nominalZoomRatio - currentZoom) }
    }

    SmokedGlassPill {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LeicaFocalPreset.entries.forEach { preset ->
                val isSupported = preset.nominalZoomRatio in (minZoom - 0.08f)..(maxZoom + 0.15f)
                val isActive = preset == activePreset
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (isActive) FramedColors.LeicaAmber.copy(alpha = 0.18f) else Color.Transparent
                        )
                        .clickable(enabled = isSupported) { onSelectPreset(preset) }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = preset.focalMm.toString(),
                        style = FramedTypography.TabularTelemetry,
                        color = when {
                            isActive -> FramedColors.LeicaAmber
                            isSupported -> FramedColors.BoneWhite
                            else -> FramedColors.MutedSilver.copy(alpha = 0.35f)
                        },
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun LastPhotoThumbnailButton(
    thumbnail: ImageBitmap?,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(50.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(FramedColors.SmokedGlass)
            .border(1.dp, FramedColors.GlassBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (thumbnail != null) {
            Image(
                bitmap = thumbnail,
                contentDescription = "Última foto",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = "RAW",
                style = FramedTypography.TabularMicro,
                color = FramedColors.MutedSilver
            )
        }
    }
}

@Composable
private fun LeicaShutterButton(
    isCapturing: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale = if (pressed || isCapturing) 0.92f else 1f

    Box(
        modifier = Modifier
            .size(76.dp)
            .scale(scale)
            .clip(CircleShape)
            .border(2.5.dp, FramedColors.BoneWhite, CircleShape)
            .padding(5.dp)
            .clip(CircleShape)
            .background(if (isCapturing) FramedColors.LeicaAmber else FramedColors.BoneWhite)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = !isCapturing,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .border(1.2.dp, FramedColors.ObsidianBg.copy(alpha = 0.35f), CircleShape)
        )
    }
}

@Composable
private fun AiScanActionButton(
    mode: ViewfinderMode,
    onClick: () -> Unit
) {
    val isActive = mode != ViewfinderMode.FREE
    Box(
        modifier = Modifier
            .size(50.dp)
            .clip(CircleShape)
            .background(if (isActive) FramedColors.LeicaAmber else FramedColors.SmokedGlass)
            .border(
                1.dp,
                if (isActive) FramedColors.LeicaAmber else FramedColors.LeicaAmber.copy(alpha = 0.55f),
                CircleShape
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (isActive) "✕" else "✨",
            fontSize = 18.sp,
            color = if (isActive) FramedColors.ObsidianBg else FramedColors.LeicaAmber
        )
    }
}

@Composable
private fun CameraPermissionFallback(
    onGrantClick: () -> Unit,
    onOpenSystemSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    SmokedGlassPill(
        modifier = modifier.padding(24.dp),
        shape = RoundedCornerShape(18.dp),
        borderColor = FramedColors.LeicaAmber.copy(alpha = 0.45f)
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Permiso de cámara denegado",
                style = FramedTypography.InstrumentLabel,
                color = FramedColors.BoneWhite,
                fontSize = 15.sp
            )
            Text(
                text = "Framed Ultra necesita acceso a la cámara Leica para mostrar el visor táctico. Si lo rechazaste antes en HyperOS, ábrelo en Ajustes.",
                style = FramedTypography.TabularMicro,
                color = FramedColors.MutedSilver
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = FramedColors.LeicaAmber,
                    modifier = Modifier.clickable(onClick = onGrantClick)
                ) {
                    Text(
                        text = "Conceder permiso",
                        style = FramedTypography.InstrumentLabel,
                        color = FramedColors.ObsidianBg,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = FramedColors.SmokedGlass,
                    border = BorderStroke(1.dp, FramedColors.GlassBorder),
                    modifier = Modifier.clickable(onClick = onOpenSystemSettings)
                ) {
                    Text(
                        text = "Abrir Ajustes",
                        style = FramedTypography.InstrumentLabel,
                        color = FramedColors.BoneWhite,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberLastThumbnail(
    uri: Uri?,
    context: android.content.Context
): androidx.compose.runtime.State<ImageBitmap?> {
    val state = remember(uri) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uri) {
        if (uri == null) {
            state.value = null
            return@LaunchedEffect
        }
        state.value = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
                    BitmapFactory.decodeStream(stream, null, opts)?.asImageBitmap()
                }
            }.getOrNull()
        }
    }
    return state
}
