package com.example.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.local.HistoryRepository
import com.example.data.media.LocalVideoMeta
import com.example.data.media.VideoClipExporter
import com.example.data.model.ClipAnalysisResult
import com.example.data.model.ClipMoment
import com.example.data.model.ClipStyle
import com.example.data.model.ClipperError
import com.example.data.model.GeminiModelInfo
import com.example.data.network.GeminiRestClient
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
    val keyStatus: KeyStatus = KeyStatus.Missing,
    val keyInputDraft: String = "",
    val hasStoredKey: Boolean = false,
    val maskedKeyPreview: String? = null,
    val availableModels: List<GeminiModelInfo> = emptyList(),
    val selectedModelId: String? = null,
    val isLoadingModels: Boolean = false,
    val keyFeedbackMessage: String? = null,
    val isKeyFeedbackError: Boolean = false,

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
    val isSearchUnlocked: Boolean
        get() = keyStatus is KeyStatus.Verified && !selectedModelId.isNullOrBlank()
}

class ClipperViewModel(
    private val apiKeyVault: ApiKeyVault,
    private val appPreferences: AppPreferences,
    private val geminiClient: GeminiRestClient,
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

    private var exportJob: Job? = null

    init {
        restoreStoredKeyAndModels()
    }

    private fun restoreStoredKeyAndModels() {
        viewModelScope.launch {
            val savedModel = appPreferences.selectedModelId.first()
            val hasKey = apiKeyVault.hasKey()
            val masked = apiKeyVault.getMaskedPreview()
            if (!hasKey) {
                _uiState.update {
                    it.copy(
                        hasStoredKey = false,
                        maskedKeyPreview = null,
                        keyStatus = KeyStatus.Missing,
                        selectedModelId = null,
                    )
                }
                return@launch
            }

            val decrypted = apiKeyVault.loadKey()
            if (decrypted.isNullOrBlank()) {
                _uiState.update {
                    it.copy(
                        hasStoredKey = false,
                        maskedKeyPreview = null,
                        keyStatus = KeyStatus.Invalid("Kunci tersimpan tidak dapat dibaca. Masukkan kembali API key kamu."),
                    )
                }
                return@launch
            }

            _uiState.update {
                it.copy(
                    hasStoredKey = true,
                    maskedKeyPreview = masked,
                    selectedModelId = savedModel,
                    keyStatus = KeyStatus.Verifying,
                    isLoadingModels = true,
                )
            }
            verifyAndLoadModelsInternal(decrypted, saveOnSuccess = false, preferredModelId = savedModel)
        }
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(currentTab = tab) }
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

    fun verifyAndSaveKey() {
        val candidate = _uiState.value.keyInputDraft.trim()
            .ifEmpty { apiKeyVault.loadKey().orEmpty() }
            .trim()

        if (candidate.isEmpty()) {
            _uiState.update {
                it.copy(
                    keyStatus = KeyStatus.Invalid("Masukkan API key Gemini terlebih dahulu."),
                    keyFeedbackMessage = "API key belum diisi.",
                    isKeyFeedbackError = true,
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    keyStatus = KeyStatus.Verifying,
                    isLoadingModels = true,
                    keyFeedbackMessage = null,
                    isKeyFeedbackError = false,
                )
            }
            verifyAndLoadModelsInternal(
                apiKey = candidate,
                saveOnSuccess = true,
                preferredModelId = _uiState.value.selectedModelId,
            )
        }
    }

    fun refreshModels() {
        val stored = apiKeyVault.loadKey()
        if (stored.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    keyStatus = KeyStatus.Missing,
                    hasStoredKey = false,
                    keyFeedbackMessage = "Masukkan & simpan API key terlebih dahulu.",
                    isKeyFeedbackError = true,
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingModels = true, keyFeedbackMessage = null) }
            verifyAndLoadModelsInternal(
                apiKey = stored,
                saveOnSuccess = false,
                preferredModelId = _uiState.value.selectedModelId,
            )
        }
    }

    private suspend fun verifyAndLoadModelsInternal(
        apiKey: String,
        saveOnSuccess: Boolean,
        preferredModelId: String?,
    ) {
        val result = geminiClient.fetchAvailableModels(apiKey)
        result.onSuccess { models ->
            val chosenModel = models.firstOrNull { it.id == preferredModelId }?.id
                ?: models.firstOrNull { it.recommendedForVideo }?.id
                ?: models.first().id

            if (saveOnSuccess) {
                apiKeyVault.saveKey(apiKey, isVerified = true)
            } else if (apiKeyVault.hasKey()) {
                apiKeyVault.setVerified(true)
            }
            appPreferences.setSelectedModelId(chosenModel)

            val masked = ApiKeyVault.maskKey(apiKey)
            _uiState.update {
                it.copy(
                    keyInputDraft = "",
                    hasStoredKey = true,
                    maskedKeyPreview = masked,
                    availableModels = models,
                    selectedModelId = chosenModel,
                    isLoadingModels = false,
                    keyStatus = KeyStatus.Verified(masked, models.size),
                    keyFeedbackMessage = "Key valid! ${models.size} model berhasil dimuat langsung dari API.",
                    isKeyFeedbackError = false,
                    analysisError = null,
                )
            }
        }.onFailure { err ->
            val message = when (err) {
                is ClipperError -> err.userMessage
                else -> err.message ?: "Gagal memeriksa API key."
            }
            if (!saveOnSuccess && err is ClipperError.InvalidApiKey) {
                apiKeyVault.setVerified(false)
            }
            _uiState.update {
                it.copy(
                    isLoadingModels = false,
                    keyStatus = if (err is ClipperError.NetworkDisconnected && it.hasStoredKey && !it.selectedModelId.isNullOrBlank()) {
                        KeyStatus.Invalid(message)
                    } else {
                        KeyStatus.Invalid(message)
                    },
                    keyFeedbackMessage = message,
                    isKeyFeedbackError = true,
                )
            }
        }
    }

    fun selectModel(modelId: String) {
        viewModelScope.launch {
            appPreferences.setSelectedModelId(modelId)
            _uiState.update {
                it.copy(
                    selectedModelId = modelId,
                    snackbarMessage = "Model diubah ke $modelId",
                )
            }
        }
    }

    fun deleteStoredKey() {
        viewModelScope.launch {
            apiKeyVault.clearKey()
            appPreferences.setSelectedModelId(null)
            _uiState.update {
                it.copy(
                    keyInputDraft = "",
                    hasStoredKey = false,
                    maskedKeyPreview = null,
                    availableModels = emptyList(),
                    selectedModelId = null,
                    keyStatus = KeyStatus.Missing,
                    keyFeedbackMessage = "API key terenkripsi telah dihapus dari perangkat.",
                    isKeyFeedbackError = false,
                    snackbarMessage = "API key dihapus. Tombol Cari Momen dikunci.",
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
            )
        }
    }

    fun selectStyle(style: ClipStyle) {
        _uiState.update { it.copy(selectedStyle = style) }
    }

    fun updateTargetDuration(seconds: Int) {
        _uiState.update { it.copy(targetDurationSeconds = seconds.coerceIn(15, 60)) }
    }

    fun findMoments() {
        val state = _uiState.value
        if (!state.isSearchUnlocked) {
            _uiState.update {
                it.copy(
                    analysisError = "Verifikasi API key Gemini di tab Kunci terlebih dahulu.",
                    currentTab = AppTab.SETTINGS,
                )
            }
            return
        }

        val rawUrl = state.youtubeUrlInput.trim()
        val videoId = YouTubeUrlParser.extractVideoId(rawUrl)
        val canonicalUrl = YouTubeUrlParser.normalizeToWatchUrl(rawUrl)
        if (videoId == null || canonicalUrl == null) {
            _uiState.update {
                it.copy(analysisError = ClipperError.InvalidYoutubeUrl().userMessage)
            }
            return
        }

        val apiKey = apiKeyVault.loadKey()
        if (apiKey.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    keyStatus = KeyStatus.Missing,
                    hasStoredKey = false,
                    analysisError = ClipperError.InvalidApiKey().userMessage,
                )
            }
            return
        }

        val modelId = state.selectedModelId ?: return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAnalyzing = true,
                    analysisError = null,
                )
            }

            val result = geminiClient.analyzeYouTubeVideo(
                apiKey = apiKey,
                modelId = modelId,
                youtubeUrl = canonicalUrl,
                style = state.selectedStyle,
                durationSeconds = state.targetDurationSeconds,
            )

            result.onSuccess { moments ->
                val sorted = moments.sortedWith(
                    compareByDescending<ClipMoment> { it.skor }.thenBy { it.startSeconds }
                )
                val analysis = ClipAnalysisResult(
                    youtubeUrl = canonicalUrl,
                    videoId = videoId,
                    style = state.selectedStyle,
                    targetDurationSeconds = state.targetDurationSeconds,
                    modelId = modelId,
                    moments = sorted,
                )
                val savedId = runCatching { historyRepository.save(analysis) }.getOrDefault(0L)
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        currentResult = analysis.copy(id = savedId),
                        analysisError = null,
                        snackbarMessage = "Ditemukan ${sorted.size} momen terbaik!",
                    )
                }
            }.onFailure { err ->
                val message = when (err) {
                    is ClipperError -> err.userMessage
                    else -> err.message ?: "Gagal menganalisis video."
                }
                if (err is ClipperError.InvalidApiKey) {
                    apiKeyVault.setVerified(false)
                    _uiState.update {
                        it.copy(
                            isAnalyzing = false,
                            keyStatus = KeyStatus.Invalid(message),
                            analysisError = message,
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isAnalyzing = false,
                            analysisError = message,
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
        viewModelScope.launch {
            historyRepository.delete(id)
        }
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
                geminiClient = container.geminiClient,
                historyRepository = container.historyRepository,
                videoClipExporter = container.videoClipExporter,
            ) as T
        }
    }
}
