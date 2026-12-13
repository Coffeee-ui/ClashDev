package dev.clashdev.game

import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.clashdev.game.engine.BootState
import dev.clashdev.game.engine.EngineCommand
import dev.clashdev.game.engine.PlacementCheckUi
import dev.clashdev.game.render.GameSurfaceView
import dev.clashdev.game.render.IsoRenderer
import dev.clashdev.game.render.PlacementOverlay
import dev.clashdev.game.session.GameSessionMode
import dev.clashdev.game.ui.army.ArmyScreen
import dev.clashdev.game.ui.base.ActivePlacementMode
import dev.clashdev.game.ui.base.CorruptSaveDialog
import dev.clashdev.game.ui.base.MainBaseScreen
import dev.clashdev.game.ui.base.SettingsDialog
import dev.clashdev.game.ui.base.WelcomeBackDialog
import dev.clashdev.game.ui.battle.BattleHudScreen
import dev.clashdev.game.ui.battle.BattleResultModal
import dev.clashdev.game.ui.battle.PausedBattleDialog
import dev.clashdev.game.ui.battle.ResumeCheckpointDialog
import dev.clashdev.game.ui.campaign.CampaignMapScreen
import dev.clashdev.game.ui.components.errorStringRes
import dev.clashdev.game.ui.loading.SplashLoaderScreen
import dev.clashdev.game.ui.onboarding.ChiefRegistrationModal
import dev.clashdev.game.ui.theme.ClashDevTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var isoRenderer: IsoRenderer
    private var lastBackPressMs: Long = 0L

    override fun onPause() {
        super.onPause()
        (application as? ClashDevApp)?.engineHost?.onActivityPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveFullscreen()

        val app = application as ClashDevApp
        val engineHost = app.engineHost
        isoRenderer = IsoRenderer(engineHost)

        setContent {
            val bootState by engineHost.bootState.collectAsState()
            val hud by engineHost.hud.collectAsState()
            val buildMenu by engineHost.buildMenu.collectAsState()
            val queue by engineHost.queue.collectAsState()
            val selectedBuilding by engineHost.selectedBuilding.collectAsState()
            val settings by engineHost.settings.collectAsState()
            val welcomeBack by engineHost.welcomeBack.collectAsState()
            val lastErrorCode by engineHost.lastErrorCode.collectAsState()
            val sessionMode by engineHost.sessionMode.collectAsState()
            val army by engineHost.army.collectAsState()
            val barracks by engineHost.barracks.collectAsState()
            val resourceBuildings by engineHost.resourceBuildings.collectAsState()
            val battleHud by engineHost.battleHud.collectAsState()
            val battleResult by engineHost.battleResult.collectAsState()
            val battlePaused by engineHost.battlePaused.collectAsState()
            val battleSpeed2x by engineHost.battleSpeed2x.collectAsState()
            val pendingCheckpoint by engineHost.pendingCheckpoint.collectAsState()
            val raidGraceSec by engineHost.raidGraceSec.collectAsState()
            val campaignMap by engineHost.campaignMap.collectAsState()
            val battleCards by engineHost.battleCards.collectAsState()
            val selectedBattleCardKey by engineHost.selectedBattleCardKey.collectAsState()
            val deployFeedback by engineHost.deployFeedback.collectAsState()

            val scope = rememberCoroutineScope()
            val context = LocalContext.current
            val resources = LocalResources.current

            var editMode by remember { mutableStateOf(false) }
            var showBuildMenu by remember { mutableStateOf(false) }
            var showQueueDrawer by remember { mutableStateOf(false) }
            var showBuildingInfo by remember { mutableStateOf(false) }
            var showArmyScreen by remember { mutableStateOf(false) }
            var showCampaignMap by remember { mutableStateOf(false) }
            var returnToCampaignOnCommit by remember { mutableStateOf(false) }
            var showSettings by remember { mutableStateOf(false) }
            var placementMode by remember { mutableStateOf<ActivePlacementMode>(ActivePlacementMode.None) }
            var registrationError by remember { mutableStateOf<String?>(null) }

            LaunchedEffect(selectedBuilding, settings.colorblind) {
                isoRenderer.colorblindMode = settings.colorblind
                isoRenderer.selectedEntityNumericId = selectedBuilding?.id?.substringAfterLast('_')?.toIntOrNull()
            }

            LaunchedEffect(sessionMode) {
                val isCampaign = sessionMode == GameSessionMode.CAMPAIGN
                isoRenderer.campaignOpenGrassMode = isCampaign
                isoRenderer.showDeployBand = isCampaign
                if (isCampaign) {
                    isoRenderer.camera.focusTile(20f, 20f)
                    showCampaignMap = false
                    returnToCampaignOnCommit = true
                }
            }

            LaunchedEffect(deployFeedback) {
                deployFeedback?.let { fb ->
                    isoRenderer.pushDeployFeedback(fb.tx, fb.ty, fb.valid)
                }
            }

            LaunchedEffect(placementMode) {
                val overlay = when (val pm = placementMode) {
                    is ActivePlacementMode.PlacingBuilding -> PlacementOverlay(
                        active = true,
                        tiles = pm.tiles,
                        width = pm.item.width,
                        height = pm.item.height,
                        valid = pm.check.valid,
                    )
                    is ActivePlacementMode.MovingBuilding -> PlacementOverlay(
                        active = true,
                        tiles = listOf(pm.building.gridX to pm.building.gridY),
                        width = pm.building.width,
                        height = pm.building.height,
                        valid = true,
                    )
                    ActivePlacementMode.None -> PlacementOverlay()
                }
                isoRenderer.setPlacementOverlay(overlay)
            }

            LaunchedEffect(lastErrorCode) {
                if (lastErrorCode != null) {
                    delay(2600L)
                    engineHost.clearError()
                }
            }

            // Back handling per SPEC §30.2
            onBackPressedDispatcher.addCallback(
                this,
                object : OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() {
                        if (sessionMode == GameSessionMode.RAID || sessionMode == GameSessionMode.CAMPAIGN) {
                            if (battleResult == null) {
                                engineHost.setBattlePaused(!battlePaused)
                            }
                            return
                        }
                        when {
                            showSettings -> showSettings = false
                            showCampaignMap -> showCampaignMap = false
                            showArmyScreen -> showArmyScreen = false
                            showQueueDrawer -> showQueueDrawer = false
                            showBuildingInfo -> showBuildingInfo = false
                            showBuildMenu -> showBuildMenu = false
                            placementMode !is ActivePlacementMode.None -> placementMode = ActivePlacementMode.None
                            editMode -> editMode = false
                            selectedBuilding != null -> engineHost.clearSelectedBuilding()
                            else -> {
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastBackPressMs <= 2000L) {
                                    finish()
                                } else {
                                    lastBackPressMs = now
                                    Toast.makeText(
                                        context,
                                        resources.getString(R.string.press_back_again_to_exit),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                        }
                    }
                },
            )

            ClashDevTheme(textScalePct = settings.textScale) {
                Box(modifier = Modifier.fillMaxSize()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            GameSurfaceView(
                                context = ctx,
                                renderer = isoRenderer,
                                onTapTile = { tx, ty ->
                                    scope.launch {
                                        if (sessionMode != GameSessionMode.BASE) return@launch
                                        when (val pm = placementMode) {
                                            is ActivePlacementMode.PlacingBuilding -> {
                                                if (pm.item.type == "wall") {
                                                    val nextTiles = if (pm.tiles.contains(tx to ty)) {
                                                        pm.tiles
                                                    } else {
                                                        pm.tiles + (tx to ty)
                                                    }
                                                    val chk = engineHost.validatePlacement("wall", tx, ty)
                                                    placementMode = pm.copy(tiles = nextTiles, check = chk)
                                                } else {
                                                    val chk = engineHost.validatePlacement(pm.item.type, tx, ty)
                                                    placementMode = pm.copy(tiles = listOf(tx to ty), check = chk)
                                                }
                                            }
                                            is ActivePlacementMode.MovingBuilding -> {
                                                val res = engineHost.execute(
                                                    EngineCommand.MoveBuilding(pm.building.id, tx, ty),
                                                )
                                                if (res.ok) {
                                                    placementMode = ActivePlacementMode.None
                                                    engineHost.queryBuildingById(pm.building.id)
                                                }
                                            }
                                            ActivePlacementMode.None -> {
                                                val info = engineHost.queryBuildingAtTile(tx, ty)
                                                if (info == null) {
                                                    showBuildingInfo = false
                                                } else if (editMode && info.canMove) {
                                                    placementMode = ActivePlacementMode.MovingBuilding(info)
                                                }
                                            }
                                        }
                                    }
                                },
                                onDragTile = { tx, ty ->
                                    val pm = placementMode
                                    if (pm is ActivePlacementMode.PlacingBuilding && pm.item.type == "wall") {
                                        if (!pm.tiles.contains(tx to ty) && tx in 0..39 && ty in 0..39) {
                                            scope.launch {
                                                val chk = engineHost.validatePlacement("wall", tx, ty)
                                                val cur = placementMode
                                                if (cur is ActivePlacementMode.PlacingBuilding && cur.item.type == "wall") {
                                                    if (!cur.tiles.contains(tx to ty)) {
                                                        placementMode = cur.copy(
                                                            tiles = cur.tiles + (tx to ty),
                                                            check = chk,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                },
                                isDragPlacementActive = {
                                    val pm = placementMode
                                    sessionMode == GameSessionMode.BASE &&
                                        pm is ActivePlacementMode.PlacingBuilding && pm.item.type == "wall"
                                },
                                isDeploymentActive = {
                                    sessionMode == GameSessionMode.CAMPAIGN &&
                                        battleHud?.canDeploy == true &&
                                        !battlePaused &&
                                        battleResult == null
                                },
                                onDeployTap = { tx, ty ->
                                    engineHost.deploySelectedCardAtTile(tx, ty)
                                },
                                onDoubleTapTownHall = {
                                    scope.launch {
                                        engineHost.queryBuildingAtTile(19, 19)
                                    }
                                },
                            )
                        },
                    )

                    when (val state = bootState) {
                        is BootState.Loading -> {
                            SplashLoaderScreen(
                                progress = state.progress,
                                stepKey = state.stepKey,
                            )
                        }

                        is BootState.SaveCorrupt -> {
                            CorruptSaveDialog(
                                canRestoreBackup = state.canRestoreBackup,
                                onRestoreBackup = { engineHost.restoreBackupOrReset(restoreBackup = true) },
                                onNewVillage = { engineHost.restoreBackupOrReset(restoreBackup = false) },
                            )
                        }

                        BootState.NeedsRegistration -> {
                            ChiefRegistrationModal(
                                errorMessage = registrationError,
                                onFoundVillage = { chief, village, crest, lan ->
                                    scope.launch {
                                        val res = engineHost.execute(
                                            EngineCommand.NewGame(chief, village, crest, lan),
                                        )
                                        if (!res.ok) {
                                            registrationError = getString(errorStringRes(res.code))
                                        } else {
                                            registrationError = null
                                            isoRenderer.camera.focusTile(20f, 20f)
                                        }
                                    }
                                },
                            )
                        }

                        BootState.Ready -> {
                            val errText = lastErrorCode?.let { getString(errorStringRes(it)) }
                            val activeBattleHud = battleHud
                            val inBattle = sessionMode == GameSessionMode.RAID || sessionMode == GameSessionMode.CAMPAIGN
                            if (inBattle && activeBattleHud != null) {
                                BattleHudScreen(
                                    battleHud = activeBattleHud,
                                    battleCards = battleCards,
                                    selectedCardKey = selectedBattleCardKey,
                                    speed2x = battleSpeed2x,
                                    onToggleSpeed2x = { engineHost.toggleBattleSpeed2x() },
                                    onSelectCard = { engineHost.selectBattleCard(it) },
                                    onHeroRally = {
                                        scope.launch { engineHost.execute(EngineCommand.UseHeroRally) }
                                    },
                                    onPause = { engineHost.setBattlePaused(true) },
                                    onRetreat = {
                                        scope.launch { engineHost.execute(EngineCommand.Retreat) }
                                    },
                                )

                                if (battlePaused && battleResult == null) {
                                    PausedBattleDialog(
                                        onResume = { engineHost.setBattlePaused(false) },
                                        onRetreat = {
                                            scope.launch { engineHost.execute(EngineCommand.Retreat) }
                                        },
                                    )
                                }

                                val res = battleResult
                                if (res != null) {
                                    BattleResultModal(
                                        result = res,
                                        onContinue = {
                                            val reopenCampaign = returnToCampaignOnCommit && res.mode == "campaign"
                                            returnToCampaignOnCommit = false
                                            engineHost.commitActiveBattle()
                                            if (reopenCampaign) {
                                                engineHost.refreshCampaignMap()
                                                showCampaignMap = true
                                            }
                                        },
                                    )
                                }
                            } else {
                                MainBaseScreen(
                                    hud = hud,
                                    queueState = queue,
                                    buildMenuItems = buildMenu,
                                    selectedBuilding = selectedBuilding,
                                    editMode = editMode,
                                    placementMode = placementMode,
                                    showBuildMenu = showBuildMenu,
                                    showQueueDrawer = showQueueDrawer,
                                    showBuildingInfo = showBuildingInfo,
                                    showSettings = showSettings,
                                    noticeMessage = errText,
                                    onToggleEditMode = { editMode = !editMode },
                                    onOpenBuildMenu = {
                                        showBuildMenu = true
                                        showQueueDrawer = false
                                        showBuildingInfo = false
                                        showArmyScreen = false
                                    },
                                    onCloseBuildMenu = { showBuildMenu = false },
                                    onSelectBuildItem = { item ->
                                        showBuildMenu = false
                                        scope.launch {
                                            val defaultX = 10
                                            val defaultY = 10
                                            val chk = engineHost.validatePlacement(item.type, defaultX, defaultY)
                                            placementMode = ActivePlacementMode.PlacingBuilding(
                                                item = item,
                                                tiles = if (item.type == "wall") emptyList() else listOf(defaultX to defaultY),
                                                check = if (item.type == "wall") PlacementCheckUi(true, "OK") else chk,
                                            )
                                        }
                                    },
                                    onConfirmPlacement = {
                                        val pm = placementMode
                                        if (pm is ActivePlacementMode.PlacingBuilding) {
                                            scope.launch {
                                                val res = if (pm.item.type == "wall") {
                                                    engineHost.execute(EngineCommand.PlaceWallLine(pm.tiles))
                                                } else {
                                                    val (tx, ty) = pm.tiles.first()
                                                    engineHost.execute(EngineCommand.PlaceBuilding(pm.item.type, tx, ty))
                                                }
                                                if (res.ok) {
                                                    placementMode = ActivePlacementMode.None
                                                }
                                            }
                                        }
                                    },
                                    onCancelPlacement = { placementMode = ActivePlacementMode.None },
                                    onOpenQueueDrawer = {
                                        showQueueDrawer = true
                                        showBuildingInfo = false
                                        showBuildMenu = false
                                    },
                                    onCloseQueueDrawer = { showQueueDrawer = false },
                                    onOpenBuildingInfo = { showBuildingInfo = true },
                                    onCloseBuildingInfo = { showBuildingInfo = false },
                                    onStartMoveSelected = { info ->
                                        showBuildingInfo = false
                                        placementMode = ActivePlacementMode.MovingBuilding(info)
                                    },
                                    onUpgradeBuilding = { id ->
                                        scope.launch { engineHost.execute(EngineCommand.UpgradeBuilding(id)) }
                                    },
                                    onRebuildGoldMine = {
                                        scope.launch { engineHost.execute(EngineCommand.RebuildGoldMine()) }
                                    },
                                    onAddBuilder = { pid, bid ->
                                        scope.launch { engineHost.execute(EngineCommand.AddBuilder(pid, bid)) }
                                    },
                                    onFinishNow = { pid ->
                                        scope.launch { engineHost.execute(EngineCommand.FinishNow("project", pid)) }
                                    },
                                    onCancelProject = { id ->
                                        scope.launch { engineHost.execute(EngineCommand.CancelProject(id)) }
                                    },
                                    onSetDesiredBuilders = { qid, n ->
                                        scope.launch { engineHost.execute(EngineCommand.SetDesiredBuilders(qid, n)) }
                                    },
                                    onReorderQueue = { qid, idx ->
                                        val targetIdx = (idx - 1).coerceAtLeast(0)
                                        scope.launch { engineHost.execute(EngineCommand.ReorderQueue(qid, targetIdx)) }
                                    },
                                    onHireWorker = { kind, bid ->
                                        scope.launch { engineHost.execute(EngineCommand.HireWorker(kind, bid)) }
                                    },
                                    onAssignWorker = { wid, bid ->
                                        scope.launch { engineHost.execute(EngineCommand.AssignWorker(wid, bid)) }
                                    },
                                    onUpgradeWorker = { wid ->
                                        scope.launch { engineHost.execute(EngineCommand.UpgradeWorker(wid)) }
                                    },
                                    raidGraceSec = raidGraceSec,
                                    onOpenArmy = {
                                        showArmyScreen = true
                                        showCampaignMap = false
                                        showBuildMenu = false
                                        showQueueDrawer = false
                                        showBuildingInfo = false
                                    },
                                    onOpenCampaign = {
                                        engineHost.refreshCampaignMap()
                                        showCampaignMap = true
                                        showArmyScreen = false
                                        showBuildMenu = false
                                        showQueueDrawer = false
                                        showBuildingInfo = false
                                    },
                                    onCallRaidEarly = {
                                        scope.launch { engineHost.execute(EngineCommand.CallRaidEarly) }
                                    },
                                    onDefendNow = { engineHost.defendNow() },
                                    onOpenSettings = { showSettings = true },
                                    onDeferredFeatureClick = {
                                        Toast.makeText(
                                            context,
                                            resources.getString(R.string.phase_later_notice),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    },
                                )

                                if (showArmyScreen) {
                                    ArmyScreen(
                                        army = army,
                                        barracks = barracks,
                                        resourceBuildings = resourceBuildings,
                                        foodTotal = hud.resources.food,
                                        onTrainUnit = { type, count ->
                                            scope.launch { engineHost.execute(EngineCommand.TrainUnit(type, count)) }
                                        },
                                        onCancelTrain = { qid ->
                                            scope.launch { engineHost.execute(EngineCommand.CancelTrain(qid)) }
                                        },
                                        onFinishTrainNow = { qid ->
                                            scope.launch { engineHost.execute(EngineCommand.FinishNow("training", qid)) }
                                        },
                                        onTrainHeroGold = { gold ->
                                            scope.launch { engineHost.execute(EngineCommand.TrainHeroGold(gold)) }
                                        },
                                        onFinishHeroRecovery = {
                                            scope.launch { engineHost.execute(EngineCommand.FinishNow("hero_recovery", "hero_01")) }
                                        },
                                        onHireWorker = { kind, bid ->
                                            scope.launch { engineHost.execute(EngineCommand.HireWorker(kind, bid)) }
                                        },
                                        onAssignWorker = { wid, bid ->
                                            scope.launch { engineHost.execute(EngineCommand.AssignWorker(wid, bid)) }
                                        },
                                        onUpgradeWorker = { wid ->
                                            scope.launch { engineHost.execute(EngineCommand.UpgradeWorker(wid)) }
                                        },
                                        onClose = { showArmyScreen = false },
                                    )
                                }

                                if (showCampaignMap) {
                                    CampaignMapScreen(
                                        campaignMap = campaignMap,
                                        onStartBattle = { lvId ->
                                            returnToCampaignOnCommit = true
                                            engineHost.startCampaignBattle(lvId)
                                        },
                                        onClose = { showCampaignMap = false },
                                    )
                                }

                                if (showSettings) {
                                    SettingsDialog(
                                        settings = settings,
                                        onSetSetting = { key, value ->
                                            scope.launch {
                                                engineHost.execute(EngineCommand.SetSetting(key, value))
                                            }
                                        },
                                        onClose = { showSettings = false },
                                    )
                                }

                                val cp = pendingCheckpoint
                                if (cp != null) {
                                    ResumeCheckpointDialog(
                                        checkpoint = cp,
                                        onResumeBattle = { engineHost.resumePendingCheckpoint() },
                                        onDeclineRetreat = { engineHost.declinePendingCheckpoint() },
                                    )
                                }

                                val wb = welcomeBack
                                if (wb != null && wb.showModal) {
                                    WelcomeBackDialog(
                                        chiefName = hud.chiefName,
                                        summary = wb,
                                        onDismiss = { engineHost.dismissWelcomeBack() },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
