package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.clipperDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "clipperkit_preferences"
)

class AppPreferences(private val context: Context) {

    val themeMode: Flow<ThemeMode> = context.clipperDataStore.data.map { prefs ->
        when (prefs[KEY_THEME_MODE]) {
            ThemeMode.LIGHT.name -> ThemeMode.LIGHT
            ThemeMode.DARK.name -> ThemeMode.DARK
            else -> ThemeMode.SYSTEM
        }
    }

    val selectedModelId: Flow<String?> = context.clipperDataStore.data.map { prefs ->
        prefs[KEY_SELECTED_MODEL_ID]?.takeIf { it.isNotBlank() }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.clipperDataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode.name
        }
    }

    suspend fun setSelectedModelId(modelId: String?) {
        context.clipperDataStore.edit { prefs ->
            if (modelId.isNullOrBlank()) {
                prefs.remove(KEY_SELECTED_MODEL_ID)
            } else {
                prefs[KEY_SELECTED_MODEL_ID] = modelId
            }
        }
    }

    companion object {
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_SELECTED_MODEL_ID = stringPreferencesKey("selected_model_id")
    }
}
