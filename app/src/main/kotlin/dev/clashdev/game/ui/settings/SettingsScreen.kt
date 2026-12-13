package dev.clashdev.game.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import dev.clashdev.game.BuildConfig
import dev.clashdev.game.R
import dev.clashdev.game.engine.NativeEngine
import dev.clashdev.game.engine.SettingsUiState
import dev.clashdev.game.ota.OtaStatus
import dev.clashdev.game.ui.components.SmallActionPill
import dev.clashdev.game.ui.components.TactilePrimaryButton
import dev.clashdev.game.ui.components.crestDrawableRes
import dev.clashdev.game.ui.components.crestLabelRes
import dev.clashdev.game.ui.theme.ClashDevColors
import dev.clashdev.game.ui.theme.ClashDevDimens
import dev.clashdev.game.ui.theme.ClashDevShapes
import dev.clashdev.game.ui.theme.ClashDevTheme

object SettingsInputRules {
    val CREST_IDS = listOf("shield_01", "axe_01", "crown_01", "wolf_01", "tower_01", "flame_01")

    fun isValidVolume(volume: Int): Boolean = volume in 0..100
    fun isValidTextScale(scale: Int): Boolean = scale == 100 || scale == 115 || scale == 130
    fun isValidChiefName(name: String): Boolean = name.trim().length in 3..16
    fun isValidVillageName(name: String): Boolean = name.trim().length in 3..20
    fun isValidCrestId(crestId: String): Boolean = crestId in CREST_IDS
}

/**
 * Full Settings screen covering identity edits (§11.1), audio/a11y/LAN/OTA toggles (§30.6),
 * Check for updates now, double-confirm Reset Village, and About licenses modal.
 */
@Composable
fun SettingsScreen(
    settings: SettingsUiState,
    chiefName: String,
    villageName: String,
    crestId: String,
    activePatchVersion: Int,
    onSetSetting: (key: String, value: Any) -> Unit,
    onSaveIdentity: (chiefName: String, villageName: String, crestId: String) -> Unit,
    onCheckUpdatesNow: () -> Unit,
    onResetVillage: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    otaStatus: OtaStatus = OtaStatus.Idle,
) {
    var draftChief by remember(chiefName) { mutableStateOf(chiefName) }
    var draftVillage by remember(villageName) { mutableStateOf(villageName) }
    var draftCrest by remember(crestId) { mutableStateOf(crestId) }
    var identitySavedNotice by remember { mutableStateOf(false) }

    var showAbout by remember { mutableStateOf(false) }
    var resetConfirmStep by remember { mutableIntStateOf(0) }

    val identityValid = SettingsInputRules.isValidChiefName(draftChief) &&
        SettingsInputRules.isValidVillageName(draftVillage) &&
        SettingsInputRules.isValidCrestId(draftCrest)
    val identityDirty = draftChief.trim() != chiefName ||
        draftVillage.trim() != villageName ||
        draftCrest != crestId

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

                Text(
                    text = stringResource(R.string.settings_identity_header),
                    style = ClashDevTheme.typography.sectionHeader,
                    color = ClashDevColors.accentGold,
                )
                val fieldColors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ClashDevColors.accentGold,
                    unfocusedBorderColor = ClashDevColors.borderDefault,
                    focusedTextColor = ClashDevColors.textPrimary,
                    unfocusedTextColor = ClashDevColors.textPrimary,
                )
                OutlinedTextField(
                    value = draftChief,
                    onValueChange = {
                        if (it.length <= 16) {
                            draftChief = it
                            identitySavedNotice = false
                        }
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.onboarding_chief_label),
                            style = ClashDevTheme.typography.microBadge,
                        )
                    },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = draftVillage,
                    onValueChange = {
                        if (it.length <= 20) {
                            draftVillage = it
                            identitySavedNotice = false
                        }
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.onboarding_village_label),
                            style = ClashDevTheme.typography.microBadge,
                        )
                    },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    for (crest in SettingsInputRules.CREST_IDS) {
                        val selected = crest == draftCrest
                        Box(
                            modifier = Modifier
                                .size(ClashDevDimens.crestTileSize)
                                .clip(ClashDevShapes.card)
                                .background(if (selected) ClashDevColors.surfaceCard else ClashDevColors.surfaceCanvas)
                                .border(
                                    width = if (selected) ClashDevDimens.strokeGold else ClashDevDimens.strokeThin,
                                    color = if (selected) ClashDevColors.accentGold else ClashDevColors.borderDefault,
                                    shape = ClashDevShapes.card,
                                )
                                .clickable {
                                    draftCrest = crest
                                    identitySavedNotice = false
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(crestDrawableRes(crest)),
                                contentDescription = stringResource(crestLabelRes(crest)),
                                tint = if (selected) ClashDevColors.accentGold else ClashDevColors.textSecondary,
                                modifier = Modifier.size(ClashDevDimens.iconThumb),
                            )
                        }
                    }
                }
                TactilePrimaryButton(
                    text = stringResource(R.string.btn_save_identity),
                    enabled = identityValid && identityDirty,
                    disabledReason = if (!identityValid) stringResource(R.string.onboarding_name_invalid) else null,
                    onClick = {
                        onSaveIdentity(draftChief.trim(), draftVillage.trim(), draftCrest)
                        identitySavedNotice = true
                    },
                )
                if (identitySavedNotice) {
                    Text(
                        text = stringResource(R.string.identity_saved),
                        style = ClashDevTheme.typography.microBadge,
                        color = ClashDevColors.accentPrimary,
                    )
                }

                Spacer(modifier = Modifier.height(ClashDevDimens.xs))
                Text(
                    text = "${stringResource(R.string.settings_sfx)}: ${stringResource(R.string.percent_fmt, settings.sfxVolume)}",
                    style = ClashDevTheme.typography.bodyRegular,
                )
                Slider(
                    value = settings.sfxVolume / 100f,
                    onValueChange = { onSetSetting("sfx_volume", (it * 100).toInt().coerceIn(0, 100)) },
                    colors = SliderDefaults.colors(
                        thumbColor = ClashDevColors.accentGold,
                        activeTrackColor = ClashDevColors.accentPrimary,
                    ),
                )

                Text(
                    text = "${stringResource(R.string.settings_music)}: ${stringResource(R.string.percent_fmt, settings.musicVolume)}",
                    style = ClashDevTheme.typography.bodyRegular,
                )
                Slider(
                    value = settings.musicVolume / 100f,
                    onValueChange = { onSetSetting("music_volume", (it * 100).toInt().coerceIn(0, 100)) },
                    colors = SliderDefaults.colors(
                        thumbColor = ClashDevColors.accentGold,
                        activeTrackColor = ClashDevColors.accentPrimary,
                    ),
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
                            text = stringResource(R.string.percent_fmt, scale),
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                ) {
                    SmallActionPill(
                        text = stringResource(R.string.settings_about),
                        enabled = true,
                        bg = ClashDevColors.surfaceCard,
                        border = ClashDevColors.borderDefault,
                        textColor = ClashDevColors.textPrimary,
                        onClick = { showAbout = true },
                        modifier = Modifier.weight(1f),
                    )
                    SmallActionPill(
                        text = stringResource(R.string.settings_reset_village),
                        enabled = true,
                        bg = ClashDevColors.surfaceCard,
                        border = ClashDevColors.accentDanger,
                        textColor = ClashDevColors.accentDanger,
                        onClick = { resetConfirmStep = 1 },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (showAbout) {
            AboutDialog(
                activePatchVersion = activePatchVersion,
                onDismiss = { showAbout = false },
            )
        }

        if (resetConfirmStep > 0) {
            ResetConfirmDialog(
                step = resetConfirmStep,
                onContinueStep1 = { resetConfirmStep = 2 },
                onConfirmFinalReset = {
                    resetConfirmStep = 0
                    onResetVillage()
                },
                onCancel = { resetConfirmStep = 0 },
            )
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

@Composable
private fun AboutDialog(
    activePatchVersion: Int,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ClashDevColors.surfaceCanvas.copy(alpha = 0.78f))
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
                Text(
                    text = stringResource(R.string.about_title),
                    style = ClashDevTheme.typography.displayTitle,
                    color = ClashDevColors.accentGold,
                )
                Text(
                    text = stringResource(R.string.about_version_fmt, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                    style = ClashDevTheme.typography.bodyRegular,
                )
                Text(
                    text = stringResource(R.string.about_patch_fmt, activePatchVersion),
                    style = ClashDevTheme.typography.bodyRegular,
                )
                Text(
                    text = stringResource(R.string.about_engine_fmt, NativeEngine.engineVersion()),
                    style = ClashDevTheme.typography.bodyRegular,
                )
                Spacer(modifier = Modifier.height(ClashDevDimens.xs))
                Text(
                    text = stringResource(R.string.about_licenses_header),
                    style = ClashDevTheme.typography.sectionHeader,
                    color = ClashDevColors.accentGold,
                )
                Text(
                    text = stringResource(R.string.about_licenses_body),
                    style = ClashDevTheme.typography.bodyRegular,
                    color = ClashDevColors.textSecondary,
                )
                Spacer(modifier = Modifier.height(ClashDevDimens.xs))
                TactilePrimaryButton(
                    text = stringResource(R.string.btn_close),
                    onClick = onDismiss,
                )
            }
        }
    }
}

@Composable
private fun ResetConfirmDialog(
    step: Int,
    onContinueStep1: () -> Unit,
    onConfirmFinalReset: () -> Unit,
    onCancel: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ClashDevColors.surfaceCanvas.copy(alpha = 0.82f))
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
                    text = stringResource(if (step == 1) R.string.reset_step1_title else R.string.reset_step2_title),
                    style = ClashDevTheme.typography.displayTitle,
                    color = ClashDevColors.accentDanger,
                )
                Text(
                    text = stringResource(if (step == 1) R.string.reset_step1_desc else R.string.reset_step2_desc),
                    style = ClashDevTheme.typography.bodyRegular,
                    color = ClashDevColors.textSecondary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                ) {
                    SmallActionPill(
                        text = stringResource(R.string.btn_cancel),
                        enabled = true,
                        bg = ClashDevColors.surfaceCard,
                        border = ClashDevColors.borderDefault,
                        textColor = ClashDevColors.textPrimary,
                        onClick = onCancel,
                        modifier = Modifier.weight(1f),
                    )
                    TactilePrimaryButton(
                        text = stringResource(if (step == 1) R.string.btn_continue else R.string.btn_confirm_reset),
                        containerColor = ClashDevColors.accentDanger,
                        onClick = if (step == 1) onContinueStep1 else onConfirmFinalReset,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
