package dev.clashdev.game.ui.base

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import dev.clashdev.game.R
import dev.clashdev.game.engine.QueueEntryUi
import dev.clashdev.game.engine.QueueUiState
import dev.clashdev.game.ui.components.BuilderProgressCard
import dev.clashdev.game.ui.components.CostSummaryRow
import dev.clashdev.game.ui.components.SmallActionPill
import dev.clashdev.game.ui.components.buildingNameRes
import dev.clashdev.game.ui.theme.ClashDevColors
import dev.clashdev.game.ui.theme.ClashDevDimens
import dev.clashdev.game.ui.theme.ClashDevShapes
import dev.clashdev.game.ui.theme.ClashDevTheme

/**
 * Right-anchored Multi-Builder & Upgrade Queue Drawer (SPEC §19.8, §30.1, DESIGN §5.3, REF-03).
 */
@Composable
fun BuildQueueDrawer(
    queueState: QueueUiState,
    onAddIdleBuilder: (projectId: String, builderId: String) -> Unit,
    onFinishNow: (projectId: String) -> Unit,
    onCancelProject: (id: String) -> Unit,
    onSetDesiredBuilders: (queueId: String, desired: Int) -> Unit,
    onMoveUp: (queueId: String, currentIndex: Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Surface(
            modifier = Modifier
                .width(ClashDevDimens.drawerWidth)
                .fillMaxHeight(),
            shape = ClashDevShapes.drawer,
            color = ClashDevColors.surfacePanelTranslucent,
            border = BorderStroke(ClashDevDimens.strokeGold, ClashDevColors.borderGold),
        ) {
            Column(modifier = Modifier.padding(ClashDevDimens.md)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(
                            R.string.slots_fmt,
                            queueState.waitingCount,
                            queueState.queueCapacity,
                        ),
                        style = ClashDevTheme.typography.sectionHeader,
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

                Spacer(modifier = Modifier.height(ClashDevDimens.sm))
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    item {
                        Text(
                            text = stringResource(R.string.drawer_active_projects),
                            style = ClashDevTheme.typography.sectionHeader,
                            color = ClashDevColors.textSecondary,
                        )
                    }
                    if (queueState.activeProjects.isEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.drawer_no_active),
                                style = ClashDevTheme.typography.bodyRegular,
                                color = ClashDevColors.textSecondary,
                            )
                        }
                    } else {
                        itemsIndexed(
                            queueState.activeProjects,
                            key = { _, p -> p.projectId },
                        ) { _, proj ->
                            val firstIdle = queueState.idleBuilderIds.firstOrNull()
                            BuilderProgressCard(
                                project = proj,
                                canAddBuilder = firstIdle != null,
                                onAddBuilder = {
                                    if (firstIdle != null) {
                                        onAddIdleBuilder(proj.projectId, firstIdle)
                                    }
                                },
                                onFinishNow = { onFinishNow(proj.projectId) },
                                onCancel = { onCancelProject(proj.projectId) },
                            )
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(ClashDevDimens.sm))
                        Text(
                            text = stringResource(R.string.drawer_upcoming_queue),
                            style = ClashDevTheme.typography.sectionHeader,
                            color = ClashDevColors.textSecondary,
                        )
                    }
                    if (queueState.upgradeQueue.isEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.drawer_no_queued),
                                style = ClashDevTheme.typography.bodyRegular,
                                color = ClashDevColors.textSecondary,
                            )
                        }
                    } else {
                        itemsIndexed(
                            queueState.upgradeQueue,
                            key = { _, q -> q.queueId },
                        ) { idx, entry ->
                            UpcomingQueueCard(
                                index = idx,
                                entry = entry,
                                maxBuilders = queueState.buildersTotal.coerceAtLeast(1),
                                onSetDesired = { n -> onSetDesiredBuilders(entry.queueId, n) },
                                onMoveUp = { onMoveUp(entry.queueId, idx) },
                                onCancel = { onCancelProject(entry.queueId) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpcomingQueueCard(
    index: Int,
    entry: QueueEntryUi,
    maxBuilders: Int,
    onSetDesired: (Int) -> Unit,
    onMoveUp: () -> Unit,
    onCancel: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ClashDevShapes.card,
        color = ClashDevColors.surfaceCard,
        border = BorderStroke(ClashDevDimens.strokeCard, ClashDevColors.borderDefault),
    ) {
        Column(
            modifier = Modifier.padding(ClashDevDimens.md),
            verticalArrangement = Arrangement.spacedBy(ClashDevDimens.xs),
        ) {
            Text(
                text = "#${index + 1} ${stringResource(buildingNameRes(entry.buildingType))} (${stringResource(R.string.level_fmt, entry.targetLevel)})",
                style = ClashDevTheme.typography.cardTitle,
            )
            CostSummaryRow(cost = entry.reservedCost)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.target_builders_fmt, entry.desiredBuilders),
                    style = ClashDevTheme.typography.microBadge,
                    color = ClashDevColors.textSecondary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.xs)) {
                    SmallActionPill(
                        text = stringResource(R.string.btn_minus),
                        enabled = entry.desiredBuilders > 1,
                        bg = ClashDevColors.surfacePanel,
                        border = ClashDevColors.borderDefault,
                        textColor = ClashDevColors.textPrimary,
                        onClick = { onSetDesired(entry.desiredBuilders - 1) },
                    )
                    SmallActionPill(
                        text = stringResource(R.string.btn_plus),
                        enabled = entry.desiredBuilders < maxBuilders,
                        bg = ClashDevColors.surfacePanel,
                        border = ClashDevColors.borderDefault,
                        textColor = ClashDevColors.textPrimary,
                        onClick = { onSetDesired(entry.desiredBuilders + 1) },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
            ) {
                SmallActionPill(
                    text = stringResource(R.string.btn_move_up),
                    enabled = index > 0,
                    bg = ClashDevColors.surfacePanel,
                    border = ClashDevColors.borderGold,
                    textColor = ClashDevColors.textPrimary,
                    onClick = onMoveUp,
                    modifier = Modifier.weight(1f),
                )
                SmallActionPill(
                    text = stringResource(R.string.btn_cancel_queued),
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
}
