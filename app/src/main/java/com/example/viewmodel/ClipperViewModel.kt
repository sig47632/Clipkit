package com.example.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.guard.QuotaGuard
import com.example.data.guard.RateLimiter
import com.example.data.local.CacheRepository
import com.example.data.local.HistoryRepository
import com.example.data.local.LimitEventRepository
import com.example.data.media.LocalVideoMeta
import com.example.data.media.VideoClipExporter
import com.example.data.model.AiProvider
import com.example.data.model.ClipAnalysisResult
import com.example.data.model.ClipMoment
import com.example.data.model.ClipStyle
import com.example.data.model.ClipperError
import com.example.data.model.GeminiModelInfo
import com.example.data.model.KeySlot
import com.example.data.model.KeySlotSummary
import com.example.data.model.LimitEvent
import com.example.data.model.ProviderConfig
import com.example.data.model.QuotaStatus
import com.example.data.network.AiGatewayRepository
import com.example.data.preferences.AppPreferences
import com.example.data.security.ApiKeyVault
import com.example.data.util.YouTubeUrlParser
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppTab {
    DISCOVER, STUDIO, HISTORY, SETTINGS
}

sealed interface KeyStatus {
    data object Missing : KeyStatus
    data object Verifying : KeyStatus
    data class Verified(val maskedPreview: String, val modelCount: Int) : KeyStatus
    data class Invalid(val message: String) : KeyStatus
}

sealed interface ExportState {
    data object Idle : ExportState
    data class Exporting(val progressPercent: Int) : ExportState
    data class Success(val galleryUri: Uri) : ExportState
    data class Error(val message: String) : ExportState
}

data class ClipperUiState(
    val currentTab: AppTab = AppTab.DISCOVER,

    // Multi-provider & Multi-key state
    val activeProvider: AiProvider = AiProvider.GEMINI,
    val providerConfigs: Map<AiProvider, ProviderConfig> = AiProvider.entries.associateWith { ProviderConfig(it) },
    val slotSummaries: List<KeySlotSummary> = emptyList(),
    val keyStatus: KeyStatus = KeyStatus.Missing,
    val keyInputDraft: String = "",
    val baseUrlDraft: String = AiProvider.GEMINI.defaultBaseUrl,
    val customModelDraft: String = "",
    val availableModels: List<GeminiModelInfo> = emptyList(),
    val isLoadingModels: Boolean = false,
    val isTestingConnection: Boolean = false,
    val keyFeedbackMessage: String? = null,
    val isKeyFeedbackError: Boolean = false,

    // Guard / Warning state
    val quotaStatus: QuotaStatus = QuotaStatus(
        dateKey = QuotaGuard.currentDateKey(),
        usedToday = 0,
        dailyLimit = ProviderConfig.DEFAULT_DAILY_LIMIT,
    ),
    val cooldownRemainingSeconds: Int = 0,
    val cacheEntryCount: Int = 0,
    val showHardWarningDialog: Boolean = false,
    val showLimitRecoveryActions: Boolean = false,
    val retryStatusMessage: String? = null,

    // Discovery tab
    val youtubeUrlInput: String = "",
    val selectedStyle: ClipStyle = ClipStyle.LUCU,
    val targetDurationSeconds: Int = 30,
    val isAnalyzing: Boolean = false,
    val analysisError: String? = null,
    val currentResult: ClipAnalysisResult? = null,

    // Studio tab
    val selectedVideoUri: Uri? = null,
    val selectedVideoMeta: LocalVideoMeta? = null,
    val activeMoment: ClipMoment? = null,
    val trimStartSec: Float = 0f,
    val trimEndSec: Float = 30f,
    val exportState: ExportState = ExportState.Idle,

    // UI Feedback
    val snackbarMessage: String? = null,
) {
    val activeConfig: ProviderConfig
        get() = providerConfigs[activeProvider] ?: ProviderConfig(activeProvider)

    val activeKeySlot: KeySlot
        get() = activeConfig.activeKeySlot

    val activeSlotSummary: KeySlotSummary?
        get() = slotSummaries.firstOrNull {
            it.provider == activeProvider && it.slot == activeKeySlot
        }

    val hasStoredKey: Boolean
        get() = activeSlotSummary?.hasKey == true

    val maskedKeyPreview: String?
        get() = activeSlotSummary?.maskedPreview

    val selectedModelId: String?
        get() = activeConfig.effectiveModelId

    val filteredModels: List<GeminiModelInfo>
        get() = if (activeConfig.freeModelsOnly) {
            availableModels.filter { it.isFreeTier }
        } else {
            availableModels
        }

    val hasBackupKeyForActiveProvider: Boolean
        get() = slotSummaries.any {
            it.provider == activeProvider && it.slot == activeKeySlot.other() && it.hasKey
        }

    val alternateFreeProvider: Pair<AiProvider, KeySlot>?
        get() = slotSummaries
            .firstOrNull { it.provider != activeProvider && it.provider.isFreeTier && it.hasKey }
            ?.let { it.provider to it.slot }

    val isSearchUnlocked: Boolean
        get() = keyStatus is KeyStatus.Verified && !selectedModelId.isNullOrBlank()
}

class ClipperViewModel(
    private val apiKeyVault: ApiKeyVault,
    private val appPreferences: AppPreferences,
    private val aiGateway: AiGatewayRepository,
    private val rateLimiter: RateLimiter,
    private val quotaGuard: QuotaGuard,
    private val cacheRepository: CacheRepository,
    private val limitEventRepository: LimitEventRepository,
    private val historyRepository: HistoryRepository,
    private val videoClipExporter: VideoClipExporter,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ClipperUiState())
    val uiState: StateFlow<ClipperUiState> = _uiState.asStateFlow()

    val themeMode: StateFlow<ThemeMode> = appPreferences.themeMode.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ThemeMode.SYSTEM,
    )

    val historyList: StateFlow<List<ClipAnalysisResult>> = historyRepository.observeHistory().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    val limitEvents: StateFlow<List<LimitEvent>> = limitEventRepository.observeEvents().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    private var exportJob: Job? = null
    private var quotaObserverJob: Job? = null

    init {
        observeCooldownAndCache()
        restoreState()
    }

    private fun observeCooldownAndCache() {
        viewModelScope.launch {
            rateLimiter.remainingSeconds.collect { left ->
                _uiState.update { it.copy(cooldownRemainingSeconds = left) }
            }
        }
        viewModelScope.launch {
            cacheRepository.observeEntryCount().collect { count ->
                _uiState.update { it.copy(cacheEntryCount = count) }
            }
        }
    }

    private fun restoreState() {
        viewModelScope.launch {
            val activeProvider = appPreferences.activeProvider.first()
            val configs = appPreferences.allProviderConfigs.first()
            val activeConfig = configs[activeProvider] ?: ProviderConfig(activeProvider)
            val summaries = apiKeyVault.allSlotSummaries()

            _uiState.update {
                it.copy(
                    activeProvider = activeProvider,
                    providerConfigs = configs,
                    slotSummaries = summaries,
                    baseUrlDraft = activeConfig.baseUrl,
                    customModelDraft = activeConfig.customModelId,
                )
            }
            observeQuotaFor(activeProvider, activeConfig.dailyLimit)
            verifyCurrentSlotOnStartup(activeConfig)
        }
    }

    private fun observeQuotaFor(provider: AiProvider, dailyLimit: Int) {
        quotaObserverJob?.cancel()
        quotaObserverJob = viewModelScope.launch {
            quotaGuard.observeStatus(provider, dailyLimit).collect { status ->
                _uiState.update { it.copy(quotaStatus = status) }
            }
        }
    }

    private suspend fun verifyCurrentSlotOnStartup(config: ProviderConfig) {
        val decrypted = apiKeyVault.loadKey(config.provider, config.activeKeySlot)
        if (decrypted.isNullOrBlank()) {
            refreshSlotSummaries()
            _uiState.update {
                it.copy(
                    keyStatus = KeyStatus.Missing,
                    availableModels = emptyList(),
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                keyStatus = KeyStatus.Verifying,
                isLoadingModels = true,
            )
        }
        verifyAndLoadModelsInternal(
            provider = config.provider,
            slot = config.activeKeySlot,
            baseUrl = config.baseUrl,
            apiKey = decrypted,
            saveOnSuccess = false,
            preferredModelId = config.selectedModelId,
        )
    }

    private fun refreshSlotSummaries() {
        _uiState.update { it.copy(slotSummaries = apiKeyVault.allSlotSummaries()) }
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(currentTab = tab) }
    }

    fun selectProvider(provider: AiProvider) {
        viewModelScope.launch {
            val config = _uiState.value.providerConfigs[provider] ?: appPreferences.getProviderConfig(provider)
            appPreferences.setActiveProvider(provider)
            _uiState.update {
                it.copy(
                    activeProvider = provider,
                    baseUrlDraft = config.baseUrl,
                    customModelDraft = config.customModelId,
                    keyInputDraft = "",
                    keyFeedbackMessage = null,
                    isKeyFeedbackError = false,
                    analysisError = null,
                    showLimitRecoveryActions = false,
                )
            }
            observeQuotaFor(provider, config.dailyLimit)
            verifyCurrentSlotOnStartup(config)
        }
    }

    fun selectKeySlot(slot: KeySlot) {
        viewModelScope.launch {
            val provider = _uiState.value.activeProvider
            val updatedConfig = _uiState.value.activeConfig.copy(activeKeySlot = slot)
            appPreferences.saveProviderConfig(updatedConfig)
            _uiState.update {
                it.copy(
                    providerConfigs = it.providerConfigs + (provider to updatedConfig),
                    keyInputDraft = "",
                    keyFeedbackMessage = null,
                    isKeyFeedbackError = false,
                    showLimitRecoveryActions = false,
                )
            }
            verifyCurrentSlotOnStartup(updatedConfig)
        }
    }

    fun switchToBackupKey() {
        val state = _uiState.value
        val otherSlot = state.activeKeySlot.other()
        if (!apiKeyVault.hasKey(state.activeProvider, otherSlot)) {
            _uiState.update {
                it.copy(
                    snackbarMessage = "Slot ${otherSlot.label} untuk ${state.activeProvider.shortName} belum diisi.",
                    currentTab = AppTab.SETTINGS,
                )
            }
            return
        }
        selectKeySlot(otherSlot)
        _uiState.update {
            it.copy(
                analysisError = null,
                showLimitRecoveryActions = false,
                snackbarMessage = "Beralih ke ${otherSlot.label} (${state.activeProvider.shortName}).",
            )
        }
    }

    fun switchToAlternateFreeProvider() {
        val alt = _uiState.value.alternateFreeProvider
        if (alt == null) {
            // Switch tab to Settings so user can add another free provider key
            _uiState.update {
                it.copy(
                    currentTab = AppTab.SETTINGS,
                    snackbarMessage = "Pilih OpenRouter Free atau Groq Free lalu masukkan API key gratisnya.",
                )
            }
            return
        }
        val (provider, slot) = alt
        viewModelScope.launch {
            val baseConfig = _uiState.value.providerConfigs[provider] ?: appPreferences.getProviderConfig(provider)
            val updated = baseConfig.copy(activeKeySlot = slot)
            appPreferences.saveProviderConfig(updated)
            appPreferences.setActiveProvider(provider)
            _uiState.update {
                it.copy(
                    activeProvider = provider,
                    providerConfigs = it.providerConfigs + (provider to updated),
                    baseUrlDraft = updated.baseUrl,
                    customModelDraft = updated.customModelId,
                    keyInputDraft = "",
                    analysisError = null,
                    showLimitRecoveryActions = false,
                    snackbarMessage = "Beralih ke ${provider.displayName} (${slot.label}).",
                )
            }
            observeQuotaFor(provider, updated.dailyLimit)
            verifyCurrentSlotOnStartup(updated)
        }
    }

    fun updateKeyDraft(value: String) {
        _uiState.update {
            it.copy(
                keyInputDraft = value,
                keyFeedbackMessage = null,
                isKeyFeedbackError = false,
            )
        }
    }

    fun updateBaseUrlDraft(value: String) {
        _uiState.update { it.copy(baseUrlDraft = value) }
    }

    fun saveProviderBaseUrl() {
        viewModelScope.launch {
            val state = _uiState.value
            val config = state.activeConfig.copy(
                baseUrl = state.baseUrlDraft.trim().ifBlank { state.activeProvider.defaultBaseUrl }
            )
            appPreferences.saveProviderConfig(config)
            _uiState.update {
                it.copy(
                    providerConfigs = it.providerConfigs + (state.activeProvider to config),
                    baseUrlDraft = config.baseUrl,
                    snackbarMessage = "Base URL ${state.activeProvider.shortName} disimpan.",
                )
            }
        }
    }

    fun verifyAndSaveKey() {
        val state = _uiState.value
        val provider = state.activeProvider
        val slot = state.activeKeySlot
        val baseUrl = state.baseUrlDraft.trim().ifBlank { provider.defaultBaseUrl }
        val candidate = state.keyInputDraft.trim()
            .ifEmpty { apiKeyVault.loadKey(provider, slot).orEmpty() }
            .trim()

        if (candidate.isEmpty()) {
            _uiState.update {
                it.copy(
                    keyStatus = KeyStatus.Invalid("Masukkan API key ${provider.shortName} (${slot.label}) terlebih dahulu."),
                    keyFeedbackMessage = "API key belum diisi.",
                    isKeyFeedbackError = true,
                )
            }
            return
        }

        viewModelScope.launch {
            val updatedConfig = state.activeConfig.copy(baseUrl = baseUrl)
            appPreferences.saveProviderConfig(updatedConfig)
            _uiState.update {
                it.copy(
                    providerConfigs = it.providerConfigs + (provider to updatedConfig),
                    keyStatus = KeyStatus.Verifying,
                    isLoadingModels = true,
                    keyFeedbackMessage = null,
                    isKeyFeedbackError = false,
                )
            }
            verifyAndLoadModelsInternal(
                provider = provider,
                slot = slot,
                baseUrl = baseUrl,
                apiKey = candidate,
                saveOnSuccess = true,
                preferredModelId = updatedConfig.selectedModelId,
            )
        }
    }

    fun testConnectionLight() {
        val state = _uiState.value
        val provider = state.activeProvider
        val slot = state.activeKeySlot
        val key = state.keyInputDraft.trim().ifEmpty { apiKeyVault.loadKey(provider, slot).orEmpty() }
        if (key.isBlank()) {
            _uiState.update {
                it.copy(
                    keyFeedbackMessage = "Masukkan API key terlebih dahulu untuk Test Koneksi.",
                    isKeyFeedbackError = true,
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isTestingConnection = true, keyFeedbackMessage = null) }
            val result = aiGateway.testConnectionLight(
                config = state.activeConfig.copy(baseUrl = state.baseUrlDraft.trim().ifBlank { provider.defaultBaseUrl }),
                apiKey = key,
            )
            result.onSuccess { count ->
                _uiState.update {
                    it.copy(
                        isTestingConnection = false,
                        keyFeedbackMessage = "Test koneksi OK! ${provider.displayName} merespons dengan $count model.",
                        isKeyFeedbackError = false,
                    )
                }
            }.onFailure { err ->
                val msg = (err as? ClipperError)?.userMessage ?: err.message ?: "Test koneksi gagal."
                _uiState.update {
                    it.copy(
                        isTestingConnection = false,
                        keyFeedbackMessage = "Test gagal: $msg",
                        isKeyFeedbackError = true,
                    )
                }
            }
        }
    }

    fun refreshModels() {
        val state = _uiState.value
        val stored = apiKeyVault.loadKey(state.activeProvider, state.activeKeySlot)
        if (stored.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    keyStatus = KeyStatus.Missing,
                    keyFeedbackMessage = "Masukkan & simpan API key terlebih dahulu.",
                    isKeyFeedbackError = true,
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingModels = true, keyFeedbackMessage = null) }
            verifyAndLoadModelsInternal(
                provider = state.activeProvider,
                slot = state.activeKeySlot,
                baseUrl = state.activeConfig.baseUrl,
                apiKey = stored,
                saveOnSuccess = false,
                preferredModelId = state.activeConfig.selectedModelId,
            )
        }
    }

    private suspend fun verifyAndLoadModelsInternal(
        provider: AiProvider,
        slot: KeySlot,
        baseUrl: String,
        apiKey: String,
        saveOnSuccess: Boolean,
        preferredModelId: String?,
    ) {
        val result = aiGateway.fetchModels(provider, apiKey, baseUrl)
        result.onSuccess { models ->
            val chosenModel = models.firstOrNull { it.id == preferredModelId }?.id
                ?: models.firstOrNull { it.isFreeTier }?.id
                ?: models.first().id

            if (saveOnSuccess) {
                apiKeyVault.saveKey(apiKey, isVerified = true, provider = provider, slot = slot)
            } else if (apiKeyVault.hasKey(provider, slot)) {
                apiKeyVault.setVerified(true, provider = provider, slot = slot)
            }

            val currentCfg = _uiState.value.providerConfigs[provider] ?: ProviderConfig(provider)
            val updatedCfg = currentCfg.copy(
                baseUrl = baseUrl,
                activeKeySlot = slot,
                selectedModelId = chosenModel,
            )
            appPreferences.saveProviderConfig(updatedCfg)
            refreshSlotSummaries()

            val masked = ApiKeyVault.maskKey(apiKey)
            val freeCount = models.count { it.isFreeTier }
            _uiState.update {
                it.copy(
                    keyInputDraft = "",
                    providerConfigs = it.providerConfigs + (provider to updatedCfg),
                    availableModels = models,
                    isLoadingModels = false,
                    keyStatus = KeyStatus.Verified(masked, models.size),
                    keyFeedbackMessage = "Key valid! ${models.size} model dimuat ($freeCount gratis/ringan).",
                    isKeyFeedbackError = false,
                    analysisError = null,
                    showLimitRecoveryActions = false,
                )
            }
        }.onFailure { err ->
            val message = (err as? ClipperError)?.userMessage ?: err.message ?: "Gagal memeriksa API key."
            if (!saveOnSuccess && err is ClipperError.InvalidApiKey) {
                apiKeyVault.setVerified(false, provider = provider, slot = slot)
            }
            refreshSlotSummaries()
            _uiState.update {
                it.copy(
                    isLoadingModels = false,
                    keyStatus = KeyStatus.Invalid(message),
                    keyFeedbackMessage = message,
                    isKeyFeedbackError = true,
                    showLimitRecoveryActions = err is ClipperError.RateLimitRpd || err is ClipperError.RateLimitRpm,
                )
            }
        }
    }

    fun selectModel(modelId: String) {
        viewModelScope.launch {
            val state = _uiState.value
            val updated = state.activeConfig.copy(
                selectedModelId = modelId,
                customModelId = "",
            )
            appPreferences.saveProviderConfig(updated)
            _uiState.update {
                it.copy(
                    providerConfigs = it.providerConfigs + (state.activeProvider to updated),
                    customModelDraft = "",
                    snackbarMessage = "Model diubah ke $modelId",
                )
            }
        }
    }

    fun updateCustomModelDraft(value: String) {
        _uiState.update { it.copy(customModelDraft = value) }
    }

    fun applyCustomModelId() {
        viewModelScope.launch {
            val state = _uiState.value
            val custom = state.customModelDraft.trim()
            val updated = state.activeConfig.copy(customModelId = custom)
            appPreferences.saveProviderConfig(updated)
            _uiState.update {
                it.copy(
                    providerConfigs = it.providerConfigs + (state.activeProvider to updated),
                    snackbarMessage = if (custom.isEmpty()) "Custom Model ID dikosongkan."
                    else "Custom Model aktif: $custom",
                )
            }
        }
    }

    fun toggleFreeModelsOnly(enabled: Boolean) {
        viewModelScope.launch {
            val state = _uiState.value
            val updated = state.activeConfig.copy(freeModelsOnly = enabled)
            appPreferences.saveProviderConfig(updated)
            _uiState.update {
                it.copy(providerConfigs = it.providerConfigs + (state.activeProvider to updated))
            }
        }
    }

    fun updateDailyLimit(limit: Int) {
        viewModelScope.launch {
            val state = _uiState.value
            val safe = limit.coerceIn(5, 5000)
            val updated = state.activeConfig.copy(dailyLimit = safe)
            appPreferences.saveProviderConfig(updated)
            _uiState.update {
                it.copy(providerConfigs = it.providerConfigs + (state.activeProvider to updated))
            }
            observeQuotaFor(state.activeProvider, safe)
        }
    }

    fun updateCooldownSeconds(seconds: Int) {
        viewModelScope.launch {
            val state = _uiState.value
            val safe = seconds.coerceIn(1, 120)
            val updated = state.activeConfig.copy(cooldownSeconds = safe)
            appPreferences.saveProviderConfig(updated)
            _uiState.update {
                it.copy(providerConfigs = it.providerConfigs + (state.activeProvider to updated))
            }
        }
    }

    fun resetTodayQuota() {
        viewModelScope.launch {
            val state = _uiState.value
            quotaGuard.resetToday(state.activeProvider, state.activeConfig.dailyLimit)
            _uiState.update {
                it.copy(
                    showLimitRecoveryActions = false,
                    analysisError = null,
                    snackbarMessage = "Counter harian ${state.activeProvider.shortName} direset ke 0.",
                )
            }
        }
    }

    fun clearResponseCache() {
        viewModelScope.launch {
            cacheRepository.clearAll()
            _uiState.update { it.copy(snackbarMessage = "Cache respons AI dibersihkan.") }
        }
    }

    fun clearLimitEvents() {
        viewModelScope.launch {
            limitEventRepository.clearAll()
            _uiState.update { it.copy(snackbarMessage = "Riwayat limit dibersihkan.") }
        }
    }

    fun deleteStoredKey() {
        viewModelScope.launch {
            val state = _uiState.value
            apiKeyVault.clearKey(state.activeProvider, state.activeKeySlot)
            val updated = state.activeConfig.copy(selectedModelId = null, customModelId = "")
            appPreferences.saveProviderConfig(updated)
            refreshSlotSummaries()
            _uiState.update {
                it.copy(
                    keyInputDraft = "",
                    customModelDraft = "",
                    providerConfigs = it.providerConfigs + (state.activeProvider to updated),
                    availableModels = emptyList(),
                    keyStatus = KeyStatus.Missing,
                    keyFeedbackMessage = "${state.activeKeySlot.label} (${state.activeProvider.shortName}) dihapus terenkripsi dari HP.",
                    isKeyFeedbackError = false,
                    snackbarMessage = "${state.activeKeySlot.label} dihapus. Tombol Cari Momen dikunci.",
                )
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            appPreferences.setThemeMode(mode)
        }
    }

    fun updateYoutubeUrl(url: String) {
        _uiState.update {
            it.copy(
                youtubeUrlInput = url,
                analysisError = null,
                showLimitRecoveryActions = false,
            )
        }
    }

    fun selectStyle(style: ClipStyle) {
        _uiState.update { it.copy(selectedStyle = style) }
    }

    fun updateTargetDuration(seconds: Int) {
        _uiState.update { it.copy(targetDurationSeconds = seconds.coerceIn(15, 60)) }
    }

    fun findMoments(bypassConfirmation: Boolean = false) {
        val state = _uiState.value
        if (!state.isSearchUnlocked) {
            _uiState.update {
                it.copy(
                    analysisError = "Verifikasi API key di tab Kunci terlebih dahulu.",
                    currentTab = AppTab.SETTINGS,
                )
            }
            return
        }

        if (!YouTubeUrlParser.isValidYouTubeUrl(state.youtubeUrlInput.trim())) {
            _uiState.update {
                it.copy(analysisError = ClipperError.InvalidYoutubeUrl().userMessage)
            }
            return
        }

        if (state.quotaStatus.isLocked) {
            _uiState.update {
                it.copy(
                    analysisError = ClipperError.DailyGuardLocked(
                        "Kuota harian ${state.activeProvider.shortName} sudah 100% (${state.quotaStatus.usedToday}/${state.quotaStatus.safeLimit}). Reset counter atau pindah provider gratis."
                    ).userMessage,
                    showLimitRecoveryActions = true,
                )
            }
            return
        }

        if (!bypassConfirmation && state.quotaStatus.needsConfirmation) {
            _uiState.update { it.copy(showHardWarningDialog = true) }
            return
        }

        executeFindMoments(bypassCache = false)
    }

    fun dismissHardWarningDialog() {
        _uiState.update { it.copy(showHardWarningDialog = false) }
    }

    fun confirmHardWarningAndSend() {
        _uiState.update { it.copy(showHardWarningDialog = false) }
        executeFindMoments(bypassCache = false)
    }

    private fun executeFindMoments(bypassCache: Boolean) {
        val state = _uiState.value
        val config = state.activeConfig
        val apiKey = apiKeyVault.loadKey(config.provider, config.activeKeySlot)
        if (apiKey.isNullOrBlank()) {
            refreshSlotSummaries()
            _uiState.update {
                it.copy(
                    keyStatus = KeyStatus.Missing,
                    analysisError = ClipperError.InvalidApiKey().userMessage,
                )
            }
            return
        }

        val canonicalUrl = YouTubeUrlParser.normalizeToWatchUrl(state.youtubeUrlInput.trim())
        val videoId = YouTubeUrlParser.extractVideoId(state.youtubeUrlInput.trim())
        if (canonicalUrl == null || videoId == null) {
            _uiState.update {
                it.copy(analysisError = ClipperError.InvalidYoutubeUrl().userMessage)
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAnalyzing = true,
                    analysisError = null,
                    showLimitRecoveryActions = false,
                    retryStatusMessage = null,
                )
            }

            val result = aiGateway.analyzeVideoMoments(
                config = config,
                apiKey = apiKey,
                youtubeUrl = canonicalUrl,
                style = state.selectedStyle,
                durationSeconds = state.targetDurationSeconds,
                bypassCache = bypassCache,
                onRetryStatus = { msg ->
                    _uiState.update { it.copy(retryStatusMessage = msg) }
                },
            )

            result.onSuccess { outcome ->
                val analysis = ClipAnalysisResult(
                    youtubeUrl = canonicalUrl,
                    videoId = videoId,
                    style = state.selectedStyle,
                    targetDurationSeconds = state.targetDurationSeconds,
                    modelId = outcome.modelId,
                    moments = outcome.moments,
                    provider = outcome.provider,
                    keySlot = outcome.keySlot,
                    fromCache = outcome.fromCache,
                )
                val savedId = runCatching { historyRepository.save(analysis) }.getOrDefault(0L)
                val note = when {
                    outcome.fromCache -> "Dimuat dari cache lokal (hemat kuota!)."
                    outcome.retryCount > 0 -> "Ditemukan ${outcome.moments.size} momen (setelah ${outcome.retryCount}x retry RPM)."
                    else -> "Ditemukan ${outcome.moments.size} momen (${outcome.optimizedPromptChars} karakter prompt)."
                }
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        retryStatusMessage = null,
                        currentResult = analysis.copy(id = savedId),
                        analysisError = null,
                        showLimitRecoveryActions = false,
                        snackbarMessage = note,
                    )
                }
            }.onFailure { err ->
                val message = (err as? ClipperError)?.userMessage ?: err.message ?: "Gagal menganalisis video."
                val isLimitError = err is ClipperError.RateLimitRpd ||
                    err is ClipperError.RateLimitRpm ||
                    err is ClipperError.DailyGuardLocked ||
                    err is ClipperError.QuotaExceeded

                if (err is ClipperError.InvalidApiKey) {
                    apiKeyVault.setVerified(false, config.provider, config.activeKeySlot)
                    refreshSlotSummaries()
                    _uiState.update {
                        it.copy(
                            isAnalyzing = false,
                            retryStatusMessage = null,
                            keyStatus = KeyStatus.Invalid(message),
                            analysisError = message,
                            showLimitRecoveryActions = false,
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isAnalyzing = false,
                            retryStatusMessage = null,
                            analysisError = message,
                            showLimitRecoveryActions = isLimitError,
                        )
                    }
                }
            }
        }
    }

    fun openMomentInStudio(moment: ClipMoment) {
        val currentMeta = _uiState.value.selectedVideoMeta
        val maxDur = currentMeta?.durationSeconds?.toFloat()
        val start = moment.startSeconds.toFloat().let { s ->
            if (maxDur != null) s.coerceIn(0f, (maxDur - 1f).coerceAtLeast(0f)) else s.coerceAtLeast(0f)
        }
        val end = moment.endSeconds.toFloat().let { e ->
            if (maxDur != null) e.coerceIn((start + 1f).coerceAtMost(maxDur), maxDur) else e.coerceAtLeast(start + 1f)
        }
        _uiState.update {
            it.copy(
                activeMoment = moment,
                trimStartSec = start,
                trimEndSec = end,
                exportState = ExportState.Idle,
                currentTab = AppTab.STUDIO,
            )
        }
    }

    fun openHistoryItem(item: ClipAnalysisResult) {
        _uiState.update {
            it.copy(
                youtubeUrlInput = item.youtubeUrl,
                selectedStyle = item.style,
                targetDurationSeconds = item.targetDurationSeconds,
                currentResult = item,
                analysisError = null,
                currentTab = AppTab.DISCOVER,
            )
        }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch { historyRepository.delete(id) }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            historyRepository.clearAll()
            _uiState.update { it.copy(snackbarMessage = "Semua riwayat telah dihapus.") }
        }
    }

    fun onLocalVideoSelected(uri: Uri) {
        viewModelScope.launch {
            val meta = videoClipExporter.readVideoMeta(uri)
            val maxSec = meta?.durationSeconds?.toFloat() ?: 60f
            val active = _uiState.value.activeMoment

            val start = if (active != null) {
                active.startSeconds.toFloat().coerceIn(0f, (maxSec - 1f).coerceAtLeast(0f))
            } else {
                0f
            }
            val end = if (active != null) {
                active.endSeconds.toFloat().coerceIn((start + 1f).coerceAtMost(maxSec), maxSec)
            } else {
                minOf(maxSec, 30f).coerceAtLeast(1f)
            }

            _uiState.update {
                it.copy(
                    selectedVideoUri = uri,
                    selectedVideoMeta = meta,
                    trimStartSec = start,
                    trimEndSec = end,
                    exportState = ExportState.Idle,
                )
            }
        }
    }

    fun updateTrimRange(startSec: Float, endSec: Float) {
        val maxSec = _uiState.value.selectedVideoMeta?.durationSeconds?.toFloat() ?: 3600f
        val safeStart = startSec.coerceIn(0f, (maxSec - 1f).coerceAtLeast(0f))
        val safeEnd = endSec.coerceIn((safeStart + 1f).coerceAtMost(maxSec), maxSec)
        _uiState.update {
            it.copy(
                trimStartSec = safeStart,
                trimEndSec = safeEnd,
                exportState = if (it.exportState is ExportState.Error) ExportState.Idle else it.exportState,
            )
        }
    }

    fun clearActiveMoment() {
        _uiState.update { it.copy(activeMoment = null) }
    }

    fun exportClipToGallery() {
        val state = _uiState.value
        val uri = state.selectedVideoUri
        if (uri == null) {
            _uiState.update {
                it.copy(exportState = ExportState.Error("Pilih file video dari HP terlebih dahulu."))
            }
            return
        }

        val startMs = (state.trimStartSec * 1000f).toLong().coerceAtLeast(0L)
        val endMs = (state.trimEndSec * 1000f).toLong().coerceAtLeast(startMs + 1000L)

        exportJob?.cancel()
        exportJob = viewModelScope.launch {
            _uiState.update { it.copy(exportState = ExportState.Exporting(0)) }
            try {
                val galleryUri = videoClipExporter.exportVerticalClip(
                    sourceUri = uri,
                    startMs = startMs,
                    endMs = endMs,
                    onProgress = { pct ->
                        _uiState.update { it.copy(exportState = ExportState.Exporting(pct)) }
                    },
                )
                _uiState.update {
                    it.copy(
                        exportState = ExportState.Success(galleryUri),
                        snackbarMessage = "Klip 9:16 berhasil disimpan ke Galeri!",
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                _uiState.update { it.copy(exportState = ExportState.Idle) }
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        exportState = ExportState.Error(
                            e.message ?: "Gagal memotong dan menyimpan video ke Galeri."
                        )
                    )
                }
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
        _uiState.update { it.copy(exportState = ExportState.Idle) }
    }

    fun showSnackbar(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun consumeSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ClipperViewModel(
                apiKeyVault = container.apiKeyVault,
                appPreferences = container.appPreferences,
                aiGateway = container.aiGateway,
                rateLimiter = container.rateLimiter,
                quotaGuard = container.quotaGuard,
                cacheRepository = container.cacheRepository,
                limitEventRepository = container.limitEventRepository,
                historyRepository = container.historyRepository,
                videoClipExporter = container.videoClipExporter,
            ) as T
        }
    }
}
