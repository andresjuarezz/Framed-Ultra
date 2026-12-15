# Framed Ultra — Software Architecture & Module Contracts

**Target Device:** Xiaomi 15 Ultra (1-inch LYT-900 main sensor + Leica Vario-Summilux multi-lens array)  
**Package:** `com.andres.framedultra`  
**Android SDK:** `minSdk = 33`, `targetSdk = 35`, `compileSdk = 35`, `JDK 17`  
**Security Invariant:** Zero hardcoded Gemini API keys in source, resources, tests, or CI. API keys live solely in encrypted/app-private `DataStore<Preferences>` (`framed_ultra_settings`).

---

## 1. High-Level Architecture & Data Flow

```text
  ┌─────────────────────┐         ┌──────────────────────────────────────┐
  │   data/             │         │   camera/                            │
  │ SettingsRepository  │────────▶│ LeicaOpticalCameraController         │
  │ (DataStore Prefs)   │         │ CameraX 1.6.2 + Camera2Interop +     │
  └─────────┬───────────┘         │ ExtensionsManager + Ultra HDR JPEG/R │
            │                     └──────┬───────────────────┬───────────┘
            │                            │ 10 Hz Telemetry   │ Frame Bitmap
            ▼                            ▼                   ▼
  ┌─────────────────────┐         ┌──────────────────────────────────────┐
  │   ai/               │         │   spatial/                           │
  │ Gemini4Director     │────────▶│ SpatialGuidanceEngine (120 Hz)       │
  │ Pure OkHttp 4 REST  │3 Hidden │ Quaternions + Adaptive One-Euro +    │
  │ + Offline Fallback  │Framings │ Progressive Auto-Zoom + Haptics      │
  └─────────────────────┘         └──────────────────┬───────────────────┘
                                                     │ Locked Capture
                                                     ▼
                                  ┌──────────────────────────────────────┐
                                  │   darkroom/                          │
                                  │ AndroidDarkroomEngine                │
                                  │ AGSL RuntimeShader + .cube 3D LUT +  │
                                  │ Editorial EXIF Frames -> MediaStore  │
                                  └──────────────────────────────────────┘
```

### Storage Directories (Scoped Storage / MediaStore)
- **Originals (Ultra HDR / High-Quality JPEG + EXIF):** `DCIM/FramedUltra/Originals`
- **Exports (Developed Darkroom + Editorial EXIF Frames):** `DCIM/FramedUltra/Exports`

### Threading & Real-Time Budgets
- **120 Hz Spatial Loop (`spatial/`):** `Sensor.TYPE_GAME_ROTATION_VECTOR` at `SENSOR_DELAY_FASTEST`. All quaternion and projection math runs lock-free on the sensor callback thread using pre-allocated primitives/StateFlow emission, avoiding GC allocations inside `onSensorChanged`.
- **10 Hz Camera Telemetry (`camera/`):** `Camera2Interop` `TotalCaptureResult` callback gated by a `100 ms` atomic clock check.
- **AI Director (`ai/`):** `Dispatchers.IO` for frame downscale/JPEG compression (`<= 1024 px`, `82%`) and OkHttp 4 REST calls.
- **Darkroom (`darkroom/`):** `HardwareRenderer` + `RuntimeShader` (AGSL) offscreen GPU rendering on `Dispatchers.Default` / `Dispatchers.IO`.

---

## 2. Exact Kotlin Module Contracts

### 2.1 `com.andres.framedultra.data`

```kotlin
package com.andres.framedultra.data

import kotlinx.coroutines.flow.Flow

enum class DirectorStyle(val displayName: String, val systemPromptHint: String) {
    LEICA_STREET("Leica Street", "Prioritize decisive moments, candid human scale, and crisp urban geometry."),
    ARCHITECTURAL_GEOMETRY("Architectural Geometry", "Seek vanishing lines, symmetry, brutalist textures, and telephoto compression."),
    INTIMATE_PORTRAIT("Intimate Portrait", "Isolate expressive subjects with 70mm-100mm framing and natural falloff."),
    CINEMATIC_NOIR("Cinematic Noir", "Focus on dramatic chiaroscuro, rim lighting, silhouettes, and negative space."),
    NATURAL_DOCUMENTARY("Natural Documentary", "Balance subject context with clean environmental storytelling and truthful exposure.")
}

data class AppSettings(
    val apiKey: String = "",
    val selectedModelId: String = "gemini-4.0-flash",
    val customModelId: String = "",
    val directorStyle: DirectorStyle = DirectorStyle.LEICA_STREET,
    val autoShootEnabled: Boolean = false
) {
    val effectiveModelId: String
        get() = customModelId.trim().ifBlank { selectedModelId }
}

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun updateApiKey(apiKey: String)
    suspend fun updateSelectedModelId(modelId: String)
    suspend fun updateCustomModelId(customModelId: String)
    suspend fun updateDirectorStyle(style: DirectorStyle)
    suspend fun updateAutoShootEnabled(enabled: Boolean)
}
```

---

### 2.2 `com.andres.framedultra.camera`

```kotlin
package com.andres.framedultra.camera

import android.net.Uri
import androidx.camera.core.SurfaceRequest
import androidx.camera.extensions.ExtensionMode
import androidx.camera.view.PreviewView
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.flow.StateFlow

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
    SUPER_TELE_200(200, 8.6f, "200mm")
}

enum class LeicaExtensionMode(val extensionModeConst: Int) {
    NONE(ExtensionMode.NONE),
    AUTO(ExtensionMode.AUTO),
    HDR(ExtensionMode.HDR),
    NIGHT(ExtensionMode.NIGHT)
}

data class SensorFovProfile(
    val horizontalFovDeg: Float = 74.2f,
    val verticalFovDeg: Float = 53.5f,
    val physicalFocalMm: Float = 8.72f,
    val sensorWidthMm: Float = 13.2f,
    val sensorHeightMm: Float = 8.8f
)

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
```

---

### 2.3 `com.andres.framedultra.ai`

```kotlin
package com.andres.framedultra.ai

import android.graphics.Bitmap
import com.andres.framedultra.data.AppSettings
import kotlinx.serialization.Serializable

@Serializable
data class NormalizedBox(
    val ymin: Int,
    val xmin: Int,
    val ymax: Int,
    val xmax: Int
) {
    val centerXNorm: Float get() = (xmin + xmax) / 2000f
    val centerYNorm: Float get() = (ymin + ymax) / 2000f
    val widthNorm: Float get() = (xmax - xmin) / 1000f
    val heightNorm: Float get() = (ymax - ymin) / 1000f
}

@Serializable
enum class FramingCategory {
    TELEPHOTO_COMPRESSION,
    GEOMETRIC_ISOLATION,
    LIGHT_AND_SHADOW,
    HUMAN_SUBJECT,
    MINIMALIST_DETAIL
}

@Serializable
data class HiddenFrameSuggestion(
    val box2d: List<Int>,
    val title: String,
    val category: String,
    val reason: String,
    val compositionRule: String,
    val recommendedZoom: Float,
    val focalMm: Int,
    val evSuggestion: Float
)

data class FramingCandidate(
    val id: String,
    val box: NormalizedBox,
    val title: String,
    val category: String,
    val reason: String,
    val compositionRule: String,
    val recommendedZoom: Float,
    val focalMm: Int,
    val evSuggestion: Float,
    val isOfflineFallback: Boolean = false
)

data class GeminiModelDescriptor(
    val id: String,
    val displayName: String,
    val description: String,
    val isGemini4Family: Boolean,
    val inputTokenLimit: Int
)

data class DirectorScanResult(
    val candidates: List<FramingCandidate>,
    val modelUsed: String,
    val usedOfflineFallback: Boolean,
    val latencyMs: Long,
    val warningMessage: String? = null
)

interface GeminiDirectorEngine {
    suspend fun discoverModels(apiKey: String): Result<List<GeminiModelDescriptor>>
    suspend fun analyzeScene(
        frameBitmap: Bitmap,
        rotationDegrees: Int,
        currentZoomRatio: Float,
        maxZoomRatio: Float,
        settings: AppSettings
    ): DirectorScanResult
}
```

---

### 2.4 `com.andres.framedultra.spatial`

```kotlin
package com.andres.framedultra.spatial

import com.andres.framedultra.ai.FramingCandidate
import com.andres.framedultra.camera.SensorFovProfile
import kotlinx.coroutines.flow.StateFlow

data class Quaternion(
    val w: Float,
    val x: Float,
    val y: Float,
    val z: Float
)

enum class LockState {
    IDLE,
    SEARCHING,
    APPROACHING,
    STABILIZING,
    LOCKED
}

data class OffscreenArrow(
    val visible: Boolean,
    val angleRad: Float,
    val edgeXNorm: Float,
    val edgeYNorm: Float
)

data class GuidanceState(
    val active: Boolean = false,
    val deltaYawDeg: Float = 0f,
    val deltaPitchDeg: Float = 0f,
    val rollDeg: Float = 0f,
    val angularErrorDeg: Float = 0f,
    val projectedXNorm: Float = 0.5f,
    val projectedYNorm: Float = 0.5f,
    val isOnScreen: Boolean = true,
    val offscreenArrow: OffscreenArrow = OffscreenArrow(false, 0f, 0.5f, 0.5f),
    val alignmentProgress: Float = 0f,
    val lockState: LockState = LockState.IDLE,
    val lockHoldMs: Long = 0L,
    val recommendedLiveZoom: Float = 1.0f
)

interface SpatialGuidanceEngine {
    val guidanceState: StateFlow<GuidanceState>
    fun startSensorTracking()
    fun stopSensorTracking()
    fun anchorCandidate(
        candidate: FramingCandidate,
        scanZoomRatio: Float,
        baseSensorFov: SensorFovProfile
    )
    fun clearAnchor()
    fun updateLiveZoom(currentZoomRatio: Float)
}

interface SpatialHapticEngine {
    fun onGuidanceTick(state: GuidanceState, timestampMs: Long)
    fun triggerLockConfirm()
    fun reset()
}
```

---

### 2.5 `com.andres.framedultra.darkroom`

```kotlin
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

enum class DarkroomPreset(val displayName: String, val defaultParams: DarkroomParams) {
    RAW_CLEAN("RAW Clean", DarkroomParams()),
    OBSIDIAN_MONO("Obsidian Mono", DarkroomParams(/* ... */)),
    PORTRA_WARM("Portra Warm", DarkroomParams(/* ... */)),
    CINESTILL_NIGHT("CineStill Night", DarkroomParams(/* ... */)),
    CLASSIC_CHROME("Classic Chrome", DarkroomParams(/* ... */))
}

enum class EditorialFrameStyle(val displayName: String) {
    NONE("None"),
    GALLERY_WHITE("Gallery White"),
    OBSIDIAN_FOLIO("Obsidian Folio")
}

class CubeLut3D(
    val title: String,
    val size: Int,
    val domainMin: FloatArray,
    val domainMax: FloatArray,
    val rgbData: FloatArray
) {
    fun sample(r: Float, g: Float, b: Float): FloatArray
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
```

---

## 3. UI Layer & 120 Hz Rendering Architecture (`com.andres.framedultra.ui`)

### 3.1 Minimalist Optical Instrument Palette (`ui/theme/FramedTheme.kt`)
- **Obsidian Background:** `#0A0A0B`
- **Smoked Glass Surface:** `#CC141416` with `1.dp` border `#26FFFFFF`
- **Leica Amber Accent:** `#D4AF37`
- **Lock Emerald Confirmation:** `#10B981`
- **Bone White Primary Text:** `#F5F5F4` / **Muted Silver:** `#9CA3AF`
- **Tabular Monospace (`tnum`):** Applied to all live telemetry, focal labels, EV, latency, and darkroom slider readouts.

### 3.2 Navigation & Shared State (`ui/FramedAppViewModel.kt`)
```kotlin
sealed interface AppRoute {
    data object Viewfinder : AppRoute
    data object Settings : AppRoute
    data class Darkroom(val photoUri: Uri, val exif: ExifSnapshot?) : AppRoute
}
```
- Coordinates `OpticalCameraController`, `GeminiDirectorEngine`, `SpatialGuidanceEngine`, and `SettingsRepository`.
- Connects progressive auto-zoom (`recommendedLiveZoom`) and optional auto-shoot (`LockState.LOCKED` + `autoShootEnabled`).

### 3.3 Screens
- **120 Hz Viewfinder (`ui/viewfinder/ViewfinderScreen.kt`, `TacticalOverlays.kt`):**
  - `HorizonAndGridCanvas` and `TacticalReticle3DCanvas` read `GuidanceState` strictly inside `Canvas` DrawScopes via snapshot-backed lambdas, avoiding composable recompositions at 120 Hz.
  - States: `FREE` (horizon + optional 15% grid), `SCANNING` (golden optical sweep), `SELECTION` (3 L-corner boxes mapped to `PreviewView` bounds; tapping one dims others to 20% and enters `GUIDANCE`), `GUIDANCE` (3D reticle, offscreen edge arrow, amber-to-emerald interpolation, 80 ms black shutter flash).
  - Bottom focal rail (`14 · 23 · 35 · 70 · 100 · 200`), tap-to-focus + vertical EV drag gesture, last photo thumbnail (`Dispatchers.IO`), Leica double-ring shutter, and `✨` AI Director trigger.
- **Settings (`ui/settings/SettingsScreen.kt`):**
  - Masked Gemini API key field + quick clipboard paste into DataStore.
  - `"Detectar modelos Gemini 4"` with latency readout in `ms`, visual tier badges (`Hydrogen/Neon` fast vs `Carbon` precision), manual fallback ID field, and `DirectorStyle` selector.
- **Tactile Darkroom (`ui/darkroom/DarkroomScreen.kt`, `OpticalRulerSlider.kt`):**
  - Live AGSL `RuntimeShader` preview via `Modifier.graphicsLayer { renderEffect = ... }` + live editorial frame preview (`NONE`, `GALLERY_WHITE`, `OBSIDIAN_FOLIO`).
  - Press-and-hold Before/After comparison (`"ORIGINAL"` badge).
  - Film presets + `.cube` SAF import (`ActivityResultContracts.OpenDocument`), photographic ruler sliders with haptic zero-crossing and double-tap reset, full-res export (`Guardar`), and `FileProvider` sharing (`Compartir`).
