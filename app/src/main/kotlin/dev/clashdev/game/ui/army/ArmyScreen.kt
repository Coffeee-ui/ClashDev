package dev.clashdev.game.ui.army

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.res.stringResource
import dev.clashdev.game.R
import dev.clashdev.game.engine.ArmyUiState
import dev.clashdev.game.engine.BarracksUiState
import dev.clashdev.game.engine.BuildingInfoUiState
import dev.clashdev.game.engine.HeroUiState
import dev.clashdev.game.engine.UnitCatalogItemUi
import dev.clashdev.game.ui.components.BeveledProgressBar
import dev.clashdev.game.ui.components.CostSummaryRow
import dev.clashdev.game.ui.components.ParchmentBannerHeader
import dev.clashdev.game.ui.components.SmallActionPill
import dev.clashdev.game.ui.components.StatusBadgePill
import dev.clashdev.game.ui.components.StoneCardFrame
import dev.clashdev.game.ui.components.UiAssetIcon
import dev.clashdev.game.ui.components.buildingNameRes
import dev.clashdev.game.ui.components.errorStringRes
import dev.clashdev.game.ui.components.formatDurationSec
import dev.clashdev.game.ui.components.unitDescRes
import dev.clashdev.game.ui.components.unitNameRes
import dev.clashdev.game.ui.components.workerNameRes
import dev.clashdev.game.ui.theme.ClashDevColors
import dev.clashdev.game.ui.theme.ClashDevDimens
import dev.clashdev.game.ui.theme.ClashDevShapes
import dev.clashdev.game.ui.theme.ClashDevTheme

private data class TroopGroupUi(
    val type: String,
    val level: Int,
    val count: Int,
    val hp: Int,
    val dmg: Int,
    val avgXp: Long,
    val xpNextThreshold: Long,
    val healingCount: Int,
    val minHealSec: Int,
    val anyHealBlocked: Boolean,
    val returningCount: Int,
    val minReturnSec: Int,
)

/**
 * Full-screen Army & Barracks modal (SPEC §20, §30.1, DESIGN §5.4, REF-05).
 */
@Composable
fun ArmyScreen(
    army: ArmyUiState,
    barracks: BarracksUiState,
    resourceBuildings: List<BuildingInfoUiState>,
    foodTotal: Long,
    onTrainUnit: (type: String, count: Int) -> Unit,
    onCancelTrain: (queueId: String) -> Unit,
    onFinishTrainNow: (queueId: String) -> Unit,
    onTrainHeroGold: (gold: Long) -> Unit,
    onFinishHeroRecovery: () -> Unit,
    onHireWorker: (kind: String, buildingId: String) -> Unit,
    onAssignWorker: (workerId: String, buildingId: String) -> Unit,
    onUpgradeWorker: (workerId: String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedTab by remember { mutableIntStateOf(0) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ClashDevColors.scrimDark)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(ClashDevDimens.lg),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = ClashDevShapes.modal,
            color = ClashDevColors.surfaceStone.copy(alpha = 0.96f),
            shadowElevation = ClashDevDimens.shadowElevation,
            border = BorderStroke(ClashDevDimens.strokeGold, ClashDevColors.borderGold),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(ClashDevDimens.lg),
                verticalArrangement = Arrangement.spacedBy(ClashDevDimens.md),
            ) {
                ParchmentBannerHeader(
                    title = stringResource(R.string.army_title),
                    leadingAssetKey = "ui/icons/icon_army",
                    trailing = {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StatusBadgePill(
                                text = stringResource(R.string.housing_fmt, army.housingUsed, army.housingMax),
                                iconAssetKey = "ui/icons/icon_army",
                            )
                            StatusBadgePill(
                                text = "${stringResource(R.string.res_food)}: $foodTotal",
                                borderColor = ClashDevColors.resFood,
                                iconAssetKey = "ui/icons/res_food",
                            )
                            StatusBadgePill(
                                text = stringResource(R.string.bds_fmt, army.bds),
                                borderColor = ClashDevColors.borderDefault,
                                iconAssetKey = "ui/icons/icon_shield_on",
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                ) {
                    val tabs = listOf(
                        R.string.tab_train_troops,
                        R.string.tab_veteran_roster,
                        R.string.tab_workers,
                    )
                    tabs.forEachIndexed { idx, resId ->
                        val active = idx == selectedTab
                        SmallActionPill(
                            text = stringResource(resId),
                            enabled = true,
                            bg = if (active) ClashDevColors.accentPrimary else ClashDevColors.surfaceCard,
                            border = if (active) ClashDevColors.borderGold else ClashDevColors.borderDefault,
                            textColor = ClashDevColors.textPrimary,
                            onClick = { selectedTab = idx },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                when (selectedTab) {
                    0 -> TrainTroopsTab(
                        barracks = barracks,
                        onTrainUnit = onTrainUnit,
                        onCancelTrain = onCancelTrain,
                        onFinishTrainNow = onFinishTrainNow,
                        modifier = Modifier.weight(1f),
                    )

                    1 -> VeteranRosterTab(
                        army = army,
                        onTrainHeroGold = onTrainHeroGold,
                        onFinishHeroRecovery = onFinishHeroRecovery,
                        modifier = Modifier.weight(1f),
                    )

                    else -> WorkersTab(
                        buildings = resourceBuildings,
                        onHireWorker = onHireWorker,
                        onAssignWorker = onAssignWorker,
                        onUpgradeWorker = onUpgradeWorker,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun TrainTroopsTab(
    barracks: BarracksUiState,
    onTrainUnit: (type: String, count: Int) -> Unit,
    onCancelTrain: (queueId: String) -> Unit,
    onFinishTrainNow: (queueId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
    ) {
        item {
            Text(
                text = stringResource(R.string.barracks_queues_header),
                style = ClashDevTheme.typography.sectionHeader,
                color = ClashDevColors.accentGold,
            )
        }

        val allItems = barracks.queues.flatMap { bq -> bq.items.map { bq.buildingId to it } }
        if (allItems.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.barracks_empty_queue),
                    style = ClashDevTheme.typography.bodyRegular,
                    color = ClashDevColors.textSecondary,
                )
            }
        } else {
            items(allItems, key = { (_, item) -> item.queueId }) { (_, item) ->
                StoneCardFrame(
                    modifier = Modifier.fillMaxWidth(),
                    goldBorder = item.started,
                    contentPadding = PaddingValues(ClashDevDimens.md),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                        ) {
                            UiAssetIcon(
                                assetKey = item.unitType,
                                contentDescription = stringResource(unitNameRes(item.unitType)),
                                size = ClashDevDimens.portraitSm,
                            )
                            Column {
                                Text(
                                    text = stringResource(unitNameRes(item.unitType)),
                                    style = ClashDevTheme.typography.cardTitle,
                                )
                                Text(
                                    text = formatDurationSec(item.displayRemainingSec),
                                    style = ClashDevTheme.typography.hudCounter,
                                    color = ClashDevColors.accentAmber,
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm)) {
                            SmallActionPill(
                                text = stringResource(R.string.finish_x_gold, item.finishGold),
                                enabled = true,
                                bg = ClashDevColors.accentGold,
                                border = ClashDevColors.borderGold,
                                textColor = ClashDevColors.textOnGold,
                                onClick = { onFinishTrainNow(item.queueId) },
                            )
                            SmallActionPill(
                                text = stringResource(
                                    if (item.started) R.string.btn_cancel_active else R.string.btn_cancel_queued,
                                ),
                                enabled = true,
                                bg = ClashDevColors.surfacePanel,
                                border = ClashDevColors.accentDanger,
                                textColor = ClashDevColors.accentDanger,
                                onClick = { onCancelTrain(item.queueId) },
                            )
                        }
                    }
                }
            }
        }

        items(barracks.catalog, key = { it.type }) { unit ->
            UnitCatalogRow(
                unit = unit,
                onTrainOne = { onTrainUnit(unit.type, 1) },
                onTrainFive = { onTrainUnit(unit.type, 5) },
            )
        }
    }
}

@Composable
private fun UnitCatalogRow(
    unit: UnitCatalogItemUi,
    onTrainOne: () -> Unit,
    onTrainFive: () -> Unit,
) {
    StoneCardFrame(
        modifier = Modifier.fillMaxWidth(),
        goldBorder = unit.unlocked,
        backgroundColor = if (unit.unlocked) ClashDevColors.surfaceStone else ClashDevColors.surfaceCardMuted,
        contentPadding = PaddingValues(ClashDevDimens.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.md),
            ) {
                UiAssetIcon(
                    assetKey = unit.type,
                    contentDescription = stringResource(unitNameRes(unit.type)),
                    size = ClashDevDimens.portraitMd,
                )
                Column(verticalArrangement = Arrangement.spacedBy(ClashDevDimens.xs)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!unit.unlocked) {
                            UiAssetIcon(
                                assetKey = "ui/icons/icon_lock",
                                contentDescription = stringResource(R.string.err_locked),
                                size = ClashDevDimens.iconSm,
                            )
                        }
                        Text(
                            text = stringResource(unitNameRes(unit.type)),
                            style = ClashDevTheme.typography.cardTitle,
                        )
                        UiAssetIcon(
                            assetKey = "ui/icons/icon_timer",
                            contentDescription = null,
                            size = ClashDevDimens.iconSm,
                        )
                        Text(
                            text = stringResource(R.string.build_time_fmt, unit.trainTimeSec),
                            style = ClashDevTheme.typography.microBadge,
                            color = ClashDevColors.textSecondary,
                        )
                    }
                    Text(
                        text = stringResource(unitDescRes(unit.type)),
                        style = ClashDevTheme.typography.bodyRegular,
                        color = ClashDevColors.textSecondary,
                    )
                    CostSummaryRow(cost = unit.cost)
                    if (!unit.canTrain && unit.disabledReason.isNotEmpty()) {
                        Text(
                            text = stringResource(errorStringRes(unit.disabledReason)),
                            style = ClashDevTheme.typography.microBadge,
                            color = ClashDevColors.accentDanger,
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm)) {
                SmallActionPill(
                    text = stringResource(R.string.btn_train_x1),
                    enabled = unit.canTrain,
                    bg = ClashDevColors.accentPrimary,
                    border = ClashDevColors.borderDefault,
                    textColor = ClashDevColors.textPrimary,
                    onClick = onTrainOne,
                )
                SmallActionPill(
                    text = stringResource(R.string.btn_train_x5),
                    enabled = unit.canTrain,
                    bg = ClashDevColors.surfacePanel,
                    border = ClashDevColors.borderGold,
                    textColor = ClashDevColors.accentGold,
                    onClick = onTrainFive,
                )
            }
        }
    }
}

@Composable
private fun VeteranRosterTab(
    army: ArmyUiState,
    onTrainHeroGold: (gold: Long) -> Unit,
    onFinishHeroRecovery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val groups = remember(army.troops) {
        army.troops
            .groupBy { it.type to it.level }
            .entries
            .sortedWith(compareBy({ it.key.first }, { it.key.second }))
            .map { (key, list) ->
                val healing = list.filter { it.state == "healing" }
                val returning = list.filter { it.state == "returning" }
                val avgXp = if (list.isNotEmpty()) list.sumOf { it.xp } / list.size else 0L
                val first = list.first()
                TroopGroupUi(
                    type = key.first,
                    level = key.second,
                    count = list.size,
                    hp = first.maxHp,
                    dmg = first.dmg,
                    avgXp = avgXp,
                    xpNextThreshold = first.xpNextThreshold,
                    healingCount = healing.size,
                    minHealSec = healing.minOfOrNull { it.healRemainingSec } ?: 0,
                    anyHealBlocked = healing.any { it.healBlocked },
                    returningCount = returning.size,
                    minReturnSec = returning.minOfOrNull { it.healRemainingSec } ?: 0,
                )
            }
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
    ) {
        item {
            HeroCommanderCard(
                hero = army.hero,
                onTrainHeroGold = onTrainHeroGold,
                onFinishHeroRecovery = onFinishHeroRecovery,
            )
        }

        item {
            Text(
                text = stringResource(R.string.veteran_squad_header),
                style = ClashDevTheme.typography.sectionHeader,
                color = ClashDevColors.accentGold,
            )
        }

        if (groups.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.veteran_empty),
                    style = ClashDevTheme.typography.bodyRegular,
                    color = ClashDevColors.textSecondary,
                )
            }
        } else {
            items(groups, key = { "${it.type}_${it.level}" }) { g ->
                StoneCardFrame(
                    modifier = Modifier.fillMaxWidth(),
                    goldBorder = g.healingCount == 0,
                    contentPadding = PaddingValues(ClashDevDimens.md),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        UiAssetIcon(
                            assetKey = g.type,
                            contentDescription = stringResource(unitNameRes(g.type)),
                            size = ClashDevDimens.portraitMd,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(ClashDevDimens.xs),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${stringResource(unitNameRes(g.type))} ${stringResource(R.string.level_fmt, g.level)} x${g.count}",
                                    style = ClashDevTheme.typography.cardTitle,
                                )
                                Text(
                                    text = stringResource(R.string.hero_stats_fmt, g.hp, g.dmg),
                                    style = ClashDevTheme.typography.microBadge,
                                    color = ClashDevColors.textSecondary,
                                )
                            }
                            val progress = if (g.xpNextThreshold > 0L) {
                                (g.avgXp.toFloat() / g.xpNextThreshold.toFloat()).coerceIn(0f, 1f)
                            } else {
                                1f
                            }
                            BeveledProgressBar(
                                progress = progress,
                                fillColor = ClashDevColors.accentXp,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.xp_fmt, g.avgXp.toInt(), g.xpNextThreshold.toInt()),
                                    style = ClashDevTheme.typography.microBadge,
                                    color = ClashDevColors.accentXp,
                                )
                                if (g.returningCount > 0) {
                                    Text(
                                        text = stringResource(R.string.returning_fmt, formatDurationSec(g.minReturnSec)),
                                        style = ClashDevTheme.typography.microBadge,
                                        color = ClashDevColors.accentPrimary,
                                    )
                                }
                                if (g.healingCount > 0) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.xs),
                                    ) {
                                        UiAssetIcon(
                                            assetKey = "ui/icons/icon_healing",
                                            contentDescription = null,
                                            size = ClashDevDimens.iconSm,
                                        )
                                        Text(
                                            text = if (g.anyHealBlocked) {
                                                stringResource(R.string.heal_blocked_food)
                                            } else {
                                                stringResource(R.string.healing_fmt, formatDurationSec(g.minHealSec))
                                            },
                                            style = ClashDevTheme.typography.microBadge,
                                            color = ClashDevColors.accentAmber,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroCommanderCard(
    hero: HeroUiState,
    onTrainHeroGold: (gold: Long) -> Unit,
    onFinishHeroRecovery: () -> Unit,
) {
    StoneCardFrame(
        modifier = Modifier.fillMaxWidth(),
        goldBorder = true,
        contentPadding = PaddingValues(ClashDevDimens.md),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(ClashDevDimens.sm)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.md),
                ) {
                    UiAssetIcon(
                        assetKey = "hero",
                        contentDescription = stringResource(R.string.hero_banner_title),
                        size = ClashDevDimens.portraitLg,
                    )
                    Column {
                        Text(
                            text = "${stringResource(R.string.hero_banner_title)} — ${stringResource(R.string.level_fmt, hero.level)}",
                            style = ClashDevTheme.typography.sectionHeader,
                            color = ClashDevColors.accentGold,
                        )
                        Text(
                            text = stringResource(R.string.hero_stats_fmt, hero.maxHp, hero.dmg),
                            style = ClashDevTheme.typography.bodyRegular,
                            color = ClashDevColors.textSecondary,
                        )
                    }
                }
                if (hero.state == "recovering" && hero.recoveryRemainingSec > 0) {
                    SmallActionPill(
                        text = stringResource(R.string.finish_x_gold, hero.recoveryFinishGold),
                        enabled = true,
                        bg = ClashDevColors.accentGold,
                        border = ClashDevColors.borderGold,
                        textColor = ClashDevColors.textOnGold,
                        onClick = onFinishHeroRecovery,
                    )
                }
            }

            val xpFrac = if (hero.xpNextThreshold > 0L) {
                (hero.xp.toFloat() / hero.xpNextThreshold.toFloat()).coerceIn(0f, 1f)
            } else {
                1f
            }
            BeveledProgressBar(
                progress = xpFrac,
                fillColor = ClashDevColors.accentXp,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.xp_fmt, hero.xp.toInt(), hero.xpNextThreshold.toInt()),
                    style = ClashDevTheme.typography.hudCounter,
                    color = ClashDevColors.accentXp,
                )
                if (hero.state == "recovering") {
                    Text(
                        text = stringResource(R.string.hero_recovering_fmt, formatDurationSec(hero.recoveryRemainingSec)),
                        style = ClashDevTheme.typography.microBadge,
                        color = ClashDevColors.accentDanger,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm)) {
                SmallActionPill(
                    text = stringResource(R.string.btn_train_gold_fmt, hero.goldToXp),
                    enabled = hero.canTrainGold,
                    bg = ClashDevColors.accentGold,
                    border = ClashDevColors.borderGold,
                    textColor = ClashDevColors.textOnGold,
                    onClick = { onTrainHeroGold(1L) },
                    modifier = Modifier.weight(1f),
                )
                SmallActionPill(
                    text = stringResource(R.string.btn_train_5_gold_fmt, hero.goldToXp * 5),
                    enabled = hero.canTrainGold,
                    bg = ClashDevColors.surfacePanel,
                    border = ClashDevColors.borderGold,
                    textColor = ClashDevColors.accentGold,
                    onClick = { onTrainHeroGold(5L) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun WorkersTab(
    buildings: List<BuildingInfoUiState>,
    onHireWorker: (kind: String, buildingId: String) -> Unit,
    onAssignWorker: (workerId: String, buildingId: String) -> Unit,
    onUpgradeWorker: (workerId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
    ) {
        item {
            Text(
                text = stringResource(R.string.workers_tab_hint),
                style = ClashDevTheme.typography.bodyRegular,
                color = ClashDevColors.textSecondary,
            )
        }
        items(buildings, key = { it.id }) { info ->
            StoneCardFrame(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(ClashDevDimens.md),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(ClashDevDimens.xs)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${stringResource(buildingNameRes(info.type))} ${stringResource(R.string.level_fmt, info.level)}",
                            style = ClashDevTheme.typography.cardTitle,
                        )
                        Text(
                            text = stringResource(R.string.workers_section, info.assignedWorkers.size, info.workerSlots),
                            style = ClashDevTheme.typography.microBadge,
                            color = ClashDevColors.accentGold,
                        )
                    }
                    for (w in info.assignedWorkers) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                            ) {
                                UiAssetIcon(
                                    assetKey = w.type,
                                    contentDescription = stringResource(workerNameRes(w.type)),
                                    size = ClashDevDimens.portraitSm,
                                )
                                Text(
                                    text = "${stringResource(workerNameRes(w.type))} ${stringResource(R.string.level_fmt, w.level)}",
                                    style = ClashDevTheme.typography.bodyRegular,
                                )
                            }
                            SmallActionPill(
                                text = "${stringResource(R.string.btn_upgrade_worker)} (${w.upgradeFood})",
                                enabled = w.canUpgrade,
                                bg = ClashDevColors.accentPrimary,
                                border = ClashDevColors.borderDefault,
                                textColor = ClashDevColors.textPrimary,
                                onClick = { onUpgradeWorker(w.id) },
                            )
                        }
                    }
                    if (info.assignedWorkers.size < info.workerSlots) {
                        Spacer(modifier = Modifier.height(ClashDevDimens.xs))
                        Row(horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm)) {
                            SmallActionPill(
                                text = stringResource(R.string.btn_hire_worker),
                                enabled = info.canHireWorker,
                                bg = ClashDevColors.accentPrimary,
                                border = ClashDevColors.borderDefault,
                                textColor = ClashDevColors.textPrimary,
                                onClick = { onHireWorker(info.workerKind, info.id) },
                            )
                            for (avail in info.availableWorkers) {
                                SmallActionPill(
                                    text = "${stringResource(R.string.btn_assign_worker)} ${stringResource(R.string.level_fmt, avail.level)}",
                                    enabled = true,
                                    bg = ClashDevColors.surfacePanel,
                                    border = ClashDevColors.borderGold,
                                    textColor = ClashDevColors.textPrimary,
                                    onClick = { onAssignWorker(avail.id, info.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
