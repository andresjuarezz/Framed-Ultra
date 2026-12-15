package com.andres.framedultra

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.andres.framedultra.camera.LeicaFocalPreset
import com.andres.framedultra.darkroom.DarkroomPreset
import com.andres.framedultra.data.AppSettings
import com.andres.framedultra.data.DataStoreSettingsRepository
import com.andres.framedultra.spatial.LockState

class MainActivity : ComponentActivity() {

    private val settingsRepository by lazy { DataStoreSettingsRepository(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by settingsRepository.settings.collectAsStateWithLifecycle(
                initialValue = AppSettings()
            )
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF0B0C0E)
                ) {
                    Block1DiagnosticsScreen(settings = settings)
                }
            }
        }
    }
}

@Composable
private fun Block1DiagnosticsScreen(settings: AppSettings) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0C0E))
            .safeDrawingPadding()
            .padding(24.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "FRAMED ULTRA",
                color = Color(0xFFE8E4DC),
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 3.sp
            )
            Text(
                text = "BLOCK 1 — CORE ENGINES ONLINE",
                color = Color(0xFFD94B38),
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 1.5.sp
            )
            Text(
                text = "Optics Presets: ${LeicaFocalPreset.entries.joinToString { it.label }}",
                color = Color(0xFF9A9D9E),
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = "Director Model: ${settings.effectiveModelId} (${settings.directorStyle.displayName})",
                color = Color(0xFF9A9D9E),
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = "API Key Stored: ${if (settings.apiKey.isBlank()) "Not configured" else "Configured in DataStore"}",
                color = Color(0xFF9A9D9E),
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = "Spatial Gate: ${LockState.LOCKED.name} (<1.8 deg / <2.0 deg roll / 350ms)",
                color = Color(0xFF9A9D9E),
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = "Darkroom Presets: ${DarkroomPreset.entries.size} AGSL + .cube 3D LUT ready",
                color = Color(0xFF9A9D9E),
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}
