package dev.clashdev.game.ui.battle

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.clashdev.game.R
import dev.clashdev.game.engine.BattleCheckpointData
import dev.clashdev.game.engine.BattleHudUiState
import dev.clashdev.game.engine.BattleResultUiState
import dev.clashdev.game.ui.components.CostSummaryRow
import dev.clashdev.game.ui.components.SmallActionPill
import dev.clashdev.game.ui.components.StatusBadgePill
import dev.clashdev.game.ui.components.TactilePrimaryButton
import dev.clashdev.game.ui.components.ThumbActionButton
import dev.clashdev.game.ui.components.formatDurationSec
import dev.clashdev.game.ui.components.unitNameRes
import dev.clashdev.game.ui.theme.ClashDevColors
import dev.clashdev.game.ui.theme.ClashDevDimens
import dev.clashdev.game.ui.theme.ClashDevShapes
import dev.clashdev.game.ui.theme.ClashDevTheme

/**
 * Live Raid / Battle HUD overlay (SPEC §12.3, §21, §22.6, §30.1, DESIGN §5.7, REF-09).
 */
@Composable
fun BattleHudScreen(
    battleHud: BattleHudUiState,
    speed2x: Boolean,
    onToggleSpeed2x: () -> Unit,
    onHeroRally: () -> Unit,
    onPause: () -> Unit,
    onRetreat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = ClashDevDimens.xl, vertical = ClashDevDimens.sm),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(ClashDevDimens.xs)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusBadgePill(
                        text = stringResource(R.string.wave_title_fmt, battleHud.waveNumber),
                        borderColor = ClashDevColors.borderGold,
                    )
                    if (battleHud.isBossWave) {
                        StatusBadgePill(
                            text = stringResource(R.string.boss_wave),
                            borderColor = ClashDevColors.accentDanger,
                            textColor = ClashDevColors.accentDanger,
                        )
                    }
                    StatusBadgePill(
                        text = stringResource(R.string.destruction_fmt, battleHud.destructionPct),
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SmallActionPill(
                        text = stringResource(R.string.btn_retreat),
                        enabled = !battleHud.ended,
                        bg = ClashDevColors.surfacePanelTranslucent,
                        border = ClashDevColors.accentDanger,
                        textColor = ClashDevColors.accentDanger,
                        onClick = onRetreat,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusBadgePill(
                    text = formatDurationSec(battleHud.timeRemainingSec),
                    borderColor = ClashDevColors.borderGold,
                )
                SmallActionPill(
                    text = stringResource(if (speed2x) R.string.speed_2x else R.string.speed_1x),
                    enabled = true,
                    bg = if (speed2x) ClashDevColors.accentGold else ClashDevColors.surfacePanelTranslucent,
                    border = ClashDevColors.borderGold,
                    textColor = if (speed2x) ClashDevColors.textOnGold else ClashDevColors.textPrimary,
                    onClick = onToggleSpeed2x,
                )
                SmallActionPill(
                    text = stringResource(R.string.paused),
                    enabled = true,
                    bg = ClashDevColors.surfacePanelTranslucent,
                    border = ClashDevColors.borderDefault,
                    textColor = ClashDevColors.textPrimary,
                    onClick = onPause,
                )
            }
        }

        ThumbActionButton(
            label = if (battleHud.heroRallyReady || !battleHud.heroAlive) {
                stringResource(R.string.btn_hero_rally)
            } else {
                stringResource(R.string.rally_cd_fmt, battleHud.heroRallyCdSec)
            },
            iconRes = R.drawable.ic_attack,
            highlighted = battleHud.heroRallyReady,
            enabled = battleHud.heroAlive && battleHud.heroRallyReady && !battleHud.ended,
            onClick = onHeroRally,
            modifier = Modifier.align(Alignment.BottomStart),
        )
    }
}

@Composable
fun PausedBattleDialog(
    onResume: () -> Unit,
    onRetreat: () -> Unit,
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
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.paused),
                    style = ClashDevTheme.typography.displayTitle,
                    color = ClashDevColors.accentGold,
                )
                TactilePrimaryButton(
                    text = stringResource(R.string.resume),
                    onClick = onResume,
                )
                TactilePrimaryButton(
                    text = stringResource(R.string.btn_retreat),
                    containerColor = ClashDevColors.accentDanger,
                    onClick = onRetreat,
                )
            }
        }
    }
}

@Composable
fun ResumeCheckpointDialog(
    checkpoint: BattleCheckpointData,
    onResumeBattle: () -> Unit,
    onDeclineRetreat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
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
                modifier = Modifier.padding(ClashDevDimens.lg),
                verticalArrangement = Arrangement.spacedBy(ClashDevDimens.md),
            ) {
                Text(
                    text = stringResource(R.string.battle_resume_title),
                    style = ClashDevTheme.typography.displayTitle,
                    color = ClashDevColors.accentGold,
                )
                Text(
                    text = stringResource(
                        R.string.battle_resume_desc,
                        checkpoint.waveNumber,
                        checkpoint.checkpointTick,
                    ),
                    style = ClashDevTheme.typography.bodyRegular,
                    color = ClashDevColors.textSecondary,
                )
                TactilePrimaryButton(
                    text = stringResource(R.string.btn_resume_battle),
                    onClick = onResumeBattle,
                )
                TactilePrimaryButton(
                    text = stringResource(R.string.btn_decline_retreat),
                    containerColor = ClashDevColors.accentDanger,
                    onClick = onDeclineRetreat,
                )
            }
        }
    }
}

@Composable
fun BattleResultModal(
    result: BattleResultUiState,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val titleRes = when (result.outcome) {
        "victory" -> R.string.battle_victory
        "retreat" -> R.string.battle_retreat
        else -> R.string.battle_defeat
    }
    val titleColor = when (result.outcome) {
        "victory" -> ClashDevColors.accentPrimary
        else -> ClashDevColors.accentDanger
    }

    Box(
        modifier = modifier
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
                modifier = Modifier.padding(ClashDevDimens.lg),
                verticalArrangement = Arrangement.spacedBy(ClashDevDimens.md),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(titleRes),
                        style = ClashDevTheme.typography.displayTitle,
                        color = titleColor,
                    )
                    Text(
                        text = stringResource(R.string.wave_title_fmt, result.waveNumber),
                        style = ClashDevTheme.typography.hudCounter,
                        color = ClashDevColors.accentGold,
                    )
                }

                if (result.outcome == "victory") {
                    Text(
                        text = stringResource(R.string.result_loot_gained),
                        style = ClashDevTheme.typography.sectionHeader,
                        color = ClashDevColors.accentGold,
                    )
                    CostSummaryRow(cost = result.lootGained)
                } else {
                    Text(
                        text = stringResource(R.string.result_plunder_lost),
                        style = ClashDevTheme.typography.sectionHeader,
                        color = ClashDevColors.accentDanger,
                    )
                    CostSummaryRow(cost = result.plunderLost)
                }

                if (result.unitFates.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.result_troop_xp),
                        style = ClashDevTheme.typography.sectionHeader,
                        color = ClashDevColors.accentXp,
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(ClashDevDimens.splashCardWidth * 0.45f),
                        verticalArrangement = Arrangement.spacedBy(ClashDevDimens.xs),
                    ) {
                        items(result.unitFates, key = { it.id }) { fate ->
                            Surface(
                                shape = ClashDevShapes.card,
                                color = ClashDevColors.surfaceCard,
                                border = BorderStroke(ClashDevDimens.strokeThin, ClashDevColors.borderDefault),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = ClashDevDimens.md, vertical = ClashDevDimens.sm),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${stringResource(unitNameRes(fate.type))} ${stringResource(R.string.level_fmt, fate.finalLevel)}",
                                        style = ClashDevTheme.typography.bodyRegular,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm)) {
                                        if (fate.finalLevel > fate.startLevel) {
                                            Text(
                                                text = stringResource(R.string.unit_leveled_up_fmt, fate.startLevel, fate.finalLevel),
                                                style = ClashDevTheme.typography.microBadge,
                                                color = ClashDevColors.accentGold,
                                            )
                                        }
                                        Text(
                                            text = stringResource(R.string.unit_xp_gain_fmt, fate.xpGained.toInt()),
                                            style = ClashDevTheme.typography.microBadge,
                                            color = ClashDevColors.accentXp,
                                        )
                                        Text(
                                            text = stringResource(
                                                if (fate.survived) R.string.unit_survived else R.string.unit_ko_reviving,
                                            ),
                                            style = ClashDevTheme.typography.microBadge,
                                            color = if (fate.survived) ClashDevColors.accentPrimary else ClashDevColors.accentAmber,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(ClashDevDimens.xs))
                TactilePrimaryButton(
                    text = stringResource(R.string.btn_continue),
                    onClick = onContinue,
                )
            }
        }
    }
}
