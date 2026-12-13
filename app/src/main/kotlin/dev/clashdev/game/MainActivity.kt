package dev.clashdev.game

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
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
import dev.clashdev.game.audio.MusicTrack
import dev.clashdev.game.audio.SfxEvent
import dev.clashdev.game.engine.BootState
import dev.clashdev.game.engine.EngineCommand
import dev.clashdev.game.engine.PlacementCheckUi
import dev.clashdev.game.lan.LanDiscovery
import dev.clashdev.game.lan.LanNoticeKind
import dev.clashdev.game.render.GameSurfaceView
import dev.clashdev.game.render.IsoRenderer
import dev.clashdev.game.render.PlacementOverlay
import dev.clashdev.game.session.GameSessionMode
import dev.clashdev.game.ui.army.ArmyScreen
import dev.clashdev.game.ui.base.ActivePlacementMode
import dev.clashdev.game.ui.base.CorruptSaveDialog
import dev.clashdev.game.ui.base.MainBaseScreen
import dev.clashdev.game.ui.base.WelcomeBackDialog
import dev.clashdev.game.ui.settings.SettingsScreen
import dev.clashdev.game.ui.battle.BattleHudScreen
import dev.clashdev.game.ui.battle.BattleResultModal
import dev.clashdev.game.ui.battle.PausedBattleDialog
import dev.clashdev.game.ui.battle.ResumeCheckpointDialog
import dev.clashdev.game.ui.campaign.CampaignMapScreen
import dev.clashdev.game.ui.components.AssetUiBitmapCache
import dev.clashdev.game.ui.components.WorldFloatingPopupsOverlay
import dev.clashdev.game.ui.components.errorStringRes
import dev.clashdev.game.ui.lan.LanDrawer
import dev.clashdev.game.ui.lan.VisitOverlay
import dev.clashdev.game.ui.loading.CompactSpinnerOverlay
import dev.clashdev.game.ui.loading.SplashLoaderScreen
import dev.clashdev.game.ui.onboarding.ChiefRegistrationModal
import dev.clashdev.game.ui.ota.UpdateDialog
import dev.clashdev.game.ui.theme.ClashDevTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var isoRenderer: IsoRenderer
    private var lastBackPressMs: Long = 0L
    private var pendingEnableLanOnPermission: Boolean = false

    private val lanPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val lanSvc = (application as? ClashDevApp)?.lanService ?: return@registerForActivityResult
            lanSvc.onPermissionResult(granted)
            if (granted && pendingEnableLanOnPermission) {
                pendingEnableLanOnPermission = false
                lanSvc.setLanEnabled(true)
            } else {
                pendingEnableLanOnPermission = false
            }
        }

    override fun onResume() {
        super.onResume()
        (application as? ClashDevApp)?.audioManager?.onResume()
    }

    override fun onPause() {
        super.onPause()
        val app = application as? ClashDevApp ?: return
        app.audioManager.onPause()
        app.engineHost.onActivityPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveFullscreen()

        val app = application as ClashDevApp
        val engineHost = app.engineHost
        val lanService = app.lanService
        val updateManager = app.updateManager
        val audioManager = app.audioManager
        isoRenderer = IsoRenderer(this, engineHost, resources.displayMetrics.density)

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
            val lanMeta by engineHost.lanMeta.collectAsState()
            val emotes by engineHost.emotes.collectAsState()
            val lanPeers by lanService.peers.collectAsState()
            val connectingVillage by lanService.connectingVillage.collectAsState()
            val visitState by lanService.visitState.collectAsState()
            val lanNotice by lanService.notice.collectAsState()
            val lanPermissionDenied by lanService.permissionDenied.collectAsState()
            val incomingEmoteToast by lanService.incomingEmoteToast.collectAsState()
            val availableAppUpdate by updateManager.availableAppUpdate.collectAsState()
            val otaStatus by updateManager.status.collectAsState()
            val activePatchVersion by engineHost.activePatchVersion.collectAsState()
            val floatingPopups by isoRenderer.floatingPopups.collectAsState()

            val scope = rememberCoroutineScope()
            val context = LocalContext.current
            val resources = LocalResources.current

            var editMode by remember { mutableStateOf(false) }
            var showBuildMenu by remember { mutableStateOf(false) }
            var showQueueDrawer by remember { mutableStateOf(false) }
            var showBuildingInfo by remember { mutableStateOf(false) }
            var showArmyScreen by remember { mutableStateOf(false) }
            var showCampaignMap by remember { mutableStateOf(false) }
            var showLanDrawer by remember { mutableStateOf(false) }
            var returnToCampaignOnCommit by remember { mutableStateOf(false) }
            var showSettings by remember { mutableStateOf(false) }
            var placementMode by remember { mutableStateOf<ActivePlacementMode>(ActivePlacementMode.None) }
            var registrationError by remember { mutableStateOf<String?>(null) }
            var otaAutoChecked by remember { mutableStateOf(false) }
            var knownPeerKeys by remember { mutableStateOf(emptySet<String>()) }

            LaunchedEffect(bootState, settings.autoUpdateCheck) {
                if (bootState is BootState.Ready) {
                    AssetUiBitmapCache.setOverrideDir(engineHost.spriteOverridesDir)
                }
                if (bootState is BootState.Ready && settings.autoUpdateCheck && !otaAutoChecked) {
                    otaAutoChecked = true
                    updateManager.checkForUpdates(activePatchVersion, manual = false)
                }
            }

            LaunchedEffect(bootState, sessionMode) {
                when {
                    bootState is BootState.NeedsRegistration -> audioManager.playMusic(MusicTrack.MENU)
                    bootState is BootState.Ready && (
                        sessionMode == GameSessionMode.RAID ||
                            sessionMode == GameSessionMode.CAMPAIGN ||
                            sessionMode == GameSessionMode.LAN_ATTACK
                        ) -> audioManager.playMusic(MusicTrack.BATTLE)
                    bootState is BootState.Ready -> audioManager.playMusic(MusicTrack.BASE)
                }
            }

            LaunchedEffect(lanPeers) {
                val keys = lanPeers.map { "${it.host}:${it.port}" }.toSet()
                if (keys.any { !knownPeerKeys.contains(it) }) {
                    audioManager.playSfx(SfxEvent.LAN_FOUND)
                }
                knownPeerKeys = keys
            }

            fun setLanEnabledWithPermission(enabled: Boolean) {
                if (enabled && lanService.needsLocalNetworkPermission()) {
                    pendingEnableLanOnPermission = true
                    lanPermissionLauncher.launch(LanDiscovery.LOCAL_NETWORK_PERMISSION)
                } else {
                    lanService.setLanEnabled(enabled)
                }
            }

            LaunchedEffect(selectedBuilding, settings.colorblind) {
                isoRenderer.colorblindMode = settings.colorblind
                isoRenderer.selectedEntityNumericId = selectedBuilding?.id?.substringAfterLast('_')?.toIntOrNull()
            }

            LaunchedEffect(showLanDrawer) {
                lanService.onDrawerVisibilityChanged(showLanDrawer)
            }
            DisposableEffect(Unit) {
                onDispose {
                    lanService.onDrawerVisibilityChanged(false)
                }
            }

            LaunchedEffect(sessionMode) {
                val isCampaign = sessionMode == GameSessionMode.CAMPAIGN
                val isLanAttack = sessionMode == GameSessionMode.LAN_ATTACK
                val isVisit = sessionMode == GameSessionMode.LAN_VISIT
                isoRenderer.campaignOpenGrassMode = isCampaign
                isoRenderer.showDeployBand = isCampaign || isLanAttack
                if (isCampaign || isLanAttack || isVisit) {
                    isoRenderer.camera.focusTile(20f, 20f)
                    showLanDrawer = false
                }
                if (isCampaign) {
                    showCampaignMap = false
                    returnToCampaignOnCommit = true
                }
            }

            LaunchedEffect(deployFeedback) {
                deployFeedback?.let { fb ->
                    isoRenderer.pushDeployFeedback(fb.tx, fb.ty, fb.valid)
                    if (fb.valid) {
                        audioManager.playSfx(SfxEvent.UI_TAP)
                        audioManager.hapticTap()
                    } else {
                        audioManager.playSfx(SfxEvent.ERROR)
                    }
                }
            }

            LaunchedEffect(lanNotice) {
                if (lanNotice != null) {
                    delay(2600L)
                    lanService.clearNotice()
                }
            }

            LaunchedEffect(incomingEmoteToast, sessionMode) {
                if (!incomingEmoteToast.isNullOrEmpty() && sessionMode == GameSessionMode.BASE) {
                    Toast.makeText(context, incomingEmoteToast, Toast.LENGTH_SHORT).show()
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
                        if (connectingVillage != null) {
                            lanService.cancelConnect()
                            return
                        }
                        if (sessionMode == GameSessionMode.LAN_VISIT) {
                            lanService.leaveVisit()
                            return
                        }
                        if (sessionMode == GameSessionMode.RAID ||
                            sessionMode == GameSessionMode.CAMPAIGN ||
                            sessionMode == GameSessionMode.LAN_ATTACK
                        ) {
                            if (battleResult == null) {
                                engineHost.setBattlePaused(!battlePaused)
                            }
                            return
                        }
                        when {
                            availableAppUpdate != null && sessionMode == GameSessionMode.BASE ->
                                updateManager.dismissAppUpdate()
                            showSettings -> showSettings = false
                            showLanDrawer -> showLanDrawer = false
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
                                    (sessionMode == GameSessionMode.CAMPAIGN || sessionMode == GameSessionMode.LAN_ATTACK) &&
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

                    WorldFloatingPopupsOverlay(popups = floatingPopups)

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
                                        val needsPerm = lan && lanService.needsLocalNetworkPermission()
                                        val res = engineHost.execute(
                                            EngineCommand.NewGame(chief, village, crest, lan && !needsPerm),
                                        )
                                        if (!res.ok) {
                                            registrationError = getString(errorStringRes(res.code))
                                        } else {
                                            registrationError = null
                                            isoRenderer.camera.focusTile(20f, 20f)
                                            if (needsPerm) {
                                                pendingEnableLanOnPermission = true
                                                lanPermissionLauncher.launch(LanDiscovery.LOCAL_NETWORK_PERMISSION)
                                            }
                                        }
                                    }
                                },
                            )
                        }

                        BootState.Ready -> {
                            val errText = lanNotice?.let { kind ->
                                when (kind) {
                                    LanNoticeKind.VERSION_MISMATCH -> getString(R.string.lan_version_mismatch)
                                    LanNoticeKind.SHIELDED -> getString(R.string.lan_notice_shielded)
                                    LanNoticeKind.COOLDOWN -> getString(R.string.lan_notice_cooldown)
                                    LanNoticeKind.BUSY -> getString(R.string.lan_notice_busy)
                                    LanNoticeKind.DISABLED -> getString(R.string.lan_notice_disabled)
                                    LanNoticeKind.SNAPSHOT_INVALID -> getString(R.string.err_snapshot_invalid)
                                    LanNoticeKind.NO_TROOPS -> getString(R.string.lan_no_troops)
                                    LanNoticeKind.CONNECTION_FAILED -> getString(R.string.lan_notice_connect_failed)
                                    LanNoticeKind.PERMISSION_DENIED -> getString(R.string.lan_permission_rationale)
                                }
                            } ?: lastErrorCode?.let { getString(errorStringRes(it)) }
                            val activeBattleHud = battleHud
                            val activeVisitState = visitState
                            val inBattle = sessionMode == GameSessionMode.RAID ||
                                sessionMode == GameSessionMode.CAMPAIGN ||
                                sessionMode == GameSessionMode.LAN_ATTACK
                            if (sessionMode == GameSessionMode.LAN_VISIT && activeVisitState != null) {
                                VisitOverlay(
                                    visitState = activeVisitState,
                                    emotes = emotes,
                                    onSendEmote = { lanService.sendEmote(it) },
                                    onLeave = { lanService.leaveVisit() },
                                )
                            } else if (inBattle && activeBattleHud != null) {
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
                                    lanEnabled = lanMeta.lanEnabled,
                                    lanPeerCount = lanPeers.size,
                                    onOpenLanDrawer = {
                                        showLanDrawer = true
                                        showBuildMenu = false
                                        showQueueDrawer = false
                                        showBuildingInfo = false
                                        showArmyScreen = false
                                        showCampaignMap = false
                                    },
                                    onOpenArmy = {
                                        showArmyScreen = true
                                        showCampaignMap = false
                                        showBuildMenu = false
                                        showQueueDrawer = false
                                        showBuildingInfo = false
                                        showLanDrawer = false
                                    },
                                    onOpenCampaign = {
                                        engineHost.refreshCampaignMap()
                                        showCampaignMap = true
                                        showArmyScreen = false
                                        showBuildMenu = false
                                        showQueueDrawer = false
                                        showBuildingInfo = false
                                        showLanDrawer = false
                                    },
                                    onCallRaidEarly = {
                                        scope.launch { engineHost.execute(EngineCommand.CallRaidEarly) }
                                    },
                                    onDefendNow = { engineHost.defendNow() },
                                    onOpenSettings = { showSettings = true },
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

                                if (showLanDrawer) {
                                    LanDrawer(
                                        meta = lanMeta,
                                        peers = lanPeers,
                                        permissionDenied = lanPermissionDenied,
                                        onToggleLan = { enabled -> setLanEnabledWithPermission(enabled) },
                                        onOpenPermissionSettings = {
                                            val intent = Intent(
                                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.fromParts("package", context.packageName, null),
                                            )
                                            context.startActivity(intent)
                                        },
                                        onVisitPeer = { host, port, name ->
                                            showLanDrawer = false
                                            lanService.visitPeer(host, port, name)
                                        },
                                        onAttackPeer = { host, port, name ->
                                            showLanDrawer = false
                                            lanService.attackPeer(host, port, name)
                                        },
                                        onClose = { showLanDrawer = false },
                                    )
                                }

                                if (showSettings) {
                                    SettingsScreen(
                                        settings = settings,
                                        chiefName = hud.chiefName,
                                        villageName = hud.villageName,
                                        crestId = hud.crestId,
                                        activePatchVersion = activePatchVersion,
                                        otaStatus = otaStatus,
                                        onSetSetting = { key, value ->
                                            if (key == "lan_enabled" && value is Boolean) {
                                                setLanEnabledWithPermission(value)
                                            } else {
                                                scope.launch {
                                                    engineHost.execute(EngineCommand.SetSetting(key, value))
                                                }
                                            }
                                        },
                                        onSaveIdentity = { chief, village, crest ->
                                            scope.launch {
                                                if (chief != hud.chiefName) {
                                                    engineHost.execute(EngineCommand.SetSetting("chief_name", chief))
                                                }
                                                if (village != hud.villageName) {
                                                    engineHost.execute(EngineCommand.SetSetting("village_name", village))
                                                }
                                                if (crest != hud.crestId) {
                                                    engineHost.execute(EngineCommand.SetSetting("crest_id", crest))
                                                }
                                            }
                                        },
                                        onCheckUpdatesNow = {
                                            scope.launch {
                                                updateManager.checkForUpdates(activePatchVersion, manual = true)
                                            }
                                        },
                                        onResetVillage = {
                                            lanService.setLanEnabled(false)
                                            showSettings = false
                                            engineHost.resetVillage()
                                        },
                                        onClose = { showSettings = false },
                                    )
                                }

                                val pendingAppUpdate = availableAppUpdate
                                if (pendingAppUpdate != null && sessionMode == GameSessionMode.BASE) {
                                    UpdateDialog(
                                        update = pendingAppUpdate,
                                        status = otaStatus,
                                        onUpdate = {
                                            scope.launch { updateManager.startAppUpdate() }
                                        },
                                        onLater = { updateManager.dismissAppUpdate() },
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

                            val spinnerTarget = connectingVillage
                            if (!spinnerTarget.isNullOrEmpty()) {
                                CompactSpinnerOverlay(
                                    villageName = spinnerTarget,
                                    onCancel = { lanService.cancelConnect() },
                                )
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
