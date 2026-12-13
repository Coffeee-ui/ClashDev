package dev.clashdev.game.ui.base

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.clashdev.game.R
import dev.clashdev.game.engine.WelcomeBackUiState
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
