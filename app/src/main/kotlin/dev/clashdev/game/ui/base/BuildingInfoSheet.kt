package dev.clashdev.game.ui.base

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.clashdev.game.R
import dev.clashdev.game.engine.BuildingInfoUiState
import dev.clashdev.game.ui.components.BeveledProgressBar
import dev.clashdev.game.ui.components.BuilderProgressCard
import dev.clashdev.game.ui.components.CostSummaryRow
import dev.clashdev.game.ui.components.ParchmentBannerHeader
import dev.clashdev.game.ui.components.SmallActionPill
import dev.clashdev.game.ui.components.StoneCardFrame
import dev.clashdev.game.ui.components.TactilePrimaryButton
import dev.clashdev.game.ui.components.UiAssetIcon
import dev.clashdev.game.ui.components.buildingDescRes
import dev.clashdev.game.ui.components.buildingNameRes
import dev.clashdev.game.ui.components.errorStringRes
import dev.clashdev.game.ui.components.workerNameRes
import dev.clashdev.game.ui.theme.ClashDevColors
import dev.clashdev.game.ui.theme.ClashDevDimens
import dev.clashdev.game.ui.theme.ClashDevShapes
import dev.clashdev.game.ui.theme.ClashDevTheme

/**
 * Building Info & Worker Management Panel (SPEC §30.1, DESIGN §5).
 */
@Composable
fun BuildingInfoSheet(
    info: BuildingInfoUiState,
    firstIdleBuilderId: String?,
    onUpgrade: (String) -> Unit,
    onRebuildGoldMine: () -> Unit,
    onMoveBuilding: (BuildingInfoUiState) -> Unit,
    onAddBuilder: (projectId: String, builderId: String) -> Unit,
    onFinishNow: (projectId: String) -> Unit,
    onCancelProject: (projectId: String) -> Unit,
    onHireWorker: (kind: String, buildingId: String) -> Unit,
    onAssignWorker: (workerId: String, buildingId: String) -> Unit,
    onUpgradeWorker: (workerId: String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Surface(
            modifier = Modifier
                .width(ClashDevDimens.infoSheetWidth)
                .fillMaxHeight(),
            shape = ClashDevShapes.drawer,
            color = ClashDevColors.surfaceStone.copy(alpha = 0.96f),
            shadowElevation = ClashDevDimens.shadowElevation,
            border = BorderStroke(ClashDevDimens.strokeGold, ClashDevColors.borderGold),
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(ClashDevDimens.md),
                verticalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
            ) {
                item {
                    ParchmentBannerHeader(
                        title = stringResource(buildingNameRes(info.type)),
                        trailing = {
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
                        },
                    )
                    Spacer(modifier = Modifier.height(ClashDevDimens.xs))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.level_fmt, info.level),
                            style = ClashDevTheme.typography.hudCounter,
                            color = ClashDevColors.accentGold,
                        )
                        Text(
                            text = stringResource(R.string.hp_fmt, info.hp, info.maxHp),
                            style = ClashDevTheme.typography.microBadge,
                            color = ClashDevColors.textSecondary,
                        )
                    }
                    Spacer(modifier = Modifier.height(ClashDevDimens.xs))
                    BeveledProgressBar(
                        progress = if (info.maxHp > 0) info.hp.toFloat() / info.maxHp.toFloat() else 0f,
                        fillColor = ClashDevColors.accentPrimary,
                    )
                }

                item {
                    Text(
                        text = stringResource(buildingDescRes(info.type)),
                        style = ClashDevTheme.typography.bodyRegular,
                        color = ClashDevColors.textSecondary,
                    )
                    if (info.ratePerHour > 0L) {
                        Spacer(modifier = Modifier.height(ClashDevDimens.xs))
                        Text(
                            text = stringResource(R.string.production_hr_fmt, info.ratePerHour),
                            style = ClashDevTheme.typography.hudCounter,
                            color = ClashDevColors.accentPrimary,
                        )
                    }
                }

                if (info.activeProject != null) {
                    item {
                        BuilderProgressCard(
                            project = info.activeProject,
                            canAddBuilder = info.canAddBuilder && firstIdleBuilderId != null,
                            onAddBuilder = {
                                if (firstIdleBuilderId != null) {
                                    onAddBuilder(info.activeProject.projectId, firstIdleBuilderId)
                                }
                            },
                            onFinishNow = { onFinishNow(info.activeProject.projectId) },
                            onCancel = { onCancelProject(info.activeProject.projectId) },
                        )
                    }
                } else if (info.type == "ancient_gold_mine" && info.state == "ruined") {
                    item {
                        CostSummaryRow(cost = info.rebuildCost)
                        Spacer(modifier = Modifier.height(ClashDevDimens.xs))
                        TactilePrimaryButton(
                            text = "${stringResource(R.string.btn_rebuild)} (${stringResource(R.string.build_time_fmt, info.rebuildTimeSec)})",
                            enabled = info.canRebuild,
                            iconAssetKey = "ui/icons/icon_builder",
                            disabledReason = if (!info.canRebuild) stringResource(errorStringRes(info.rebuildError)) else null,
                            onClick = onRebuildGoldMine,
                        )
                    }
                } else {
                    item {
                        if (info.upgradeError != "ERR_MAX_LEVEL") {
                            CostSummaryRow(cost = info.upgradeCost)
                            Spacer(modifier = Modifier.height(ClashDevDimens.xs))
                            TactilePrimaryButton(
                                text = "${stringResource(R.string.btn_upgrade)} (${stringResource(R.string.level_arrow_fmt, info.level, info.level + 1)} • ${stringResource(R.string.build_time_fmt, info.upgradeTimeSec)})",
                                enabled = info.canUpgrade,
                                iconAssetKey = "ui/icons/icon_builder",
                                disabledReason = if (!info.canUpgrade && info.upgradeError.isNotEmpty()) {
                                    stringResource(errorStringRes(info.upgradeError))
                                } else {
                                    null
                                },
                                onClick = { onUpgrade(info.id) },
                            )
                        }
                        if (info.canMove) {
                            Spacer(modifier = Modifier.height(ClashDevDimens.sm))
                            SmallActionPill(
                                text = stringResource(R.string.btn_move),
                                enabled = true,
                                bg = ClashDevColors.surfaceCard,
                                border = ClashDevColors.borderGold,
                                textColor = ClashDevColors.textPrimary,
                                onClick = { onMoveBuilding(info) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                if (info.workerKind.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(ClashDevDimens.sm))
                        Text(
                            text = stringResource(
                                R.string.workers_section,
                                info.assignedWorkers.size,
                                info.workerSlots,
                            ),
                            style = ClashDevTheme.typography.sectionHeader,
                            color = ClashDevColors.accentGold,
                        )
                    }
                    if (info.assignedWorkers.isEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.workers_empty),
                                style = ClashDevTheme.typography.bodyRegular,
                                color = ClashDevColors.textSecondary,
                            )
                        }
                    } else {
                        items(info.assignedWorkers, key = { it.id }) { worker ->
                            StoneCardFrame(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(ClashDevDimens.sm),
                            ) {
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
                                            assetKey = worker.type,
                                            contentDescription = stringResource(workerNameRes(worker.type)),
                                            size = ClashDevDimens.portraitSm,
                                        )
                                        Column {
                                            Text(
                                                text = "${stringResource(workerNameRes(worker.type))} ${stringResource(R.string.level_fmt, worker.level)}",
                                                style = ClashDevTheme.typography.cardTitle,
                                            )
                                            if (worker.upgradeRemainingMs > 0L) {
                                                Text(
                                                    text = stringResource(
                                                        R.string.worker_upgrading_fmt,
                                                        (worker.upgradeRemainingMs / 1000L).toInt(),
                                                    ),
                                                    style = ClashDevTheme.typography.microBadge,
                                                    color = ClashDevColors.accentAmber,
                                                )
                                            }
                                        }
                                    }
                                    SmallActionPill(
                                        text = "${stringResource(R.string.btn_upgrade_worker)} (${worker.upgradeFood})",
                                        enabled = worker.canUpgrade,
                                        bg = ClashDevColors.accentPrimary,
                                        border = ClashDevColors.borderDefault,
                                        textColor = ClashDevColors.textPrimary,
                                        onClick = { onUpgradeWorker(worker.id) },
                                    )
                                }
                            }
                        }
                    }
                    if (info.assignedWorkers.size < info.workerSlots) {
                        item {
                            CostSummaryRow(cost = info.hireCost)
                            Spacer(modifier = Modifier.height(ClashDevDimens.xs))
                            TactilePrimaryButton(
                                text = stringResource(R.string.btn_hire_worker),
                                enabled = info.canHireWorker,
                                onClick = { onHireWorker(info.workerKind, info.id) },
                            )
                        }
                        if (info.availableWorkers.isNotEmpty()) {
                            items(info.availableWorkers, key = { it.id }) { avail ->
                                SmallActionPill(
                                    text = "${stringResource(R.string.btn_assign_worker)}: ${stringResource(workerNameRes(avail.type))} ${stringResource(R.string.level_fmt, avail.level)}",
                                    enabled = true,
                                    bg = ClashDevColors.surfaceCard,
                                    border = ClashDevColors.borderGold,
                                    textColor = ClashDevColors.textPrimary,
                                    onClick = { onAssignWorker(avail.id, info.id) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
