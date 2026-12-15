package com.andres.framedultra.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.framedUltraSettingsStore: DataStore<Preferences> by preferencesDataStore(
    name = "framed_ultra_settings"
)

class DataStoreSettingsRepository(
    context: Context
) : SettingsRepository {

    private val appContext = context.applicationContext

    override val settings: Flow<AppSettings> = appContext.framedUltraSettingsStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            AppSettings(
                apiKey = prefs[KEY_API_KEY].orEmpty(),
                selectedModelId = prefs[KEY_SELECTED_MODEL_ID] ?: AppSettings.DEFAULT_MODEL_ID,
                customModelId = prefs[KEY_CUSTOM_MODEL_ID].orEmpty(),
                directorStyle = DirectorStyle.fromStoredName(prefs[KEY_DIRECTOR_STYLE]),
                autoShootEnabled = prefs[KEY_AUTO_SHOOT_ENABLED] ?: false
            )
        }

    override suspend fun updateApiKey(apiKey: String) {
        appContext.framedUltraSettingsStore.edit { prefs ->
            prefs[KEY_API_KEY] = apiKey.trim()
        }
    }

    override suspend fun updateSelectedModelId(modelId: String) {
        appContext.framedUltraSettingsStore.edit { prefs ->
            prefs[KEY_SELECTED_MODEL_ID] = modelId.trim().ifBlank { AppSettings.DEFAULT_MODEL_ID }
        }
    }

    override suspend fun updateCustomModelId(customModelId: String) {
        appContext.framedUltraSettingsStore.edit { prefs ->
            prefs[KEY_CUSTOM_MODEL_ID] = customModelId.trim()
        }
    }

    override suspend fun updateDirectorStyle(style: DirectorStyle) {
        appContext.framedUltraSettingsStore.edit { prefs ->
            prefs[KEY_DIRECTOR_STYLE] = style.name
        }
    }

    override suspend fun updateAutoShootEnabled(enabled: Boolean) {
        appContext.framedUltraSettingsStore.edit { prefs ->
            prefs[KEY_AUTO_SHOOT_ENABLED] = enabled
        }
    }

    private companion object {
        val KEY_API_KEY = stringPreferencesKey("gemini_api_key")
        val KEY_SELECTED_MODEL_ID = stringPreferencesKey("selected_model_id")
        val KEY_CUSTOM_MODEL_ID = stringPreferencesKey("custom_model_id")
        val KEY_DIRECTOR_STYLE = stringPreferencesKey("director_style")
        val KEY_AUTO_SHOOT_ENABLED = booleanPreferencesKey("auto_shoot_enabled")
    }
}
