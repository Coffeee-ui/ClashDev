package dev.clashdev.game.engine

import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import dev.clashdev.game.data.AtomicSaveRepository
import dev.clashdev.game.data.ConfigRepository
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference

sealed interface BootState {
    data class Loading(val progress: Float, val stepKey: String) : BootState
    data class SaveCorrupt(val canRestoreBackup: Boolean) : BootState
    data object NeedsRegistration : BootState
    data object Ready : BootState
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
) {
    private val simThread = HandlerThread("ClashDevSim").apply { start() }
    private val simHandler = Handler(simThread.looper)

    private var nativeHandle: Long = 0L
    private var maxOfflineSec: Long = OfflineDeltaCalculator.DEFAULT_MAX_PROCESS_SEC
    private var lastPauseClockMeta: SaveClockMeta? = null
    private var isForeground: Boolean = true
    private var isEngineReady: Boolean = false
    private var selectedBuildingId: String? = null
    private var tickLoopRunning: Boolean = false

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

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!tickLoopRunning) return
            if (isForeground && isEngineReady && session.mode == GameSessionMode.BASE && nativeHandle != 0L) {
                NativeEngine.advance(nativeHandle, TICK_MS)
                refreshHudAndQueue()
                refreshSelectedBuildingIfAny()
                captureRenderSnapshot()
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

    fun boot() {
        simHandler.post {
            val startMs = SystemClock.elapsedRealtime()
            _bootState.value = BootState.Loading(0.15f, "config")
            val loaded = configRepo.load()
            maxOfflineSec = loaded.offlineMaxProcessSec
            _terrain.value = loaded.terrain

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

    suspend fun execute(cmd: EngineCommand): EngineResult {
        val deferred = CompletableDeferred<EngineResult>()
        simHandler.post {
            if (nativeHandle == 0L) {
                deferred.complete(EngineResult(false, "ERR_INTERNAL"))
                return@post
            }
            val rawReply = NativeEngine.execute(nativeHandle, cmd.toJsonString())
            val obj = runCatching { Json.parseToJsonElement(rawReply).jsonObject }.getOrNull()
            val ok = obj?.get("ok")?.jsonPrimitive?.boolean ?: false
            val code = obj?.get("code")?.jsonPrimitive?.content ?: "ERR_INTERNAL"
            val data = obj?.get("data")?.toString() ?: "{}"
            val res = EngineResult(ok, code, data)

            if (ok) {
                if (cmd is EngineCommand.NewGame) {
                    isEngineReady = true
                    _bootState.value = BootState.Ready
                    startLoops()
                }
                refreshAllStates()
                scheduleDebouncedSave()
            } else {
                _lastErrorCode.value = code
            }
            deferred.complete(res)
        }
        return deferred.await()
    }

    suspend fun queryBuildingAtTile(tileX: Int, tileY: Int): BuildingInfoUiState? {
        val deferred = CompletableDeferred<BuildingInfoUiState?>()
        simHandler.post {
            if (nativeHandle == 0L || !isEngineReady) {
                deferred.complete(null)
                return@post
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
        return deferred.await()
    }

    suspend fun queryBuildingById(buildingId: String): BuildingInfoUiState? {
        val deferred = CompletableDeferred<BuildingInfoUiState?>()
        simHandler.post {
            if (nativeHandle == 0L || !isEngineReady) {
                deferred.complete(null)
                return@post
            }
            val args = buildJsonObject { put("id", buildingId) }.toString()
            val info = parseBuildingInfo(NativeEngine.query(nativeHandle, "building_info", args))
            selectedBuildingId = if (info?.found == true) info.id else null
            _selectedBuilding.value = if (info?.found == true) info else null
            deferred.complete(_selectedBuilding.value)
        }
        return deferred.await()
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
    ): PlacementCheckUi {
        val deferred = CompletableDeferred<PlacementCheckUi>()
        simHandler.post {
            if (nativeHandle == 0L || !isEngineReady) {
                deferred.complete(PlacementCheckUi(false, "ERR_INTERNAL"))
                return@post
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
        return deferred.await()
    }

    fun dismissWelcomeBack() {
        _welcomeBack.value = null
    }

    fun clearError() {
        _lastErrorCode.value = null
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
                lastPauseClockMeta = SaveClockMeta(
                    lastSavedEpochMs = clock.wallMs(),
                    lastElapsedRealtimeMs = clock.elapsedRealtimeMs(),
                    bootCount = clock.bootCount(),
                )
                saveNowInternal()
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
        refreshBuildMenu()
        refreshSettings()
        refreshSelectedBuildingIfAny()
        captureRenderSnapshot()
    }

    private fun refreshHudAndQueue() {
        if (nativeHandle == 0L) return
        parseHud(NativeEngine.query(nativeHandle, "hud", "{}"))?.let { _hud.value = it }
        parseQueue(NativeEngine.query(nativeHandle, "queue", "{}"))?.let { _queue.value = it }
    }

    private fun refreshBuildMenu() {
        if (nativeHandle == 0L) return
        _buildMenu.value = parseBuildMenu(NativeEngine.query(nativeHandle, "build_menu", "{}"))
    }

    private fun refreshSettings() {
        if (nativeHandle == 0L) return
        parseSettings(NativeEngine.query(nativeHandle, "settings", "{}"))?.let { _settings.value = it }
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
        const val PERIODIC_SAVE_MS = 30_000L
        const val DEBOUNCE_SAVE_MS = 2_000L
        const val MIN_SPLASH_HOLD_MS = 400L
    }
}
