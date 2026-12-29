package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.guard.DailyCounterStore
import com.example.data.model.AiProvider
import com.example.data.model.KeySlot
import com.example.data.model.ProviderConfig
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.clipperDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "clipperkit_preferences"
)

class AppPreferences(private val context: Context) : DailyCounterStore {

    val themeMode: Flow<ThemeMode> = context.clipperDataStore.data.map { prefs ->
        when (prefs[KEY_THEME_MODE]) {
            ThemeMode.LIGHT.name -> ThemeMode.LIGHT
            ThemeMode.DARK.name -> ThemeMode.DARK
            else -> ThemeMode.SYSTEM
        }
    }

    val activeProvider: Flow<AiProvider> = context.clipperDataStore.data.map { prefs ->
        AiProvider.fromId(prefs[KEY_ACTIVE_PROVIDER])
    }

    val allProviderConfigs: Flow<Map<AiProvider, ProviderConfig>> =
        context.clipperDataStore.data.map { prefs ->
            AiProvider.entries.associateWith { provider ->
                readProviderConfig(prefs, provider)
            }
        }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.clipperDataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode.name
        }
    }

    suspend fun setActiveProvider(provider: AiProvider) {
        context.clipperDataStore.edit { prefs ->
            prefs[KEY_ACTIVE_PROVIDER] = provider.id
        }
    }

    suspend fun getProviderConfig(provider: AiProvider): ProviderConfig {
        val prefs = context.clipperDataStore.data.first()
        return readProviderConfig(prefs, provider)
    }

    suspend fun saveProviderConfig(config: ProviderConfig) {
        val p = config.provider.id
        context.clipperDataStore.edit { prefs ->
            prefs[baseUrlKey(p)] = config.baseUrl.trim().ifBlank { config.provider.defaultBaseUrl }
            prefs[activeSlotKey(p)] = config.activeKeySlot.id
            if (config.selectedModelId.isNullOrBlank()) {
                prefs.remove(modelIdKey(p))
            } else {
                prefs[modelIdKey(p)] = config.selectedModelId
            }
            prefs[customModelKey(p)] = config.customModelId.trim()
            prefs[dailyLimitKey(p)] = config.dailyLimit.coerceIn(5, 5000)
            prefs[cooldownKey(p)] = config.cooldownSeconds.coerceIn(1, 120)
            prefs[freeOnlyKey(p)] = config.freeModelsOnly
        }
    }

    suspend fun setSelectedModelId(provider: AiProvider, modelId: String?) {
        context.clipperDataStore.edit { prefs ->
            if (modelId.isNullOrBlank()) {
                prefs.remove(modelIdKey(provider.id))
            } else {
                prefs[modelIdKey(provider.id)] = modelId
            }
        }
    }

    suspend fun setActiveKeySlot(provider: AiProvider, slot: KeySlot) {
        context.clipperDataStore.edit { prefs ->
            prefs[activeSlotKey(provider.id)] = slot.id
        }
    }

    override fun observeCount(provider: AiProvider, dateKey: String): Flow<Int> =
        context.clipperDataStore.data.map { prefs ->
            prefs[quotaCountKey(provider.id, dateKey)] ?: 0
        }

    override suspend fun getCount(provider: AiProvider, dateKey: String): Int =
        context.clipperDataStore.data.first()[quotaCountKey(provider.id, dateKey)] ?: 0

    override suspend fun setCount(provider: AiProvider, dateKey: String, count: Int) {
        context.clipperDataStore.edit { prefs ->
            prefs[quotaCountKey(provider.id, dateKey)] = count.coerceAtLeast(0)
        }
    }

    private fun readProviderConfig(prefs: Preferences, provider: AiProvider): ProviderConfig {
        val p = provider.id
        // Backwards compatibility with v1 single selected_model_id for Gemini
        val legacyGeminiModel = if (provider == AiProvider.GEMINI) prefs[LEGACY_SELECTED_MODEL_ID] else null
        return ProviderConfig(
            provider = provider,
            baseUrl = prefs[baseUrlKey(p)]?.takeIf { it.isNotBlank() } ?: provider.defaultBaseUrl,
            activeKeySlot = KeySlot.fromId(prefs[activeSlotKey(p)]),
            selectedModelId = prefs[modelIdKey(p)]?.takeIf { it.isNotBlank() } ?: legacyGeminiModel,
            customModelId = prefs[customModelKey(p)].orEmpty(),
            dailyLimit = (prefs[dailyLimitKey(p)] ?: ProviderConfig.DEFAULT_DAILY_LIMIT).coerceIn(5, 5000),
            cooldownSeconds = (prefs[cooldownKey(p)] ?: ProviderConfig.DEFAULT_COOLDOWN_SECONDS).coerceIn(1, 120),
            freeModelsOnly = prefs[freeOnlyKey(p)] ?: false,
        )
    }

    companion object {
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_ACTIVE_PROVIDER = stringPreferencesKey("active_provider")
        private val LEGACY_SELECTED_MODEL_ID = stringPreferencesKey("selected_model_id")

        private fun baseUrlKey(p: String) = stringPreferencesKey("prov_${p}_base_url")
        private fun activeSlotKey(p: String) = stringPreferencesKey("prov_${p}_active_slot")
        private fun modelIdKey(p: String) = stringPreferencesKey("prov_${p}_model_id")
        private fun customModelKey(p: String) = stringPreferencesKey("prov_${p}_custom_model")
        private fun dailyLimitKey(p: String) = intPreferencesKey("prov_${p}_daily_limit")
        private fun cooldownKey(p: String) = intPreferencesKey("prov_${p}_cooldown_sec")
        private fun freeOnlyKey(p: String) = booleanPreferencesKey("prov_${p}_free_only")
        private fun quotaCountKey(p: String, dateKey: String) = intPreferencesKey("quota_${p}_$dateKey")
    }
}
