package com.andres.framedultra.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.andres.framedultra.ai.FramingCandidate
import com.andres.framedultra.ai.GeminiDirectorEngine
import com.andres.framedultra.ai.GeminiModelDescriptor
import com.andres.framedultra.camera.CameraTelemetry
import com.andres.framedultra.camera.CaptureOutput
import com.andres.framedultra.camera.ExifSnapshot
import com.andres.framedultra.camera.LeicaExtensionMode
import com.andres.framedultra.camera.LeicaFocalPreset
import com.andres.framedultra.camera.OpticalCameraController
import com.andres.framedultra.data.AppSettings
import com.andres.framedultra.data.DirectorStyle
import com.andres.framedultra.data.SettingsRepository
import com.andres.framedultra.spatial.GuidanceState
import com.andres.framedultra.spatial.LockState
import com.andres.framedultra.spatial.SpatialGuidanceEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs

sealed interface AppRoute {
    data object Viewfinder : AppRoute
    data object Settings : AppRoute
    data class Darkroom(val photoUri: Uri, val exif: ExifSnapshot?) : AppRoute
}

enum class ViewfinderMode {
    FREE,
    SCANNING,
    SELECTION,
    GUIDANCE
}

data class ViewfinderUiState(
    val mode: ViewfinderMode = ViewfinderMode.FREE,
    val showGrid: Boolean = false,
    val candidates: List<FramingCandidate> = emptyList(),
    val selectedCandidate: FramingCandidate? = null,
    val lastCapture: CaptureOutput? = null,
    val statusBanner: String? = null,
    val shutterFlashToken: Long = 0L,
    val isCapturing: Boolean = false
)

data class SettingsUiState(
    val discoveredModels: List<GeminiModelDescriptor> = emptyList(),
    val isDiscovering: Boolean = false,
    val lastLatencyMs: Long? = null,
    val connectionMessage: String? = null,
    val connectionSuccess: Boolean? = null
)

class FramedAppViewModel(
    private val settingsRepository: SettingsRepository,
    val cameraController: OpticalCameraController,
    private val directorEngine: GeminiDirectorEngine,
    val spatialGuidanceEngine: SpatialGuidanceEngine
) : ViewModel() {

    private val _route = MutableStateFlow<AppRoute>(AppRoute.Viewfinder)
    val route: StateFlow<AppRoute> = _route.asStateFlow()

    val settings: StateFlow<AppSettings> = settingsRepository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppSettings()
    )

    val telemetry: StateFlow<CameraTelemetry> = cameraController.telemetry
    val availableExtensions: StateFlow<Set<LeicaExtensionMode>> = cameraController.availableExtensions
    val guidanceState: StateFlow<GuidanceState> = spatialGuidanceEngine.guidanceState

    private val _viewfinderState = MutableStateFlow(ViewfinderUiState())
    val viewfinderState: StateFlow<ViewfinderUiState> = _viewfinderState.asStateFlow()

    private val _settingsState = MutableStateFlow(SettingsUiState())
    val settingsState: StateFlow<SettingsUiState> = _settingsState.asStateFlow()

    private var lastAppliedAutoZoom = -1f
    private var autoShotFiredForLock = false
    private var selectionTransitionJob: Job? = null

    init {
        viewModelScope.launch {
            telemetry.collect { cam ->
                spatialGuidanceEngine.updateLiveZoom(cam.zoomRatio)
            }
        }
        viewModelScope.launch {
            guidanceState.collect { guidance ->
                val ui = _viewfinderState.value
                if (ui.mode == ViewfinderMode.GUIDANCE && guidance.active) {
                    val targetZoom = guidance.recommendedLiveZoom
                    if (lastAppliedAutoZoom < 0f || abs(targetZoom - lastAppliedAutoZoom) >= 0.03f) {
                        lastAppliedAutoZoom = targetZoom
                        cameraController.setZoomRatio(targetZoom, smooth = false)
                    }
                    if (guidance.lockState == LockState.LOCKED) {
                        if (settings.value.autoShootEnabled && !autoShotFiredForLock && !ui.isCapturing) {
                            autoShotFiredForLock = true
                            triggerCapture()
                        }
                    } else {
                        autoShotFiredForLock = false
                    }
                }
            }
        }
    }

    fun navigateToSettings() {
        _route.value = AppRoute.Settings
    }

    fun navigateToViewfinder() {
        _route.value = AppRoute.Viewfinder
    }

    fun openDarkroom(uri: Uri, exif: ExifSnapshot? = null) {
        _route.value = AppRoute.Darkroom(photoUri = uri, exif = exif)
    }

    fun toggleGrid() {
        _viewfinderState.update { it.copy(showGrid = !it.showGrid) }
    }

    fun clearBanner() {
        _viewfinderState.update { it.copy(statusBanner = null) }
    }

    fun selectFocalPreset(preset: LeicaFocalPreset) {
        cameraController.selectFocalPreset(preset, smooth = true)
    }

    fun setExtensionMode(mode: LeicaExtensionMode) {
        viewModelScope.launch {
            cameraController.setExtensionMode(mode)
        }
    }

    fun toggleAutoShoot() {
        val next = !settings.value.autoShootEnabled
        viewModelScope.launch {
            settingsRepository.updateAutoShootEnabled(next)
        }
    }

    fun tapToFocus(normalizedX: Float, normalizedY: Float, viewWidth: Int, viewHeight: Int) {
        cameraController.tapToFocus(normalizedX, normalizedY, viewWidth, viewHeight)
    }

    fun adjustExposureEv(ev: Float) {
        cameraController.setExposureCompensationEv(ev)
    }

    fun triggerCapture() {
        if (_viewfinderState.value.isCapturing) return
        viewModelScope.launch {
            _viewfinderState.update {
                it.copy(
                    isCapturing = true,
                    shutterFlashToken = it.shutterFlashToken + 1L
                )
            }
            val result = cameraController.capturePhoto()
            result.onSuccess { output ->
                _viewfinderState.update {
                    it.copy(
                        isCapturing = false,
                        lastCapture = output,
                        statusBanner = if (output.isUltraHdr) {
                            "Ultra HDR guardado"
                        } else {
                            "Captura guardada"
                        }
                    )
                }
                if (_viewfinderState.value.mode == ViewfinderMode.GUIDANCE) {
                    cancelAiFlow()
                }
            }.onFailure { err ->
                _viewfinderState.update {
                    it.copy(
                        isCapturing = false,
                        statusBanner = "Error al capturar: ${err.message ?: "reintenta"}"
                    )
                }
            }
        }
    }

    fun startAiScan(previewBitmap: Bitmap?) {
        if (_viewfinderState.value.mode == ViewfinderMode.SCANNING) return
        if (previewBitmap == null) {
            _viewfinderState.update {
                it.copy(statusBanner = "Esperando señal de cámara para analizar")
            }
            return
        }

        selectionTransitionJob?.cancel()
        spatialGuidanceEngine.clearAnchor()

        viewModelScope.launch(Dispatchers.Default) {
            _viewfinderState.update {
                it.copy(
                    mode = ViewfinderMode.SCANNING,
                    candidates = emptyList(),
                    selectedCandidate = null,
                    statusBanner = null
                )
            }

            val cam = telemetry.value
            val scanResult = try {
                directorEngine.analyzeScene(
                    frameBitmap = previewBitmap,
                    rotationDegrees = 0,
                    currentZoomRatio = cam.zoomRatio,
                    maxZoomRatio = cam.maxZoomRatio,
                    settings = settings.value
                )
            } finally {
                if (!previewBitmap.isRecycled) {
                    previewBitmap.recycle()
                }
            }

            _viewfinderState.update {
                it.copy(
                    mode = ViewfinderMode.SELECTION,
                    candidates = scanResult.candidates,
                    selectedCandidate = null,
                    statusBanner = scanResult.warningMessage
                )
            }
        }
    }

    fun selectCandidate(candidate: FramingCandidate) {
        selectionTransitionJob?.cancel()
        lastAppliedAutoZoom = -1f
        autoShotFiredForLock = false

        _viewfinderState.update {
            it.copy(selectedCandidate = candidate)
        }

        selectionTransitionJob = viewModelScope.launch {
            // Brief beat so the user sees the other 2 boxes dim to 20% and the title/reason pill appear
            delay(320L)
            val cam = telemetry.value
            if (abs(candidate.evSuggestion) > 0.05f) {
                cameraController.setExposureCompensationEv(candidate.evSuggestion)
            }
            spatialGuidanceEngine.anchorCandidate(
                candidate = candidate,
                scanZoomRatio = cam.zoomRatio,
                baseSensorFov = cameraController.sensorFov.value
            )
            _viewfinderState.update {
                it.copy(mode = ViewfinderMode.GUIDANCE)
            }
        }
    }

    fun cancelAiFlow() {
        selectionTransitionJob?.cancel()
        lastAppliedAutoZoom = -1f
        autoShotFiredForLock = false
        spatialGuidanceEngine.clearAnchor()
        _viewfinderState.update {
            it.copy(
                mode = ViewfinderMode.FREE,
                candidates = emptyList(),
                selectedCandidate = null
            )
        }
    }

    fun saveApiKey(apiKey: String) {
        viewModelScope.launch {
            settingsRepository.updateApiKey(apiKey)
        }
    }

    fun selectModel(modelId: String) {
        viewModelScope.launch {
            settingsRepository.updateSelectedModelId(modelId)
        }
    }

    fun saveCustomModelId(customId: String) {
        viewModelScope.launch {
            settingsRepository.updateCustomModelId(customId)
        }
    }

    fun selectDirectorStyle(style: DirectorStyle) {
        viewModelScope.launch {
            settingsRepository.updateDirectorStyle(style)
        }
    }

    fun discoverGemini4Models(apiKeyInput: String) {
        val cleanKey = apiKeyInput.trim()
        if (cleanKey.isBlank()) {
            _settingsState.update {
                it.copy(
                    connectionSuccess = false,
                    connectionMessage = "Ingresa o pega primero tu Gemini API Key"
                )
            }
            return
        }

        viewModelScope.launch {
            settingsRepository.updateApiKey(cleanKey)
            _settingsState.update {
                it.copy(
                    isDiscovering = true,
                    connectionMessage = "Consultando modelos Gemini 4...",
                    connectionSuccess = null
                )
            }
            val t0 = System.currentTimeMillis()
            val result = directorEngine.discoverModels(cleanKey)
            val latencyMs = System.currentTimeMillis() - t0

            result.onSuccess { models ->
                val recommended = models.firstOrNull { it.isGemini4Family } ?: models.firstOrNull()
                if (recommended != null && settings.value.customModelId.isBlank()) {
                    settingsRepository.updateSelectedModelId(recommended.id)
                }
                _settingsState.update {
                    it.copy(
                        isDiscovering = false,
                        discoveredModels = models,
                        lastLatencyMs = latencyMs,
                        connectionSuccess = true,
                        connectionMessage = "Conectado · ${models.size} modelos disponibles"
                    )
                }
            }.onFailure { err ->
                _settingsState.update {
                    it.copy(
                        isDiscovering = false,
                        lastLatencyMs = latencyMs,
                        connectionSuccess = false,
                        connectionMessage = com.andres.framedultra.ai.Gemini4DirectorEngine.formatSpanishError(err)
                    )
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        spatialGuidanceEngine.stopSensorTracking()
        cameraController.release()
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val cameraController: OpticalCameraController,
        private val directorEngine: GeminiDirectorEngine,
        private val spatialGuidanceEngine: SpatialGuidanceEngine
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return FramedAppViewModel(
                settingsRepository = settingsRepository,
                cameraController = cameraController,
                directorEngine = directorEngine,
                spatialGuidanceEngine = spatialGuidanceEngine
            ) as T
        }
    }
}
