package com.andres.framedultra.camera

import android.content.ContentValues
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.SurfaceRequest
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.concurrent.futures.await
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.math.pow
import kotlin.math.roundToInt

class LeicaOpticalCameraController(
    private val context: Context
) : OpticalCameraController {

    private val appContext = context.applicationContext
    private val mainExecutor = ContextCompat.getMainExecutor(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _telemetry = MutableStateFlow(CameraTelemetry())
    override val telemetry: StateFlow<CameraTelemetry> = _telemetry.asStateFlow()

    private val _sensorFov = MutableStateFlow(SensorFovProfile())
    override val sensorFov: StateFlow<SensorFovProfile> = _sensorFov.asStateFlow()

    private val _availableExtensions = MutableStateFlow(setOf(LeicaExtensionMode.NONE))
    override val availableExtensions: StateFlow<Set<LeicaExtensionMode>> = _availableExtensions.asStateFlow()

    private val _surfaceRequests = MutableStateFlow<SurfaceRequest?>(null)
    override val surfaceRequests: StateFlow<SurfaceRequest?> = _surfaceRequests.asStateFlow()

    private var cameraProvider: ProcessCameraProvider? = null
    private var extensionsManager: ExtensionsManager? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var previewViewRef: PreviewView? = null
    private var boundLifecycleOwner: LifecycleOwner? = null

    private var activeExtension: LeicaExtensionMode = LeicaExtensionMode.NONE
    private var forceStandardJpegFallback = false
    private var zoomAnimationJob: Job? = null
    private val lastTelemetryEmitMs = AtomicLong(0L)
    private var zoomObserver: Observer<androidx.camera.core.ZoomState>? = null
    private var observedCameraInfo: CameraInfo? = null

    override fun bindToLifecycle(lifecycleOwner: LifecycleOwner, previewView: PreviewView?) {
        boundLifecycleOwner = lifecycleOwner
        previewViewRef = previewView
        scope.launch {
            bindInternal(lifecycleOwner, activeExtension)
        }
    }

    override fun selectFocalPreset(preset: LeicaFocalPreset, smooth: Boolean) {
        val current = _telemetry.value
        val targetZoom = LeicaOpticsMath.zoomForPreset(
            preset = preset,
            minZoom = current.minZoomRatio,
            maxZoom = current.maxZoomRatio
        )
        setZoomRatio(targetZoom, smooth = smooth)
    }

    override fun setZoomRatio(targetRatio: Float, smooth: Boolean, durationMs: Long) {
        val activeCamera = camera ?: return
        val currentTelemetry = _telemetry.value
        val clampedTarget = LeicaOpticsMath.clampZoomToHardware(
            requestedZoom = targetRatio,
            minZoom = currentTelemetry.minZoomRatio,
            maxZoom = currentTelemetry.maxZoomRatio
        )

        zoomAnimationJob?.cancel()
        if (!smooth || durationMs <= 16L) {
            activeCamera.cameraControl.setZoomRatio(clampedTarget)
            return
        }

        val startZoom = currentTelemetry.zoomRatio.coerceAtLeast(0.1f)
        if (kotlin.math.abs(startZoom - clampedTarget) < 0.01f) {
            activeCamera.cameraControl.setZoomRatio(clampedTarget)
            return
        }

        zoomAnimationJob = scope.launch {
            val steps = (durationMs / 12L).toInt().coerceIn(8, 36)
            val stepDelayMs = (durationMs / steps).coerceAtLeast(8L)
            val ratioFactor = (clampedTarget / startZoom).toDouble()
            for (i in 1..steps) {
                val t = i.toFloat() / steps.toFloat()
                // Smooth cubic ease-out in logarithmic zoom space
                val eased = 1f - (1f - t) * (1f - t) * (1f - t)
                val nextZoom = (startZoom * ratioFactor.pow(eased.toDouble())).toFloat()
                activeCamera.cameraControl.setZoomRatio(
                    LeicaOpticsMath.clampZoomToHardware(
                        nextZoom,
                        currentTelemetry.minZoomRatio,
                        currentTelemetry.maxZoomRatio
                    )
                )
                if (i < steps) delay(stepDelayMs)
            }
        }
    }

    override fun setExposureCompensationEv(targetEv: Float) {
        val activeCamera = camera ?: return
        val exposureState = activeCamera.cameraInfo.exposureState
        if (!exposureState.isExposureCompensationSupported) return

        val step = exposureState.exposureCompensationStep.toFloat().takeIf { it > 0f } ?: return
        val range = exposureState.exposureCompensationRange
        val targetIndex = (targetEv / step).roundToInt().coerceIn(range.lower, range.upper)
        activeCamera.cameraControl.setExposureCompensationIndex(targetIndex)
        _telemetry.update {
            it.copy(
                evCompensationIndex = targetIndex,
                evStep = step,
                evValue = targetIndex * step
            )
        }
    }

    override fun tapToFocus(normalizedX: Float, normalizedY: Float, viewWidth: Int, viewHeight: Int) {
        val activeCamera = camera ?: return
        val safeW = viewWidth.coerceAtLeast(1).toFloat()
        val safeH = viewHeight.coerceAtLeast(1).toFloat()
        val nx = normalizedX.coerceIn(0f, 1f)
        val ny = normalizedY.coerceIn(0f, 1f)

        val factory = previewViewRef?.meteringPointFactory
            ?: SurfaceOrientedMeteringPointFactory(safeW, safeH)
        val point = factory.createPoint(nx * safeW, ny * safeH)
        val action = FocusMeteringAction.Builder(
            point,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
        ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
        activeCamera.cameraControl.startFocusAndMetering(action)
    }

    override suspend fun setExtensionMode(mode: LeicaExtensionMode): Boolean {
        if (!_availableExtensions.value.contains(mode)) {
            return false
        }
        val owner = boundLifecycleOwner ?: return false
        activeExtension = mode
        return withContext(Dispatchers.Main.immediate) {
            bindInternal(owner, mode)
        }
    }

    override suspend fun capturePhoto(): Result<CaptureOutput> {
        val captureUseCase = imageCapture
            ?: return Result.failure(IllegalStateException("ImageCapture is not bound"))
        val currentTelemetry = _telemetry.value

        val firstAttempt = executeCaptureToMediaStore(captureUseCase, currentTelemetry.ultraHdrActive)
        if (firstAttempt.isSuccess) {
            return firstAttempt
        }

        // Silent fallback from Ultra HDR to standard max-quality JPEG if device/extension rejects GainMap capture
        if (currentTelemetry.ultraHdrActive && !forceStandardJpegFallback) {
            forceStandardJpegFallback = true
            val owner = boundLifecycleOwner
            if (owner != null) {
                withContext(Dispatchers.Main.immediate) {
                    bindInternal(owner, activeExtension)
                }
                val fallbackUseCase = imageCapture
                    ?: return firstAttempt
                return executeCaptureToMediaStore(fallbackUseCase, isUltraHdr = false)
            }
        }
        return firstAttempt
    }

    override fun release() {
        zoomAnimationJob?.cancel()
        detachZoomObserver()
        cameraProvider?.unbindAll()
        camera = null
        imageCapture = null
        scope.cancel()
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private suspend fun bindInternal(
        lifecycleOwner: LifecycleOwner,
        requestedExtension: LeicaExtensionMode
    ): Boolean {
        return try {
            val provider = cameraProvider ?: ProcessCameraProvider.getInstance(appContext).await().also {
                cameraProvider = it
            }
            val extManager = extensionsManager ?: ExtensionsManager.getInstanceAsync(appContext, provider).await().also {
                extensionsManager = it
            }

            val baseSelector = CameraSelector.DEFAULT_BACK_CAMERA
            val baseCameraInfo = provider.getCameraInfo(baseSelector)
            val baseZoom = baseCameraInfo.zoomState.value
            val baseMinZoom = baseZoom?.minZoomRatio ?: 0.6f
            val baseMaxZoom = baseZoom?.maxZoomRatio ?: 8.6f

            updateAvailableExtensions(provider, extManager, baseSelector, baseMinZoom, baseMaxZoom)
            updateSensorFovFromCameraInfo(baseCameraInfo)

            val safeExtension = if (_availableExtensions.value.contains(requestedExtension)) {
                requestedExtension
            } else {
                LeicaExtensionMode.NONE
            }
            activeExtension = safeExtension

            val selector = if (safeExtension == LeicaExtensionMode.NONE) {
                baseSelector
            } else {
                extManager.getExtensionEnabledCameraSelector(baseSelector, safeExtension.extensionModeConst)
            }

            val selectedCameraInfo = provider.getCameraInfo(selector)
            val capabilities = ImageCapture.getImageCaptureCapabilities(selectedCameraInfo)
            val supportsUltraHdr = capabilities.supportedOutputFormats.contains(
                ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR
            ) && !forceStandardJpegFallback && safeExtension == LeicaExtensionMode.NONE

            val previewBuilder = Preview.Builder()
            Camera2Interop.Extender(previewBuilder).setSessionCaptureCallback(
                object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(
                        session: CameraCaptureSession,
                        request: CaptureRequest,
                        result: TotalCaptureResult
                    ) {
                        val now = System.currentTimeMillis()
                        val previous = lastTelemetryEmitMs.get()
                        if (now - previous >= TELEMETRY_INTERVAL_MS &&
                            lastTelemetryEmitMs.compareAndSet(previous, now)
                        ) {
                            val iso = result.get(CaptureResult.SENSOR_SENSITIVITY)
                            val exposureNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME)
                            val aperture = result.get(CaptureResult.LENS_APERTURE)
                            val focalMm = result.get(CaptureResult.LENS_FOCAL_LENGTH)

                            _telemetry.update { state ->
                                state.copy(
                                    iso = iso ?: state.iso,
                                    shutterSpeedNs = exposureNs ?: state.shutterSpeedNs,
                                    shutterFormatted = if (exposureNs != null) {
                                        LeicaOpticsMath.formatShutterSpeed(exposureNs)
                                    } else {
                                        state.shutterFormatted
                                    },
                                    apertureFNumber = aperture ?: state.apertureFNumber,
                                    physicalFocalMm = focalMm ?: state.physicalFocalMm
                                )
                            }
                        }
                    }
                }
            )

            val preview = previewBuilder.build().apply {
                val pv = previewViewRef
                if (pv != null) {
                    surfaceProvider = pv.surfaceProvider
                } else {
                    setSurfaceProvider { request ->
                        _surfaceRequests.value = request
                    }
                }
            }

            val captureBuilder = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)

            if (supportsUltraHdr) {
                captureBuilder.setOutputFormat(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR)
            } else {
                captureBuilder.setJpegQuality(100)
            }

            val capture = captureBuilder.build()

            detachZoomObserver()
            provider.unbindAll()
            val boundCamera = provider.bindToLifecycle(
                lifecycleOwner,
                selector,
                preview,
                capture
            )
            camera = boundCamera
            imageCapture = capture

            observeCameraZoomAndExposure(boundCamera.cameraInfo, supportsUltraHdr, safeExtension)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun updateAvailableExtensions(
        provider: ProcessCameraProvider,
        extManager: ExtensionsManager,
        baseSelector: CameraSelector,
        baseMinZoom: Float,
        baseMaxZoom: Float
    ) {
        val supported = linkedSetOf(LeicaExtensionMode.NONE)
        val candidates = listOf(
            LeicaExtensionMode.AUTO,
            LeicaExtensionMode.HDR,
            LeicaExtensionMode.NIGHT
        )
        for (mode in candidates) {
            if (!extManager.isExtensionAvailable(baseSelector, mode.extensionModeConst)) continue
            val extSelector = extManager.getExtensionEnabledCameraSelector(baseSelector, mode.extensionModeConst)
            val extZoom = runCatching { provider.getCameraInfo(extSelector).zoomState.value }.getOrNull()
            // Only expose extension if it does not clip the optical zoom span
            val preservesOpticalRange = if (extZoom != null) {
                extZoom.minZoomRatio <= baseMinZoom + 0.05f &&
                    extZoom.maxZoomRatio >= baseMaxZoom * 0.95f
            } else {
                false
            }
            if (preservesOpticalRange) {
                supported.add(mode)
            }
        }
        _availableExtensions.value = supported
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun updateSensorFovFromCameraInfo(cameraInfo: CameraInfo) {
        try {
            val c2Info = Camera2CameraInfo.from(cameraInfo)
            val physicalSize = c2Info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            val focalLengths = c2Info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
            if (physicalSize != null && focalLengths != null && focalLengths.isNotEmpty()) {
                _sensorFov.value = LeicaOpticsMath.computeSensorFov(
                    sensorWidthMm = physicalSize.width,
                    sensorHeightMm = physicalSize.height,
                    physicalFocalMm = focalLengths[0]
                )
            }
        } catch (_: Exception) {
            // Keep Xiaomi 15 Ultra calibrated defaults
        }
    }

    private fun observeCameraZoomAndExposure(
        cameraInfo: CameraInfo,
        ultraHdrActive: Boolean,
        extensionMode: LeicaExtensionMode
    ) {
        val exposure = cameraInfo.exposureState
        val evStep = exposure.exposureCompensationStep.toFloat()
        val evIdx = exposure.exposureCompensationIndex

        _telemetry.update {
            it.copy(
                evCompensationIndex = evIdx,
                evStep = evStep,
                evValue = evIdx * evStep,
                ultraHdrActive = ultraHdrActive,
                activeExtension = extensionMode
            )
        }

        val observer = Observer<androidx.camera.core.ZoomState> { zs ->
            _telemetry.update { state ->
                state.copy(
                    zoomRatio = zs.zoomRatio,
                    minZoomRatio = zs.minZoomRatio,
                    maxZoomRatio = zs.maxZoomRatio,
                    equivalentFocalMm = LeicaOpticsMath.equivalentFocalMmFromZoom(zs.zoomRatio)
                )
            }
        }
        observedCameraInfo = cameraInfo
        zoomObserver = observer
        cameraInfo.zoomState.observeForever(observer)
    }

    private fun detachZoomObserver() {
        val info = observedCameraInfo
        val obs = zoomObserver
        if (info != null && obs != null) {
            info.zoomState.removeObserver(obs)
        }
        observedCameraInfo = null
        zoomObserver = null
    }

    private suspend fun executeCaptureToMediaStore(
        captureUseCase: ImageCapture,
        isUltraHdr: Boolean
    ): Result<CaptureOutput> {
        val timestamp = System.currentTimeMillis()
        val fileName = "FRAMED_RAW_${timestamp}.jpg"
        val resolver = appContext.contentResolver
        val mediaStoreOptions = ImageCapture.OutputFileOptions.Builder(
            resolver,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, ORIGINALS_RELATIVE_PATH)
            }
        ).build()

        val savedResult = suspendCancellableCoroutine<Result<Uri>> { cont ->
            captureUseCase.takePicture(
                mediaStoreOptions,
                mainExecutor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        val savedUri = outputFileResults.savedUri
                        if (savedUri != null) {
                            cont.resume(Result.success(savedUri))
                        } else {
                            cont.resume(Result.failure(IllegalStateException("Saved URI was null")))
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        cont.resume(Result.failure(exception))
                    }
                }
            )
        }

        val uri = savedResult.getOrElse { return Result.failure(it) }
        val exifSnapshot = withContext(Dispatchers.IO) {
            extractAndEnsureExif(uri, _telemetry.value)
        }
        val dimensions = withContext(Dispatchers.IO) {
            readImageDimensions(uri)
        }

        return Result.success(
            CaptureOutput(
                uri = uri,
                width = dimensions.first,
                height = dimensions.second,
                isUltraHdr = isUltraHdr,
                exifSnapshot = exifSnapshot,
                timestampMs = timestamp
            )
        )
    }

    private fun extractAndEnsureExif(uri: Uri, currentTelemetry: CameraTelemetry): ExifSnapshot {
        val fallbackMake = Build.MANUFACTURER.ifBlank { "Xiaomi" }
        val fallbackModel = Build.MODEL.ifBlank { "Xiaomi 15 Ultra" }
        return try {
            appContext.contentResolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                val exif = ExifInterface(pfd.fileDescriptor)
                if (exif.getAttribute(ExifInterface.TAG_MAKE).isNullOrBlank()) {
                    exif.setAttribute(ExifInterface.TAG_MAKE, fallbackMake)
                }
                if (exif.getAttribute(ExifInterface.TAG_MODEL).isNullOrBlank()) {
                    exif.setAttribute(ExifInterface.TAG_MODEL, fallbackModel)
                }
                if (exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM).isNullOrBlank()) {
                    exif.setAttribute(
                        ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
                        currentTelemetry.equivalentFocalMm.toString()
                    )
                }
                exif.saveAttributes()

                ExifSnapshot(
                    make = exif.getAttribute(ExifInterface.TAG_MAKE) ?: fallbackMake,
                    model = exif.getAttribute(ExifInterface.TAG_MODEL) ?: fallbackModel,
                    focalMmEquivalent = exif.getAttributeInt(
                        ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
                        currentTelemetry.equivalentFocalMm
                    ),
                    apertureFNumber = exif.getAttributeDouble(
                        ExifInterface.TAG_F_NUMBER,
                        (currentTelemetry.apertureFNumber ?: 0f).toDouble()
                    ).toFloat().takeIf { it > 0f } ?: currentTelemetry.apertureFNumber,
                    shutterFormatted = currentTelemetry.shutterFormatted,
                    iso = exif.getAttributeInt(
                        ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
                        currentTelemetry.iso ?: -1
                    ).takeIf { it > 0 } ?: currentTelemetry.iso
                )
            } ?: ExifSnapshot(
                make = fallbackMake,
                model = fallbackModel,
                focalMmEquivalent = currentTelemetry.equivalentFocalMm,
                apertureFNumber = currentTelemetry.apertureFNumber,
                shutterFormatted = currentTelemetry.shutterFormatted,
                iso = currentTelemetry.iso
            )
        } catch (_: Exception) {
            ExifSnapshot(
                make = fallbackMake,
                model = fallbackModel,
                focalMmEquivalent = currentTelemetry.equivalentFocalMm,
                apertureFNumber = currentTelemetry.apertureFNumber,
                shutterFormatted = currentTelemetry.shutterFormatted,
                iso = currentTelemetry.iso
            )
        }
    }

    private fun readImageDimensions(uri: Uri): Pair<Int, Int> {
        return try {
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                val opts = android.graphics.BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                }
                android.graphics.BitmapFactory.decodeStream(stream, null, opts)
                opts.outWidth.coerceAtLeast(0) to opts.outHeight.coerceAtLeast(0)
            } ?: (0 to 0)
        } catch (_: Exception) {
            0 to 0
        }
    }

    private companion object {
        const val TELEMETRY_INTERVAL_MS = 100L
        const val ORIGINALS_RELATIVE_PATH = "DCIM/FramedUltra/Originals"
    }
}
