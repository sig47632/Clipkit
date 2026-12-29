package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SettingsBrightness
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.AiProvider
import com.example.data.model.GeminiModelInfo
import com.example.data.model.KeySlot
import com.example.data.model.LimitEvent
import com.example.ui.components.KeyStatusBadge
import com.example.ui.components.LimitDiagnosticsCard
import com.example.ui.components.QuotaAndCacheSettingsCard
import com.example.ui.theme.BrandDeepPurple
import com.example.ui.theme.BrandGoldYellow
import com.example.ui.theme.BrandSuccessGreen
import com.example.ui.theme.ThemeMode
import com.example.viewmodel.ClipperUiState
import com.example.viewmodel.KeyStatus

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    uiState: ClipperUiState,
    themeMode: ThemeMode,
    limitEvents: List<LimitEvent>,
    onSelectProvider: (AiProvider) -> Unit,
    onSelectKeySlot: (KeySlot) -> Unit,
    onKeyDraftChange: (String) -> Unit,
    onVerifySaveKey: () -> Unit,
    onTestConnection: () -> Unit,
    onRefreshModels: () -> Unit,
    onDeleteKey: () -> Unit,
    onSelectModel: (String) -> Unit,
    onCustomModelDraftChange: (String) -> Unit,
    onApplyCustomModel: () -> Unit,
    onToggleFreeModelsOnly: (Boolean) -> Unit,
    onBaseUrlDraftChange: (String) -> Unit,
    onSaveBaseUrl: () -> Unit,
    onDailyLimitChange: (Int) -> Unit,
    onCooldownChange: (Int) -> Unit,
    onResetQuota: () -> Unit,
    onClearCache: () -> Unit,
    onClearLimitEvents: () -> Unit,
    onSelectTheme: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showKeyPlain by rememberSaveable { mutableStateOf(false) }
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Hapus ${uiState.activeKeySlot.label}?") },
            text = {
                Text("${uiState.activeKeySlot.label} untuk ${uiState.activeProvider.displayName} akan dihapus permanen dari penyimpanan terenkripsi di HP.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteDialog = false
                        onDeleteKey()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.testTag("confirm_delete_key_button"),
                ) {
                    Text(stringResource(R.string.btn_confirm_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            },
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("settings_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                KeyStatusBadge(keyStatus = uiState.keyStatus)
            }
        }

        // Quick Provider Free Tier Switcher
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Provider AI & Preset Gratis",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        )
                        Surface(
                            color = BrandGoldYellow,
                            shape = RoundedCornerShape(50.dp),
                        ) {
                            Text(
                                text = "Free Tier",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = BrandDeepPurple,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AiProvider.entries.forEach { provider ->
                            val selected = uiState.activeProvider == provider
                            val savedCount = uiState.slotSummaries.count { it.provider == provider && it.hasKey }
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectProvider(provider) },
                                label = {
                                    Text(
                                        text = if (savedCount > 0) "${provider.displayName} ($savedCount)" else provider.displayName,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    selectedBorderColor = BrandGoldYellow,
                                    selectedBorderWidth = 1.5.dp,
                                ),
                                modifier = Modifier.testTag("provider_chip_${provider.id}"),
                            )
                        }
                    }

                    Text(
                        text = uiState.activeProvider.tierNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Encrypted Multi-Key Slot Card (Key Utama & Key Cadangan)
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Slot API Key (${uiState.activeProvider.displayName})",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            )
                            Text(
                                text = "Terenkripsi Android Keystore (AES-256-GCM)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    // Primary vs Backup slot switcher
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        KeySlot.entries.forEach { slot ->
                            val selected = uiState.activeKeySlot == slot
                            val summary = uiState.slotSummaries.firstOrNull {
                                it.provider == uiState.activeProvider && it.slot == slot
                            }
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(58.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onSelectKeySlot(slot) }
                                    .testTag("key_slot_${slot.id}"),
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) BrandGoldYellow else MaterialTheme.colorScheme.outlineVariant,
                                ),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text(
                                        text = slot.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = summary?.maskedPreview ?: "Belum diisi",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (summary?.hasKey == true) BrandSuccessGreen
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = uiState.keyInputDraft,
                        onValueChange = onKeyDraftChange,
                        label = { Text("${uiState.activeKeySlot.label} — ${uiState.activeProvider.shortName}") },
                        placeholder = { Text(uiState.activeProvider.keyPlaceholder) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        },
                        trailingIcon = {
                            IconButton(onClick = { showKeyPlain = !showKeyPlain }) {
                                Icon(
                                    imageVector = if (showKeyPlain) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = stringResource(R.string.cd_toggle_key_visibility),
                                )
                            }
                        },
                        visualTransformation = if (showKeyPlain) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("api_key_input"),
                    )

                    if (uiState.keyFeedbackMessage != null) {
                        Surface(
                            color = if (uiState.isKeyFeedbackError) MaterialTheme.colorScheme.errorContainer
                            else MaterialTheme.colorScheme.secondaryContainer,
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = if (uiState.isKeyFeedbackError) Icons.Rounded.Info else Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = if (uiState.isKeyFeedbackError) MaterialTheme.colorScheme.onErrorContainer
                                    else BrandSuccessGreen,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = uiState.keyFeedbackMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (uiState.isKeyFeedbackError) MaterialTheme.colorScheme.onErrorContainer
                                    else MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }

                    Button(
                        onClick = onVerifySaveKey,
                        enabled = uiState.keyStatus !is KeyStatus.Verifying,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("verify_save_key_button"),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        if (uiState.keyStatus is KeyStatus.Verifying) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Memeriksa API Key…")
                        } else {
                            Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Periksa & Simpan ${uiState.activeKeySlot.shortLabel}")
                        }
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onTestConnection,
                            enabled = !uiState.isTestingConnection && (uiState.hasStoredKey || uiState.keyInputDraft.isNotBlank()),
                            modifier = Modifier.testTag("test_connection_button"),
                        ) {
                            if (uiState.isTestingConnection) {
                                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Rounded.NetworkCheck, null, Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("Test Koneksi")
                        }

                        OutlinedButton(
                            onClick = onRefreshModels,
                            enabled = uiState.hasStoredKey && !uiState.isLoadingModels,
                            modifier = Modifier.testTag("refresh_models_button"),
                        ) {
                            Icon(Icons.Rounded.Refresh, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Muat Model")
                        }

                        OutlinedButton(
                            onClick = { showDeleteDialog = true },
                            enabled = uiState.hasStoredKey,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            border = BorderStroke(
                                1.dp,
                                if (uiState.hasStoredKey) MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                                else MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier.testTag("delete_key_button"),
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Hapus Key")
                        }
                    }
                }
            }
        }

        // Quota Guard, Rate Limiter, Base URL & Cache Card
        item {
            QuotaAndCacheSettingsCard(
                config = uiState.activeConfig,
                quotaStatus = uiState.quotaStatus,
                baseUrlDraft = uiState.baseUrlDraft,
                cacheEntryCount = uiState.cacheEntryCount,
                cooldownRemainingSeconds = uiState.cooldownRemainingSeconds,
                onBaseUrlChange = onBaseUrlDraftChange,
                onSaveBaseUrl = onSaveBaseUrl,
                onDailyLimitChange = onDailyLimitChange,
                onCooldownChange = onCooldownChange,
                onResetQuota = onResetQuota,
                onClearCache = onClearCache,
                modifier = Modifier.widthIn(max = 680.dp),
            )
        }

        // Model Picker + Free/Lightweight Filter + Custom Model ID
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.Memory, null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "Pilih Model AI",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        )
                    }
                    FilterChip(
                        selected = uiState.activeConfig.freeModelsOnly,
                        onClick = { onToggleFreeModelsOnly(!uiState.activeConfig.freeModelsOnly) },
                        label = { Text("Gratis / Ringan") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = BrandGoldYellow,
                            selectedLabelColor = BrandDeepPurple,
                        ),
                        modifier = Modifier.testTag("filter_free_models_chip"),
                    )
                }

                // Custom Model ID input
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = uiState.customModelDraft,
                        onValueChange = onCustomModelDraftChange,
                        label = { Text("Custom Model ID (opsional)") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("custom_model_input"),
                    )
                    Button(
                        onClick = onApplyCustomModel,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        modifier = Modifier.testTag("apply_custom_model_button"),
                    ) {
                        Text("Pakai")
                    }
                }
            }
        }

        if (uiState.isLoadingModels) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
        } else if (uiState.filteredModels.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Text(
                        text = if (uiState.availableModels.isEmpty()) {
                            "Belum ada daftar model. Verifikasi API key di atas untuk mengambil model langsung dari server ${uiState.activeProvider.displayName}."
                        } else {
                            "Tidak ada model berlabel Gratis/Ringan di filter ini. Matikan filter atau isi Custom Model ID."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        } else {
            items(
                items = uiState.filteredModels.take(35),
                key = { "${it.provider.id}_${it.id}" },
            ) { model ->
                ModelOptionRow(
                    model = model,
                    selected = model.id == uiState.selectedModelId,
                    onClick = { onSelectModel(model.id) },
                    modifier = Modifier.widthIn(max = 680.dp),
                )
            }
        }

        // Diagnostics & Limit Event History Card
        item {
            LimitDiagnosticsCard(
                events = limitEvents,
                onClearEvents = onClearLimitEvents,
                modifier = Modifier.widthIn(max = 680.dp),
            )
        }

        // Theme Mode Card
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_theme_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val options = listOf(
                            Triple(ThemeMode.SYSTEM, stringResource(R.string.theme_system), Icons.Rounded.SettingsBrightness),
                            Triple(ThemeMode.LIGHT, stringResource(R.string.theme_light), Icons.Rounded.LightMode),
                            Triple(ThemeMode.DARK, stringResource(R.string.theme_dark), Icons.Rounded.DarkMode),
                        )
                        options.forEach { (mode, label, icon) ->
                            val selected = themeMode == mode
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onSelectTheme(mode) }
                                    .testTag("theme_option_${mode.name.lowercase()}"),
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    if (selected) 1.5.dp else 1.dp,
                                    if (selected) BrandGoldYellow else MaterialTheme.colorScheme.outlineVariant,
                                ),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = if (selected) BrandGoldYellow else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary
                                        else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun ModelOptionRow(
    model: GeminiModelInfo,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag("model_item_${model.id}"),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) BrandGoldYellow else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = model.displayName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (model.isFreeTier) {
                        Surface(
                            color = BrandGoldYellow,
                            shape = RoundedCornerShape(50.dp),
                        ) {
                            Text(
                                text = "Gratis/Ringan",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = BrandDeepPurple,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                Text(
                    text = model.id,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
