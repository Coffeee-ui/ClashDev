package dev.clashdev.game.ui.base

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.res.stringResource
import dev.clashdev.game.R
import dev.clashdev.game.engine.BuildMenuItemUi
import dev.clashdev.game.ui.components.CostSummaryRow
import dev.clashdev.game.ui.components.StoneCardFrame
import dev.clashdev.game.ui.components.UiAssetIcon
import dev.clashdev.game.ui.components.buildingNameRes
import dev.clashdev.game.ui.components.errorStringRes
import dev.clashdev.game.ui.theme.ClashDevColors
import dev.clashdev.game.ui.theme.ClashDevDimens
import dev.clashdev.game.ui.theme.ClashDevShapes
import dev.clashdev.game.ui.theme.ClashDevTheme

private val BUILD_TABS = listOf("resource", "military", "defense", "walls", "other")

/**
 * 5-tab Build Menu Bottom Sheet (SPEC §30.1, DESIGN §5.2).
 */
@Composable
fun BuildMenuSheet(
    items: List<BuildMenuItemUi>,
    onSelectItem: (BuildMenuItemUi) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var activeTab by remember { mutableStateOf("resource") }
    val filtered = items.filter { it.category == activeTab }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = ClashDevShapes.bottomSheet,
        color = ClashDevColors.surfaceStone.copy(alpha = 0.96f),
        shadowElevation = ClashDevDimens.shadowElevation,
        border = BorderStroke(ClashDevDimens.strokeGold, ClashDevColors.borderGold),
    ) {
        Column(modifier = Modifier.padding(ClashDevDimens.md)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm)) {
                    for (tab in BUILD_TABS) {
                        val selected = tab == activeTab
                        val labelRes = when (tab) {
                            "resource" -> R.string.tab_resource
                            "military" -> R.string.tab_military
                            "defense" -> R.string.tab_defense
                            "walls" -> R.string.tab_walls
                            else -> R.string.tab_other
                        }
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = ClashDevDimens.minTouchTarget)
                                .clip(ClashDevShapes.card)
                                .background(if (selected) ClashDevColors.surfaceCard else ClashDevColors.surfaceCardMuted)
                                .border(
                                    width = if (selected) ClashDevDimens.strokeGold else ClashDevDimens.strokeThin,
                                    color = if (selected) ClashDevColors.borderGold else ClashDevColors.borderStone,
                                    shape = ClashDevShapes.card,
                                )
                                .clickable { activeTab = tab }
                                .padding(horizontal = ClashDevDimens.md, vertical = ClashDevDimens.sm),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(labelRes),
                                style = ClashDevTheme.typography.cardTitle,
                                color = if (selected) ClashDevColors.accentGold else ClashDevColors.textSecondary,
                            )
                        }
                    }
                }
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

            Spacer(modifier = Modifier.height(ClashDevDimens.sm))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.md)) {
                items(filtered, key = { it.type }) { item ->
                    StoneCardFrame(
                        modifier = Modifier
                            .alpha(if (item.enabled) 1f else 0.65f)
                            .clickable(enabled = item.enabled) { onSelectItem(item) },
                        goldBorder = item.enabled,
                        contentPadding = PaddingValues(ClashDevDimens.md),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(ClashDevDimens.xs)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(buildingNameRes(item.type)),
                                    style = ClashDevTheme.typography.cardTitle,
                                )
                                Text(
                                    text = stringResource(R.string.used_limit_fmt, item.used, item.limit),
                                    style = ClashDevTheme.typography.microBadge,
                                    color = if (item.used >= item.limit) ClashDevColors.accentDanger else ClashDevColors.accentGold,
                                )
                            }
                            CostSummaryRow(cost = item.cost)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.xs),
                            ) {
                                UiAssetIcon(
                                    assetKey = "ui/icons/icon_timer",
                                    contentDescription = null,
                                    size = ClashDevDimens.iconSm,
                                )
                                Text(
                                    text = stringResource(R.string.build_time_fmt, item.buildTimeSec),
                                    style = ClashDevTheme.typography.microBadge,
                                    color = ClashDevColors.textSecondary,
                                )
                            }
                            if (!item.enabled && item.disabledReason.isNotEmpty()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.xs),
                                ) {
                                    UiAssetIcon(
                                        assetKey = "ui/icons/icon_lock",
                                        contentDescription = stringResource(R.string.err_locked),
                                        size = ClashDevDimens.iconSm,
                                    )
                                    Text(
                                        text = stringResource(errorStringRes(item.disabledReason)),
                                        style = ClashDevTheme.typography.microBadge,
                                        color = ClashDevColors.accentDanger,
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
