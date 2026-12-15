package com.andres.framedultra

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.andres.framedultra.ai.Gemini4DirectorEngine
import com.andres.framedultra.camera.LeicaOpticalCameraController
import com.andres.framedultra.darkroom.AndroidDarkroomEngine
import com.andres.framedultra.data.DataStoreSettingsRepository
import com.andres.framedultra.spatial.SpatialGuidanceEngineImpl
import com.andres.framedultra.spatial.SpatialHapticEngineImpl
import com.andres.framedultra.ui.AppRoute
import com.andres.framedultra.ui.FramedAppViewModel
import com.andres.framedultra.ui.darkroom.DarkroomScreen
import com.andres.framedultra.ui.settings.SettingsScreen
import com.andres.framedultra.ui.theme.FramedUltraTheme
import com.andres.framedultra.ui.viewfinder.ViewfinderScreen

class MainActivity : ComponentActivity() {

    private val settingsRepository by lazy { DataStoreSettingsRepository(applicationContext) }
    private val cameraController by lazy { LeicaOpticalCameraController(applicationContext) }
    private val directorEngine by lazy { Gemini4DirectorEngine() }
    private val hapticEngine by lazy { SpatialHapticEngineImpl(applicationContext) }
    private val spatialGuidanceEngine by lazy {
        SpatialGuidanceEngineImpl(applicationContext, hapticEngine)
    }
    private val darkroomEngine by lazy { AndroidDarkroomEngine(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        enableHighestRefreshRate()

        setContent {
            FramedUltraTheme {
                val appViewModel: FramedAppViewModel = viewModel(
                    factory = FramedAppViewModel.Factory(
                        settingsRepository = settingsRepository,
                        cameraController = cameraController,
                        directorEngine = directorEngine,
                        spatialGuidanceEngine = spatialGuidanceEngine
                    )
                )

                var hasCameraPermission by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                    )
                }

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    hasCameraPermission = granted
                }

                LaunchedEffect(Unit) {
                    if (!hasCameraPermission) {
                        permissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                }

                val currentRoute by appViewModel.route.collectAsStateWithLifecycle()

                BackHandler(enabled = currentRoute !is AppRoute.Viewfinder) {
                    appViewModel.navigateToViewfinder()
                }

                when (val route = currentRoute) {
                    AppRoute.Viewfinder -> {
                        ViewfinderScreen(
                            viewModel = appViewModel,
                            hasCameraPermission = hasCameraPermission,
                            onRequestCameraPermission = {
                                permissionLauncher.launch(Manifest.permission.CAMERA)
                            },
                            onOpenAppSettings = {
                                startActivity(
                                    Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.fromParts("package", packageName, null)
                                    )
                                )
                            }
                        )
                    }

                    AppRoute.Settings -> {
                        SettingsScreen(viewModel = appViewModel)
                    }

                    is AppRoute.Darkroom -> {
                        DarkroomScreen(
                            photoUri = route.photoUri,
                            initialExif = route.exif,
                            darkroomEngine = darkroomEngine,
                            onBack = { appViewModel.navigateToViewfinder() }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            spatialGuidanceEngine.startSensorTracking()
        }
    }

    override fun onPause() {
        spatialGuidanceEngine.stopSensorTracking()
        super.onPause()
    }

    private fun enableHighestRefreshRate() {
        val currentDisplay = display ?: return
        val maxMode = currentDisplay.supportedModes.maxByOrNull { it.refreshRate } ?: return
        window.attributes = window.attributes.apply {
            preferredDisplayModeId = maxMode.modeId
            preferredRefreshRate = maxMode.refreshRate
        }
    }
}
