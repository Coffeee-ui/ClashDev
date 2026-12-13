package dev.clashdev.game.ui.base

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.clashdev.game.R
import dev.clashdev.game.engine.WelcomeBackUiState
import dev.clashdev.game.ui.components.ParchmentBannerHeader
import dev.clashdev.game.ui.components.ResourceCostChip
import dev.clashdev.game.ui.components.StoneCardFrame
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
            .background(ClashDevColors.scrimDark)
            .padding(ClashDevDimens.lg),
        contentAlignment = Alignment.Center,
    ) {
        StoneCardFrame(
            modifier = Modifier.widthIn(max = ClashDevDimens.modalMaxWidth),
            goldBorder = true,
            shape = ClashDevShapes.modal,
            contentPadding = PaddingValues(ClashDevDimens.lg),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(ClashDevDimens.md)) {
                ParchmentBannerHeader(
                    title = stringResource(R.string.welcome_back, chiefName),
                    leadingAssetKey = "ui/crests/crest_crown_01",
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
                Row(horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm)) {
                    ResourceCostChip("ui/icons/res_wood", "+${summary.woodGained}", contentDescription = stringResource(R.string.res_wood))
                    ResourceCostChip("ui/icons/res_stone", "+${summary.stoneGained}", contentDescription = stringResource(R.string.res_stone))
                    ResourceCostChip("ui/icons/res_food", "+${summary.foodGained}", contentDescription = stringResource(R.string.res_food))
                    ResourceCostChip("ui/icons/res_gold", "+${summary.goldGained}", contentDescription = stringResource(R.string.res_gold))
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
                    iconAssetKey = "ui/icons/icon_check",
                    onClick = onDismiss,
                )
            }
        }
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
        StoneCardFrame(
            modifier = Modifier.widthIn(max = ClashDevDimens.modalMaxWidth),
            goldBorder = false,
            shape = ClashDevShapes.modal,
            contentPadding = PaddingValues(ClashDevDimens.lg),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(ClashDevDimens.md)) {
                ParchmentBannerHeader(
                    title = stringResource(R.string.save_corrupt_title),
                    leadingAssetKey = "ui/icons/icon_raid",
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
