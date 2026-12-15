package com.andres.framedultra.camera

import android.net.Uri
import androidx.camera.extensions.ExtensionMode
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.roundToInt

enum class LeicaFocalPreset(
    val focalMm: Int,
    val nominalZoomRatio: Float,
    val label: String
) {
    ULTRA_WIDE_14(14, 0.6f, "14mm"),
    MAIN_23(23, 1.0f, "23mm"),
    STREET_35(35, 1.5f, "35mm"),
    TELE_70(70, 3.0f, "70mm"),
    PERISCOPE_100(100, 4.3f, "100mm"),
    SUPER_TELE_200(200, 8.6f, "200mm");

    companion object {
        fun nearestForFocalMm(focalMm: Int): LeicaFocalPreset {
            return entries.minByOrNull { kotlin.math.abs(it.focalMm - focalMm) } ?: MAIN_23
        }
    }
}

enum class LeicaExtensionMode(val extensionModeConst: Int) {
    NONE(ExtensionMode.NONE),
    AUTO(ExtensionMode.AUTO),
    HDR(ExtensionMode.HDR),
    NIGHT(ExtensionMode.NIGHT)
}

data class SensorFovProfile(
    val horizontalFovDeg: Float = DEFAULT_H_FOV_DEG,
    val verticalFovDeg: Float = DEFAULT_V_FOV_DEG,
    val physicalFocalMm: Float = DEFAULT_PHYSICAL_FOCAL_MM,
    val sensorWidthMm: Float = DEFAULT_SENSOR_WIDTH_MM,
    val sensorHeightMm: Float = DEFAULT_SENSOR_HEIGHT_MM
) {
    companion object {
        // Xiaomi 15 Ultra 1-inch LYT-900 baseline defaults when Camera2 characteristics are unavailable.
        const val DEFAULT_SENSOR_WIDTH_MM = 13.2f
        const val DEFAULT_SENSOR_HEIGHT_MM = 8.8f
        const val DEFAULT_PHYSICAL_FOCAL_MM = 8.72f
        const val DEFAULT_H_FOV_DEG = 74.2f
        const val DEFAULT_V_FOV_DEG = 53.5f
    }
}

data class CameraTelemetry(
    val iso: Int? = null,
    val shutterSpeedNs: Long? = null,
    val shutterFormatted: String = "--",
    val apertureFNumber: Float? = null,
    val physicalFocalMm: Float? = null,
    val equivalentFocalMm: Int = 23,
    val zoomRatio: Float = 1.0f,
    val minZoomRatio: Float = 0.6f,
    val maxZoomRatio: Float = 8.6f,
    val evCompensationIndex: Int = 0,
    val evStep: Float = 0.33f,
    val evValue: Float = 0f,
    val ultraHdrActive: Boolean = false,
    val activeExtension: LeicaExtensionMode = LeicaExtensionMode.NONE
)

data class ExifSnapshot(
    val make: String,
    val model: String,
    val focalMmEquivalent: Int,
    val apertureFNumber: Float?,
    val shutterFormatted: String,
    val iso: Int?
)

data class CaptureOutput(
    val uri: Uri,
    val width: Int,
    val height: Int,
    val isUltraHdr: Boolean,
    val exifSnapshot: ExifSnapshot,
    val timestampMs: Long
)

object LeicaOpticsMath {
    const val BASE_MAIN_EQUIVALENT_MM = 23f

    fun clampZoomToHardware(requestedZoom: Float, minZoom: Float, maxZoom: Float): Float {
        val safeMin = minZoom.coerceAtLeast(0.1f)
        val safeMax = maxZoom.coerceAtLeast(safeMin)
        return requestedZoom.coerceIn(safeMin, safeMax)
    }

    fun zoomForPreset(preset: LeicaFocalPreset, minZoom: Float, maxZoom: Float): Float {
        return clampZoomToHardware(preset.nominalZoomRatio, minZoom, maxZoom)
    }

    fun zoomFromFocalMm(focalMm: Int, minZoom: Float, maxZoom: Float): Float {
        val ratio = focalMm.coerceAtLeast(10) / BASE_MAIN_EQUIVALENT_MM
        return clampZoomToHardware(ratio, minZoom, maxZoom)
    }

    fun equivalentFocalMmFromZoom(zoomRatio: Float): Int {
        return (zoomRatio.coerceAtLeast(0.1f) * BASE_MAIN_EQUIVALENT_MM).roundToInt()
    }

    fun computeSensorFov(
        sensorWidthMm: Float,
        sensorHeightMm: Float,
        physicalFocalMm: Float
    ): SensorFovProfile {
        if (sensorWidthMm <= 0f || sensorHeightMm <= 0f || physicalFocalMm <= 0f) {
            return SensorFovProfile()
        }
        val hFovRad = 2.0 * atan((sensorWidthMm / (2.0 * physicalFocalMm)))
        val vFovRad = 2.0 * atan((sensorHeightMm / (2.0 * physicalFocalMm)))
        return SensorFovProfile(
            horizontalFovDeg = (hFovRad * 180.0 / PI).toFloat(),
            verticalFovDeg = (vFovRad * 180.0 / PI).toFloat(),
            physicalFocalMm = physicalFocalMm,
            sensorWidthMm = sensorWidthMm,
            sensorHeightMm = sensorHeightMm
        )
    }

    fun formatShutterSpeed(exposureNs: Long?): String {
        if (exposureNs == null || exposureNs <= 0L) return "--"
        val seconds = exposureNs / 1_000_000_000.0
        return if (seconds >= 0.4) {
            String.format(java.util.Locale.US, "%.1fs", seconds)
        } else {
            val denominator = (1.0 / seconds).roundToInt().coerceAtLeast(1)
            "1/${denominator}s"
        }
    }
}
