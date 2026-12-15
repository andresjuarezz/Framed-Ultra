package com.andres.framedultra.data

import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val settings: Flow<AppSettings>

    suspend fun updateApiKey(apiKey: String)
    suspend fun updateSelectedModelId(modelId: String)
    suspend fun updateCustomModelId(customModelId: String)
    suspend fun updateDirectorStyle(style: DirectorStyle)
    suspend fun updateAutoShootEnabled(enabled: Boolean)
}
