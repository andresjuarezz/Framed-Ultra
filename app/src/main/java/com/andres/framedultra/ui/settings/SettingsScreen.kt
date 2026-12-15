package com.andres.framedultra.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.andres.framedultra.data.DirectorStyle
import com.andres.framedultra.ui.FramedAppViewModel
import com.andres.framedultra.ui.ModelTierBadge
import com.andres.framedultra.ui.ViewfinderHelpers
import com.andres.framedultra.ui.theme.FramedColors
import com.andres.framedultra.ui.theme.FramedTypography
import com.andres.framedultra.ui.theme.SmokedGlassPill

@Composable
fun SettingsScreen(
    viewModel: FramedAppViewModel
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val settingsUi by viewModel.settingsState.collectAsStateWithLifecycle()
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    var apiKeyDraft by remember { mutableStateOf(settings.apiKey) }
    var customModelDraft by remember { mutableStateOf(settings.customModelId) }
    var revealKey by remember { mutableStateOf(false) }

    LaunchedEffect(settings.apiKey) {
        if (apiKeyDraft.isBlank() && settings.apiKey.isNotBlank()) {
            apiKeyDraft = settings.apiKey
        }
    }
    LaunchedEffect(settings.customModelId) {
        if (customModelDraft.isBlank() && settings.customModelId.isNotBlank()) {
            customModelDraft = settings.customModelId
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FramedColors.ObsidianBg)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SmokedGlassPill(
                modifier = Modifier.clickable { viewModel.navigateToViewfinder() }
            ) {
                Text(
                    text = "← Visor",
                    style = FramedTypography.InstrumentLabel,
                    color = FramedColors.BoneWhite,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
            Text(
                text = "AJUSTES ÓPTICOS",
                style = FramedTypography.SectionHeader,
                color = FramedColors.LeicaAmber
            )
            Spacer(modifier = Modifier.padding(horizontal = 24.dp))
        }

        // Section 1: API Key
        SettingsCard(title = "LLAVE DE GEMINI (SOLO DATASTORE LOCAL)") {
            OutlinedTextField(
                value = apiKeyDraft,
                onValueChange = {
                    apiKeyDraft = it
                    viewModel.saveApiKey(it)
                },
                label = { Text("Gemini API Key", style = FramedTypography.TabularMicro) },
                placeholder = { Text("Pega tu llave AIza...", color = FramedColors.MutedSilver) },
                singleLine = true,
                visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
                colors = obsidianTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SmokedGlassPill(
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            val pasted = clipboard.getText()?.text?.trim().orEmpty()
                            if (pasted.isNotBlank()) {
                                apiKeyDraft = pasted
                                viewModel.saveApiKey(pasted)
                            }
                        },
                    shape = RoundedCornerShape(10.dp),
                    borderColor = FramedColors.LeicaAmber.copy(alpha = 0.5f)
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Pegar portapapeles",
                            style = FramedTypography.InstrumentLabel,
                            color = FramedColors.LeicaAmber
                        )
                    }
                }

                SmokedGlassPill(
                    modifier = Modifier.clickable { revealKey = !revealKey },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = if (revealKey) "Ocultar" else "Mostrar",
                        style = FramedTypography.InstrumentLabel,
                        color = FramedColors.BoneWhite,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }

            Text(
                text = "Tu llave nunca sale de este teléfono excepto en las peticiones directas HTTPS a generativelanguage.googleapis.com.",
                style = FramedTypography.TabularMicro,
                color = FramedColors.MutedSilver
            )
        }

        // Section 2: Gemini 4 Discovery & Manual Override
        SettingsCard(title = "DIRECTOR GEMINI 4") {
            Button(
                onClick = { viewModel.discoverGemini4Models(apiKeyDraft) },
                enabled = !settingsUi.isDiscovering,
                colors = ButtonDefaults.buttonColors(
                    containerColor = FramedColors.LeicaAmber,
                    contentColor = FramedColors.ObsidianBg
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (settingsUi.isDiscovering) {
                        "Detectando modelos Gemini 4..."
                    } else {
                        "Detectar modelos Gemini 4"
                    },
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
            }

            settingsUi.connectionMessage?.let { msg ->
                val statusColor = when (settingsUi.connectionSuccess) {
                    true -> FramedColors.LockEmerald
                    false -> FramedColors.DangerRed
                    null -> FramedColors.LeicaAmber
                }
                val latencyPart = settingsUi.lastLatencyMs?.let { " · ${it} ms" }.orEmpty()
                SmokedGlassPill(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    borderColor = statusColor.copy(alpha = 0.55f)
                ) {
                    Text(
                        text = "$msg$latencyPart",
                        style = FramedTypography.TabularTelemetry,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                    )
                }
            }

            // Recommended tip
            Text(
                text = "Guía rápida: Hydrogen / Neon ofrecen menor latencia en calle; Carbon ofrece máxima precisión compositiva.",
                style = FramedTypography.TabularMicro,
                color = FramedColors.MutedSilver
            )

            if (settingsUi.discoveredModels.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    settingsUi.discoveredModels.take(10).forEach { model ->
                        val isSelected = settings.selectedModelId == model.id &&
                            settings.customModelId.isBlank()
                        val tier = ViewfinderHelpers.classifyModelBadge(model.id, model.displayName)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) FramedColors.LeicaAmber.copy(alpha = 0.14f) else Color(0xFF131418),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) FramedColors.LeicaAmber else FramedColors.GlassBorder
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    customModelDraft = ""
                                    viewModel.saveCustomModelId("")
                                    viewModel.selectModel(model.id)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = model.displayName,
                                        style = FramedTypography.InstrumentLabel,
                                        color = if (isSelected) FramedColors.LeicaAmber else FramedColors.BoneWhite
                                    )
                                    Text(
                                        text = model.id,
                                        style = FramedTypography.TabularMicro,
                                        color = FramedColors.MutedSilver
                                    )
                                }
                                val badgeColor = when (tier) {
                                    ModelTierBadge.FAST -> FramedColors.LockEmerald
                                    ModelTierBadge.PRECISE -> FramedColors.LeicaAmber
                                    ModelTierBadge.STANDARD -> FramedColors.MutedSilver
                                }
                                SmokedGlassPill(borderColor = badgeColor.copy(alpha = 0.5f)) {
                                    Text(
                                        text = if (model.isGemini4Family) "G4 · ${tier.label.substringBefore(" ·")}" else tier.label.substringBefore(" ·"),
                                        style = FramedTypography.TabularMicro,
                                        color = badgeColor,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                SmokedGlassPill(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = "Modelo activo actual: ${settings.effectiveModelId}",
                        style = FramedTypography.TabularTelemetry,
                        color = FramedColors.BoneWhite,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }

            OutlinedTextField(
                value = customModelDraft,
                onValueChange = {
                    customModelDraft = it
                    viewModel.saveCustomModelId(it)
                },
                label = { Text("Modelo manual de respaldo (opcional)", style = FramedTypography.TabularMicro) },
                placeholder = { Text("ej. gemini-4.0-pro", color = FramedColors.MutedSilver) },
                singleLine = true,
                colors = obsidianTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Section 3: Director Style
        SettingsCard(title = "ESTILO DEL DIRECTOR") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DirectorStyle.entries.forEach { style ->
                    val selected = style == settings.directorStyle
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) FramedColors.LeicaAmber.copy(alpha = 0.14f) else Color(0xFF131418),
                        border = BorderStroke(
                            1.dp,
                            if (selected) FramedColors.LeicaAmber else FramedColors.GlassBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.selectDirectorStyle(style) }
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = style.displayName,
                                style = FramedTypography.InstrumentLabel,
                                color = if (selected) FramedColors.LeicaAmber else FramedColors.BoneWhite
                            )
                            Text(
                                text = style.systemPromptHint,
                                style = FramedTypography.TabularMicro,
                                color = FramedColors.MutedSilver
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = FramedColors.SmokedGlass,
        border = BorderStroke(1.dp, FramedColors.GlassBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(text = title, style = FramedTypography.SectionHeader)
            content()
        }
    }
}

@Composable
private fun obsidianTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = FramedColors.LeicaAmber,
    unfocusedBorderColor = FramedColors.GlassBorder,
    focusedTextColor = FramedColors.BoneWhite,
    unfocusedTextColor = FramedColors.BoneWhite,
    cursorColor = FramedColors.LeicaAmber,
    focusedLabelColor = FramedColors.LeicaAmber,
    unfocusedLabelColor = FramedColors.MutedSilver
)
