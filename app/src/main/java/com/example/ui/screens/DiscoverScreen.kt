package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VerifiedUser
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.ClipMoment
import com.example.data.model.ClipStyle
import com.example.data.util.YouTubeUrlParser
import com.example.ui.components.CacheHitPill
import com.example.ui.components.CooldownCountdownPill
import com.example.ui.components.ErrorAlertBanner
import com.example.ui.components.HardWarningConfirmDialog
import com.example.ui.components.LimitRecoveryCard
import com.example.ui.components.MomentCard
import com.example.ui.components.QuotaWarningBanner
import com.example.ui.theme.BrandDeepPurple
import com.example.ui.theme.BrandGoldYellow
import com.example.viewmodel.ClipperUiState
import com.example.viewmodel.KeyStatus
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiscoverScreen(
    uiState: ClipperUiState,
    onUrlChange: (String) -> Unit,
    onStyleSelect: (ClipStyle) -> Unit,
    onDurationChange: (Int) -> Unit,
    onFindMoments: () -> Unit,
    onConfirmHardWarning: () -> Unit,
    onDismissHardWarning: () -> Unit,
    onSwitchBackupKey: () -> Unit,
    onSwitchAlternateProvider: () -> Unit,
    onOpenKeySettings: () -> Unit,
    onCutInStudio: (ClipMoment) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    if (uiState.showHardWarningDialog) {
        HardWarningConfirmDialog(
            provider = uiState.activeProvider,
            quotaStatus = uiState.quotaStatus,
            onConfirm = onConfirmHardWarning,
            onDismiss = onDismissHardWarning,
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("discover_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Brand Hero Header
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
            ) {
                HeroBannerCard(
                    providerName = uiState.activeProvider.displayName,
                    keyStatus = uiState.keyStatus,
                )
            }
        }

        // Compact Provider + Slot + Daily Quota + Cooldown strip
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(onClick = onOpenKeySettings)
                    .testTag("provider_quota_strip"),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                FlowRow(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(50.dp),
                    ) {
                        Text(
                            text = "${uiState.activeProvider.displayName} • ${uiState.activeKeySlot.shortLabel}",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(50.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Text(
                            text = "Kuota hari ini: ${uiState.quotaStatus.usedToday} / ${uiState.quotaStatus.safeLimit}",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    CooldownCountdownPill(remainingSeconds = uiState.cooldownRemainingSeconds)
                }
            }
        }

        // Proactive Quota Warning Banner (70% yellow / 90% orange / 100% red)
        item {
            QuotaWarningBanner(
                provider = uiState.activeProvider,
                quotaStatus = uiState.quotaStatus,
                onManageQuota = onOpenKeySettings,
                modifier = Modifier.widthIn(max = 680.dp),
            )
        }

        // Key Gate Banner
        if (!uiState.isSearchUnlocked) {
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp)
                        .testTag("key_locked_banner"),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    border = BorderStroke(1.5.dp, BrandGoldYellow),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(BrandDeepPurple),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = null,
                                tint = BrandGoldYellow,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "API Key ${uiState.activeProvider.shortName} belum aktif",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Text(
                                text = "Atur & verifikasi Key Utama/Cadangan di tab Kunci untuk membuka Cari Momen.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.9f),
                            )
                        }
                        Button(
                            onClick = onOpenKeySettings,
                            modifier = Modifier.testTag("open_key_tab_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BrandDeepPurple,
                                contentColor = BrandGoldYellow,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text(stringResource(R.string.btn_open_key_tab))
                        }
                    }
                }
            }
        }

        // Input Form Card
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
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // YouTube URL field
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.label_youtube_url),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        OutlinedTextField(
                            value = uiState.youtubeUrlInput,
                            onValueChange = onUrlChange,
                            placeholder = { Text(stringResource(R.string.placeholder_youtube_url)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Link,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            trailingIcon = {
                                if (uiState.youtubeUrlInput.isNotEmpty()) {
                                    IconButton(onClick = { onUrlChange("") }) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.btn_clear),
                                        )
                                    }
                                } else {
                                    IconButton(
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            val text = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                            if (text.isNotBlank()) onUrlChange(text.trim())
                                            else onShowMessage("Clipboard kosong.")
                                        },
                                        modifier = Modifier.testTag("paste_url_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentPaste,
                                            contentDescription = stringResource(R.string.btn_paste),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("youtube_url_input"),
                        )
                        if (!uiState.activeProvider.supportsNativeVideoUrl) {
                            Text(
                                text = "Info: ${uiState.activeProvider.displayName} memproses berbasis prompt/teks (tidak menonton stream video langsung seperti Gemini).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    // Style selection
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.label_clip_style),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ClipStyle.entries.forEach { style ->
                                val selected = uiState.selectedStyle == style
                                FilterChip(
                                    selected = selected,
                                    onClick = { onStyleSelect(style) },
                                    label = {
                                        Text(
                                            text = "${style.emoji} ${style.label}",
                                            style = MaterialTheme.typography.labelLarge,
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
                                    modifier = Modifier.testTag("style_chip_${style.id}"),
                                )
                            }
                        }
                    }

                    // Duration slider 15-60s
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.label_clip_duration),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(50.dp),
                            ) {
                                Text(
                                    text = "${uiState.targetDurationSeconds} detik",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }

                        Slider(
                            value = uiState.targetDurationSeconds.toFloat(),
                            onValueChange = { onDurationChange(it.roundToInt()) },
                            valueRange = 15f..60f,
                            steps = 8,
                            colors = SliderDefaults.colors(
                                thumbColor = BrandGoldYellow,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                            ),
                            modifier = Modifier.testTag("duration_slider"),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(15, 30, 45, 60).forEach { preset ->
                                val active = uiState.targetDurationSeconds == preset
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onDurationChange(preset) },
                                    color = if (active) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerLow,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (active) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant,
                                    ),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "${preset}d",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Active dynamic model indicator
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .clickable(onClick = onOpenKeySettings),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Memory,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Model:",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = uiState.selectedModelId ?: "Belum dipilih",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "Ubah",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }

                    // Primary CTA respecting key gate, 100% quota lock, and cooldown
                    val blockedByQuota = uiState.quotaStatus.isLocked
                    val blockedByCooldown = uiState.cooldownRemainingSeconds > 0
                    val buttonEnabled = uiState.isSearchUnlocked && !uiState.isAnalyzing && !blockedByQuota

                    Button(
                        onClick = onFindMoments,
                        enabled = buttonEnabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("find_moments_button"),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        when {
                            uiState.isAnalyzing -> {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.5.dp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = uiState.retryStatusMessage ?: stringResource(R.string.btn_analyzing),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            !uiState.isSearchUnlocked -> {
                                Icon(Icons.Rounded.Lock, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.btn_find_moments_locked))
                            }

                            blockedByQuota -> {
                                Icon(Icons.Rounded.Block, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Terkunci — Kuota 100% Tercapai")
                            }

                            blockedByCooldown -> {
                                Icon(Icons.Rounded.Timer, null, Modifier.size(18.dp), tint = BrandGoldYellow)
                                Spacer(Modifier.width(8.dp))
                                Text("Cari Momen (Jeda ${uiState.cooldownRemainingSeconds}d)")
                            }

                            else -> {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = BrandGoldYellow,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (uiState.quotaStatus.needsConfirmation) "Cari Momen (Kuota ≥90%)"
                                    else stringResource(R.string.btn_find_moments),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Error message
        if (uiState.analysisError != null) {
            item {
                AnimatedVisibility(visible = true) {
                    ErrorAlertBanner(
                        message = uiState.analysisError,
                        actionLabel = if (uiState.analysisError.contains("key", ignoreCase = true) ||
                            uiState.analysisError.contains("model", ignoreCase = true)
                        ) "Buka Pengaturan Kunci" else null,
                        onAction = onOpenKeySettings,
                        modifier = Modifier
                            .widthIn(max = 680.dp)
                            .testTag("analysis_error_banner"),
                    )
                }
            }
        }

        // Quick recovery actions when limited (429 / 100% quota)
        if (uiState.showLimitRecoveryActions || uiState.quotaStatus.isLocked) {
            item {
                LimitRecoveryCard(
                    provider = uiState.activeProvider,
                    hasBackupKey = uiState.hasBackupKeyForActiveProvider,
                    alternateProviderName = uiState.alternateFreeProvider?.first?.displayName,
                    onSwitchBackupKey = onSwitchBackupKey,
                    onSwitchAlternateProvider = onSwitchAlternateProvider,
                    modifier = Modifier.widthIn(max = 680.dp),
                )
            }
        }

        // Results Section or Empty State
        val result = uiState.currentResult
        if (result == null) {
            item {
                EmptyMomentsCard(modifier = Modifier.widthIn(max = 680.dp))
            }
        } else {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.results_heading),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            if (result.fromCache) {
                                CacheHitPill()
                            }
                        }
                        Text(
                            text = "${result.moments.size} momen • ${result.provider.shortName} (${result.keySlot.shortLabel}) • ${result.modelId}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = { openExternalUrl(context, result.youtubeUrl) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Rounded.PlayCircle, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Video")
                    }
                }
            }

            itemsIndexed(
                items = result.moments,
                key = { idx, m -> "${result.videoId}_${m.startSeconds}_${m.endSeconds}_$idx" },
            ) { index, moment ->
                MomentCard(
                    rank = index + 1,
                    moment = moment,
                    onCopyCaption = {
                        copyText(context, moment.copyableText())
                        onShowMessage(context.getString(R.string.toast_caption_copied))
                    },
                    onOpenAtTimestamp = {
                        val url = YouTubeUrlParser.buildTimestampUrl(result.videoId, moment.startSeconds)
                            ?: result.youtubeUrl
                        openExternalUrl(context, url)
                    },
                    onCutInStudio = { onCutInStudio(moment) },
                    modifier = Modifier.widthIn(max = 680.dp),
                )
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun HeroBannerCard(
    providerName: String,
    keyStatus: KeyStatus,
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_hero_clipper)
    } else {
        null
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(MaterialTheme.shapes.extraLarge),
    ) {
        AsyncImage(
            model = R.drawable.img_hero_clipper,
            contentDescription = stringResource(R.string.cd_hero_banner),
            placeholder = previewPainter,
            error = previewPainter,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            BrandDeepPurple.copy(alpha = 0.94f),
                            BrandDeepPurple.copy(alpha = 0.72f),
                            Color.Transparent,
                        )
                    )
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(18.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = BrandGoldYellow,
                    shape = RoundedCornerShape(50.dp),
                ) {
                    Text(
                        text = providerName.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = BrandDeepPurple,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }

                if (keyStatus is KeyStatus.Verified) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(50.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = BrandGoldYellow,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "Terenkripsi",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(0.78f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.hero_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                )
                Text(
                    text = stringResource(R.string.hero_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.88f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun EmptyMomentsCard(modifier: Modifier = Modifier) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_empty_moments)
    } else {
        null
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AsyncImage(
                model = R.drawable.img_empty_moments,
                contentDescription = stringResource(R.string.cd_empty_moments),
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth(0.68f)
                    .aspectRatio(4f / 3f)
                    .clip(MaterialTheme.shapes.medium),
            )
            Text(
                text = stringResource(R.string.empty_moments_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.empty_moments_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private fun copyText(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("ClipperKit Caption", text))
}

private fun openExternalUrl(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
    runCatching { context.startActivity(intent) }
}
