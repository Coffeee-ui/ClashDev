package dev.clashdev.game.ui.base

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import dev.clashdev.game.R
import dev.clashdev.game.engine.SettingsUiState
import dev.clashdev.game.engine.WelcomeBackUiState
import dev.clashdev.game.ota.OtaStatus
import dev.clashdev.game.ui.components.SmallActionPill
import dev.clashdev.game.ui.components.TactilePrimaryButton
import dev.clashdev.game.ui.components.formatDurationSec
import dev.clashdev.game.ui.theme.ClashDevColors
import dev.clashdev.game.ui.theme.ClashDevDimens
import dev.clashdev.game.ui.theme.ClashDevShapes
import dev.clashdev.game.ui.theme.ClashDevTheme

/**
 * Welcome Back summary modal (SPEC §24.2, §30.1).
 */
@Composable
fun WelcomeBackDialog(
    chiefName: String,
    summary: WelcomeBackUiState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ClashDevColors.surfaceCanvas.copy(alpha = 0.72f))
            .padding(ClashDevDimens.lg),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = ClashDevDimens.modalMaxWidth),
            shape = ClashDevShapes.modal,
            color = ClashDevColors.surfacePanel,
            border = BorderStroke(ClashDevDimens.strokeGold, ClashDevColors.borderGold),
        ) {
            Column(
                modifier = Modifier.padding(ClashDevDimens.lg),
                verticalArrangement = Arrangement.spacedBy(ClashDevDimens.md),
            ) {
                Text(
                    text = stringResource(R.string.welcome_back, chiefName),
                    style = ClashDevTheme.typography.displayTitle,
                    color = ClashDevColors.accentGold,
                )
                Text(
                    text = stringResource(
                        R.string.welcome_back_subtitle,
                        formatDurationSec(summary.dtRawSec.toInt()),
                    ),
                    style = ClashDevTheme.typography.bodyRegular,
                    color = ClashDevColors.textSecondary,
                )
                Text(
                    text = stringResource(R.string.welcome_back_resources),
                    style = ClashDevTheme.typography.sectionHeader,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.md)) {
                    Text("${stringResource(R.string.res_wood)}: +${summary.woodGained}", style = ClashDevTheme.typography.hudCounter)
                    Text("${stringResource(R.string.res_stone)}: +${summary.stoneGained}", style = ClashDevTheme.typography.hudCounter)
                    Text("${stringResource(R.string.res_food)}: +${summary.foodGained}", style = ClashDevTheme.typography.hudCounter)
                    Text("${stringResource(R.string.res_gold)}: +${summary.goldGained}", style = ClashDevTheme.typography.hudCounter)
                }
                if (summary.finishedCount > 0) {
                    Text(
                        text = stringResource(R.string.welcome_back_finished_fmt, summary.finishedCount),
                        style = ClashDevTheme.typography.bodyRegular,
                    )
                }
                if (summary.workersUpgraded > 0) {
                    Text(
                        text = stringResource(R.string.welcome_back_workers_fmt, summary.workersUpgraded),
                        style = ClashDevTheme.typography.bodyRegular,
                    )
                }
                if (summary.raidReady) {
                    Text(
                        text = stringResource(R.string.raid_ready),
                        style = ClashDevTheme.typography.sectionHeader,
                        color = ClashDevColors.accentDanger,
                    )
                }
                TactilePrimaryButton(
                    text = stringResource(R.string.btn_ok),
                    onClick = onDismiss,
                )
            }
        }
    }
}

/**
 * Settings dialog implementing all keys of SPEC §30.6.
 */
@Composable
fun SettingsDialog(
    settings: SettingsUiState,
    onSetSetting: (key: String, value: Any) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    otaStatus: OtaStatus = OtaStatus.Idle,
    onCheckUpdatesNow: () -> Unit = {},
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ClashDevColors.surfaceCanvas.copy(alpha = 0.72f))
            .padding(ClashDevDimens.lg),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = ClashDevDimens.modalMaxWidth),
            shape = ClashDevShapes.modal,
            color = ClashDevColors.surfacePanel,
            border = BorderStroke(ClashDevDimens.strokeGold, ClashDevColors.borderGold),
        ) {
            Column(
                modifier = Modifier
                    .padding(ClashDevDimens.lg)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = ClashDevTheme.typography.displayTitle,
                        color = ClashDevColors.accentGold,
                    )
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.size(ClashDevDimens.minTouchTarget),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.btn_close),
                            tint = ClashDevColors.textPrimary,
                        )
                    }
                }

                Text("${stringResource(R.string.settings_sfx)}: ${settings.sfxVolume}%", style = ClashDevTheme.typography.bodyRegular)
                Slider(
                    value = settings.sfxVolume / 100f,
                    onValueChange = { onSetSetting("sfx_volume", (it * 100).toInt().coerceIn(0, 100)) },
                    colors = SliderDefaults.colors(thumbColor = ClashDevColors.accentGold, activeTrackColor = ClashDevColors.accentPrimary),
                )

                Text("${stringResource(R.string.settings_music)}: ${settings.musicVolume}%", style = ClashDevTheme.typography.bodyRegular)
                Slider(
                    value = settings.musicVolume / 100f,
                    onValueChange = { onSetSetting("music_volume", (it * 100).toInt().coerceIn(0, 100)) },
                    colors = SliderDefaults.colors(thumbColor = ClashDevColors.accentGold, activeTrackColor = ClashDevColors.accentPrimary),
                )

                SettingToggleRow(stringResource(R.string.settings_haptics), settings.haptics) {
                    onSetSetting("haptics", it)
                }
                SettingToggleRow(stringResource(R.string.settings_colorblind), settings.colorblind) {
                    onSetSetting("colorblind", it)
                }
                SettingToggleRow(stringResource(R.string.settings_lan), settings.lanEnabled) {
                    onSetSetting("lan_enabled", it)
                }
                SettingToggleRow(stringResource(R.string.settings_auto_update), settings.autoUpdateCheck) {
                    onSetSetting("auto_update_check", it)
                }

                Text(stringResource(R.string.settings_text_scale), style = ClashDevTheme.typography.bodyRegular)
                Row(horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm)) {
                    for (scale in listOf(100, 115, 130)) {
                        SmallActionPill(
                            text = "$scale%",
                            enabled = true,
                            bg = if (settings.textScale == scale) ClashDevColors.accentPrimary else ClashDevColors.surfaceCard,
                            border = if (settings.textScale == scale) ClashDevColors.borderGold else ClashDevColors.borderDefault,
                            textColor = ClashDevColors.textPrimary,
                            onClick = { onSetSetting("text_scale", scale) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(ClashDevDimens.xs))
                TactilePrimaryButton(
                    text = stringResource(R.string.settings_check_updates),
                    enabled = otaStatus !is OtaStatus.Checking && otaStatus !is OtaStatus.DownloadingApk,
                    onClick = onCheckUpdatesNow,
                )
                val statusLabel = when (otaStatus) {
                    OtaStatus.Checking -> stringResource(R.string.ota_checking)
                    OtaStatus.UpToDate -> stringResource(R.string.ota_up_to_date)
                    is OtaStatus.BundleReadyNextRestart ->
                        stringResource(R.string.ota_bundle_ready_fmt, otaStatus.patchVersion)
                    OtaStatus.OfflineOrUnavailable -> stringResource(R.string.ota_check_failed)
                    OtaStatus.DownloadingApk -> stringResource(R.string.update_downloading)
                    is OtaStatus.InstallError -> stringResource(R.string.update_failed)
                    OtaStatus.Idle -> null
                }
                if (statusLabel != null) {
                    Text(
                        text = statusLabel,
                        style = ClashDevTheme.typography.bodyRegular,
                        color = if (otaStatus is OtaStatus.OfflineOrUnavailable || otaStatus is OtaStatus.InstallError) {
                            ClashDevColors.accentDanger
                        } else {
                            ClashDevColors.accentGold
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(label: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle(!checked) },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = ClashDevTheme.typography.bodyRegular)
        Switch(checked = checked, onCheckedChange = onToggle)
    }
}

/**
 * Corrupt save error recovery dialog (SPEC §26.2, §30.1).
 */
@Composable
fun CorruptSaveDialog(
    canRestoreBackup: Boolean,
    onRestoreBackup: () -> Unit,
    onNewVillage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ClashDevColors.surfaceCanvas)
            .padding(ClashDevDimens.lg),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = ClashDevDimens.modalMaxWidth),
            shape = ClashDevShapes.modal,
            color = ClashDevColors.surfacePanel,
            border = BorderStroke(ClashDevDimens.strokeGold, ClashDevColors.accentDanger),
        ) {
            Column(
                modifier = Modifier.padding(ClashDevDimens.lg),
                verticalArrangement = Arrangement.spacedBy(ClashDevDimens.md),
            ) {
                Text(
                    text = stringResource(R.string.save_corrupt_title),
                    style = ClashDevTheme.typography.displayTitle,
                    color = ClashDevColors.accentDanger,
                )
                Text(
                    text = stringResource(R.string.save_corrupt_desc),
                    style = ClashDevTheme.typography.bodyRegular,
                    color = ClashDevColors.textSecondary,
                )
                Spacer(modifier = Modifier.height(ClashDevDimens.xs))
                if (canRestoreBackup) {
                    TactilePrimaryButton(
                        text = stringResource(R.string.btn_restore_backup),
                        onClick = onRestoreBackup,
                    )
                }
                TactilePrimaryButton(
                    text = stringResource(R.string.btn_new_village),
                    containerColor = ClashDevColors.accentDanger,
                    onClick = onNewVillage,
                )
            }
        }
    }
}
