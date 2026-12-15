package com.andres.framedultra.camera

import androidx.camera.core.SurfaceRequest
import androidx.camera.view.PreviewView
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.flow.StateFlow

interface OpticalCameraController {
    val telemetry: StateFlow<CameraTelemetry>
    val sensorFov: StateFlow<SensorFovProfile>
    val availableExtensions: StateFlow<Set<LeicaExtensionMode>>
    val surfaceRequests: StateFlow<SurfaceRequest?>

    fun bindToLifecycle(lifecycleOwner: LifecycleOwner, previewView: PreviewView? = null)
    fun selectFocalPreset(preset: LeicaFocalPreset, smooth: Boolean = true)
    fun setZoomRatio(targetRatio: Float, smooth: Boolean = true, durationMs: Long = 260L)
    fun setExposureCompensationEv(targetEv: Float)
    fun tapToFocus(normalizedX: Float, normalizedY: Float, viewWidth: Int, viewHeight: Int)
    suspend fun setExtensionMode(mode: LeicaExtensionMode): Boolean
    suspend fun capturePhoto(): Result<CaptureOutput>
    fun release()
}
