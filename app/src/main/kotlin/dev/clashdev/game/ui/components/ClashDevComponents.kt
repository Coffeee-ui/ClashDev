package dev.clashdev.game.ui.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import dev.clashdev.game.R
import dev.clashdev.game.engine.ActiveProjectUi
import dev.clashdev.game.engine.BattleTroopCardUi
import dev.clashdev.game.engine.CostUi
import dev.clashdev.game.engine.ResourceTotalsUi
import dev.clashdev.game.ui.theme.ClashDevColors
import dev.clashdev.game.ui.theme.ClashDevDimens
import dev.clashdev.game.ui.theme.ClashDevShapes
import dev.clashdev.game.ui.theme.ClashDevTheme

@StringRes
fun buildingNameRes(type: String): Int = when (type) {
    "town_hall" -> R.string.name_town_hall
    "builder_hut" -> R.string.name_builder_hut
    "wall" -> R.string.name_wall
    "barracks" -> R.string.name_barracks
    "farm" -> R.string.name_farm
    "fishing_port" -> R.string.name_fishing_port
    "woodcutter" -> R.string.name_woodcutter
    "miner" -> R.string.name_miner
    "ancient_gold_mine" -> R.string.name_ancient_gold_mine
    "archer_tower" -> R.string.name_archer_tower
    "cannon" -> R.string.name_cannon
    "mortar" -> R.string.name_mortar
    "hut" -> R.string.name_hut
    "command_tent" -> R.string.name_command_tent
    "fortress_tent" -> R.string.name_fortress_tent
    else -> R.string.name_town_hall
}

@StringRes
fun buildingDescRes(type: String): Int = when (type) {
    "town_hall" -> R.string.desc_town_hall
    "builder_hut" -> R.string.desc_builder_hut
    "wall" -> R.string.desc_wall
    "barracks" -> R.string.desc_barracks
    "farm" -> R.string.desc_farm
    "fishing_port" -> R.string.desc_fishing_port
    "woodcutter" -> R.string.desc_woodcutter
    "miner" -> R.string.desc_miner
    "ancient_gold_mine" -> R.string.desc_ancient_gold_mine
    "archer_tower" -> R.string.desc_archer_tower
    "cannon" -> R.string.desc_cannon
    "mortar" -> R.string.desc_mortar
    else -> R.string.desc_town_hall
}

@StringRes
fun workerNameRes(kind: String): Int = when (kind) {
    "farmer" -> R.string.name_farmer
    "fisherman" -> R.string.name_fisherman
    "gold_miner" -> R.string.name_gold_miner
    else -> R.string.name_farmer
}

@StringRes
fun unitNameRes(type: String): Int = when (type) {
    "hero" -> R.string.name_hero
    "swordsman" -> R.string.name_swordsman
    "spearman" -> R.string.name_spearman
    "archer" -> R.string.name_archer
    "spartan" -> R.string.name_spartan
    "crossbowman" -> R.string.name_crossbowman
    "light_cavalry" -> R.string.name_light_cavalry
    "knight" -> R.string.name_knight
    "heavy_cavalry" -> R.string.name_heavy_cavalry
    else -> R.string.name_swordsman
}

@StringRes
fun unitDescRes(type: String): Int = when (type) {
    "hero" -> R.string.desc_hero
    "swordsman" -> R.string.desc_swordsman
    "spearman" -> R.string.desc_spearman
    "archer" -> R.string.desc_archer
    "spartan" -> R.string.desc_spartan
    "crossbowman" -> R.string.desc_crossbowman
    "light_cavalry" -> R.string.desc_light_cavalry
    "knight" -> R.string.desc_knight
    "heavy_cavalry" -> R.string.desc_heavy_cavalry
    else -> R.string.desc_swordsman
}

@StringRes
fun monsterNameRes(type: String): Int = when (type) {
    "goblin_raider" -> R.string.name_goblin_raider
    "goblin_slinger" -> R.string.name_goblin_slinger
    "dire_wolf" -> R.string.name_dire_wolf
    "orc_brute" -> R.string.name_orc_brute
    "siege_troll" -> R.string.name_siege_troll
    "armored_siege_troll" -> R.string.name_armored_siege_troll
    "flame_siege_troll" -> R.string.name_flame_siege_troll
    "siege_titan" -> R.string.name_siege_titan
    else -> R.string.name_goblin_raider
}

@StringRes
fun campaignLevelNameRes(levelId: Int): Int = when (levelId) {
    1 -> R.string.name_level_1
    2 -> R.string.name_level_2
    3 -> R.string.name_level_3
    4 -> R.string.name_level_4
    5 -> R.string.name_level_5
    6 -> R.string.name_level_6
    7 -> R.string.name_level_7
    8 -> R.string.name_level_8
    9 -> R.string.name_level_9
    10 -> R.string.name_level_10
    11 -> R.string.name_level_11
    12 -> R.string.name_level_12
    13 -> R.string.name_level_13
    14 -> R.string.name_level_14
    15 -> R.string.name_level_15
    16 -> R.string.name_level_16
    17 -> R.string.name_level_17
    18 -> R.string.name_level_18
    19 -> R.string.name_level_19
    20 -> R.string.name_level_20
    else -> R.string.name_level_1
}

fun crestAssetKey(crestId: String): String = when (crestId) {
    "axe_01" -> "ui/crests/crest_axe_01"
    "crown_01" -> "ui/crests/crest_crown_01"
    "wolf_01" -> "ui/crests/crest_wolf_01"
    "tower_01" -> "ui/crests/crest_tower_01"
    "flame_01" -> "ui/crests/crest_flame_01"
    else -> "ui/crests/crest_shield_01"
}

@DrawableRes
fun unitBadgeIconRes(type: String): Int = when (type) {
    "hero" -> R.drawable.ic_crest_crown
    "spartan", "knight" -> R.drawable.ic_crest_shield
    "light_cavalry", "heavy_cavalry" -> R.drawable.ic_crest_wolf
    "archer", "crossbowman" -> R.drawable.ic_crest_tower
    "spearman" -> R.drawable.ic_crest_axe
    else -> R.drawable.ic_attack
}

@Composable
fun StarRatingRow(
    stars: Int,
    modifier: Modifier = Modifier,
    showCountLabel: Boolean = true,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (i in 1..3) {
            val earned = i <= stars
            UiAssetIcon(
                assetKey = if (earned) "ui/icons/icon_star_on" else "ui/icons/icon_star_off",
                contentDescription = null,
                size = ClashDevDimens.iconSm,
            )
        }
        if (showCountLabel) {
            Text(
                text = stringResource(R.string.stars_count_fmt, stars),
                style = ClashDevTheme.typography.microBadge,
                color = ClashDevColors.textSecondary,
            )
        }
    }
}

@Composable
fun BattleTroopCard(
    card: BattleTroopCardUi,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val depleted = card.remaining <= 0
    val liftY = if (selected && !depleted) -ClashDevDimens.sm else ClashDevDimens.zero
    val borderColor = when {
        selected && !depleted -> ClashDevColors.accentPrimary
        card.isHero -> ClashDevColors.borderGold
        else -> ClashDevColors.borderStone
    }
    val borderWidth = if (selected && !depleted) ClashDevDimens.strokeGold else ClashDevDimens.strokeCard

    Surface(
        modifier = modifier
            .offset(y = liftY)
            .size(width = ClashDevDimens.troopCardWidth, height = ClashDevDimens.troopCardHeight)
            .alpha(if (depleted) 0.45f else 1f)
            .clip(ClashDevShapes.card)
            .clickable(enabled = !depleted, onClick = onClick),
        shape = ClashDevShapes.card,
        color = if (card.isHero) ClashDevColors.surfaceStone else ClashDevColors.surfaceCard,
        shadowElevation = ClashDevDimens.shadowElevation,
        border = BorderStroke(borderWidth, borderColor),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(ClashDevDimens.xs),
        ) {
            Surface(
                modifier = Modifier.align(Alignment.TopStart),
                shape = ClashDevShapes.pill,
                color = ClashDevColors.accentXp,
            ) {
                Text(
                    text = stringResource(R.string.level_fmt, card.level),
                    style = ClashDevTheme.typography.microBadge,
                    color = ClashDevColors.textPrimary,
                    modifier = Modifier.padding(horizontal = ClashDevDimens.xs),
                )
            }
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val portrait = rememberUiAssetBitmap(card.type)
                if (portrait != null) {
                    UiAssetIcon(
                        assetKey = card.type,
                        contentDescription = stringResource(unitNameRes(card.type)),
                        size = ClashDevDimens.iconThumb,
                    )
                } else {
                    Icon(
                        painter = painterResource(unitBadgeIconRes(card.type)),
                        contentDescription = stringResource(unitNameRes(card.type)),
                        tint = if (card.isHero) ClashDevColors.accentGold else ClashDevColors.textPrimary,
                        modifier = Modifier.size(ClashDevDimens.iconMd),
                    )
                }
                Text(
                    text = stringResource(unitNameRes(card.type)),
                    style = ClashDevTheme.typography.microBadge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = stringResource(R.string.deploy_count_fmt, card.remaining),
                style = ClashDevTheme.typography.hudCounter,
                color = if (depleted) ClashDevColors.textSecondary else ClashDevColors.accentGold,
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
    }
}

@StringRes
fun errorStringRes(code: String): Int = when (code) {
    "ERR_BAD_PARAMS" -> R.string.err_bad_params
    "ERR_UNKNOWN_CMD" -> R.string.err_unknown_cmd
    "ERR_NOT_FOUND" -> R.string.err_not_found
    "ERR_BAD_TERRAIN" -> R.string.err_terrain
    "ERR_OVERLAP" -> R.string.err_overlap
    "ERR_LIMIT" -> R.string.err_limit
    "ERR_NEEDS_QUARRY" -> R.string.err_needs_quarry
    "ERR_NEEDS_COAST" -> R.string.err_needs_coast
    "ERR_NOT_PLACEABLE" -> R.string.err_not_placeable
    "ERR_BUSY" -> R.string.err_busy
    "ERR_INSUFFICIENT_RESOURCES" -> R.string.err_insufficient
    "ERR_QUEUE_FULL" -> R.string.err_queue_full
    "ERR_TH_REQUIRED" -> R.string.err_th_required
    "ERR_TH_BUSY" -> R.string.err_th_busy
    "ERR_MAX_LEVEL" -> R.string.err_max_level
    "ERR_NO_FREE_BUILDER" -> R.string.err_no_free_builder
    "ERR_NO_SLOT" -> R.string.err_no_slot
    "ERR_HOUSING_FULL" -> R.string.err_housing
    "ERR_LOCKED" -> R.string.err_locked
    "ERR_WRONG_STATE" -> R.string.err_wrong_state
    "ERR_COOLDOWN" -> R.string.err_cooldown
    "ERR_SNAPSHOT_INVALID" -> R.string.err_snapshot_invalid
    "ERR_SAVE_TOO_NEW" -> R.string.err_save_too_new
    "ERR_SAVE_CORRUPT" -> R.string.err_save_corrupt
    else -> R.string.err_internal
}

@DrawableRes
fun crestDrawableRes(crestId: String): Int = when (crestId) {
    "axe_01" -> R.drawable.ic_crest_axe
    "crown_01" -> R.drawable.ic_crest_crown
    "wolf_01" -> R.drawable.ic_crest_wolf
    "tower_01" -> R.drawable.ic_crest_tower
    "flame_01" -> R.drawable.ic_crest_flame
    else -> R.drawable.ic_crest_shield
}

@StringRes
fun crestLabelRes(crestId: String): Int = when (crestId) {
    "axe_01" -> R.string.crest_axe_01
    "crown_01" -> R.string.crest_crown_01
    "wolf_01" -> R.string.crest_wolf_01
    "tower_01" -> R.string.crest_tower_01
    "flame_01" -> R.string.crest_flame_01
    else -> R.string.crest_shield_01
}

fun formatDurationSec(totalSec: Int): String {
    val s = totalSec.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

/**
 * Status badge pill matching DESIGN.md §4 (`StatusBadgePill`).
 */
@Composable
fun StatusBadgePill(
    text: String,
    modifier: Modifier = Modifier,
    borderColor: Color = ClashDevColors.borderGold,
    containerColor: Color = ClashDevColors.surfacePanelTranslucent,
    textColor: Color = ClashDevColors.textPrimary,
    iconAssetKey: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val pill: @Composable (Modifier) -> Unit = { m ->
        Surface(
            modifier = m.height(ClashDevDimens.statusPillHeight),
            shape = ClashDevShapes.pill,
            color = containerColor,
            shadowElevation = ClashDevDimens.shadowElevation,
            border = BorderStroke(ClashDevDimens.strokeThin, borderColor),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = ClashDevDimens.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.xs),
            ) {
                if (iconAssetKey != null) {
                    UiAssetIcon(
                        assetKey = iconAssetKey,
                        contentDescription = null,
                        size = ClashDevDimens.iconSm,
                    )
                }
                Text(
                    text = text,
                    style = ClashDevTheme.typography.hudCounter,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    if (onClick != null) {
        Box(
            modifier = modifier
                .defaultMinSize(minWidth = ClashDevDimens.minTouchTarget, minHeight = ClashDevDimens.minTouchTarget)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            pill(Modifier)
        }
    } else {
        pill(modifier)
    }
}

/**
 * 4 horizontal resource pills with tap-to-toggle hourly rate (DESIGN.md §4 `ResourcePillBar`).
 */
@Composable
fun ResourcePillBar(
    resources: ResourceTotalsUi,
    modifier: Modifier = Modifier,
) {
    var showRates by remember { mutableStateOf(false) }
    Column(
        modifier = modifier.clickable { showRates = !showRates },
        verticalArrangement = Arrangement.spacedBy(ClashDevDimens.xs),
        horizontalAlignment = Alignment.End,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ResourcePill(
                label = stringResource(R.string.res_wood),
                amount = resources.wood,
                rateHr = resources.woodRateHr,
                showRate = showRates,
                iconKey = "ui/icons/res_wood",
            )
            ResourcePill(
                label = stringResource(R.string.res_stone),
                amount = resources.stone,
                rateHr = resources.stoneRateHr,
                showRate = showRates,
                iconKey = "ui/icons/res_stone",
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ResourcePill(
                label = stringResource(R.string.res_food),
                amount = resources.food,
                rateHr = resources.foodRateHr,
                showRate = showRates,
                iconKey = "ui/icons/res_food",
            )
            ResourcePill(
                label = stringResource(R.string.res_gold),
                amount = resources.gold,
                rateHr = resources.goldRateHr,
                showRate = showRates,
                iconKey = "ui/icons/res_gold",
            )
        }
    }
}

@Composable
private fun ResourcePill(
    label: String,
    amount: Long,
    rateHr: Long,
    showRate: Boolean,
    iconKey: String,
) {
    Surface(
        shape = ClashDevShapes.pill,
        color = ClashDevColors.surfaceStone.copy(alpha = 0.94f),
        shadowElevation = ClashDevDimens.shadowElevation,
        border = BorderStroke(ClashDevDimens.strokeThin, ClashDevColors.borderStone),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = ClashDevDimens.sm, vertical = ClashDevDimens.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.xs),
        ) {
            UiAssetIcon(
                assetKey = iconKey,
                contentDescription = label,
                size = ClashDevDimens.iconSm,
            )
            Column {
                Text(
                    text = "$label: $amount",
                    style = ClashDevTheme.typography.hudCounter,
                    maxLines = 1,
                )
                if (showRate) {
                    Text(
                        text = stringResource(R.string.rate_per_hour_fmt, rateHr),
                        style = ClashDevTheme.typography.microBadge,
                        color = ClashDevColors.textSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * 56dp x 56dp corner thumb button (DESIGN.md §4 `ThumbActionButton`, SPEC §30.2).
 */
@Composable
fun ThumbActionButton(
    label: String,
    @DrawableRes iconRes: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    enabled: Boolean = true,
    assetKey: String? = null,
) {
    val resolvedAssetKey = assetKey ?: when (iconRes) {
        R.drawable.ic_army -> "ui/icons/icon_army"
        R.drawable.ic_build -> "ui/icons/icon_build"
        R.drawable.ic_attack -> "ui/icons/icon_attack"
        R.drawable.ic_edit -> "ui/icons/icon_edit"
        R.drawable.ic_settings -> "ui/icons/icon_settings"
        else -> null
    }
    val border = if (highlighted) ClashDevColors.accentPrimary else ClashDevColors.borderGold
    val bg = if (enabled) ClashDevColors.surfaceStone.copy(alpha = 0.95f) else ClashDevColors.surfaceCardMuted
    val lip = if (enabled) (if (highlighted) ClashDevColors.lipEmerald else ClashDevColors.lipGold) else ClashDevColors.bevelShadow
    Box(
        modifier = modifier
            .size(ClashDevDimens.thumbButtonSize)
            .alpha(if (enabled) 1f else 0.55f)
            .clip(ClashDevShapes.thumbButton)
            .background(lip)
            .border(ClashDevDimens.strokeGold, border, ClashDevShapes.thumbButton)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(bottom = ClashDevDimens.bevelLip),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = ClashDevDimens.thumbButtonSize - ClashDevDimens.bevelLip)
                .background(bg)
                .padding(ClashDevDimens.xs),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (resolvedAssetKey != null && rememberUiAssetBitmap(resolvedAssetKey) != null) {
                UiAssetIcon(
                    assetKey = resolvedAssetKey,
                    contentDescription = label,
                    size = ClashDevDimens.iconThumb,
                )
            } else {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = label,
                    tint = ClashDevColors.accentGold,
                    modifier = Modifier.size(ClashDevDimens.iconThumb),
                )
            }
            Text(
                text = label,
                style = ClashDevTheme.typography.microBadge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 48dp primary CTA button (DESIGN.md §4 `TactilePrimaryButton`).
 */
@Composable
fun TactilePrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = ClashDevColors.accentPrimary,
    contentColor: Color = ClashDevColors.textPrimary,
    disabledReason: String? = null,
    iconAssetKey: String? = null,
) {
    val tone = when (containerColor) {
        ClashDevColors.accentGold -> TactileButtonTone.GOLD
        ClashDevColors.accentDanger -> TactileButtonTone.CRIMSON
        ClashDevColors.accentLan -> TactileButtonTone.CYAN
        ClashDevColors.surfaceCard, ClashDevColors.surfacePanel, ClashDevColors.surfaceStone -> TactileButtonTone.STONE
        else -> TactileButtonTone.EMERALD
    }
    Column(modifier = modifier) {
        TactileBevelButton(
            text = text,
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            tone = tone,
            enabled = enabled,
            iconAssetKey = iconAssetKey,
        )
        if (!enabled && !disabledReason.isNullOrEmpty()) {
            Spacer(modifier = Modifier.height(ClashDevDimens.xs))
            Text(
                text = disabledReason,
                style = ClashDevTheme.typography.microBadge,
                color = ClashDevColors.accentDanger,
            )
        }
    }
}

@Composable
fun CostSummaryRow(cost: CostUi, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (cost.wood > 0L) ResourceCostChip("ui/icons/res_wood", cost.wood.toString(), contentDescription = stringResource(R.string.res_wood))
        if (cost.stone > 0L) ResourceCostChip("ui/icons/res_stone", cost.stone.toString(), contentDescription = stringResource(R.string.res_stone))
        if (cost.food > 0L) ResourceCostChip("ui/icons/res_food", cost.food.toString(), contentDescription = stringResource(R.string.res_food))
        if (cost.gold > 0L) ResourceCostChip("ui/icons/res_gold", cost.gold.toString(), contentDescription = stringResource(R.string.res_gold))
    }
}

/**
 * Active construction/upgrade card matching DESIGN.md §4 (`BuilderProgressCard`) & REF-03.
 */
@Composable
fun BuilderProgressCard(
    project: ActiveProjectUi,
    canAddBuilder: Boolean,
    onAddBuilder: () -> Unit,
    onFinishNow: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    StoneCardFrame(
        modifier = modifier.fillMaxWidth(),
        goldBorder = !project.paused,
        contentPadding = PaddingValues(ClashDevDimens.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.xs),
            ) {
                UiAssetIcon(
                    assetKey = "ui/icons/icon_builder",
                    contentDescription = null,
                    size = ClashDevDimens.iconSm,
                )
                Text(
                    text = "${stringResource(buildingNameRes(project.buildingType))} (${stringResource(R.string.level_fmt, project.targetLevel)})",
                    style = ClashDevTheme.typography.cardTitle,
                )
            }
            Text(
                text = formatDurationSec(project.displayRemainingSec),
                style = ClashDevTheme.typography.hudCounter,
                color = ClashDevColors.accentAmber,
            )
        }
        Spacer(modifier = Modifier.height(ClashDevDimens.xs))
        BeveledProgressBar(
            progress = if (project.paused) 0.2f else 0.65f,
            fillColor = if (project.paused) ClashDevColors.textSecondary else ClashDevColors.accentAmber,
        )
        Spacer(modifier = Modifier.height(ClashDevDimens.sm))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(
                    R.string.builders_assigned_fmt,
                    project.assignedBuilderIds.joinToString(", "),
                ),
                style = ClashDevTheme.typography.microBadge,
                color = ClashDevColors.textSecondary,
            )
            Surface(
                shape = ClashDevShapes.pill,
                color = ClashDevColors.accentAmber,
            ) {
                Text(
                    text = stringResource(R.string.speed_mult_fmt, project.speedBp / 10000f),
                    style = ClashDevTheme.typography.microBadge,
                    color = ClashDevColors.textOnGold,
                    modifier = Modifier.padding(horizontal = ClashDevDimens.sm, vertical = ClashDevDimens.xs),
                )
            }
        }
        Spacer(modifier = Modifier.height(ClashDevDimens.sm))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
        ) {
            SmallActionPill(
                text = stringResource(R.string.btn_add_builder),
                enabled = canAddBuilder,
                bg = ClashDevColors.surfacePanel,
                border = ClashDevColors.borderGold,
                textColor = ClashDevColors.textPrimary,
                onClick = onAddBuilder,
                modifier = Modifier.weight(1f),
            )
            SmallActionPill(
                text = stringResource(R.string.finish_x_gold, project.finishGold),
                enabled = true,
                bg = ClashDevColors.accentGold,
                border = ClashDevColors.borderGold,
                textColor = ClashDevColors.textOnGold,
                onClick = onFinishNow,
                modifier = Modifier.weight(1f),
            )
            SmallActionPill(
                text = stringResource(R.string.btn_cancel_active),
                enabled = true,
                bg = ClashDevColors.surfacePanel,
                border = ClashDevColors.accentDanger,
                textColor = ClashDevColors.accentDanger,
                onClick = onCancel,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
fun SmallActionPill(
    text: String,
    enabled: Boolean,
    bg: Color,
    border: Color,
    textColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = ClashDevDimens.minTouchTarget)
            .clip(ClashDevShapes.card)
            .background(if (enabled) bg else ClashDevColors.surfaceCardMuted)
            .border(ClashDevDimens.strokeThin, if (enabled) border else ClashDevColors.borderDefault, ClashDevShapes.card)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = ClashDevDimens.sm, vertical = ClashDevDimens.xs),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = ClashDevTheme.typography.microBadge,
            color = if (enabled) textColor else ClashDevColors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
