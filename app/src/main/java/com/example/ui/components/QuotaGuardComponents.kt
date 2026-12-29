package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.AiProvider
import com.example.data.model.LimitWarningLevel
import com.example.data.model.QuotaStatus
import com.example.ui.theme.WarningHardBgDark
import com.example.ui.theme.WarningHardBgLight
import com.example.ui.theme.WarningHardBorder
import com.example.ui.theme.WarningHardTextDark
import com.example.ui.theme.WarningHardTextLight
import com.example.ui.theme.WarningInfoBgDark
import com.example.ui.theme.WarningInfoBgLight
import com.example.ui.theme.WarningInfoBorder
import com.example.ui.theme.WarningInfoTextDark
import com.example.ui.theme.WarningInfoTextLight

@Composable
fun QuotaWarningBanner(
    provider: AiProvider,
    quotaStatus: QuotaStatus,
    onManageQuota: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val level = quotaStatus.warningLevel
    if (level == LimitWarningLevel.NORMAL) return

    val dark = isSystemInDarkTheme()
    val (bg, fg, border, icon, title, subtitle) = when (level) {
        LimitWarningLevel.INFO_70 -> Sextuple(
            if (dark) WarningInfoBgDark else WarningInfoBgLight,
            if (dark) WarningInfoTextDark else WarningInfoTextLight,
            WarningInfoBorder,
            Icons.Rounded.WarningAmber,
            "Peringatan Kuota ${quotaStatus.percent}% (Info)",
            "Pemakaian ${provider.shortName} hari ini ${quotaStatus.usedToday}/${quotaStatus.safeLimit}. Hemat request dengan cache & jeda.",
        )

        LimitWarningLevel.HARD_90 -> Sextuple(
            if (dark) WarningHardBgDark else WarningHardBgLight,
            if (dark) WarningHardTextDark else WarningHardTextLight,
            WarningHardBorder,
            Icons.Rounded.WarningAmber,
            "Peringatan Keras ${quotaStatus.percent}%!",
            "Kuota ${provider.shortName} hampir habis (${quotaStatus.usedToday}/${quotaStatus.safeLimit}). Konfirmasi akan diminta sebelum kirim.",
        )

        LimitWarningLevel.LOCKED_100 -> Sextuple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            MaterialTheme.colorScheme.error,
            Icons.Rounded.Block,
            "Kuota Harian Terkunci (${quotaStatus.percent}%)",
            "Batas aman ${provider.shortName} tercapai (${quotaStatus.usedToday}/${quotaStatus.safeLimit}). Pindah ke key cadangan/provider gratis atau reset counter.",
        )

        LimitWarningLevel.NORMAL -> return
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("quota_warning_banner_${level.name.lowercase()}"),
        shape = MaterialTheme.shapes.medium,
        color = bg,
        border = BorderStroke(1.5.dp, border),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = border,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = fg,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = fg.copy(alpha = 0.92f),
                    )
                }
            }

            LinearProgressIndicator(
                progress = { quotaStatus.ratio.coerceIn(0f, 1f) },
                color = border,
                trackColor = fg.copy(alpha = 0.15f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(50.dp)),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Kuota hari ini: ${quotaStatus.usedToday} / ${quotaStatus.safeLimit}",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = fg,
                )
                TextButton(
                    onClick = onManageQuota,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "Atur Limit",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = fg,
                    )
                }
            }
        }
    }
}

@Composable
fun CooldownCountdownPill(
    remainingSeconds: Int,
    modifier: Modifier = Modifier,
) {
    if (remainingSeconds <= 0) return
    val dark = isSystemInDarkTheme()
    Surface(
        modifier = modifier.testTag("cooldown_countdown_pill"),
        color = if (dark) WarningInfoBgDark else WarningInfoBgLight,
        shape = RoundedCornerShape(50.dp),
        border = BorderStroke(1.dp, WarningInfoBorder),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Timer,
                contentDescription = null,
                tint = WarningInfoBorder,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = "Jeda rate limit: ${remainingSeconds}d lagi",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = if (dark) WarningInfoTextDark else WarningInfoTextLight,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LimitRecoveryCard(
    provider: AiProvider,
    hasBackupKey: Boolean,
    alternateProviderName: String?,
    onSwitchBackupKey: () -> Unit,
    onSwitchAlternateProvider: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("limit_recovery_card"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer,
        border = BorderStroke(1.5.dp, WarningHardBorder),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Aksi Cepat Saat Limit",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onSwitchBackupKey,
                    modifier = Modifier.testTag("switch_backup_key_button"),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Icon(Icons.Rounded.VpnKey, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (hasBackupKey) "Gunakan Key Cadangan" else "Isi Key Cadangan",
                    )
                }

                OutlinedButton(
                    onClick = onSwitchAlternateProvider,
                    modifier = Modifier.testTag("switch_alternate_provider_button"),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = alternateProviderName?.let { "Pindah ke $it" } ?: "Pindah Provider Gratis Lain",
                    )
                }
            }
        }
    }
}

@Composable
fun CacheHitPill(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        shape = RoundedCornerShape(50.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Cached,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = "Cache Lokal",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
    }
}

@Composable
fun HardWarningConfirmDialog(
    provider: AiProvider,
    quotaStatus: QuotaStatus,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = WarningHardBorder,
            )
        },
        title = { Text("Kuota Harian Hampir Habis (${quotaStatus.percent}%)") },
        text = {
            Text(
                "Pemakaian ${provider.displayName} hari ini sudah ${quotaStatus.usedToday} / ${quotaStatus.safeLimit}. " +
                    "Tetap kirim permintaan ini? Jika terkena 429 RPD, kamu bisa beralih ke Key Cadangan atau provider gratis lain."
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = WarningHardBorder),
                modifier = Modifier.testTag("confirm_hard_warning_send"),
            ) {
                Text("Tetap Kirim")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        },
    )
}

private data class Sextuple<A, B, C, D, E, F>(
    val a: A,
    val b: B,
    val c: C,
    val d: D,
    val e: E,
    val f: F,
)
