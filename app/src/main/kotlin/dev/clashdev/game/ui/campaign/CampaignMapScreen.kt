package dev.clashdev.game.ui.campaign

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import dev.clashdev.game.R
import dev.clashdev.game.engine.CampaignLevelUi
import dev.clashdev.game.engine.CampaignMapUiState
import dev.clashdev.game.ui.components.CostSummaryRow
import dev.clashdev.game.ui.components.ParchmentBannerHeader
import dev.clashdev.game.ui.components.StarRatingRow
import dev.clashdev.game.ui.components.StatusBadgePill
import dev.clashdev.game.ui.components.StoneCardFrame
import dev.clashdev.game.ui.components.TactilePrimaryButton
import dev.clashdev.game.ui.components.UiAssetIcon
import dev.clashdev.game.ui.components.buildingNameRes
import dev.clashdev.game.ui.components.campaignLevelNameRes
import dev.clashdev.game.ui.components.errorStringRes
import dev.clashdev.game.ui.components.monsterNameRes
import dev.clashdev.game.ui.components.rememberUiBackgroundBitmap
import dev.clashdev.game.ui.theme.ClashDevColors
import dev.clashdev.game.ui.theme.ClashDevDimens
import dev.clashdev.game.ui.theme.ClashDevShapes
import dev.clashdev.game.ui.theme.ClashDevTheme

/**
 * 4-Act Campaign Map (Levels 1-20) + Pre-Battle Scout Drawer (SPEC §9, §23, §30.1, DESIGN §5.5, REF-04).
 */
@Composable
fun CampaignMapScreen(
    campaignMap: CampaignMapUiState,
    onStartBattle: (levelId: Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedLevelId by remember(campaignMap.highestUnlockedLevel) {
        mutableIntStateOf(campaignMap.highestUnlockedLevel.coerceIn(1, 20))
    }
    val selectedLevel = campaignMap.levels.firstOrNull { it.id == selectedLevelId }
        ?: campaignMap.levels.firstOrNull()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(ClashDevColors.surfaceCanvas),
    ) {
        val density = LocalDensity.current
        val maxW = with(density) { maxWidth.roundToPx() }
        val maxH = with(density) { maxHeight.roundToPx() }
        val bgBmp = rememberUiBackgroundBitmap("ui/backgrounds/campaign_world_map_bg", maxW, maxH)
        if (bgBmp != null) {
            Image(
                bitmap = bgBmp,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ClashDevColors.scrimDark),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = ClashDevDimens.lg, vertical = ClashDevDimens.md),
        ) {
            ParchmentBannerHeader(
                title = stringResource(R.string.campaign_title),
                leadingAssetKey = "ui/icons/icon_attack",
                trailing = {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusBadgePill(
                            text = stringResource(
                                R.string.campaign_stars_total_fmt,
                                campaignMap.totalStars,
                                campaignMap.maxStars,
                            ),
                            borderColor = ClashDevColors.borderGold,
                            textColor = ClashDevColors.accentGold,
                            iconAssetKey = "ui/icons/icon_star_on",
                        )
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier.size(ClashDevDimens.minTouchTarget),
                        ) {
                            UiAssetIcon(
                                assetKey = "ui/icons/icon_close",
                                contentDescription = stringResource(R.string.btn_close),
                                size = ClashDevDimens.iconMd,
                            )
                        }
                    }
                },
            )

            Spacer(modifier = Modifier.height(ClashDevDimens.md))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.md),
            ) {
                val acts = listOf(1, 2, 3, 4)
                LazyRow(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentPadding = PaddingValues(vertical = ClashDevDimens.sm),
                    horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.lg),
                ) {
                    items(acts, key = { it }) { act ->
                        val actLevels = campaignMap.levels.filter { it.act == act }
                        StoneCardFrame(
                            modifier = Modifier.fillMaxHeight(),
                            backgroundColor = ClashDevColors.surfaceStone.copy(alpha = 0.88f),
                            contentPadding = PaddingValues(ClashDevDimens.md),
                        ) {
                            Text(
                                text = stringResource(actTitleRes(act)),
                                style = ClashDevTheme.typography.sectionHeader,
                                color = ClashDevColors.accentGold,
                            )
                            Spacer(modifier = Modifier.height(ClashDevDimens.md))
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.md),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                actLevels.forEach { lv ->
                                    CampaignLevelNode(
                                        level = lv,
                                        selected = lv.id == selectedLevel?.id,
                                        onClick = { selectedLevelId = lv.id },
                                    )
                                }
                            }
                        }
                    }
                }

                if (selectedLevel != null) {
                    PreBattleScoutDrawer(
                        level = selectedLevel,
                        deployableCount = campaignMap.deployableCount,
                        onBattleClick = { onStartBattle(selectedLevel.id) },
                        modifier = Modifier
                            .width(ClashDevDimens.drawerWidth)
                            .fillMaxHeight(),
                    )
                }
            }
        }
    }
}

@Composable
private fun CampaignLevelNode(
    level: CampaignLevelUi,
    selected: Boolean,
    onClick: () -> Unit,
) {
    StoneCardFrame(
        modifier = Modifier
            .size(width = ClashDevDimens.campaignNodeWidth, height = ClashDevDimens.campaignNodeHeight)
            .alpha(if (level.unlocked) 1f else 0.65f)
            .clickable(onClick = onClick),
        goldBorder = selected || level.unlocked,
        backgroundColor = if (level.isBoss) ClashDevColors.surfaceCardMuted else ClashDevColors.surfaceStone,
        contentPadding = PaddingValues(ClashDevDimens.sm),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.stage_num_fmt, level.id),
                    style = ClashDevTheme.typography.microBadge,
                    color = if (level.isBoss) ClashDevColors.accentDanger else ClashDevColors.textSecondary,
                )
                if (!level.unlocked) {
                    UiAssetIcon(
                        assetKey = "ui/icons/icon_lock",
                        contentDescription = stringResource(R.string.err_locked),
                        size = ClashDevDimens.iconSm,
                    )
                } else if (level.isBoss) {
                    UiAssetIcon(
                        assetKey = "ui/icons/icon_boss_crown",
                        contentDescription = stringResource(R.string.boss_wave),
                        size = ClashDevDimens.iconSm,
                    )
                }
            }

            Text(
                text = stringResource(campaignLevelNameRes(level.id)),
                style = ClashDevTheme.typography.microBadge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            StarRatingRow(stars = level.stars, showCountLabel = false)

            Text(
                text = stringResource(R.string.loot_claimed_pct_fmt, level.lootClaimedPct),
                style = ClashDevTheme.typography.microBadge,
                color = if (level.lootClaimedPct >= 100) ClashDevColors.accentPrimary else ClashDevColors.accentGold,
            )
        }
    }
}

@Composable
private fun PreBattleScoutDrawer(
    level: CampaignLevelUi,
    deployableCount: Int,
    onBattleClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = ClashDevShapes.drawer,
        color = ClashDevColors.surfaceStone.copy(alpha = 0.96f),
        shadowElevation = ClashDevDimens.shadowElevation,
        border = BorderStroke(ClashDevDimens.strokeGold, ClashDevColors.borderGold),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(ClashDevDimens.md),
            verticalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(campaignLevelNameRes(level.id)),
                    style = ClashDevTheme.typography.cardTitle,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (level.isBoss) {
                    StatusBadgePill(
                        text = stringResource(R.string.boss_wave),
                        borderColor = ClashDevColors.accentDanger,
                        textColor = ClashDevColors.accentDanger,
                        iconAssetKey = "ui/icons/icon_boss_crown",
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.recommended_th_fmt, level.recommendedTh),
                    style = ClashDevTheme.typography.microBadge,
                    color = ClashDevColors.textSecondary,
                )
                StarRatingRow(stars = level.stars)
            }

            HorizontalDivider(color = ClashDevColors.borderStone)

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(ClashDevDimens.xs),
            ) {
                item {
                    Text(
                        text = stringResource(R.string.scout_defenses),
                        style = ClashDevTheme.typography.microBadge,
                        color = ClashDevColors.accentGold,
                    )
                }
                item {
                    Text(
                        text = stringResource(R.string.scout_unit_line_fmt, stringResource(buildingNameRes(level.tent)), 1, 1),
                        style = ClashDevTheme.typography.bodyRegular,
                    )
                }
                items(level.defenses) { def ->
                    Text(
                        text = stringResource(R.string.scout_unit_line_fmt, stringResource(buildingNameRes(def.type)), def.level, def.count),
                        style = ClashDevTheme.typography.bodyRegular,
                    )
                }
                if (level.wallCount > 0) {
                    item {
                        Text(
                            text = stringResource(R.string.scout_walls_fmt, level.wallLevel, level.wallCount),
                            style = ClashDevTheme.typography.bodyRegular,
                            color = ClashDevColors.textSecondary,
                        )
                    }
                }
                item {
                    Spacer(modifier = Modifier.height(ClashDevDimens.xs))
                    Text(
                        text = stringResource(R.string.scout_monsters),
                        style = ClashDevTheme.typography.microBadge,
                        color = ClashDevColors.accentDanger,
                    )
                }
                items(level.monsters) { m ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                    ) {
                        UiAssetIcon(
                            assetKey = m.type,
                            contentDescription = stringResource(monsterNameRes(m.type)),
                            size = ClashDevDimens.portraitSm,
                        )
                        Text(
                            text = stringResource(R.string.scout_unit_line_fmt, stringResource(monsterNameRes(m.type)), m.level, m.count),
                            style = ClashDevTheme.typography.bodyRegular,
                        )
                    }
                }
            }

            HorizontalDivider(color = ClashDevColors.borderStone)

            Text(
                text = if (level.isReplay) {
                    stringResource(R.string.scout_replay_loot_fmt, level.replayFatigueBp / 100)
                } else {
                    stringResource(R.string.scout_first_clear_loot)
                },
                style = ClashDevTheme.typography.microBadge,
                color = ClashDevColors.accentGold,
            )
            CostSummaryRow(cost = if (level.isReplay) level.previewLoot3Star else level.firstClearLoot)

            val disabledText = when {
                !level.unlocked -> stringResource(errorStringRes(level.disabledReason))
                deployableCount <= 0 -> stringResource(R.string.campaign_no_troops)
                !level.canBattle -> stringResource(errorStringRes(level.disabledReason))
                else -> null
            }

            TactilePrimaryButton(
                text = stringResource(R.string.btn_battle),
                enabled = level.canBattle,
                iconAssetKey = "ui/icons/icon_attack",
                disabledReason = disabledText,
                onClick = onBattleClick,
            )
        }
    }
}

private fun actTitleRes(act: Int): Int = when (act) {
    1 -> R.string.act_1_title
    2 -> R.string.act_2_title
    3 -> R.string.act_3_title
    else -> R.string.act_4_title
}
