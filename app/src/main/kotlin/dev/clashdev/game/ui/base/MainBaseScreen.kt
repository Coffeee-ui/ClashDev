package dev.clashdev.game.ui.base

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.clashdev.game.R
import dev.clashdev.game.engine.BuildMenuItemUi
import dev.clashdev.game.engine.BuildingInfoUiState
import dev.clashdev.game.engine.HudUiState
import dev.clashdev.game.engine.PlacementCheckUi
import dev.clashdev.game.engine.QueueUiState
import dev.clashdev.game.ui.components.ResourcePillBar
import dev.clashdev.game.ui.components.SmallActionPill
import dev.clashdev.game.ui.components.StatusBadgePill
import dev.clashdev.game.ui.components.ThumbActionButton
import dev.clashdev.game.ui.components.UiAssetIcon
import dev.clashdev.game.ui.components.buildingNameRes
import dev.clashdev.game.ui.components.crestAssetKey
import dev.clashdev.game.ui.components.errorStringRes
import dev.clashdev.game.ui.components.formatDurationSec
import dev.clashdev.game.ui.theme.ClashDevColors
import dev.clashdev.game.ui.theme.ClashDevDimens
import dev.clashdev.game.ui.theme.ClashDevShapes
import dev.clashdev.game.ui.theme.ClashDevTheme

sealed interface ActivePlacementMode {
    data object None : ActivePlacementMode
    data class PlacingBuilding(
        val item: BuildMenuItemUi,
        val tiles: List<Pair<Int, Int>>,
        val check: PlacementCheckUi,
    ) : ActivePlacementMode

    data class MovingBuilding(
        val building: BuildingInfoUiState,
    ) : ActivePlacementMode
}

/**
 * Main Base HUD overlay floating over the OpenGL ES 3.0 viewport (SPEC §12.3, §30.1, DESIGN §3, §5.1, REF-01).
 */
@Composable
fun MainBaseScreen(
    hud: HudUiState,
    queueState: QueueUiState,
    buildMenuItems: List<BuildMenuItemUi>,
    selectedBuilding: BuildingInfoUiState?,
    editMode: Boolean,
    placementMode: ActivePlacementMode,
    showBuildMenu: Boolean,
    showQueueDrawer: Boolean,
    showBuildingInfo: Boolean,
    showSettings: Boolean,
    noticeMessage: String?,
    onToggleEditMode: () -> Unit,
    onOpenBuildMenu: () -> Unit,
    onCloseBuildMenu: () -> Unit,
    onSelectBuildItem: (BuildMenuItemUi) -> Unit,
    onConfirmPlacement: () -> Unit,
    onCancelPlacement: () -> Unit,
    onOpenQueueDrawer: () -> Unit,
    onCloseQueueDrawer: () -> Unit,
    onOpenBuildingInfo: () -> Unit,
    onCloseBuildingInfo: () -> Unit,
    onStartMoveSelected: (BuildingInfoUiState) -> Unit,
    onUpgradeBuilding: (String) -> Unit,
    onRebuildGoldMine: () -> Unit,
    onAddBuilder: (projectId: String, builderId: String) -> Unit,
    onFinishNow: (projectId: String) -> Unit,
    onCancelProject: (id: String) -> Unit,
    onSetDesiredBuilders: (queueId: String, desired: Int) -> Unit,
    onReorderQueue: (queueId: String, newIndex: Int) -> Unit,
    onHireWorker: (kind: String, buildingId: String) -> Unit,
    onAssignWorker: (workerId: String, buildingId: String) -> Unit,
    onUpgradeWorker: (workerId: String) -> Unit,
    raidGraceSec: Int?,
    lanEnabled: Boolean,
    lanPeerCount: Int,
    onOpenLanDrawer: () -> Unit,
    onOpenArmy: () -> Unit,
    onOpenCampaign: () -> Unit,
    onCallRaidEarly: () -> Unit,
    onDefendNow: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = ClashDevDimens.xl, vertical = ClashDevDimens.sm),
    ) {
        // Top HUD Strip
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
                        text = stringResource(R.string.th_level_fmt, hud.townHallLevel),
                        iconAssetKey = crestAssetKey(hud.crestId),
                    )
                    StatusBadgePill(
                        text = stringResource(R.string.builders_fmt, hud.buildersBusy, hud.buildersTotal),
                        iconAssetKey = "ui/icons/icon_builder",
                        onClick = onOpenQueueDrawer,
                    )
                    StatusBadgePill(
                        text = stringResource(R.string.queue_fmt, hud.queueWaiting, hud.queueCapacity),
                        iconAssetKey = "ui/icons/icon_queue",
                        onClick = onOpenQueueDrawer,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val isRaidReady = hud.raidState == "ready"
                    StatusBadgePill(
                        text = when {
                            isRaidReady && raidGraceSec != null -> stringResource(R.string.raid_grace_fmt, raidGraceSec)
                            isRaidReady -> stringResource(R.string.raid_ready)
                            else -> stringResource(R.string.raid_in_fmt, formatDurationSec(hud.secondsUntilNextRaid))
                        },
                        borderColor = if (isRaidReady) ClashDevColors.accentDanger else ClashDevColors.borderDefault,
                        textColor = if (isRaidReady) ClashDevColors.accentDanger else ClashDevColors.textPrimary,
                        iconAssetKey = if (isRaidReady) "ui/icons/icon_raid" else "ui/icons/icon_timer",
                    )
                    if (hud.isBossWaveNext) {
                        StatusBadgePill(
                            text = stringResource(R.string.boss_wave),
                            borderColor = ClashDevColors.accentDanger,
                            textColor = ClashDevColors.accentDanger,
                            iconAssetKey = "ui/icons/icon_boss_crown",
                        )
                    }
                    if (isRaidReady) {
                        SmallActionPill(
                            text = stringResource(R.string.btn_defend_now),
                            enabled = true,
                            bg = ClashDevColors.accentDanger,
                            border = ClashDevColors.borderGold,
                            textColor = ClashDevColors.textPrimary,
                            onClick = onDefendNow,
                        )
                    } else if (hud.canCallEarly) {
                        SmallActionPill(
                            text = stringResource(R.string.btn_call_early),
                            enabled = true,
                            bg = ClashDevColors.surfaceCard,
                            border = ClashDevColors.borderGold,
                            textColor = ClashDevColors.accentGold,
                            onClick = onCallRaidEarly,
                        )
                    }
                    StatusBadgePill(
                        text = if (lanPeerCount > 0) {
                            stringResource(R.string.lan_pill_nearby_fmt, lanPeerCount)
                        } else {
                            stringResource(R.string.lan_pill_idle)
                        },
                        borderColor = if (lanPeerCount > 0 || lanEnabled) {
                            ClashDevColors.accentLan
                        } else {
                            ClashDevColors.borderDefault
                        },
                        textColor = if (lanPeerCount > 0 || lanEnabled) {
                            ClashDevColors.accentLan
                        } else {
                            ClashDevColors.textSecondary
                        },
                        iconAssetKey = "ui/icons/icon_lan",
                        onClick = onOpenLanDrawer,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ResourcePillBar(resources = hud.resources)
                Surface(
                    shape = ClashDevShapes.pill,
                    color = ClashDevColors.surfaceStone.copy(alpha = 0.94f),
                    shadowElevation = ClashDevDimens.shadowElevation,
                    border = BorderStroke(ClashDevDimens.strokeThin, ClashDevColors.borderGold),
                ) {
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.size(ClashDevDimens.minTouchTarget),
                    ) {
                        UiAssetIcon(
                            assetKey = "ui/icons/icon_settings",
                            contentDescription = stringResource(R.string.btn_settings),
                            size = ClashDevDimens.iconMd,
                        )
                    }
                }
            }
        }

        // Transient error / notice banner
        if (!noticeMessage.isNullOrEmpty()) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = ClashDevDimens.thumbButtonSize),
                shape = ClashDevShapes.pill,
                color = ClashDevColors.surfacePanel,
                border = BorderStroke(ClashDevDimens.strokeThin, ClashDevColors.accentDanger),
            ) {
                Text(
                    text = noticeMessage,
                    style = ClashDevTheme.typography.bodyRegular,
                    color = ClashDevColors.accentDanger,
                    modifier = Modifier.padding(horizontal = ClashDevDimens.lg, vertical = ClashDevDimens.sm),
                )
            }
        }

        // Bottom Left Thumb Action (Edit Base)
        if (placementMode is ActivePlacementMode.None && !showBuildMenu) {
            ThumbActionButton(
                label = stringResource(if (editMode) R.string.btn_done_edit else R.string.btn_edit_base),
                iconRes = R.drawable.ic_edit,
                highlighted = editMode,
                onClick = onToggleEditMode,
                modifier = Modifier.align(Alignment.BottomStart),
            )
        }

        // Bottom Right Thumb Dock (Army, Build, Attack)
        if (placementMode is ActivePlacementMode.None && !showBuildMenu) {
            Row(
                modifier = Modifier.align(Alignment.BottomEnd),
                horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.md),
            ) {
                ThumbActionButton(
                    label = stringResource(R.string.btn_army),
                    iconRes = R.drawable.ic_army,
                    onClick = onOpenArmy,
                )
                ThumbActionButton(
                    label = stringResource(R.string.btn_build),
                    iconRes = R.drawable.ic_build,
                    onClick = onOpenBuildMenu,
                )
                ThumbActionButton(
                    label = stringResource(R.string.btn_attack),
                    iconRes = R.drawable.ic_attack,
                    onClick = onOpenCampaign,
                )
            }
        }

        // Contextual Selection Bar when a building is tapped (DESIGN §5.1)
        if (selectedBuilding != null && placementMode is ActivePlacementMode.None && !showBuildMenu && !showBuildingInfo) {
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter),
                shape = ClashDevShapes.card,
                color = ClashDevColors.surfacePanelTranslucent,
                border = BorderStroke(ClashDevDimens.strokeGold, ClashDevColors.borderGold),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = ClashDevDimens.md, vertical = ClashDevDimens.sm),
                    horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "${stringResource(buildingNameRes(selectedBuilding.type))} ${stringResource(R.string.level_fmt, selectedBuilding.level)}",
                            style = ClashDevTheme.typography.cardTitle,
                        )
                        Text(
                            text = stringResource(R.string.hp_fmt, selectedBuilding.hp, selectedBuilding.maxHp),
                            style = ClashDevTheme.typography.microBadge,
                            color = ClashDevColors.textSecondary,
                        )
                    }
                    SmallActionPill(
                        text = stringResource(R.string.btn_ok),
                        enabled = true,
                        bg = ClashDevColors.surfaceCard,
                        border = ClashDevColors.borderGold,
                        textColor = ClashDevColors.textPrimary,
                        onClick = onOpenBuildingInfo,
                    )
                    if (selectedBuilding.canMove) {
                        SmallActionPill(
                            text = stringResource(R.string.btn_move),
                            enabled = true,
                            bg = ClashDevColors.surfaceCard,
                            border = ClashDevColors.borderDefault,
                            textColor = ClashDevColors.textPrimary,
                            onClick = { onStartMoveSelected(selectedBuilding) },
                        )
                    }
                    if (selectedBuilding.type == "barracks" && selectedBuilding.state != "constructing") {
                        SmallActionPill(
                            text = stringResource(R.string.btn_train),
                            enabled = true,
                            bg = ClashDevColors.surfaceCard,
                            border = ClashDevColors.borderGold,
                            textColor = ClashDevColors.accentGold,
                            onClick = onOpenArmy,
                        )
                    }
                    if (selectedBuilding.canUpgrade) {
                        SmallActionPill(
                            text = stringResource(R.string.btn_upgrade),
                            enabled = true,
                            bg = ClashDevColors.accentPrimary,
                            border = ClashDevColors.borderDefault,
                            textColor = ClashDevColors.textPrimary,
                            onClick = { onUpgradeBuilding(selectedBuilding.id) },
                        )
                    }
                }
            }
        }

        // Placement Ghost Mode or Move Mode Bar (SPEC §30.1, §30.4: ✓ / ✗ non-color cue)
        when (placementMode) {
            is ActivePlacementMode.PlacingBuilding -> {
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter),
                    shape = ClashDevShapes.card,
                    color = ClashDevColors.surfacePanelTranslucent,
                    border = BorderStroke(
                        ClashDevDimens.strokeGold,
                        if (placementMode.check.valid) ClashDevColors.accentPrimary else ClashDevColors.accentDanger,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = ClashDevDimens.md, vertical = ClashDevDimens.sm),
                        horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        UiAssetIcon(
                            assetKey = if (placementMode.check.valid) "ui/icons/icon_check" else "ui/icons/icon_close",
                            contentDescription = stringResource(
                                if (placementMode.check.valid) R.string.btn_confirm else errorStringRes(placementMode.check.code),
                            ),
                            size = ClashDevDimens.iconMd,
                        )
                        Column {
                            val hint = if (placementMode.item.type == "wall") {
                                stringResource(R.string.placement_wall_line_hint, placementMode.tiles.size)
                            } else {
                                stringResource(
                                    R.string.placement_building_hint,
                                    stringResource(buildingNameRes(placementMode.item.type)),
                                )
                            }
                            Text(text = hint, style = ClashDevTheme.typography.cardTitle)
                            if (!placementMode.check.valid) {
                                Text(
                                    text = stringResource(errorStringRes(placementMode.check.code)),
                                    style = ClashDevTheme.typography.microBadge,
                                    color = ClashDevColors.accentDanger,
                                )
                            }
                        }
                        SmallActionPill(
                            text = stringResource(R.string.btn_confirm),
                            enabled = placementMode.check.valid && placementMode.tiles.isNotEmpty(),
                            bg = ClashDevColors.accentPrimary,
                            border = ClashDevColors.borderDefault,
                            textColor = ClashDevColors.textPrimary,
                            onClick = onConfirmPlacement,
                        )
                        SmallActionPill(
                            text = stringResource(R.string.btn_cancel),
                            enabled = true,
                            bg = ClashDevColors.surfaceCard,
                            border = ClashDevColors.accentDanger,
                            textColor = ClashDevColors.accentDanger,
                            onClick = onCancelPlacement,
                        )
                    }
                }
            }

            is ActivePlacementMode.MovingBuilding -> {
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter),
                    shape = ClashDevShapes.card,
                    color = ClashDevColors.surfacePanelTranslucent,
                    border = BorderStroke(ClashDevDimens.strokeGold, ClashDevColors.borderGold),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = ClashDevDimens.md, vertical = ClashDevDimens.sm),
                        horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(
                                R.string.move_building_hint,
                                stringResource(buildingNameRes(placementMode.building.type)),
                            ),
                            style = ClashDevTheme.typography.cardTitle,
                        )
                        SmallActionPill(
                            text = stringResource(R.string.btn_cancel),
                            enabled = true,
                            bg = ClashDevColors.surfaceCard,
                            border = ClashDevColors.accentDanger,
                            textColor = ClashDevColors.accentDanger,
                            onClick = onCancelPlacement,
                        )
                    }
                }
            }

            ActivePlacementMode.None -> {}
        }

        if (showBuildMenu) {
            BuildMenuSheet(
                items = buildMenuItems,
                onSelectItem = onSelectBuildItem,
                onClose = onCloseBuildMenu,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        if (showQueueDrawer) {
            BuildQueueDrawer(
                queueState = queueState,
                onAddIdleBuilder = onAddBuilder,
                onFinishNow = onFinishNow,
                onCancelProject = onCancelProject,
                onSetDesiredBuilders = onSetDesiredBuilders,
                onMoveUp = onReorderQueue,
                onClose = onCloseQueueDrawer,
            )
        }

        if (showBuildingInfo && selectedBuilding != null && !showQueueDrawer && !showSettings) {
            BuildingInfoSheet(
                info = selectedBuilding,
                firstIdleBuilderId = queueState.idleBuilderIds.firstOrNull(),
                onUpgrade = onUpgradeBuilding,
                onRebuildGoldMine = onRebuildGoldMine,
                onMoveBuilding = onStartMoveSelected,
                onAddBuilder = onAddBuilder,
                onFinishNow = onFinishNow,
                onCancelProject = onCancelProject,
                onHireWorker = onHireWorker,
                onAssignWorker = onAssignWorker,
                onUpgradeWorker = onUpgradeWorker,
                onClose = onCloseBuildingInfo,
            )
        }
    }
}
