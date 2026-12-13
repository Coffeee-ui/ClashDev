package dev.clashdev.game.engine

import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import dev.clashdev.game.audio.AudioManager
import dev.clashdev.game.audio.SfxEvent
import dev.clashdev.game.data.AtomicSaveRepository
import dev.clashdev.game.data.ConfigRepository
import dev.clashdev.game.data.LanNetworkConfig
import dev.clashdev.game.data.MapTerrainConfig
import dev.clashdev.game.data.SaveClockMeta
import dev.clashdev.game.data.SaveReadResult
import dev.clashdev.game.session.GameSession
import dev.clashdev.game.session.GameSessionMode
import dev.clashdev.game.util.Clock
import dev.clashdev.game.util.OfflineDeltaCalculator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

enum class PopupKind {
    WOOD,
    STONE,
    FOOD,
    GOLD,
    XP,
    LEVEL_UP,
}

data class WorldPopupEvent(
    val id: Long,
    val tileX: Float,
    val tileY: Float,
    val kind: PopupKind,
    val amount: Long,
)

sealed interface BootState {
    data class Loading(val progress: Float, val stepKey: String) : BootState
    data class SaveCorrupt(val canRestoreBackup: Boolean) : BootState
    data object NeedsRegistration : BootState
    data object Ready : BootState
}

internal enum class PauseAction {
    NONE,
    SAVE_BASE,
    SAVE_BATTLE_CHECKPOINT,
}

internal fun decideActivityPauseAction(
    isReady: Boolean,
    mode: GameSessionMode,
    hasBattleResult: Boolean,
): PauseAction {
    if (!isReady) return PauseAction.NONE
    val inBattle = mode == GameSessionMode.RAID ||
        mode == GameSessionMode.CAMPAIGN ||
        mode == GameSessionMode.LAN_ATTACK
    return when {
        inBattle && !hasBattleResult -> PauseAction.SAVE_BATTLE_CHECKPOINT
        mode == GameSessionMode.BASE -> PauseAction.SAVE_BASE
        else -> PauseAction.NONE
    }
}

internal fun dispatchActivityPause(
    action: PauseAction,
    saveBase: () -> Unit,
    pauseAndCheckpointBattle: () -> Unit,
) {
    when (action) {
        PauseAction.SAVE_BASE -> saveBase()
        PauseAction.SAVE_BATTLE_CHECKPOINT -> pauseAndCheckpointBattle()
        PauseAction.NONE -> {}
    }
}

internal fun <T> postWithFallback(
    postFn: (Runnable) -> Boolean,
    fallback: T,
    block: (CompletableDeferred<T>) -> Unit,
): CompletableDeferred<T> {
    val deferred = CompletableDeferred<T>()
    if (!postFn(Runnable { block(deferred) })) {
        deferred.complete(fallback)
    }
    return deferred
}

data class ResourceTotalsUi(
    val wood: Long = 0,
    val stone: Long = 0,
    val food: Long = 0,
    val gold: Long = 0,
    val woodRateHr: Long = 0,
    val stoneRateHr: Long = 0,
    val foodRateHr: Long = 0,
    val goldRateHr: Long = 0,
)

data class HudUiState(
    val chiefName: String = "",
    val villageName: String = "",
    val crestId: String = "shield_01",
    val townHallLevel: Int = 1,
    val buildersBusy: Int = 0,
    val buildersTotal: Int = 0,
    val queueWaiting: Int = 0,
    val queueCapacity: Int = 1,
    val resources: ResourceTotalsUi = ResourceTotalsUi(),
    val raidState: String = "countdown",
    val secondsUntilNextRaid: Int = 1200,
    val isBossWaveNext: Boolean = false,
    val waveNumber: Int = 1,
    val bds: Int = 0,
    val canCallEarly: Boolean = false,
    val raidGraceConfigSec: Int = 20,
    val armyHousingUsed: Int = 0,
    val armyHousingMax: Int = 0,
)

data class HeroUiState(
    val id: String = "hero_01",
    val level: Int = 1,
    val maxLv: Int = 3,
    val xp: Long = 0L,
    val xpNextThreshold: Long = 100L,
    val currentHp: Int = 0,
    val maxHp: Int = 850,
    val dmg: Int = 55,
    val state: String = "stationed",
    val recoveryRemainingSec: Int = 0,
    val recoveryFinishGold: Int = 0,
    val goldToXp: Int = 20,
    val canTrainGold: Boolean = false,
)

data class TroopUiState(
    val id: String,
    val type: String,
    val typeId: Int,
    val level: Int,
    val xp: Long,
    val xpNextThreshold: Long,
    val currentHp: Int,
    val maxHp: Int,
    val dmg: Int,
    val state: String,
    val healRemainingSec: Int,
    val healBlocked: Boolean,
)

data class ArmyUiState(
    val housingUsed: Int = 0,
    val housingMax: Int = 0,
    val maxUnitLv: Int = 3,
    val maxBarracksLv: Int = 1,
    val bds: Int = 0,
    val hero: HeroUiState = HeroUiState(),
    val troops: List<TroopUiState> = emptyList(),
)

data class BarracksQueueItemUi(
    val queueId: String,
    val unitType: String,
    val displayRemainingSec: Int,
    val finishGold: Int,
    val started: Boolean,
)

data class BarracksQueueUi(
    val buildingId: String,
    val level: Int,
    val capacity: Int,
    val items: List<BarracksQueueItemUi>,
)

data class UnitCatalogItemUi(
    val type: String,
    val typeId: Int,
    val unlockBarracksLv: Int,
    val unlocked: Boolean,
    val housing: Int,
    val cost: CostUi,
    val trainTimeSec: Int,
    val baseHp: Int,
    val baseDmg: Int,
    val canTrain: Boolean,
    val disabledReason: String,
)

data class BarracksUiState(
    val housingUsed: Int = 0,
    val housingMax: Int = 0,
    val maxBarracksLv: Int = 1,
    val queues: List<BarracksQueueUi> = emptyList(),
    val catalog: List<UnitCatalogItemUi> = emptyList(),
)

data class BattleHudUiState(
    val active: Boolean = false,
    val ended: Boolean = false,
    val battleId: String = "",
    val mode: String = "raid",
    val levelId: Int = 0,
    val levelName: String = "",
    val timerStarted: Boolean = false,
    val canDeploy: Boolean = false,
    val tick: Int = 0,
    val timeRemainingSec: Int = 240,
    val destructionPct: Int = 0,
    val stars: Int = 0,
    val waveNumber: Int = 1,
    val isBossWave: Boolean = false,
    val heroAlive: Boolean = false,
    val heroRallyReady: Boolean = false,
    val heroRallyCdSec: Int = 0,
)

data class BattleUnitFateUi(
    val id: String,
    val type: String,
    val startLevel: Int,
    val finalLevel: Int,
    val xpGained: Long,
    val startXp: Long = 0L,
    val finalXp: Long = 0L,
    val nextLevelXp: Long = 100L,
    val finalHp: Int,
    val maxHp: Int,
    val survived: Boolean,
    val permanentlyLost: Boolean = false,
    val returning: Boolean = false,
    val isHero: Boolean,
)

data class BattleResultUiState(
    val battleId: String = "",
    val mode: String = "raid",
    val outcome: String = "victory",
    val ticks: Int = 0,
    val destructionPct: Int = 0,
    val stars: Int = 0,
    val waveNumber: Int = 1,
    val isBossWave: Boolean = false,
    val callEarly: Boolean = false,
    val levelId: Int = 0,
    val levelName: String = "",
    val isReplay: Boolean = false,
    val lootClaimedPct: Int = 0,
    val fatigueBp: Int = 10000,
    val lootGained: CostUi = CostUi(),
    val plunderLost: CostUi = CostUi(),
    val unitFates: List<BattleUnitFateUi> = emptyList(),
    val defenderId: String = "",
    val defenderVillageName: String = "",
    val resultHash: String = "",
    val lanConfirmed: Boolean? = null,
    val lanChestCapReached: Boolean = false,
)

data class CheckpointDeploymentUi(
    val tick: Int,
    val entity: String,
    val typeId: Int = 0,
    val level: Int = 1,
    val xMt: Int,
    val yMt: Int,
)

data class BattleCheckpointData(
    val battleId: String,
    val mode: String,
    val seed: String,
    val waveNumber: Int,
    val callEarly: Boolean,
    val levelId: Int = 0,
    val snapshotJson: String? = null,
    val deployments: List<CheckpointDeploymentUi> = emptyList(),
    val rallyTicks: List<Int>,
    val checkpointTick: Int,
    val startedEpochMs: Long,
)

data class LanMetaUiState(
    val playerId: String = "",
    val chiefName: String = "",
    val villageName: String = "",
    val crestId: String = "shield_01",
    val thLevel: Int = 1,
    val bdsScore: Int = 0,
    val shieldUntilEpochMs: Long = 0L,
    val lanEnabled: Boolean = false,
    val protoVer: Int = 1,
    val engineVer: Int = 1,
    val schemaVer: Int = 1,
    val cfgHash: String = "",
    val cfgHash8: String = "",
    val chestsClaimed24h: Int = 0,
    val chestDailyCap: Int = 5,
    val deployableCount: Int = 0,
    val peerCooldowns: Map<String, Long> = emptyMap(),
)

data class LanVisitLoaded(
    val playerId: String,
    val chiefName: String,
    val villageName: String,
    val crestId: String,
    val thLevel: Int,
    val bds: Int,
)

data class CampaignUnitSummaryUi(
    val type: String,
    val level: Int,
    val count: Int,
)

data class CampaignLevelUi(
    val id: Int,
    val act: Int,
    val name: String,
    val recommendedTh: Int,
    val difficultyTier: Int,
    val isBoss: Boolean,
    val tent: String,
    val unlocked: Boolean,
    val stars: Int,
    val lootClaimedPct: Int,
    val isReplay: Boolean,
    val replayFatigueBp: Int,
    val firstClearLoot: CostUi,
    val previewLoot3Star: CostUi,
    val wallLevel: Int,
    val wallCount: Int,
    val defenses: List<CampaignUnitSummaryUi>,
    val monsters: List<CampaignUnitSummaryUi>,
    val canBattle: Boolean,
    val disabledReason: String,
)

data class CampaignMapUiState(
    val highestUnlockedLevel: Int = 1,
    val totalStars: Int = 0,
    val maxStars: Int = 60,
    val playerThLevel: Int = 1,
    val deployableCount: Int = 0,
    val levels: List<CampaignLevelUi> = emptyList(),
)

data class BattleTroopCardUi(
    val type: String,
    val typeId: Int,
    val level: Int,
    val isHero: Boolean,
    val remaining: Int,
    val total: Int,
    val unitIds: List<String>,
) {
    val key: String get() = "${type}_$level"
}

data class DeployFeedbackUi(
    val tx: Int,
    val ty: Int,
    val valid: Boolean,
    val seq: Long,
)

data class CostUi(
    val wood: Long = 0,
    val stone: Long = 0,
    val food: Long = 0,
    val gold: Long = 0,
)

data class BuildMenuItemUi(
    val type: String,
    val typeId: Int,
    val category: String,
    val width: Int,
    val height: Int,
    val used: Int,
    val limit: Int,
    val overCap: Boolean,
    val cost: CostUi,
    val buildTimeSec: Int,
    val enabled: Boolean,
    val disabledReason: String,
)

data class ActiveProjectUi(
    val projectId: String,
    val buildingId: String,
    val buildingType: String,
    val action: String,
    val targetLevel: Int,
    val displayRemainingSec: Int,
    val finishGold: Int,
    val speedBp: Int,
    val desiredBuilders: Int,
    val assignedBuilderIds: List<String>,
    val paused: Boolean,
)

data class QueueEntryUi(
    val queueId: String,
    val buildingId: String,
    val buildingType: String,
    val action: String,
    val targetLevel: Int,
    val desiredBuilders: Int,
    val requiresProjectId: String?,
    val reservedCost: CostUi,
    val workTotalSec: Int,
)

data class BuilderUi(
    val id: String,
    val type: String,
    val assignedProjectId: String?,
)

data class QueueUiState(
    val waitingCount: Int = 0,
    val queueCapacity: Int = 1,
    val buildersTotal: Int = 0,
    val builders: List<BuilderUi> = emptyList(),
    val idleBuilderIds: List<String> = emptyList(),
    val activeProjects: List<ActiveProjectUi> = emptyList(),
    val upgradeQueue: List<QueueEntryUi> = emptyList(),
)

data class WorkerAssignedUi(
    val id: String,
    val type: String,
    val level: Int,
    val upgradeRemainingMs: Long,
    val canUpgrade: Boolean,
    val upgradeError: String,
    val upgradeFood: Long,
    val upgradeTimeSec: Int,
)

data class WorkerAvailableUi(
    val id: String,
    val type: String,
    val level: Int,
    val assignedBuildingId: String,
)

data class BuildingInfoUiState(
    val found: Boolean = false,
    val id: String = "",
    val type: String = "",
    val typeId: Int = 0,
    val width: Int = 1,
    val height: Int = 1,
    val level: Int = 0,
    val gridX: Int = 0,
    val gridY: Int = 0,
    val state: String = "active",
    val hp: Int = 0,
    val maxHp: Int = 0,
    val ratePerHour: Long = 0,
    val canMove: Boolean = false,
    val canUpgrade: Boolean = false,
    val upgradeError: String = "",
    val upgradeCost: CostUi = CostUi(),
    val upgradeTimeSec: Int = 0,
    val canRebuild: Boolean = false,
    val rebuildError: String = "",
    val rebuildCost: CostUi = CostUi(),
    val rebuildTimeSec: Int = 0,
    val activeProject: ActiveProjectUi? = null,
    val canAddBuilder: Boolean = false,
    val workerKind: String = "",
    val workerSlots: Int = 0,
    val canHireWorker: Boolean = false,
    val hireCost: CostUi = CostUi(),
    val assignedWorkers: List<WorkerAssignedUi> = emptyList(),
    val availableWorkers: List<WorkerAvailableUi> = emptyList(),
)

data class SettingsUiState(
    val sfxVolume: Int = 80,
    val musicVolume: Int = 60,
    val haptics: Boolean = true,
    val colorblind: Boolean = false,
    val textScale: Int = 100,
    val lanEnabled: Boolean = false,
    val autoUpdateCheck: Boolean = true,
)

data class WelcomeBackUiState(
    val dtRawSec: Long = 0,
    val showModal: Boolean = false,
    val woodGained: Long = 0,
    val stoneGained: Long = 0,
    val foodGained: Long = 0,
    val goldGained: Long = 0,
    val finishedCount: Int = 0,
    val workersUpgraded: Int = 0,
    val raidReady: Boolean = false,
)

data class PlacementCheckUi(
    val valid: Boolean = false,
    val code: String = "ERR_BAD_TERRAIN",
)

class RenderSnapshot(
    val bytes: ByteArray,
    val byteLength: Int,
    val entityCount: Int,
    val updatedElapsedMs: Long,
)

/**
 * Single dedicated simulation-thread owner of the native engine handle (SPEC §16.2, §29.2).
 */
class EngineHost(
    private val configRepo: ConfigRepository,
    private val saveRepo: AtomicSaveRepository,
    private val clock: Clock,
    private val session: GameSession,
    private val audioManager: AudioManager? = null,
) {
    private val simThread = HandlerThread("ClashDevSim").apply { start() }
    private val simHandler = Handler(simThread.looper)

    private var nativeHandle: Long = 0L
    private var loadedConfigJson: String = ""
    private var loadedCampaignJson: String = ""
    private var maxOfflineSec: Long = OfflineDeltaCalculator.DEFAULT_MAX_PROCESS_SEC
    private var lastPauseClockMeta: SaveClockMeta? = null
    private var isForeground: Boolean = true
    val isForegroundState: Boolean
        get() = isForeground
    private var isEngineReady: Boolean = false
    private var selectedBuildingId: String? = null
    private var tickLoopRunning: Boolean = false
    private val pendingWorldPopups = ConcurrentLinkedQueue<WorldPopupEvent>()
    private val popupSeq = AtomicLong(1L)

    private val renderScratch: ByteBuffer =
        ByteBuffer.allocateDirect(RENDER_BUFFER_CAPACITY).order(ByteOrder.LITTLE_ENDIAN)
    private val latestRenderSnapshot = AtomicReference<RenderSnapshot?>(null)

    private val _terrain = MutableStateFlow<MapTerrainConfig?>(null)
    val terrain: StateFlow<MapTerrainConfig?> = _terrain.asStateFlow()

    private val _bootState = MutableStateFlow<BootState>(BootState.Loading(0f, "config"))
    val bootState: StateFlow<BootState> = _bootState.asStateFlow()

    private val _hud = MutableStateFlow(HudUiState())
    val hud: StateFlow<HudUiState> = _hud.asStateFlow()

    private val _buildMenu = MutableStateFlow<List<BuildMenuItemUi>>(emptyList())
    val buildMenu: StateFlow<List<BuildMenuItemUi>> = _buildMenu.asStateFlow()

    private val _queue = MutableStateFlow(QueueUiState())
    val queue: StateFlow<QueueUiState> = _queue.asStateFlow()

    private val _selectedBuilding = MutableStateFlow<BuildingInfoUiState?>(null)
    val selectedBuilding: StateFlow<BuildingInfoUiState?> = _selectedBuilding.asStateFlow()

    private val _settings = MutableStateFlow(SettingsUiState())
    val settings: StateFlow<SettingsUiState> = _settings.asStateFlow()

    private val _welcomeBack = MutableStateFlow<WelcomeBackUiState?>(null)
    val welcomeBack: StateFlow<WelcomeBackUiState?> = _welcomeBack.asStateFlow()

    private val _lastErrorCode = MutableStateFlow<String?>(null)
    val lastErrorCode: StateFlow<String?> = _lastErrorCode.asStateFlow()

    private val _sessionMode = MutableStateFlow(GameSessionMode.BASE)
    val sessionMode: StateFlow<GameSessionMode> = _sessionMode.asStateFlow()

    private val _army = MutableStateFlow(ArmyUiState())
    val army: StateFlow<ArmyUiState> = _army.asStateFlow()

    private val _barracks = MutableStateFlow(BarracksUiState())
    val barracks: StateFlow<BarracksUiState> = _barracks.asStateFlow()

    private val _resourceBuildings = MutableStateFlow<List<BuildingInfoUiState>>(emptyList())
    val resourceBuildings: StateFlow<List<BuildingInfoUiState>> = _resourceBuildings.asStateFlow()

    private val _battleHud = MutableStateFlow<BattleHudUiState?>(null)
    val battleHud: StateFlow<BattleHudUiState?> = _battleHud.asStateFlow()

    private val _battleResult = MutableStateFlow<BattleResultUiState?>(null)
    val battleResult: StateFlow<BattleResultUiState?> = _battleResult.asStateFlow()

    private val _battlePaused = MutableStateFlow(false)
    val battlePaused: StateFlow<Boolean> = _battlePaused.asStateFlow()

    private val _battleSpeed2x = MutableStateFlow(false)
    val battleSpeed2x: StateFlow<Boolean> = _battleSpeed2x.asStateFlow()

    private val _pendingCheckpoint = MutableStateFlow<BattleCheckpointData?>(null)
    val pendingCheckpoint: StateFlow<BattleCheckpointData?> = _pendingCheckpoint.asStateFlow()

    private val _raidGraceSec = MutableStateFlow<Int?>(null)
    val raidGraceSec: StateFlow<Int?> = _raidGraceSec.asStateFlow()

    private val _campaignMap = MutableStateFlow(CampaignMapUiState())
    val campaignMap: StateFlow<CampaignMapUiState> = _campaignMap.asStateFlow()

    private val _battleCards = MutableStateFlow<List<BattleTroopCardUi>>(emptyList())
    val battleCards: StateFlow<List<BattleTroopCardUi>> = _battleCards.asStateFlow()

    private val _selectedBattleCardKey = MutableStateFlow<String?>(null)
    val selectedBattleCardKey: StateFlow<String?> = _selectedBattleCardKey.asStateFlow()

    private val _deployFeedback = MutableStateFlow<DeployFeedbackUi?>(null)
    val deployFeedback: StateFlow<DeployFeedbackUi?> = _deployFeedback.asStateFlow()

    private val _lanConfig = MutableStateFlow(LanNetworkConfig())
    val lanConfig: StateFlow<LanNetworkConfig> = _lanConfig.asStateFlow()

    private val _emotes = MutableStateFlow<List<String>>(emptyList())
    val emotes: StateFlow<List<String>> = _emotes.asStateFlow()

    private val _activePatchVersion = MutableStateFlow(0)
    val activePatchVersion: StateFlow<Int> = _activePatchVersion.asStateFlow()

    @Volatile
    var spriteOverridesDir: File? = null
        private set

    private val _lanMeta = MutableStateFlow(LanMetaUiState())
    val lanMeta: StateFlow<LanMetaUiState> = _lanMeta.asStateFlow()

    data class LanBattleCompletionInfo(
        val battleId: String,
        val attackerId: String,
        val defenderId: String,
        val seed: String,
        val endTick: Int,
        val stars: Int,
        val destructionPct: Int,
        val deployments: List<CheckpointDeploymentUi>,
        val rallyTicks: List<Int>,
        val resultHash: String,
        val peerHost: String?,
        val peerPort: Int,
    )

    private var activeBattleId: String = ""
    private var activeBattleSeed: String = "0"
    private var activeBattleWave: Int = 1
    private var activeCampaignLevelId: Int = 0
    private var activeBattleCallEarly: Boolean = false
    private var activeBattleStartEpochMs: Long = 0L
    private var activeLanSnapshotJson: String? = null
    private var activeLanPeerHost: String? = null
    private var activeLanPeerPort: Int = 0
    private var activeLanVillageName: String = ""
    private var activeRallyTicks = mutableListOf<Int>()
    private var activeDeployments = mutableListOf<CheckpointDeploymentUi>()
    private var checkpointWriteTickCounter: Int = 0
    private var raidGraceTickAccum: Int = 0
    private var deployFeedbackSeq: Long = 0L
    private var lanBattleCompletionHandler: ((LanBattleCompletionInfo) -> Unit)? = null

    fun setLanBattleCompletionHandler(handler: (LanBattleCompletionInfo) -> Unit) {
        lanBattleCompletionHandler = handler
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!tickLoopRunning) return
            if (isForeground && isEngineReady && nativeHandle != 0L) {
                when (session.mode) {
                    GameSessionMode.BASE -> {
                        if (_pendingCheckpoint.value == null) {
                            val evJson = NativeEngine.advance(nativeHandle, TICK_MS)
                            dispatchEventsSfx(evJson)
                            refreshHudAndQueue()
                            refreshArmyAndBarracks()
                            refreshLanMeta()
                            refreshSelectedBuildingIfAny()
                            captureRenderSnapshot()
                            tickRaidGraceCountdown()
                        }
                    }

                    GameSessionMode.RAID, GameSessionMode.CAMPAIGN, GameSessionMode.LAN_ATTACK -> {
                        if (!_battlePaused.value && _battleResult.value == null) {
                            val steps = if (_battleSpeed2x.value) 2 else 1
                            val evJson = NativeEngine.battleStep(nativeHandle, steps)
                            dispatchEventsSfx(evJson)
                            refreshHudAndQueue()
                            if (session.mode == GameSessionMode.CAMPAIGN || session.mode == GameSessionMode.LAN_ATTACK) {
                                refreshBattleCards()
                            }
                            captureRenderSnapshot()
                            checkpointWriteTickCounter += steps
                            val ended = hasBattleEndedEvent(evJson) || (_battleHud.value?.ended == true)
                            if (ended) {
                                onBattleEndedInternal()
                            } else if (checkpointWriteTickCounter >= CHECKPOINT_INTERVAL_TICKS) {
                                checkpointWriteTickCounter = 0
                                writeBattleCheckpointInternal()
                            }
                        }
                    }

                    GameSessionMode.LAN_VISIT -> {}
                }
            }
            simHandler.postDelayed(this, TICK_MS)
        }
    }

    private val debouncedSaveRunnable = Runnable {
        saveNowInternal()
    }

    private val periodicSaveRunnable = object : Runnable {
        override fun run() {
            if (isForeground && isEngineReady && nativeHandle != 0L) {
                saveNowInternal()
                simHandler.postDelayed(this, PERIODIC_SAVE_MS)
            }
        }
    }

    fun getLatestRenderSnapshot(): RenderSnapshot? = latestRenderSnapshot.get()

    fun drainWorldPopups(out: MutableList<WorldPopupEvent>) {
        while (true) {
            val ev = pendingWorldPopups.poll() ?: break
            if (out.size < 32) {
                out.add(ev)
            }
        }
    }

    private fun enqueueWorldPopup(tileX: Float, tileY: Float, kind: PopupKind, amount: Long) {
        if (pendingWorldPopups.size < 32) {
            pendingWorldPopups.add(WorldPopupEvent(popupSeq.getAndIncrement(), tileX, tileY, kind, amount))
        }
    }

    fun boot() {
        simHandler.post {
            val startMs = SystemClock.elapsedRealtime()
            _bootState.value = BootState.Loading(0.15f, "config")
            val loaded = configRepo.load()
            loadedConfigJson = loaded.configJson
            loadedCampaignJson = loaded.campaignJson
            maxOfflineSec = loaded.offlineMaxProcessSec
            _terrain.value = loaded.terrain
            _lanConfig.value = loaded.lan
            _emotes.value = loaded.emotes
            _activePatchVersion.value = loaded.patchVersion
            spriteOverridesDir = loaded.spriteOverridesDir

            if (nativeHandle != 0L) {
                NativeEngine.destroy(nativeHandle)
                nativeHandle = 0L
            }
            nativeHandle = NativeEngine.create(loaded.configJson, loaded.campaignJson)

            _bootState.value = BootState.Loading(0.40f, "save")
            when (val readRes = saveRepo.readDetailed()) {
                is SaveReadResult.Missing -> {
                    holdMinSplash(startMs)
                    _bootState.value = BootState.NeedsRegistration
                }

                is SaveReadResult.Corrupt -> {
                    holdMinSplash(startMs)
                    _bootState.value = BootState.SaveCorrupt(canRestoreBackup = saveRepo.hasBackup())
                }

                is SaveReadResult.Ok -> {
                    val errIdx = NativeEngine.loadSave(nativeHandle, readRes.json)
                    if (errIdx != 0) {
                        holdMinSplash(startMs)
                        _bootState.value = BootState.SaveCorrupt(canRestoreBackup = saveRepo.hasBackup())
                    } else {
                        _bootState.value = BootState.Loading(0.65f, "offline")
                        val meta = saveRepo.extractClockMeta(readRes.json)
                        if (meta != null) {
                            val deltaSec = OfflineDeltaCalculator.computeRawDeltaSec(
                                savedEpochMs = meta.lastSavedEpochMs,
                                savedElapsedMs = meta.lastElapsedRealtimeMs,
                                savedBootCount = meta.bootCount,
                                nowEpochMs = clock.wallMs(),
                                nowElapsedMs = clock.elapsedRealtimeMs(),
                                nowBootCount = clock.bootCount(),
                                maxProcessSec = maxOfflineSec,
                            )
                            if (deltaSec > 0L) {
                                val sumJson = NativeEngine.resolveOffline(nativeHandle, deltaSec)
                                parseWelcomeBack(sumJson)?.let { summary ->
                                    if (summary.showModal) {
                                        _welcomeBack.value = summary
                                    }
                                }
                            }
                        }
                        _bootState.value = BootState.Loading(0.90f, "renderer")
                        isEngineReady = true
                        refreshAllStates()
                        saveNowInternal()
                        val cpRaw = saveRepo.readBattleCheckpoint()
                        if (cpRaw != null) {
                            _pendingCheckpoint.value = parseCheckpoint(cpRaw)
                        }
                        startLoops()
                        holdMinSplash(startMs)
                        _bootState.value = BootState.Ready
                    }
                }
            }
        }
    }

    private fun holdMinSplash(startMs: Long) {
        val elapsed = SystemClock.elapsedRealtime() - startMs
        if (elapsed < MIN_SPLASH_HOLD_MS) {
            try {
                Thread.sleep(MIN_SPLASH_HOLD_MS - elapsed)
            } catch (_: InterruptedException) {
            }
        }
    }

    private suspend fun <T> postDeferred(fallback: T, block: (CompletableDeferred<T>) -> Unit): T =
        postWithFallback({ runnable -> simHandler.post(runnable) }, fallback, block).await()

    suspend fun execute(cmd: EngineCommand): EngineResult =
        postDeferred(EngineResult(false, "ERR_WRONG_STATE")) { deferred ->
            if (nativeHandle == 0L) {
                deferred.complete(EngineResult(false, "ERR_INTERNAL"))
                return@postDeferred
            }
            val rawReply = NativeEngine.execute(nativeHandle, cmd.toJsonString())
            val obj = runCatching { Json.parseToJsonElement(rawReply).jsonObject }.getOrNull()
            val ok = obj?.get("ok")?.jsonPrimitive?.boolean ?: false
            val code = obj?.get("code")?.jsonPrimitive?.content ?: "ERR_INTERNAL"
            val data = obj?.get("data")?.toString() ?: "{}"
            val res = EngineResult(ok, code, data)

            if (ok) {
                when (cmd) {
                    is EngineCommand.NewGame -> {
                        isEngineReady = true
                        _bootState.value = BootState.Ready
                        startLoops()
                    }
                    is EngineCommand.PlaceBuilding,
                    is EngineCommand.PlaceWallLine,
                    is EngineCommand.RebuildGoldMine,
                    is EngineCommand.UpgradeBuilding,
                    is EngineCommand.UpgradeWallBatch -> {
                        audioManager?.playSfx(SfxEvent.BUILD_START)
                        audioManager?.hapticTap()
                    }
                    is EngineCommand.CallRaidEarly, is EngineCommand.StartRaid -> {
                        audioManager?.playSfx(SfxEvent.BATTLE_START)
                        val dObj = runCatching { Json.parseToJsonElement(data).jsonObject }.getOrNull()
                        enterBattleSession(
                            mode = GameSessionMode.RAID,
                            battleId = dObj?.get("battle_id")?.jsonPrimitive?.content ?: "",
                            seed = dObj?.get("seed")?.jsonPrimitive?.content ?: "0",
                            waveNum = dObj?.get("wave_number")?.jsonPrimitive?.intOrNull ?: _hud.value.waveNumber,
                            levelId = 0,
                            callEarly = cmd is EngineCommand.CallRaidEarly,
                        )
                    }
                    is EngineCommand.BattleBeginCampaign -> {
                        audioManager?.playSfx(SfxEvent.BATTLE_START)
                        val dObj = runCatching { Json.parseToJsonElement(data).jsonObject }.getOrNull()
                        enterBattleSession(
                            mode = GameSessionMode.CAMPAIGN,
                            battleId = dObj?.get("battle_id")?.jsonPrimitive?.content ?: "",
                            seed = dObj?.get("seed")?.jsonPrimitive?.content ?: "0",
                            waveNum = cmd.levelId,
                            levelId = cmd.levelId,
                            callEarly = false,
                        )
                    }
                    is EngineCommand.UseHeroRally -> {
                        val dObj = runCatching { Json.parseToJsonElement(data).jsonObject }.getOrNull()
                        val rTick = dObj?.get("tick")?.jsonPrimitive?.intOrNull ?: (_battleHud.value?.tick ?: 0)
                        activeRallyTicks.add(rTick)
                    }
                    is EngineCommand.Retreat -> {
                        onBattleEndedInternal()
                        _battlePaused.value = false
                    }
                    is EngineCommand.CommitBattle -> {
                        exitBattleSession()
                    }
                    else -> {}
                }
                refreshAllStates()
                if (session.mode == GameSessionMode.BASE) {
                    scheduleDebouncedSave()
                }
            } else {
                _lastErrorCode.value = code
                audioManager?.playSfx(SfxEvent.ERROR)
            }
            deferred.complete(res)
        }

    suspend fun queryBuildingAtTile(tileX: Int, tileY: Int): BuildingInfoUiState? =
        postDeferred(null) { deferred ->
            if (nativeHandle == 0L || !isEngineReady) {
                deferred.complete(null)
                return@postDeferred
            }
            val args = buildJsonObject {
                put("x", tileX)
                put("y", tileY)
            }.toString()
            val raw = NativeEngine.query(nativeHandle, "building_info", args)
            val info = parseBuildingInfo(raw)
            selectedBuildingId = if (info?.found == true) info.id else null
            _selectedBuilding.value = if (info?.found == true) info else null
            deferred.complete(_selectedBuilding.value)
        }

    suspend fun queryBuildingById(buildingId: String): BuildingInfoUiState? =
        postDeferred(null) { deferred ->
            if (nativeHandle == 0L || !isEngineReady) {
                deferred.complete(null)
                return@postDeferred
            }
            val args = buildJsonObject { put("id", buildingId) }.toString()
            val info = parseBuildingInfo(NativeEngine.query(nativeHandle, "building_info", args))
            selectedBuildingId = if (info?.found == true) info.id else null
            _selectedBuilding.value = if (info?.found == true) info else null
            deferred.complete(_selectedBuilding.value)
        }

    fun clearSelectedBuilding() {
        simHandler.post {
            selectedBuildingId = null
            _selectedBuilding.value = null
        }
    }

    suspend fun validatePlacement(
        type: String,
        x: Int,
        y: Int,
        ignoreId: String = "",
    ): PlacementCheckUi =
        postDeferred(PlacementCheckUi(false, "ERR_WRONG_STATE")) { deferred ->
            if (nativeHandle == 0L || !isEngineReady) {
                deferred.complete(PlacementCheckUi(false, "ERR_INTERNAL"))
                return@postDeferred
            }
            val args = buildJsonObject {
                put("check_type", type)
                put("x", x)
                put("y", y)
                if (ignoreId.isNotEmpty()) put("ignore_id", ignoreId)
            }.toString()
            val raw = NativeEngine.query(nativeHandle, "build_menu", args)
            val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
            val check = obj?.get("placement_check")?.jsonObject
            val valid = check?.get("valid")?.jsonPrimitive?.booleanOrNull ?: false
            val code = check?.get("code")?.jsonPrimitive?.content ?: "ERR_BAD_TERRAIN"
            deferred.complete(PlacementCheckUi(valid, code))
        }

    fun dismissWelcomeBack() {
        _welcomeBack.value = null
    }

    fun clearError() {
        _lastErrorCode.value = null
    }

    fun toggleBattleSpeed2x() {
        _battleSpeed2x.value = !_battleSpeed2x.value
    }

    fun setBattlePaused(paused: Boolean) {
        simHandler.post {
            _battlePaused.value = paused
            val inBattle = session.mode == GameSessionMode.RAID ||
                session.mode == GameSessionMode.CAMPAIGN ||
                session.mode == GameSessionMode.LAN_ATTACK
            if (paused && inBattle && _battleResult.value == null) {
                writeBattleCheckpointInternal()
            }
        }
    }

    fun onActivityPause() {
        simHandler.post {
            val action = decideActivityPauseAction(
                isReady = isEngineReady && nativeHandle != 0L,
                mode = session.mode,
                hasBattleResult = _battleResult.value != null,
            )
            dispatchActivityPause(
                action = action,
                saveBase = { saveNowInternal() },
                pauseAndCheckpointBattle = {
                    _battlePaused.value = true
                    writeBattleCheckpointInternal()
                },
            )
        }
    }

    fun defendNow() {
        simHandler.post {
            if (!isEngineReady || nativeHandle == 0L || session.mode != GameSessionMode.BASE) return@post
            if (_hud.value.raidState == "ready") {
                startRaidInternal(callEarly = false)
            }
        }
    }

    fun refreshCampaignMap() {
        simHandler.post {
            if (!isEngineReady || nativeHandle == 0L) return@post
            refreshCampaignMapInternal()
        }
    }

    fun startCampaignBattle(levelId: Int) {
        simHandler.post {
            if (!isEngineReady || nativeHandle == 0L || session.mode != GameSessionMode.BASE) return@post
            val epoch = clock.wallMs()
            val rawReply = NativeEngine.execute(
                nativeHandle,
                EngineCommand.BattleBeginCampaign(levelId, epoch).toJsonString(),
            )
            val obj = runCatching { Json.parseToJsonElement(rawReply).jsonObject }.getOrNull() ?: return@post
            val ok = obj["ok"]?.jsonPrimitive?.booleanOrNull ?: false
            if (ok) {
                val dObj = obj["data"]?.jsonObject
                enterBattleSession(
                    mode = GameSessionMode.CAMPAIGN,
                    battleId = dObj?.get("battle_id")?.jsonPrimitive?.content ?: "",
                    seed = dObj?.get("seed")?.jsonPrimitive?.content ?: "0",
                    waveNum = levelId,
                    levelId = levelId,
                    callEarly = false,
                )
                refreshAllStates()
            } else {
                _lastErrorCode.value = obj["code"]?.jsonPrimitive?.content ?: "ERR_INTERNAL"
            }
        }
    }

    fun selectBattleCard(cardKey: String) {
        _selectedBattleCardKey.value = cardKey
    }

    fun deploySelectedCardAtTile(tx: Int, ty: Int) {
        simHandler.post {
            val canDeployMode = session.mode == GameSessionMode.CAMPAIGN ||
                session.mode == GameSessionMode.LAN_ATTACK
            if (!isEngineReady || nativeHandle == 0L || !canDeployMode) return@post
            if (_battlePaused.value || _battleResult.value != null) return@post
            val cards = _battleCards.value
            val selectedKey = _selectedBattleCardKey.value
            val chosen = cards.firstOrNull { it.key == selectedKey && it.remaining > 0 }
                ?: cards.firstOrNull { it.remaining > 0 }
                ?: return@post
            val unitId = chosen.unitIds.firstOrNull() ?: return@post
            val xMt = tx * 1000 + 500
            val yMt = ty * 1000 + 500
            val rawReply = NativeEngine.execute(
                nativeHandle,
                EngineCommand.DeployUnit(unitId, xMt, yMt).toJsonString(),
            )
            val obj = runCatching { Json.parseToJsonElement(rawReply).jsonObject }.getOrNull()
            val ok = obj?.get("ok")?.jsonPrimitive?.booleanOrNull ?: false
            if (ok) {
                val dObj = obj["data"]?.jsonObject
                val tick = dObj?.get("tick")?.jsonPrimitive?.intOrNull ?: (_battleHud.value?.tick ?: 0)
                val typeId = dObj?.get("type_id")?.jsonPrimitive?.intOrNull ?: chosen.typeId
                val level = dObj?.get("level")?.jsonPrimitive?.intOrNull ?: chosen.level
                activeDeployments.add(CheckpointDeploymentUi(tick, unitId, typeId, level, xMt, yMt))
                _deployFeedback.value = DeployFeedbackUi(tx, ty, valid = true, seq = ++deployFeedbackSeq)
                refreshBattleCards()
                val updatedCard = _battleCards.value.firstOrNull { it.key == chosen.key }
                if (updatedCard == null || updatedCard.remaining <= 0) {
                    val nextAvail = _battleCards.value.firstOrNull { it.remaining > 0 }
                    _selectedBattleCardKey.value = nextAvail?.key
                } else {
                    _selectedBattleCardKey.value = chosen.key
                }
                refreshHudAndQueue()
                captureRenderSnapshot()
            } else {
                _deployFeedback.value = DeployFeedbackUi(tx, ty, valid = false, seq = ++deployFeedbackSeq)
            }
        }
    }

    fun commitActiveBattle() {
        simHandler.post {
            if (!isEngineReady || nativeHandle == 0L) return@post
            val rawReply = NativeEngine.execute(
                nativeHandle,
                EngineCommand.CommitBattle(clock.wallMs()).toJsonString(),
            )
            val obj = runCatching { Json.parseToJsonElement(rawReply).jsonObject }.getOrNull()
            val ok = obj?.get("ok")?.jsonPrimitive?.booleanOrNull ?: false
            if (ok) {
                exitBattleSession()
                refreshAllStates()
                scheduleDebouncedSave()
            } else {
                _lastErrorCode.value = obj?.get("code")?.jsonPrimitive?.content ?: "ERR_INTERNAL"
            }
        }
    }

    suspend fun buildSnapshotBytes(): ByteArray =
        postDeferred(ByteArray(0)) { deferred ->
            if (!isEngineReady || nativeHandle == 0L) {
                deferred.complete(ByteArray(0))
            } else {
                deferred.complete(NativeEngine.buildSnapshot(nativeHandle))
            }
        }

    suspend fun verifyIncomingLanResult(snapshotJson: String, resultJson: String): Boolean =
        postDeferred(false) { deferred ->
            if (!isEngineReady || nativeHandle == 0L) {
                deferred.complete(false)
            } else {
                deferred.complete(NativeEngine.verifyLanResult(nativeHandle, snapshotJson, resultJson))
            }
        }

    suspend fun prepareVisitSnapshot(snapshotJson: String): LanVisitLoaded? =
        postDeferred(null) { deferred ->
            if (!isEngineReady || nativeHandle == 0L || session.mode != GameSessionMode.BASE) {
                deferred.complete(null)
                return@postDeferred
            }
            val args = buildJsonObject { put("validate_snapshot", snapshotJson) }.toString()
            val raw = NativeEngine.query(nativeHandle, "lan_snapshot_meta", args)
            val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
            if (obj == null || obj["valid"]?.jsonPrimitive?.booleanOrNull != true) {
                deferred.complete(null)
                return@postDeferred
            }
            val buildingsArr = obj["buildings"]?.jsonArray ?: JsonArray(emptyList())
            val defendersArr = obj["defenders"]?.jsonArray ?: JsonArray(emptyList())
            val heroEl = obj["hero"]
            val hasHero = heroEl != null && heroEl.toString() != "null"

            val total = buildingsArr.size + defendersArr.size + if (hasHero) 1 else 0
            val maxRecs = (RENDER_BUFFER_CAPACITY - 16) / 32
            val count = minOf(total, maxRecs)
            val bytes = ByteArray(16 + count * 32)
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            bb.putInt(0x43445242)
            bb.putInt(1)
            bb.putInt(count)
            bb.putInt(0)

            var written = 0
            fun putRecord(
                id: Int,
                kind: Int,
                typeId: Int,
                xMt: Int,
                yMt: Int,
                w: Int,
                h: Int,
                hpBp: Int,
                level: Int,
                flags: Int,
            ) {
                if (written >= count) return
                val base = 16 + written * 32
                bb.putInt(base + 0, id)
                bb.putShort(base + 4, kind.toShort())
                bb.putShort(base + 6, typeId.toShort())
                bb.putInt(base + 8, xMt)
                bb.putInt(base + 12, yMt)
                bb.putShort(base + 16, w.toShort())
                bb.putShort(base + 18, h.toShort())
                bb.putShort(base + 20, hpBp.toShort())
                bytes[base + 22] = level.toByte()
                bytes[base + 23] = 1.toByte()
                bytes[base + 24] = 0.toByte()
                bytes[base + 25] = 0.toByte()
                bb.putShort(base + 26, flags.toShort())
                bb.putInt(base + 28, 0)
                written++
            }

            for (el in buildingsArr) {
                val b = el.jsonObject
                putRecord(
                    id = b["id"]?.jsonPrimitive?.intOrNull ?: 0,
                    kind = 1,
                    typeId = b["type_id"]?.jsonPrimitive?.intOrNull ?: 0,
                    xMt = (b["grid_x"]?.jsonPrimitive?.intOrNull ?: 0) * 1000,
                    yMt = (b["grid_y"]?.jsonPrimitive?.intOrNull ?: 0) * 1000,
                    w = b["w"]?.jsonPrimitive?.intOrNull ?: 1,
                    h = b["h"]?.jsonPrimitive?.intOrNull ?: 1,
                    hpBp = 10000,
                    level = b["level"]?.jsonPrimitive?.intOrNull ?: 1,
                    flags = 0,
                )
            }
            if (hasHero) {
                val h = heroEl.jsonObject
                putRecord(
                    id = h["id"]?.jsonPrimitive?.intOrNull ?: 1000,
                    kind = 2,
                    typeId = h["type_id"]?.jsonPrimitive?.intOrNull ?: 1,
                    xMt = h["x_mt"]?.jsonPrimitive?.intOrNull ?: 18500,
                    yMt = h["y_mt"]?.jsonPrimitive?.intOrNull ?: 15500,
                    w = 1,
                    h = 1,
                    hpBp = h["hp_bp"]?.jsonPrimitive?.intOrNull ?: 10000,
                    level = h["level"]?.jsonPrimitive?.intOrNull ?: 1,
                    flags = 8,
                )
            }
            for (el in defendersArr) {
                val d = el.jsonObject
                putRecord(
                    id = d["id"]?.jsonPrimitive?.intOrNull ?: 1001,
                    kind = 2,
                    typeId = d["type_id"]?.jsonPrimitive?.intOrNull ?: 2,
                    xMt = d["x_mt"]?.jsonPrimitive?.intOrNull ?: 18500,
                    yMt = d["y_mt"]?.jsonPrimitive?.intOrNull ?: 15500,
                    w = 1,
                    h = 1,
                    hpBp = d["hp_bp"]?.jsonPrimitive?.intOrNull ?: 10000,
                    level = d["level"]?.jsonPrimitive?.intOrNull ?: 1,
                    flags = 0,
                )
            }

            session.mode = GameSessionMode.LAN_VISIT
            _sessionMode.value = GameSessionMode.LAN_VISIT
            selectedBuildingId = null
            _selectedBuilding.value = null
            latestRenderSnapshot.set(
                RenderSnapshot(
                    bytes = bytes,
                    byteLength = 16 + written * 32,
                    entityCount = written,
                    updatedElapsedMs = SystemClock.elapsedRealtime(),
                ),
            )
            deferred.complete(
                LanVisitLoaded(
                    playerId = obj["player_id"]?.jsonPrimitive?.content ?: "",
                    chiefName = obj["chief_name"]?.jsonPrimitive?.content ?: "",
                    villageName = obj["village_name"]?.jsonPrimitive?.content ?: "",
                    crestId = obj["crest_id"]?.jsonPrimitive?.content ?: "shield_01",
                    thLevel = obj["th_level"]?.jsonPrimitive?.intOrNull ?: 1,
                    bds = obj["bds"]?.jsonPrimitive?.intOrNull ?: 0,
                ),
            )
        }

    fun exitVisitSession() {
        simHandler.post {
            if (session.mode == GameSessionMode.LAN_VISIT) {
                session.mode = GameSessionMode.BASE
                _sessionMode.value = GameSessionMode.BASE
                refreshAllStates()
            }
        }
    }

    suspend fun startLanAttack(
        snapshotJson: String,
        peerHost: String,
        peerPort: Int,
        peerVillageName: String,
    ): EngineResult =
        postDeferred(EngineResult(false, "ERR_WRONG_STATE")) { deferred ->
            if (!isEngineReady || nativeHandle == 0L || session.mode != GameSessionMode.BASE) {
                deferred.complete(EngineResult(false, "ERR_WRONG_STATE"))
                return@postDeferred
            }
            val seedU64 = kotlin.random.Random.nextLong().toULong().toString()
            val rawReply = NativeEngine.execute(
                nativeHandle,
                EngineCommand.BattleBeginLan(snapshotJson, seedU64, clock.wallMs()).toJsonString(),
            )
            val obj = runCatching { Json.parseToJsonElement(rawReply).jsonObject }.getOrNull()
            val ok = obj?.get("ok")?.jsonPrimitive?.booleanOrNull ?: false
            val code = obj?.get("code")?.jsonPrimitive?.content ?: "ERR_INTERNAL"
            val dObj = obj?.get("data")?.jsonObject
            if (ok && dObj != null) {
                activeLanSnapshotJson = snapshotJson
                activeLanPeerHost = peerHost
                activeLanPeerPort = peerPort
                activeLanVillageName = dObj["defender_village_name"]?.jsonPrimitive?.content ?: peerVillageName
                enterBattleSession(
                    mode = GameSessionMode.LAN_ATTACK,
                    battleId = dObj["battle_id"]?.jsonPrimitive?.content ?: "",
                    seed = dObj["seed"]?.jsonPrimitive?.content ?: seedU64,
                    waveNum = 0,
                    levelId = 0,
                    callEarly = false,
                )
                refreshAllStates()
            } else {
                _lastErrorCode.value = code
                audioManager?.playSfx(SfxEvent.ERROR)
            }
            deferred.complete(EngineResult(ok, code, dObj?.toString() ?: "{}"))
        }

    fun applyLanResultAck(
        battleId: String,
        defenderId: String,
        stars: Int,
        accepted: Boolean,
        shieldUntilEpochMs: Long,
    ) {
        simHandler.post {
            if (!isEngineReady || nativeHandle == 0L) return@post
            val rawReply = NativeEngine.execute(
                nativeHandle,
                EngineCommand.LanResultApplied(
                    accepted = accepted,
                    battleId = battleId,
                    shieldUntilEpochMs = shieldUntilEpochMs,
                    role = "attacker",
                    defenderId = defenderId,
                    stars = stars,
                    epochMs = clock.wallMs(),
                ).toJsonString(),
            )
            val obj = runCatching { Json.parseToJsonElement(rawReply).jsonObject }.getOrNull()
            val dObj = obj?.get("data")?.jsonObject
            val capReached = dObj?.get("cap_reached")?.jsonPrimitive?.booleanOrNull ?: false
            val chest = parseCost(dObj?.get("chest")?.jsonObject)
            _battleResult.value = _battleResult.value?.copy(
                lootGained = chest,
                lanConfirmed = accepted,
                lanChestCapReached = capReached,
            )
            refreshAllStates()
        }
    }

    fun resumePendingCheckpoint() {
        simHandler.post {
            val cp = _pendingCheckpoint.value ?: return@post
            _pendingCheckpoint.value = null
            if (!isEngineReady || nativeHandle == 0L) {
                saveRepo.deleteBattleCheckpoint()
                return@post
            }
            val targetMode = when (cp.mode) {
                "campaign" -> GameSessionMode.CAMPAIGN
                "lan_attack" -> GameSessionMode.LAN_ATTACK
                else -> GameSessionMode.RAID
            }
            val startCmd = when (targetMode) {
                GameSessionMode.CAMPAIGN -> EngineCommand.BattleBeginCampaign(cp.levelId, cp.startedEpochMs)
                GameSessionMode.LAN_ATTACK -> {
                    val snap = cp.snapshotJson
                    if (snap.isNullOrEmpty()) {
                        saveRepo.deleteBattleCheckpoint()
                        return@post
                    }
                    EngineCommand.BattleBeginLan(snap, cp.seed, cp.startedEpochMs, cp.battleId)
                }
                else -> if (cp.callEarly) EngineCommand.CallRaidEarly else EngineCommand.StartRaid
            }
            val rawReply = NativeEngine.execute(nativeHandle, startCmd.toJsonString())
            val obj = runCatching { Json.parseToJsonElement(rawReply).jsonObject }.getOrNull()
            val ok = obj?.get("ok")?.jsonPrimitive?.booleanOrNull ?: false
            if (!ok) {
                saveRepo.deleteBattleCheckpoint()
                refreshAllStates()
                return@post
            }
            val dObj = obj["data"]?.jsonObject
            if (targetMode == GameSessionMode.LAN_ATTACK) {
                activeLanSnapshotJson = cp.snapshotJson
                activeLanPeerHost = null
                activeLanPeerPort = 0
                activeLanVillageName = dObj?.get("defender_village_name")?.jsonPrimitive?.content ?: ""
            }
            enterBattleSession(
                mode = targetMode,
                battleId = dObj?.get("battle_id")?.jsonPrimitive?.content ?: cp.battleId,
                seed = dObj?.get("seed")?.jsonPrimitive?.content ?: cp.seed,
                waveNum = cp.waveNumber,
                levelId = cp.levelId,
                callEarly = cp.callEarly,
            )
            val deps = cp.deployments.sortedBy { it.tick }
            val rallies = cp.rallyTicks.sorted()
            var dIdx = 0
            var rIdx = 0
            for (t in 0 until cp.checkpointTick) {
                while (dIdx < deps.size && deps[dIdx].tick <= t) {
                    val d = deps[dIdx++]
                    NativeEngine.execute(nativeHandle, EngineCommand.DeployUnit(d.entity, d.xMt, d.yMt).toJsonString())
                    activeDeployments.add(d)
                }
                while (rIdx < rallies.size && rallies[rIdx] <= t) {
                    NativeEngine.execute(nativeHandle, EngineCommand.UseHeroRally.toJsonString())
                    activeRallyTicks.add(t)
                    rIdx++
                }
                val evJson = NativeEngine.battleStep(nativeHandle, 1)
                if (hasBattleEndedEvent(evJson)) {
                    onBattleEndedInternal()
                    break
                }
            }
            refreshAllStates()
        }
    }

    fun declinePendingCheckpoint() {
        simHandler.post {
            val cp = _pendingCheckpoint.value
            _pendingCheckpoint.value = null
            saveRepo.deleteBattleCheckpoint()
            if (cp == null || !isEngineReady || nativeHandle == 0L) return@post
            val isCampaign = cp.mode == "campaign"
            val isLan = cp.mode == "lan_attack"
            val startCmd = when {
                isCampaign -> EngineCommand.BattleBeginCampaign(cp.levelId, cp.startedEpochMs)
                isLan && !cp.snapshotJson.isNullOrEmpty() ->
                    EngineCommand.BattleBeginLan(cp.snapshotJson, cp.seed, cp.startedEpochMs, cp.battleId)
                isLan -> null
                cp.callEarly -> EngineCommand.CallRaidEarly
                else -> EngineCommand.StartRaid
            }
            if (startCmd != null) {
                val rawReply = NativeEngine.execute(nativeHandle, startCmd.toJsonString())
                val ok = runCatching { Json.parseToJsonElement(rawReply).jsonObject["ok"]?.jsonPrimitive?.booleanOrNull }
                    .getOrNull() ?: false
                if (ok) {
                    if (isCampaign || isLan) {
                        for (d in cp.deployments) {
                            NativeEngine.execute(nativeHandle, EngineCommand.DeployUnit(d.entity, d.xMt, d.yMt).toJsonString())
                        }
                    }
                    NativeEngine.execute(nativeHandle, EngineCommand.Retreat.toJsonString())
                    NativeEngine.execute(nativeHandle, EngineCommand.CommitBattle(clock.wallMs()).toJsonString())
                    saveNowInternal()
                }
            }
            exitBattleSession()
            refreshAllStates()
        }
    }

    fun restoreBackupOrReset(restoreBackup: Boolean) {
        simHandler.post {
            if (restoreBackup) {
                when (val res = saveRepo.readDetailed()) {
                    is SaveReadResult.Ok -> {
                        if (NativeEngine.loadSave(nativeHandle, res.json) == 0) {
                            isEngineReady = true
                            refreshAllStates()
                            saveNowInternal()
                            startLoops()
                            _bootState.value = BootState.Ready
                            return@post
                        }
                    }
                    else -> {}
                }
            }
            saveRepo.deleteAll()
            isEngineReady = false
            _bootState.value = BootState.NeedsRegistration
        }
    }

    fun resetVillage() {
        simHandler.post {
            stopLoops()
            saveRepo.deleteAll()
            lastPauseClockMeta = null
            _welcomeBack.value = null
            _pendingCheckpoint.value = null
            _selectedBuilding.value = null
            selectedBuildingId = null
            _battleHud.value = null
            _battleResult.value = null
            _battlePaused.value = false
            _battleSpeed2x.value = false
            _raidGraceSec.value = null
            _lastErrorCode.value = null
            latestRenderSnapshot.set(null)
            session.mode = GameSessionMode.BASE
            _sessionMode.value = GameSessionMode.BASE
            if (nativeHandle != 0L) {
                NativeEngine.destroy(nativeHandle)
                nativeHandle = 0L
            }
            if (loadedConfigJson.isNotEmpty() && loadedCampaignJson.isNotEmpty()) {
                nativeHandle = NativeEngine.create(loadedConfigJson, loadedCampaignJson)
            }
            isEngineReady = false
            _bootState.value = BootState.NeedsRegistration
        }
    }

    fun onForegroundStart() {
        simHandler.post {
            isForeground = true
            if (!isEngineReady || nativeHandle == 0L) return@post
            val pauseMeta = lastPauseClockMeta
            if (pauseMeta != null) {
                val deltaSec = OfflineDeltaCalculator.computeRawDeltaSec(
                    savedEpochMs = pauseMeta.lastSavedEpochMs,
                    savedElapsedMs = pauseMeta.lastElapsedRealtimeMs,
                    savedBootCount = pauseMeta.bootCount,
                    nowEpochMs = clock.wallMs(),
                    nowElapsedMs = clock.elapsedRealtimeMs(),
                    nowBootCount = clock.bootCount(),
                    maxProcessSec = maxOfflineSec,
                )
                lastPauseClockMeta = null
                if (deltaSec > 0L) {
                    val sumJson = NativeEngine.resolveOffline(nativeHandle, deltaSec)
                    parseWelcomeBack(sumJson)?.let { summary ->
                        if (summary.showModal) {
                            _welcomeBack.value = summary
                        }
                    }
                    refreshAllStates()
                    saveNowInternal()
                }
            }
            startLoops()
        }
    }

    fun onBackgroundStop() {
        simHandler.post {
            isForeground = false
            stopLoops()
            if (isEngineReady && nativeHandle != 0L) {
                val inBattle = session.mode == GameSessionMode.RAID ||
                    session.mode == GameSessionMode.CAMPAIGN ||
                    session.mode == GameSessionMode.LAN_ATTACK
                if (inBattle && _battleResult.value == null) {
                    _battlePaused.value = true
                    writeBattleCheckpointInternal()
                } else if (session.mode == GameSessionMode.BASE) {
                    lastPauseClockMeta = SaveClockMeta(
                        lastSavedEpochMs = clock.wallMs(),
                        lastElapsedRealtimeMs = clock.elapsedRealtimeMs(),
                        bootCount = clock.bootCount(),
                    )
                    saveNowInternal()
                }
            }
        }
    }

    fun shutdown() {
        simHandler.post {
            stopLoops()
            if (isEngineReady && nativeHandle != 0L) {
                saveNowInternal()
            }
            if (nativeHandle != 0L) {
                NativeEngine.destroy(nativeHandle)
                nativeHandle = 0L
            }
            simThread.quitSafely()
        }
    }

    private fun startLoops() {
        if (!tickLoopRunning) {
            tickLoopRunning = true
            simHandler.postDelayed(tickRunnable, TICK_MS)
            simHandler.removeCallbacks(periodicSaveRunnable)
            simHandler.postDelayed(periodicSaveRunnable, PERIODIC_SAVE_MS)
        }
    }

    private fun stopLoops() {
        tickLoopRunning = false
        simHandler.removeCallbacks(tickRunnable)
        simHandler.removeCallbacks(periodicSaveRunnable)
        simHandler.removeCallbacks(debouncedSaveRunnable)
    }

    private fun scheduleDebouncedSave() {
        simHandler.removeCallbacks(debouncedSaveRunnable)
        simHandler.postDelayed(debouncedSaveRunnable, DEBOUNCE_SAVE_MS)
    }

    private fun saveNowInternal() {
        if (!isEngineReady || nativeHandle == 0L) return
        val raw = NativeEngine.serializeSave(nativeHandle)
        if (raw.isEmpty()) return
        saveRepo.stampClockAndWrite(
            serializedJson = raw,
            wallEpochMs = clock.wallMs(),
            elapsedRealtimeMs = clock.elapsedRealtimeMs(),
            bootCount = clock.bootCount(),
        )
    }

    private fun refreshAllStates() {
        refreshHudAndQueue()
        refreshArmyAndBarracks()
        refreshCampaignMapInternal()
        refreshBattleCards()
        refreshBuildMenu()
        refreshSettings()
        refreshLanMeta()
        refreshSelectedBuildingIfAny()
        captureRenderSnapshot()
    }

    private fun refreshLanMeta() {
        if (nativeHandle == 0L || !isEngineReady) return
        val args = buildJsonObject { put("epoch_ms", clock.wallMs()) }.toString()
        parseLanMeta(NativeEngine.query(nativeHandle, "lan_snapshot_meta", args))?.let {
            _lanMeta.value = it
        }
    }

    private fun onBattleEndedInternal() {
        val resJson = NativeEngine.battleResult(nativeHandle)
        val parsed = parseBattleResult(resJson)
        _battleResult.value = parsed
        saveRepo.deleteBattleCheckpoint()
        if (session.mode == GameSessionMode.LAN_ATTACK && parsed != null) {
            val handler = lanBattleCompletionHandler
            if (handler != null) {
                handler(
                    LanBattleCompletionInfo(
                        battleId = parsed.battleId,
                        attackerId = _lanMeta.value.playerId,
                        defenderId = parsed.defenderId,
                        seed = activeBattleSeed,
                        endTick = parsed.ticks,
                        stars = parsed.stars,
                        destructionPct = parsed.destructionPct,
                        deployments = activeDeployments.toList(),
                        rallyTicks = activeRallyTicks.toList(),
                        resultHash = parsed.resultHash,
                        peerHost = activeLanPeerHost,
                        peerPort = activeLanPeerPort,
                    ),
                )
            } else {
                applyLanResultAck(parsed.battleId, parsed.defenderId, parsed.stars, false, 0L)
            }
        }
    }

    private fun refreshCampaignMapInternal() {
        if (nativeHandle == 0L) return
        val args = buildJsonObject { put("epoch_ms", clock.wallMs()) }.toString()
        parseCampaignMap(NativeEngine.query(nativeHandle, "campaign_map", args))?.let {
            _campaignMap.value = it
        }
    }

    private fun refreshBattleCards() {
        if (nativeHandle == 0L) return
        val list = parseBattleCards(NativeEngine.query(nativeHandle, "battle_cards", "{}"))
        _battleCards.value = list
        val curKey = _selectedBattleCardKey.value
        val stillValid = list.any { it.key == curKey && it.remaining > 0 }
        if (!stillValid) {
            _selectedBattleCardKey.value = list.firstOrNull { it.remaining > 0 }?.key
        }
    }

    private fun refreshHudAndQueue() {
        if (nativeHandle == 0L) return
        val hudRaw = NativeEngine.query(nativeHandle, "hud", "{}")
        val prevHud = _hud.value
        parseHud(hudRaw)?.let { nextHud ->
            _hud.value = nextHud
            if (prevHud.villageName.isNotEmpty() &&
                nextHud.villageName == prevHud.villageName &&
                session.mode == GameSessionMode.BASE
            ) {
                val dw = nextHud.resources.wood - prevHud.resources.wood
                val ds = nextHud.resources.stone - prevHud.resources.stone
                val df = nextHud.resources.food - prevHud.resources.food
                val dg = nextHud.resources.gold - prevHud.resources.gold
                if (dw in 1..2500) enqueueWorldPopup(19.5f, 19.5f, PopupKind.WOOD, dw)
                if (ds in 1..2500) enqueueWorldPopup(20.5f, 19.5f, PopupKind.STONE, ds)
                if (df in 1..2500) enqueueWorldPopup(19.5f, 20.5f, PopupKind.FOOD, df)
                if (dg in 1..2500) enqueueWorldPopup(4.5f, 32.5f, PopupKind.GOLD, dg)
            }
        }
        _battleHud.value = parseBattleHud(hudRaw)
        parseQueue(NativeEngine.query(nativeHandle, "queue", "{}"))?.let { _queue.value = it }
    }

    private fun refreshArmyAndBarracks() {
        if (nativeHandle == 0L) return
        parseArmy(NativeEngine.query(nativeHandle, "army", "{}"))?.let { _army.value = it }
        parseBarracks(NativeEngine.query(nativeHandle, "barracks", "{}"))?.let { _barracks.value = it }
        val bRaw = NativeEngine.query(nativeHandle, "buildings", "{}")
        val bObj = runCatching { Json.parseToJsonElement(bRaw).jsonObject }.getOrNull()
        val arr = bObj?.get("buildings")?.jsonArray
        if (arr != null) {
            val list = ArrayList<BuildingInfoUiState>()
            for (el in arr) {
                val obj = el.jsonObject
                val id = obj["id"]?.jsonPrimitive?.content ?: continue
                val type = obj["type"]?.jsonPrimitive?.content ?: continue
                if (type == "farm" || type == "fishing_port" || type == "ancient_gold_mine") {
                    val args = buildJsonObject { put("id", id) }.toString()
                    val info = parseBuildingInfo(NativeEngine.query(nativeHandle, "building_info", args))
                    if (info?.found == true) {
                        list.add(info)
                    }
                }
            }
            _resourceBuildings.value = list
        }
    }

    private fun tickRaidGraceCountdown() {
        val h = _hud.value
        val wbVisible = _welcomeBack.value?.showModal == true
        if (h.raidState != "ready" || wbVisible) {
            _raidGraceSec.value = null
            raidGraceTickAccum = 0
            return
        }
        val cur = _raidGraceSec.value
        if (cur == null) {
            _raidGraceSec.value = h.raidGraceConfigSec.coerceAtLeast(1)
            raidGraceTickAccum = 0
            return
        }
        raidGraceTickAccum += 1
        if (raidGraceTickAccum >= 20) {
            raidGraceTickAccum = 0
            val next = cur - 1
            if (next <= 0) {
                _raidGraceSec.value = null
                startRaidInternal(callEarly = false)
            } else {
                _raidGraceSec.value = next
            }
        }
    }

    private fun startRaidInternal(callEarly: Boolean) {
        val cmd = if (callEarly) EngineCommand.CallRaidEarly else EngineCommand.StartRaid
        val rawReply = NativeEngine.execute(nativeHandle, cmd.toJsonString())
        val obj = runCatching { Json.parseToJsonElement(rawReply).jsonObject }.getOrNull() ?: return
        val ok = obj["ok"]?.jsonPrimitive?.booleanOrNull ?: false
        if (ok) {
            val dObj = obj["data"]?.jsonObject
            enterBattleSession(
                mode = GameSessionMode.RAID,
                battleId = dObj?.get("battle_id")?.jsonPrimitive?.content ?: "",
                seed = dObj?.get("seed")?.jsonPrimitive?.content ?: "0",
                waveNum = dObj?.get("wave_number")?.jsonPrimitive?.intOrNull ?: _hud.value.waveNumber,
                levelId = 0,
                callEarly = callEarly,
            )
            refreshAllStates()
        } else {
            _lastErrorCode.value = obj["code"]?.jsonPrimitive?.content ?: "ERR_INTERNAL"
        }
    }

    private fun enterBattleSession(
        mode: GameSessionMode,
        battleId: String,
        seed: String,
        waveNum: Int,
        levelId: Int,
        callEarly: Boolean,
    ) {
        saveNowInternal()
        session.mode = mode
        _sessionMode.value = mode
        _battlePaused.value = false
        _battleSpeed2x.value = false
        _battleResult.value = null
        _raidGraceSec.value = null
        raidGraceTickAccum = 0
        activeBattleId = battleId
        activeBattleSeed = seed
        activeBattleWave = waveNum
        activeCampaignLevelId = levelId
        activeBattleCallEarly = callEarly
        activeBattleStartEpochMs = clock.wallMs()
        activeRallyTicks.clear()
        activeDeployments.clear()
        _selectedBattleCardKey.value = null
        checkpointWriteTickCounter = 0
        if (mode == GameSessionMode.CAMPAIGN || mode == GameSessionMode.LAN_ATTACK) {
            refreshBattleCards()
        } else {
            _battleCards.value = emptyList()
        }
        writeBattleCheckpointInternal()
    }

    private fun exitBattleSession() {
        saveRepo.deleteBattleCheckpoint()
        session.mode = GameSessionMode.BASE
        _sessionMode.value = GameSessionMode.BASE
        _battleHud.value = null
        _battleResult.value = null
        _battlePaused.value = false
        _battleSpeed2x.value = false
        _battleCards.value = emptyList()
        _selectedBattleCardKey.value = null
        _raidGraceSec.value = null
        raidGraceTickAccum = 0
        activeCampaignLevelId = 0
        activeLanSnapshotJson = null
        activeLanPeerHost = null
        activeLanPeerPort = 0
        activeLanVillageName = ""
        activeRallyTicks.clear()
        activeDeployments.clear()
        saveNowInternal()
    }

    private fun writeBattleCheckpointInternal() {
        val tick = _battleHud.value?.tick ?: 0
        val modeStr = when (session.mode) {
            GameSessionMode.CAMPAIGN -> "campaign"
            GameSessionMode.LAN_ATTACK -> "lan_attack"
            else -> "raid"
        }
        val json = buildJsonObject {
            put("battle_id", activeBattleId)
            put("mode", modeStr)
            put("seed", activeBattleSeed)
            put("wave_number", activeBattleWave)
            put("call_early", activeBattleCallEarly)
            if (activeCampaignLevelId > 0) {
                put("level_id", activeCampaignLevelId)
            } else {
                put("level_id", kotlinx.serialization.json.JsonNull)
            }
            if (session.mode == GameSessionMode.LAN_ATTACK && !activeLanSnapshotJson.isNullOrEmpty()) {
                put("snapshot", activeLanSnapshotJson)
            } else {
                put("snapshot", kotlinx.serialization.json.JsonNull)
            }
            put(
                "deployments",
                buildJsonArray {
                    activeDeployments.forEach { d ->
                        add(
                            buildJsonObject {
                                put("tick", d.tick)
                                put("entity", d.entity)
                                put("type_id", d.typeId)
                                put("level", d.level)
                                put("x_mt", d.xMt)
                                put("y_mt", d.yMt)
                            },
                        )
                    }
                },
            )
            put("rally_ticks", buildJsonArray { activeRallyTicks.forEach { add(JsonPrimitive(it)) } })
            put("checkpoint_tick", tick)
            put("started_epoch_ms", activeBattleStartEpochMs)
            put("deployed_unit_ids", buildJsonArray { activeDeployments.forEach { add(JsonPrimitive(it.entity)) } })
        }.toString()
        saveRepo.writeBattleCheckpoint(json)
    }

    private fun dispatchEventsSfx(eventsJson: String) {
        if (eventsJson.isEmpty() || eventsJson == "[]") return
        val arr = try {
            Json.parseToJsonElement(eventsJson).jsonArray
        } catch (_: Exception) {
            return
        }
        for (el in arr) {
            val obj = el as? JsonObject ?: continue
            val type = obj["type"]?.jsonPrimitive?.content
            if (type == "UNIT_LEVEL_UP") {
                val lv = obj["new_level"]?.jsonPrimitive?.intOrNull?.toLong() ?: 1L
                enqueueWorldPopup(20f, 20f, PopupKind.LEVEL_UP, lv)
            }
            val am = audioManager ?: continue
            when (type) {
                "PROJECT_STARTED" -> am.playSfx(SfxEvent.BUILD_START)
                "PROJECT_DONE" -> am.playSfx(SfxEvent.BUILD_COMPLETE)
                "TRAIN_DONE" -> am.playSfx(SfxEvent.TRAIN_COMPLETE)
                "RAID_READY" -> am.playSfx(SfxEvent.RAID_WARNING)
                "RAID_STARTED" -> am.playSfx(SfxEvent.BATTLE_START)
                "STAR_EARNED" -> am.playSfx(SfxEvent.STAR)
                "STRUCTURE_DESTROYED" -> am.playSfx(SfxEvent.BUILDING_DESTROYED)
                "UNIT_LEVEL_UP" -> am.playSfx(SfxEvent.UPGRADE_COMPLETE)
                "BATTLE_ENDED" -> {
                    val stars = obj["stars"]?.jsonPrimitive?.intOrNull ?: 0
                    am.playSfx(if (stars > 0) SfxEvent.VICTORY else SfxEvent.DEFEAT)
                }
            }
        }
    }

    private fun hasBattleEndedEvent(eventsJson: String): Boolean {
        val arr = runCatching { Json.parseToJsonElement(eventsJson).jsonArray }.getOrNull() ?: return false
        return arr.any { it.jsonObject["type"]?.jsonPrimitive?.content == "BATTLE_ENDED" }
    }

    private fun refreshBuildMenu() {
        if (nativeHandle == 0L) return
        _buildMenu.value = parseBuildMenu(NativeEngine.query(nativeHandle, "build_menu", "{}"))
    }

    private fun refreshSettings() {
        if (nativeHandle == 0L) return
        parseSettings(NativeEngine.query(nativeHandle, "settings", "{}"))?.let {
            _settings.value = it
            audioManager?.updateSettings(it.sfxVolume, it.musicVolume, it.haptics)
        }
    }

    private fun refreshSelectedBuildingIfAny() {
        val selId = selectedBuildingId ?: return
        if (nativeHandle == 0L) return
        val args = buildJsonObject { put("id", selId) }.toString()
        val info = parseBuildingInfo(NativeEngine.query(nativeHandle, "building_info", args))
        if (info?.found == true) {
            _selectedBuilding.value = info
        } else {
            selectedBuildingId = null
            _selectedBuilding.value = null
        }
    }

    private fun captureRenderSnapshot() {
        if (nativeHandle == 0L) return
        renderScratch.clear()
        val count = NativeEngine.fillRenderBuffer(nativeHandle, renderScratch)
        val byteLen = 16 + count * 32
        if (byteLen in 16..RENDER_BUFFER_CAPACITY) {
            val copy = ByteArray(byteLen)
            renderScratch.position(0)
            renderScratch.get(copy, 0, byteLen)
            latestRenderSnapshot.set(
                RenderSnapshot(
                    bytes = copy,
                    byteLength = byteLen,
                    entityCount = count,
                    updatedElapsedMs = SystemClock.elapsedRealtime(),
                ),
            )
        }
    }

    private fun parseCost(obj: JsonObject?): CostUi {
        if (obj == null) return CostUi()
        return CostUi(
            wood = obj["wood"]?.jsonPrimitive?.long ?: 0L,
            stone = obj["stone"]?.jsonPrimitive?.long ?: 0L,
            food = obj["food"]?.jsonPrimitive?.long ?: 0L,
            gold = obj["gold"]?.jsonPrimitive?.long ?: 0L,
        )
    }

    private fun parseHud(raw: String): HudUiState? {
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        if (!obj.containsKey("town_hall_level")) return null
        val resObj = obj["resources"]?.jsonObject
        val rateObj = obj["rates_per_hour_milli"]?.jsonObject
        val raidObj = obj["raid"]?.jsonObject
        val armyObj = obj["army"]?.jsonObject
        return HudUiState(
            chiefName = obj["chief_name"]?.jsonPrimitive?.content ?: "",
            villageName = obj["village_name"]?.jsonPrimitive?.content ?: "",
            crestId = obj["crest_id"]?.jsonPrimitive?.content ?: "shield_01",
            townHallLevel = obj["town_hall_level"]?.jsonPrimitive?.int ?: 1,
            buildersBusy = obj["builders_busy"]?.jsonPrimitive?.int ?: 0,
            buildersTotal = obj["builders_total"]?.jsonPrimitive?.int ?: 0,
            queueWaiting = obj["queue_waiting"]?.jsonPrimitive?.int ?: 0,
            queueCapacity = obj["queue_capacity"]?.jsonPrimitive?.int ?: 1,
            resources = ResourceTotalsUi(
                wood = resObj?.get("wood")?.jsonPrimitive?.long ?: 0L,
                stone = resObj?.get("stone")?.jsonPrimitive?.long ?: 0L,
                food = resObj?.get("food")?.jsonPrimitive?.long ?: 0L,
                gold = resObj?.get("gold")?.jsonPrimitive?.long ?: 0L,
                woodRateHr = (rateObj?.get("wood")?.jsonPrimitive?.long ?: 0L) / 1000L,
                stoneRateHr = (rateObj?.get("stone")?.jsonPrimitive?.long ?: 0L) / 1000L,
                foodRateHr = (rateObj?.get("food")?.jsonPrimitive?.long ?: 0L) / 1000L,
                goldRateHr = (rateObj?.get("gold")?.jsonPrimitive?.long ?: 0L) / 1000L,
            ),
            raidState = raidObj?.get("state")?.jsonPrimitive?.content ?: "countdown",
            secondsUntilNextRaid = raidObj?.get("seconds_until_next_raid")?.jsonPrimitive?.int ?: 0,
            isBossWaveNext = raidObj?.get("is_boss_wave_next")?.jsonPrimitive?.booleanOrNull ?: false,
            waveNumber = raidObj?.get("wave_number")?.jsonPrimitive?.int ?: 1,
            bds = raidObj?.get("bds")?.jsonPrimitive?.int ?: 0,
            canCallEarly = raidObj?.get("can_call_early")?.jsonPrimitive?.booleanOrNull ?: false,
            raidGraceConfigSec = raidObj?.get("grace_sec")?.jsonPrimitive?.int ?: 20,
            armyHousingUsed = armyObj?.get("housing_used")?.jsonPrimitive?.int ?: 0,
            armyHousingMax = armyObj?.get("housing_max")?.jsonPrimitive?.int ?: 0,
        )
    }

    private fun parseBattleHud(raw: String): BattleHudUiState? {
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val bEl = obj["battle"]
        if (bEl == null || bEl.toString() == "null") return null
        val b = bEl.jsonObject
        return BattleHudUiState(
            active = b["active"]?.jsonPrimitive?.booleanOrNull ?: false,
            ended = b["ended"]?.jsonPrimitive?.booleanOrNull ?: false,
            battleId = b["battle_id"]?.jsonPrimitive?.content ?: "",
            mode = b["mode"]?.jsonPrimitive?.content ?: "raid",
            levelId = b["level_id"]?.jsonPrimitive?.intOrNull ?: 0,
            levelName = b["level_name"]?.jsonPrimitive?.content ?: "",
            timerStarted = b["timer_started"]?.jsonPrimitive?.booleanOrNull ?: false,
            canDeploy = b["can_deploy"]?.jsonPrimitive?.booleanOrNull ?: false,
            tick = b["tick"]?.jsonPrimitive?.int ?: 0,
            timeRemainingSec = b["time_remaining_sec"]?.jsonPrimitive?.int ?: 0,
            destructionPct = b["destruction_pct"]?.jsonPrimitive?.int ?: 0,
            stars = b["stars"]?.jsonPrimitive?.int ?: 0,
            waveNumber = b["wave_number"]?.jsonPrimitive?.int ?: 1,
            isBossWave = b["is_boss_wave"]?.jsonPrimitive?.booleanOrNull ?: false,
            heroAlive = b["hero_alive"]?.jsonPrimitive?.booleanOrNull ?: false,
            heroRallyReady = b["hero_rally_ready"]?.jsonPrimitive?.booleanOrNull ?: false,
            heroRallyCdSec = b["hero_rally_cd_sec"]?.jsonPrimitive?.int ?: 0,
        )
    }

    private fun parseBattleCards(raw: String): List<BattleTroopCardUi> {
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyList()
        val arr = obj["cards"]?.jsonArray ?: return emptyList()
        return arr.map { el ->
            val c = el.jsonObject
            BattleTroopCardUi(
                type = c["type"]?.jsonPrimitive?.content ?: "",
                typeId = c["type_id"]?.jsonPrimitive?.intOrNull ?: 0,
                level = c["level"]?.jsonPrimitive?.intOrNull ?: 1,
                isHero = c["is_hero"]?.jsonPrimitive?.booleanOrNull ?: false,
                remaining = c["remaining"]?.jsonPrimitive?.intOrNull ?: 0,
                total = c["total"]?.jsonPrimitive?.intOrNull ?: 0,
                unitIds = c["unit_ids"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content } ?: emptyList(),
            )
        }
    }

    private fun parseCampaignMap(raw: String): CampaignMapUiState? {
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val arr = obj["levels"]?.jsonArray ?: return null
        val levels = arr.map { el ->
            val lv = el.jsonObject
            val defs = lv["defenses"]?.jsonArray?.map { d ->
                val doj = d.jsonObject
                CampaignUnitSummaryUi(
                    type = doj["type"]?.jsonPrimitive?.content ?: "",
                    level = doj["level"]?.jsonPrimitive?.intOrNull ?: 1,
                    count = doj["count"]?.jsonPrimitive?.intOrNull ?: 0,
                )
            } ?: emptyList()
            val mons = lv["monsters"]?.jsonArray?.map { m ->
                val moj = m.jsonObject
                CampaignUnitSummaryUi(
                    type = moj["type"]?.jsonPrimitive?.content ?: "",
                    level = moj["level"]?.jsonPrimitive?.intOrNull ?: 1,
                    count = moj["count"]?.jsonPrimitive?.intOrNull ?: 0,
                )
            } ?: emptyList()
            CampaignLevelUi(
                id = lv["id"]?.jsonPrimitive?.intOrNull ?: 0,
                act = lv["act"]?.jsonPrimitive?.intOrNull ?: 1,
                name = lv["name"]?.jsonPrimitive?.content ?: "",
                recommendedTh = lv["recommended_th"]?.jsonPrimitive?.intOrNull ?: 1,
                difficultyTier = lv["difficulty_tier"]?.jsonPrimitive?.intOrNull ?: 1,
                isBoss = lv["is_boss"]?.jsonPrimitive?.booleanOrNull ?: false,
                tent = lv["tent"]?.jsonPrimitive?.content ?: "command_tent",
                unlocked = lv["unlocked"]?.jsonPrimitive?.booleanOrNull ?: false,
                stars = lv["stars"]?.jsonPrimitive?.intOrNull ?: 0,
                lootClaimedPct = lv["loot_claimed_pct"]?.jsonPrimitive?.intOrNull ?: 0,
                isReplay = lv["is_replay"]?.jsonPrimitive?.booleanOrNull ?: false,
                replayFatigueBp = lv["replay_fatigue_bp"]?.jsonPrimitive?.intOrNull ?: 10000,
                firstClearLoot = parseCost(lv["first_clear_loot"]?.jsonObject),
                previewLoot3Star = parseCost(lv["preview_loot_3star"]?.jsonObject),
                wallLevel = lv["wall_level"]?.jsonPrimitive?.intOrNull ?: 0,
                wallCount = lv["wall_count"]?.jsonPrimitive?.intOrNull ?: 0,
                defenses = defs,
                monsters = mons,
                canBattle = lv["can_battle"]?.jsonPrimitive?.booleanOrNull ?: false,
                disabledReason = lv["disabled_reason"]?.jsonPrimitive?.content ?: "",
            )
        }
        return CampaignMapUiState(
            highestUnlockedLevel = obj["highest_unlocked_level"]?.jsonPrimitive?.intOrNull ?: 1,
            totalStars = obj["total_stars"]?.jsonPrimitive?.intOrNull ?: 0,
            maxStars = obj["max_stars"]?.jsonPrimitive?.intOrNull ?: 60,
            playerThLevel = obj["player_th_level"]?.jsonPrimitive?.intOrNull ?: 1,
            deployableCount = obj["deployable_count"]?.jsonPrimitive?.intOrNull ?: 0,
            levels = levels,
        )
    }

    private fun parseHero(h: JsonObject): HeroUiState = HeroUiState(
        id = h["id"]?.jsonPrimitive?.content ?: "hero_01",
        level = h["level"]?.jsonPrimitive?.int ?: 1,
        maxLv = h["max_lv"]?.jsonPrimitive?.int ?: 3,
        xp = h["xp"]?.jsonPrimitive?.long ?: 0L,
        xpNextThreshold = h["xp_next_threshold"]?.jsonPrimitive?.long ?: 100L,
        currentHp = h["current_hp"]?.jsonPrimitive?.int ?: 0,
        maxHp = h["max_hp"]?.jsonPrimitive?.int ?: 850,
        dmg = h["dmg"]?.jsonPrimitive?.int ?: 55,
        state = h["state"]?.jsonPrimitive?.content ?: "stationed",
        recoveryRemainingSec = h["recovery_remaining_sec"]?.jsonPrimitive?.int ?: 0,
        recoveryFinishGold = h["recovery_finish_gold"]?.jsonPrimitive?.int ?: 0,
        goldToXp = h["gold_to_xp"]?.jsonPrimitive?.int ?: 20,
        canTrainGold = h["can_train_gold"]?.jsonPrimitive?.booleanOrNull ?: false,
    )

    private fun parseArmy(raw: String): ArmyUiState? {
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val heroObj = obj["hero"]?.jsonObject ?: return null
        val troops = obj["troops"]?.jsonArray?.map { el ->
            val t = el.jsonObject
            TroopUiState(
                id = t["id"]?.jsonPrimitive?.content ?: "",
                type = t["type"]?.jsonPrimitive?.content ?: "",
                typeId = t["type_id"]?.jsonPrimitive?.int ?: 0,
                level = t["level"]?.jsonPrimitive?.int ?: 1,
                xp = t["xp"]?.jsonPrimitive?.long ?: 0L,
                xpNextThreshold = t["xp_next_threshold"]?.jsonPrimitive?.long ?: 100L,
                currentHp = t["current_hp"]?.jsonPrimitive?.int ?: 0,
                maxHp = t["max_hp"]?.jsonPrimitive?.int ?: 0,
                dmg = t["dmg"]?.jsonPrimitive?.int ?: 0,
                state = t["state"]?.jsonPrimitive?.content ?: "stationed",
                healRemainingSec = t["heal_remaining_sec"]?.jsonPrimitive?.int ?: 0,
                healBlocked = t["heal_blocked"]?.jsonPrimitive?.booleanOrNull ?: false,
            )
        } ?: emptyList()
        return ArmyUiState(
            housingUsed = obj["housing_used"]?.jsonPrimitive?.int ?: 0,
            housingMax = obj["housing_max"]?.jsonPrimitive?.int ?: 0,
            maxUnitLv = obj["max_unit_lv"]?.jsonPrimitive?.int ?: 3,
            maxBarracksLv = obj["max_barracks_lv"]?.jsonPrimitive?.int ?: 1,
            bds = obj["bds"]?.jsonPrimitive?.int ?: 0,
            hero = parseHero(heroObj),
            troops = troops,
        )
    }

    private fun parseBarracks(raw: String): BarracksUiState? {
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val queues = obj["queues"]?.jsonArray?.map { el ->
            val q = el.jsonObject
            val items = q["items"]?.jsonArray?.map { iel ->
                val qi = iel.jsonObject
                BarracksQueueItemUi(
                    queueId = qi["queue_id"]?.jsonPrimitive?.content ?: "",
                    unitType = qi["unit_type"]?.jsonPrimitive?.content ?: "",
                    displayRemainingSec = qi["display_remaining_sec"]?.jsonPrimitive?.int ?: 0,
                    finishGold = qi["finish_gold"]?.jsonPrimitive?.int ?: 1,
                    started = qi["started"]?.jsonPrimitive?.booleanOrNull ?: false,
                )
            } ?: emptyList()
            BarracksQueueUi(
                buildingId = q["building_id"]?.jsonPrimitive?.content ?: "",
                level = q["level"]?.jsonPrimitive?.int ?: 1,
                capacity = q["capacity"]?.jsonPrimitive?.int ?: 5,
                items = items,
            )
        } ?: emptyList()
        val catalog = obj["catalog"]?.jsonArray?.map { el ->
            val c = el.jsonObject
            UnitCatalogItemUi(
                type = c["type"]?.jsonPrimitive?.content ?: "",
                typeId = c["type_id"]?.jsonPrimitive?.int ?: 0,
                unlockBarracksLv = c["unlock_barracks_lv"]?.jsonPrimitive?.int ?: 1,
                unlocked = c["unlocked"]?.jsonPrimitive?.booleanOrNull ?: false,
                housing = c["housing"]?.jsonPrimitive?.int ?: 1,
                cost = parseCost(c["cost"]?.jsonObject),
                trainTimeSec = c["train_time_sec"]?.jsonPrimitive?.int ?: 0,
                baseHp = c["base_hp"]?.jsonPrimitive?.int ?: 0,
                baseDmg = c["base_dmg"]?.jsonPrimitive?.int ?: 0,
                canTrain = c["can_train"]?.jsonPrimitive?.booleanOrNull ?: false,
                disabledReason = c["disabled_reason"]?.jsonPrimitive?.content ?: "",
            )
        } ?: emptyList()
        return BarracksUiState(
            housingUsed = obj["housing_used"]?.jsonPrimitive?.int ?: 0,
            housingMax = obj["housing_max"]?.jsonPrimitive?.int ?: 0,
            maxBarracksLv = obj["max_barracks_lv"]?.jsonPrimitive?.int ?: 1,
            queues = queues,
            catalog = catalog,
        )
    }

    private fun parseBattleResult(raw: String): BattleResultUiState? {
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        if (!obj.containsKey("outcome")) return null
        val fates = obj["unit_fates"]?.jsonArray?.map { el ->
            val f = el.jsonObject
            BattleUnitFateUi(
                id = f["id"]?.jsonPrimitive?.content ?: "",
                type = f["type"]?.jsonPrimitive?.content ?: "",
                startLevel = f["start_level"]?.jsonPrimitive?.int ?: 1,
                finalLevel = f["final_level"]?.jsonPrimitive?.int ?: 1,
                xpGained = f["xp_gained"]?.jsonPrimitive?.long ?: 0L,
                startXp = f["start_xp"]?.jsonPrimitive?.longOrNull ?: 0L,
                finalXp = f["final_xp"]?.jsonPrimitive?.longOrNull ?: 0L,
                nextLevelXp = f["next_level_xp"]?.jsonPrimitive?.longOrNull ?: 100L,
                finalHp = f["final_hp"]?.jsonPrimitive?.int ?: 0,
                maxHp = f["max_hp"]?.jsonPrimitive?.int ?: 0,
                survived = f["survived"]?.jsonPrimitive?.booleanOrNull ?: false,
                permanentlyLost = f["permanently_lost"]?.jsonPrimitive?.booleanOrNull ?: false,
                returning = f["returning"]?.jsonPrimitive?.booleanOrNull ?: false,
                isHero = f["is_hero"]?.jsonPrimitive?.booleanOrNull ?: false,
            )
        } ?: emptyList()
        return BattleResultUiState(
            battleId = obj["battle_id"]?.jsonPrimitive?.content ?: "",
            mode = obj["mode"]?.jsonPrimitive?.content ?: "raid",
            outcome = obj["outcome"]?.jsonPrimitive?.content ?: "victory",
            ticks = obj["ticks"]?.jsonPrimitive?.int ?: 0,
            destructionPct = obj["destruction_pct"]?.jsonPrimitive?.int ?: 0,
            stars = obj["stars"]?.jsonPrimitive?.int ?: 0,
            waveNumber = obj["wave_number"]?.jsonPrimitive?.int ?: 1,
            isBossWave = obj["is_boss_wave"]?.jsonPrimitive?.booleanOrNull ?: false,
            callEarly = obj["call_early"]?.jsonPrimitive?.booleanOrNull ?: false,
            levelId = obj["level_id"]?.jsonPrimitive?.intOrNull ?: 0,
            levelName = obj["level_name"]?.jsonPrimitive?.content ?: "",
            isReplay = obj["is_replay"]?.jsonPrimitive?.booleanOrNull ?: false,
            lootClaimedPct = obj["loot_claimed_pct"]?.jsonPrimitive?.intOrNull ?: 0,
            fatigueBp = obj["fatigue_bp"]?.jsonPrimitive?.intOrNull ?: 10000,
            lootGained = parseCost(obj["loot_gained"]?.jsonObject),
            plunderLost = parseCost(obj["plunder_lost"]?.jsonObject),
            unitFates = fates,
            defenderId = obj["defender_id"]?.jsonPrimitive?.content ?: "",
            defenderVillageName = obj["defender_village_name"]?.jsonPrimitive?.content ?: "",
            resultHash = obj["result_hash"]?.jsonPrimitive?.content ?: "",
        )
    }

    private fun parseLanMeta(raw: String): LanMetaUiState? {
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val pid = obj["player_id"]?.jsonPrimitive?.content ?: return null
        val cdMap = obj["peer_cooldowns"]?.jsonObject?.entries?.associate { (k, v) ->
            k to (v.jsonPrimitive.longOrNull ?: 0L)
        } ?: emptyMap()
        return LanMetaUiState(
            playerId = pid,
            chiefName = obj["chief_name"]?.jsonPrimitive?.content ?: "",
            villageName = obj["village_name"]?.jsonPrimitive?.content ?: "",
            crestId = obj["crest_id"]?.jsonPrimitive?.content ?: "shield_01",
            thLevel = obj["th_level"]?.jsonPrimitive?.intOrNull ?: 1,
            bdsScore = obj["bds_score"]?.jsonPrimitive?.intOrNull ?: 0,
            shieldUntilEpochMs = obj["shield_until_epoch"]?.jsonPrimitive?.longOrNull ?: 0L,
            lanEnabled = obj["lan_enabled"]?.jsonPrimitive?.booleanOrNull ?: false,
            protoVer = obj["proto_ver"]?.jsonPrimitive?.intOrNull ?: 1,
            engineVer = obj["engine_ver"]?.jsonPrimitive?.intOrNull ?: 1,
            schemaVer = obj["schema_ver"]?.jsonPrimitive?.intOrNull ?: 1,
            cfgHash = obj["cfg_hash"]?.jsonPrimitive?.content ?: "",
            cfgHash8 = obj["cfg_hash8"]?.jsonPrimitive?.content ?: "",
            chestsClaimed24h = obj["chests_claimed_24h"]?.jsonPrimitive?.intOrNull ?: 0,
            chestDailyCap = obj["chest_daily_cap"]?.jsonPrimitive?.intOrNull ?: 5,
            deployableCount = obj["deployable_count"]?.jsonPrimitive?.intOrNull ?: 0,
            peerCooldowns = cdMap,
        )
    }

    private fun parseCheckpoint(raw: String): BattleCheckpointData? {
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val battleId = obj["battle_id"]?.jsonPrimitive?.content ?: return null
        val rallyTicks = obj["rally_ticks"]?.jsonArray?.mapNotNull { it.jsonPrimitive.intOrNull } ?: emptyList()
        val snapEl = obj["snapshot"]
        val snapStr = if (snapEl == null || snapEl.toString() == "null") null else snapEl.jsonPrimitive.content
        val deployments = obj["deployments"]?.jsonArray?.mapNotNull { el ->
            val d = el.jsonObject
            CheckpointDeploymentUi(
                tick = d["tick"]?.jsonPrimitive?.intOrNull ?: 0,
                entity = d["entity"]?.jsonPrimitive?.content ?: return@mapNotNull null,
                typeId = d["type_id"]?.jsonPrimitive?.intOrNull ?: 0,
                level = d["level"]?.jsonPrimitive?.intOrNull ?: 1,
                xMt = d["x_mt"]?.jsonPrimitive?.intOrNull ?: 500,
                yMt = d["y_mt"]?.jsonPrimitive?.intOrNull ?: 500,
            )
        } ?: emptyList()
        return BattleCheckpointData(
            battleId = battleId,
            mode = obj["mode"]?.jsonPrimitive?.content ?: "raid",
            seed = obj["seed"]?.jsonPrimitive?.content ?: "0",
            waveNumber = obj["wave_number"]?.jsonPrimitive?.intOrNull ?: 1,
            callEarly = obj["call_early"]?.jsonPrimitive?.booleanOrNull ?: false,
            levelId = obj["level_id"]?.jsonPrimitive?.intOrNull ?: 0,
            snapshotJson = snapStr,
            deployments = deployments,
            rallyTicks = rallyTicks,
            checkpointTick = obj["checkpoint_tick"]?.jsonPrimitive?.intOrNull ?: 0,
            startedEpochMs = obj["started_epoch_ms"]?.jsonPrimitive?.longOrNull ?: 0L,
        )
    }

    private fun parseBuildMenu(raw: String): List<BuildMenuItemUi> {
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyList()
        val arr = obj["items"]?.jsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val item = el.jsonObject
            BuildMenuItemUi(
                type = item["type"]?.jsonPrimitive?.content ?: return@mapNotNull null,
                typeId = item["type_id"]?.jsonPrimitive?.int ?: 0,
                category = item["category"]?.jsonPrimitive?.content ?: "other",
                width = item["w"]?.jsonPrimitive?.int ?: 1,
                height = item["h"]?.jsonPrimitive?.int ?: 1,
                used = item["used"]?.jsonPrimitive?.int ?: 0,
                limit = item["limit"]?.jsonPrimitive?.int ?: 0,
                overCap = item["over_cap"]?.jsonPrimitive?.booleanOrNull ?: false,
                cost = parseCost(item["cost"]?.jsonObject),
                buildTimeSec = item["build_time_sec"]?.jsonPrimitive?.int ?: 0,
                enabled = item["enabled"]?.jsonPrimitive?.booleanOrNull ?: false,
                disabledReason = item["disabled_reason"]?.jsonPrimitive?.content ?: "",
            )
        }
    }

    private fun parseActiveProject(obj: JsonObject): ActiveProjectUi = ActiveProjectUi(
        projectId = obj["project_id"]?.jsonPrimitive?.content ?: "",
        buildingId = obj["building_id"]?.jsonPrimitive?.content ?: "",
        buildingType = obj["building_type"]?.jsonPrimitive?.content ?: "",
        action = obj["action"]?.jsonPrimitive?.content ?: "upgrade",
        targetLevel = obj["target_level"]?.jsonPrimitive?.int ?: 1,
        displayRemainingSec = obj["display_remaining_sec"]?.jsonPrimitive?.int ?: 0,
        finishGold = obj["finish_gold"]?.jsonPrimitive?.int ?: 1,
        speedBp = obj["speed_bp"]?.jsonPrimitive?.int ?: 10000,
        desiredBuilders = obj["desired_builders"]?.jsonPrimitive?.int ?: 1,
        assignedBuilderIds = obj["assigned_builder_ids"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList(),
        paused = obj["paused"]?.jsonPrimitive?.booleanOrNull ?: false,
    )

    private fun parseQueue(raw: String): QueueUiState? {
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        if (!obj.containsKey("queue_capacity")) return null
        val builders = obj["builders"]?.jsonArray?.map { el ->
            val b = el.jsonObject
            val ap = b["assigned_project_id"]
            BuilderUi(
                id = b["id"]?.jsonPrimitive?.content ?: "",
                type = b["type"]?.jsonPrimitive?.content ?: "builder",
                assignedProjectId = if (ap == null || ap.toString() == "null") null else ap.jsonPrimitive.content,
            )
        } ?: emptyList()
        val idleIds = obj["idle_builder_ids"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()
        val active = obj["active_projects"]?.jsonArray?.map { parseActiveProject(it.jsonObject) } ?: emptyList()
        val waiting = obj["upgrade_queue"]?.jsonArray?.map { el ->
            val q = el.jsonObject
            val req = q["requires_project_id"]
            QueueEntryUi(
                queueId = q["queue_id"]?.jsonPrimitive?.content ?: "",
                buildingId = q["building_id"]?.jsonPrimitive?.content ?: "",
                buildingType = q["building_type"]?.jsonPrimitive?.content ?: "",
                action = q["action"]?.jsonPrimitive?.content ?: "upgrade",
                targetLevel = q["target_level"]?.jsonPrimitive?.int ?: 1,
                desiredBuilders = q["desired_builders"]?.jsonPrimitive?.int ?: 1,
                requiresProjectId = if (req == null || req.toString() == "null") null else req.jsonPrimitive.content,
                reservedCost = parseCost(q["reserved_cost"]?.jsonObject),
                workTotalSec = ((q["work_total_ms"]?.jsonPrimitive?.long ?: 0L) / 1000L).toInt(),
            )
        } ?: emptyList()
        return QueueUiState(
            waitingCount = obj["waiting_count"]?.jsonPrimitive?.int ?: 0,
            queueCapacity = obj["queue_capacity"]?.jsonPrimitive?.int ?: 1,
            buildersTotal = obj["builders_total"]?.jsonPrimitive?.int ?: 0,
            builders = builders,
            idleBuilderIds = idleIds,
            activeProjects = active,
            upgradeQueue = waiting,
        )
    }

    private fun parseBuildingInfo(raw: String): BuildingInfoUiState? {
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val found = obj["found"]?.jsonPrimitive?.booleanOrNull ?: false
        if (!found) return BuildingInfoUiState(found = false)
        val projEl = obj["active_project"]
        val activeProj = if (projEl != null && projEl.toString() != "null") {
            parseActiveProject(projEl.jsonObject)
        } else {
            null
        }
        val canAddBuilder = if (projEl != null && projEl.toString() != "null") {
            projEl.jsonObject["can_add_builder"]?.jsonPrimitive?.booleanOrNull ?: false
        } else {
            false
        }
        val assignedWorkers = obj["assigned_workers"]?.jsonArray?.map { el ->
            val w = el.jsonObject
            WorkerAssignedUi(
                id = w["id"]?.jsonPrimitive?.content ?: "",
                type = w["type"]?.jsonPrimitive?.content ?: "",
                level = w["level"]?.jsonPrimitive?.int ?: 1,
                upgradeRemainingMs = w["upgrade_remaining_ms"]?.jsonPrimitive?.long ?: 0L,
                canUpgrade = w["can_upgrade"]?.jsonPrimitive?.booleanOrNull ?: false,
                upgradeError = w["upgrade_error"]?.jsonPrimitive?.content ?: "",
                upgradeFood = w["upgrade_food"]?.jsonPrimitive?.long ?: 0L,
                upgradeTimeSec = w["upgrade_time_sec"]?.jsonPrimitive?.int ?: 0,
            )
        } ?: emptyList()
        val availableWorkers = obj["available_workers"]?.jsonArray?.map { el ->
            val w = el.jsonObject
            WorkerAvailableUi(
                id = w["id"]?.jsonPrimitive?.content ?: "",
                type = w["type"]?.jsonPrimitive?.content ?: "",
                level = w["level"]?.jsonPrimitive?.int ?: 1,
                assignedBuildingId = w["assigned_building_id"]?.jsonPrimitive?.content ?: "",
            )
        } ?: emptyList()
        return BuildingInfoUiState(
            found = true,
            id = obj["id"]?.jsonPrimitive?.content ?: "",
            type = obj["type"]?.jsonPrimitive?.content ?: "",
            typeId = obj["type_id"]?.jsonPrimitive?.int ?: 0,
            width = obj["w"]?.jsonPrimitive?.int ?: 1,
            height = obj["h"]?.jsonPrimitive?.int ?: 1,
            level = obj["level"]?.jsonPrimitive?.int ?: 0,
            gridX = obj["grid_x"]?.jsonPrimitive?.int ?: 0,
            gridY = obj["grid_y"]?.jsonPrimitive?.int ?: 0,
            state = obj["state"]?.jsonPrimitive?.content ?: "active",
            hp = obj["hp"]?.jsonPrimitive?.int ?: 0,
            maxHp = obj["max_hp"]?.jsonPrimitive?.int ?: 0,
            ratePerHour = (obj["rate_per_hour_milli"]?.jsonPrimitive?.long ?: 0L) / 1000L,
            canMove = obj["can_move"]?.jsonPrimitive?.booleanOrNull ?: false,
            canUpgrade = obj["can_upgrade"]?.jsonPrimitive?.booleanOrNull ?: false,
            upgradeError = obj["upgrade_error"]?.jsonPrimitive?.content ?: "",
            upgradeCost = parseCost(obj["upgrade_cost"]?.jsonObject),
            upgradeTimeSec = obj["upgrade_time_sec"]?.jsonPrimitive?.int ?: 0,
            canRebuild = obj["can_rebuild"]?.jsonPrimitive?.booleanOrNull ?: false,
            rebuildError = obj["rebuild_error"]?.jsonPrimitive?.content ?: "",
            rebuildCost = parseCost(obj["rebuild_cost"]?.jsonObject),
            rebuildTimeSec = obj["rebuild_time_sec"]?.jsonPrimitive?.int ?: 0,
            activeProject = activeProj,
            canAddBuilder = canAddBuilder,
            workerKind = obj["worker_kind"]?.jsonPrimitive?.content ?: "",
            workerSlots = obj["worker_slots"]?.jsonPrimitive?.int ?: 0,
            canHireWorker = obj["can_hire_worker"]?.jsonPrimitive?.booleanOrNull ?: false,
            hireCost = parseCost(obj["hire_cost"]?.jsonObject),
            assignedWorkers = assignedWorkers,
            availableWorkers = availableWorkers,
        )
    }

    private fun parseSettings(raw: String): SettingsUiState? {
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        if (!obj.containsKey("sfx_volume")) return null
        return SettingsUiState(
            sfxVolume = obj["sfx_volume"]?.jsonPrimitive?.int ?: 80,
            musicVolume = obj["music_volume"]?.jsonPrimitive?.int ?: 60,
            haptics = obj["haptics"]?.jsonPrimitive?.booleanOrNull ?: true,
            colorblind = obj["colorblind"]?.jsonPrimitive?.booleanOrNull ?: false,
            textScale = obj["text_scale"]?.jsonPrimitive?.int ?: 100,
            lanEnabled = obj["lan_enabled"]?.jsonPrimitive?.booleanOrNull ?: false,
            autoUpdateCheck = obj["auto_update_check"]?.jsonPrimitive?.booleanOrNull ?: true,
        )
    }

    private fun parseWelcomeBack(raw: String): WelcomeBackUiState? {
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val gained = obj["gained"]?.jsonObject
        val finished = obj["finished_buildings"]?.jsonArray?.size ?: 0
        return WelcomeBackUiState(
            dtRawSec = obj["dt_raw_sec"]?.jsonPrimitive?.long ?: 0L,
            showModal = obj["show_modal"]?.jsonPrimitive?.booleanOrNull ?: false,
            woodGained = gained?.get("wood")?.jsonPrimitive?.long ?: 0L,
            stoneGained = gained?.get("stone")?.jsonPrimitive?.long ?: 0L,
            foodGained = gained?.get("food")?.jsonPrimitive?.long ?: 0L,
            goldGained = gained?.get("gold")?.jsonPrimitive?.long ?: 0L,
            finishedCount = finished,
            workersUpgraded = obj["workers_upgraded"]?.jsonPrimitive?.int ?: 0,
            raidReady = obj["raid_ready"]?.jsonPrimitive?.booleanOrNull ?: false,
        )
    }

    companion object {
        const val RENDER_BUFFER_CAPACITY = 65536
        const val TICK_MS = 50L
        const val CHECKPOINT_INTERVAL_TICKS = 100
        const val PERIODIC_SAVE_MS = 30_000L
        const val DEBOUNCE_SAVE_MS = 2_000L
        const val MIN_SPLASH_HOLD_MS = 400L
    }
}
