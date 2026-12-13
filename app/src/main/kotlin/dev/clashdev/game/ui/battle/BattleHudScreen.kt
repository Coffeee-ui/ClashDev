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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import dev.clashdev.game.R
import dev.clashdev.game.engine.BattleCheckpointData
import dev.clashdev.game.engine.BattleHudUiState
import dev.clashdev.game.engine.BattleResultUiState
import dev.clashdev.game.engine.BattleTroopCardUi
import dev.clashdev.game.ui.components.BattleTroopCard
import dev.clashdev.game.ui.components.CostSummaryRow
import dev.clashdev.game.ui.components.SmallActionPill
import dev.clashdev.game.ui.components.StarRatingRow
import dev.clashdev.game.ui.components.StatusBadgePill
import dev.clashdev.game.ui.components.TactilePrimaryButton
import dev.clashdev.game.ui.components.ThumbActionButton
import dev.clashdev.game.ui.components.campaignLevelNameRes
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
    battleCards: List<BattleTroopCardUi>,
    selectedCardKey: String?,
    speed2x: Boolean,
    onToggleSpeed2x: () -> Unit,
    onSelectCard: (String) -> Unit,
    onHeroRally: () -> Unit,
    onPause: () -> Unit,
    onRetreat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isCampaign = battleHud.mode == "campaign"
    val isLanAttack = battleHud.mode == "lan_attack"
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
                    if (isCampaign && battleHud.levelId > 0) {
                        StatusBadgePill(
                            text = stringResource(campaignLevelNameRes(battleHud.levelId)),
                            borderColor = ClashDevColors.borderGold,
                        )
                        Surface(
                            shape = ClashDevShapes.pill,
                            color = ClashDevColors.surfacePanelTranslucent,
                            border = BorderStroke(ClashDevDimens.strokeThin, ClashDevColors.borderGold),
                        ) {
                            StarRatingRow(
                                stars = battleHud.stars,
                                modifier = Modifier.padding(horizontal = ClashDevDimens.sm, vertical = ClashDevDimens.xs),
                            )
                        }
                    } else if (isLanAttack) {
                        StatusBadgePill(
                            text = stringResource(R.string.lan_attack_title, battleHud.levelName),
                            borderColor = ClashDevColors.accentLan,
                            textColor = ClashDevColors.accentLan,
                        )
                        Surface(
                            shape = ClashDevShapes.pill,
                            color = ClashDevColors.surfacePanelTranslucent,
                            border = BorderStroke(ClashDevDimens.strokeThin, ClashDevColors.accentLan),
                        ) {
                            StarRatingRow(
                                stars = battleHud.stars,
                                modifier = Modifier.padding(horizontal = ClashDevDimens.sm, vertical = ClashDevDimens.xs),
                            )
                        }
                    } else {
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

        if (battleHud.canDeploy && battleCards.isNotEmpty()) {
            val totalRemaining = battleCards.sumOf { it.remaining }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = ClashDevDimens.thumbButtonSize + ClashDevDimens.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(ClashDevDimens.xs),
            ) {
                if (!battleHud.timerStarted && totalRemaining > 0) {
                    StatusBadgePill(
                        text = stringResource(R.string.deploy_hint, totalRemaining),
                        borderColor = ClashDevColors.accentDanger,
                        textColor = ClashDevColors.textPrimary,
                    )
                }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                    verticalAlignment = Alignment.Bottom,
                    modifier = Modifier.padding(top = ClashDevDimens.sm),
                ) {
                    items(battleCards, key = { it.key }) { card ->
                        BattleTroopCard(
                            card = card,
                            selected = card.key == selectedCardKey,
                            onClick = { onSelectCard(card.key) },
                        )
                    }
                }
            }
        }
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
                    text = when (checkpoint.mode) {
                        "campaign" -> stringResource(
                            R.string.campaign_resume_desc,
                            checkpoint.levelId,
                            checkpoint.checkpointTick,
                        )
                        "lan_attack" -> stringResource(
                            R.string.lan_resume_desc,
                            checkpoint.checkpointTick,
                        )
                        else -> stringResource(
                            R.string.battle_resume_desc,
                            checkpoint.waveNumber,
                            checkpoint.checkpointTick,
                        )
                    },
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
                    if ((result.mode == "campaign" && result.levelId > 0) || result.mode == "lan_attack") {
                        StarRatingRow(stars = result.stars)
                    } else {
                        Text(
                            text = stringResource(R.string.wave_title_fmt, result.waveNumber),
                            style = ClashDevTheme.typography.hudCounter,
                            color = ClashDevColors.accentGold,
                        )
                    }
                }

                if (result.mode == "lan_attack") {
                    when {
                        result.lanConfirmed == null -> {
                            Text(
                                text = stringResource(R.string.lan_confirming),
                                style = ClashDevTheme.typography.bodyRegular,
                                color = ClashDevColors.accentLan,
                            )
                        }
                        !result.lanConfirmed -> {
                            Text(
                                text = stringResource(R.string.lan_unconfirmed),
                                style = ClashDevTheme.typography.bodyRegular,
                                color = ClashDevColors.accentDanger,
                            )
                        }
                        result.lanChestCapReached -> {
                            Text(
                                text = stringResource(R.string.result_lan_chest_cap),
                                style = ClashDevTheme.typography.bodyRegular,
                                color = ClashDevColors.accentAmber,
                            )
                        }
                        result.stars >= 1 -> {
                            Text(
                                text = stringResource(R.string.result_lan_chest),
                                style = ClashDevTheme.typography.sectionHeader,
                                color = ClashDevColors.accentLan,
                            )
                            CostSummaryRow(cost = result.lootGained)
                        }
                    }
                } else if (result.mode == "campaign") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.result_claimed_pct_fmt, result.lootClaimedPct),
                            style = ClashDevTheme.typography.microBadge,
                            color = ClashDevColors.textSecondary,
                        )
                        if (result.isReplay) {
                            Text(
                                text = stringResource(R.string.result_replay_badge, result.fatigueBp / 100),
                                style = ClashDevTheme.typography.microBadge,
                                color = ClashDevColors.accentAmber,
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.result_loot_gained),
                        style = ClashDevTheme.typography.sectionHeader,
                        color = ClashDevColors.accentGold,
                    )
                    CostSummaryRow(cost = result.lootGained)
                } else if (result.outcome == "victory") {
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
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = ClashDevDimens.md, vertical = ClashDevDimens.sm),
                                    verticalArrangement = Arrangement.spacedBy(ClashDevDimens.xs),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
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
                                            val statusRes = when {
                                                fate.permanentlyLost -> R.string.unit_fallen
                                                !fate.survived -> R.string.unit_ko_reviving
                                                fate.returning -> R.string.unit_returning_30s
                                                else -> R.string.unit_survived
                                            }
                                            val statusColor = when {
                                                fate.permanentlyLost -> ClashDevColors.accentDanger
                                                !fate.survived -> ClashDevColors.accentAmber
                                                else -> ClashDevColors.accentPrimary
                                            }
                                            Text(
                                                text = stringResource(statusRes),
                                                style = ClashDevTheme.typography.microBadge,
                                                color = statusColor,
                                            )
                                        }
                                    }
                                    val xpDenom = fate.nextLevelXp.coerceAtLeast(1L).toFloat()
                                    val xpFrac = (fate.finalXp.toFloat() / xpDenom).coerceIn(0f, 1f)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(ClashDevDimens.progressHeight)
                                                .clip(ClashDevShapes.pill)
                                                .background(ClashDevColors.surfacePanel),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth(xpFrac)
                                                    .height(ClashDevDimens.progressHeight)
                                                    .clip(ClashDevShapes.pill)
                                                    .background(ClashDevColors.accentXp),
                                            )
                                        }
                                        Text(
                                            text = stringResource(
                                                R.string.xp_bar_fmt,
                                                fate.finalXp.toInt(),
                                                fate.nextLevelXp.toInt(),
                                                fate.xpGained.toInt(),
                                            ),
                                            style = ClashDevTheme.typography.microBadge,
                                            color = ClashDevColors.accentXp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(ClashDevDimens.xs))
                val continueEnabled = result.mode != "lan_attack" || result.lanConfirmed != null
                TactilePrimaryButton(
                    text = stringResource(R.string.btn_continue),
                    enabled = continueEnabled,
                    onClick = onContinue,
                )
            }
        }
    }
}
