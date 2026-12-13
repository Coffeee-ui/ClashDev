package dev.clashdev.game.lan

import android.content.Context
import dev.clashdev.game.BuildConfig
import dev.clashdev.game.engine.EngineCommand
import dev.clashdev.game.engine.EngineHost
import dev.clashdev.game.engine.LanMetaUiState
import dev.clashdev.game.util.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Socket

data class LanVisitUiState(
    val villageName: String,
    val chiefName: String,
    val crestId: String,
    val thLevel: Int,
    val bds: Int,
    val incomingEmoteToast: String? = null,
)

enum class LanNoticeKind {
    VERSION_MISMATCH,
    SHIELDED,
    COOLDOWN,
    BUSY,
    DISABLED,
    SNAPSHOT_INVALID,
    NO_TROOPS,
    CONNECTION_FAILED,
    PERMISSION_DENIED,
}

/**
 * Coordinates LAN discovery, TCP host/client transfers, MulticastLock, and Visit/Attack sessions (SPEC §25).
 */
class LanService(
    context: Context,
    private val engineHost: EngineHost,
    private val clock: Clock,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val discovery = LanDiscovery(context)
    private val client = LanClient()
    private val server = LanServer(
        clock = clock,
        networkConfigProvider = { engineHost.lanConfig.value },
        identityProvider = { currentIdentity(engineHost.lanMeta.value) },
        buildSnapshotGzip = {
            runBlocking {
                val timeoutMs = engineHost.lanConfig.value.connectTimeoutMs.toLong().coerceAtLeast(1_000L)
                withTimeoutOrNull(timeoutMs) { engineHost.buildSnapshotBytes() } ?: ByteArray(0)
            }
        },
        verifyLanResult = { snapJson, resultJson ->
            runBlocking {
                val timeoutMs = engineHost.lanConfig.value.connectTimeoutMs.toLong().coerceAtLeast(1_000L)
                withTimeoutOrNull(timeoutMs) {
                    engineHost.verifyIncomingLanResult(snapJson, resultJson)
                } ?: false
            }
        },
        onApplyDefenderShield = { battleId, shieldUntilEpochMs ->
            scope.launch {
                engineHost.execute(
                    EngineCommand.LanResultApplied(
                        accepted = true,
                        battleId = battleId,
                        shieldUntilEpochMs = shieldUntilEpochMs,
                        role = "defender",
                    ),
                )
            }
        },
        onIncomingEmote = { chiefName, emoteId ->
            val emoteList = engineHost.emotes.value
            val msg = emoteList.getOrNull(emoteId) ?: return@LanServer
            showIncomingToast("$chiefName: $msg")
        },
    )

    val peers: StateFlow<List<LanPeer>> = discovery.peers

    private val _connectingVillage = MutableStateFlow<String?>(null)
    val connectingVillage: StateFlow<String?> = _connectingVillage.asStateFlow()

    private val _visitState = MutableStateFlow<LanVisitUiState?>(null)
    val visitState: StateFlow<LanVisitUiState?> = _visitState.asStateFlow()

    private val _notice = MutableStateFlow<LanNoticeKind?>(null)
    val notice: StateFlow<LanNoticeKind?> = _notice.asStateFlow()

    private val _permissionDenied = MutableStateFlow(false)
    val permissionDenied: StateFlow<Boolean> = _permissionDenied.asStateFlow()

    private val _incomingEmoteToast = MutableStateFlow<String?>(null)
    val incomingEmoteToast: StateFlow<String?> = _incomingEmoteToast.asStateFlow()

    private var drawerOpen: Boolean = false
    private var isForeground: Boolean = true
    private var visitSession: VisitSocketSession? = null
    private var connectJob: Job? = null
    private var pendingConnectSocket: Socket? = null
    private var toastClearJob: Job? = null

    init {
        engineHost.setLanBattleCompletionHandler { info ->
            scope.launch {
                submitLanBattleResult(info)
            }
        }
        scope.launch {
            engineHost.lanMeta.collect { meta ->
                syncLanRuntime(meta)
            }
        }
    }

    fun needsLocalNetworkPermission(): Boolean = discovery.hasLocalNetworkPermission().not()

    fun clearNotice() {
        _notice.value = null
    }

    fun onPermissionResult(granted: Boolean) {
        if (granted) {
            _permissionDenied.value = false
            syncLanRuntime(engineHost.lanMeta.value)
        } else {
            _permissionDenied.value = true
            _notice.value = LanNoticeKind.PERMISSION_DENIED
            scope.launch {
                engineHost.execute(EngineCommand.SetSetting("lan_enabled", false))
            }
        }
    }

    fun setLanEnabled(enabled: Boolean) {
        scope.launch {
            engineHost.execute(EngineCommand.SetSetting("lan_enabled", enabled))
            if (!enabled) {
                _permissionDenied.value = false
            }
        }
    }

    fun onDrawerVisibilityChanged(open: Boolean) {
        drawerOpen = open
        val meta = engineHost.lanMeta.value
        val holdLock = open && isForeground && meta.lanEnabled && discovery.hasLocalNetworkPermission()
        discovery.setMulticastLockHeld(holdLock)
    }

    fun onForegroundChanged(foreground: Boolean) {
        isForeground = foreground
        if (!foreground) {
            cancelConnect()
            if (_visitState.value != null) {
                leaveVisit()
            }
            discovery.setMulticastLockHeld(false)
        } else if (drawerOpen) {
            val meta = engineHost.lanMeta.value
            if (meta.lanEnabled && discovery.hasLocalNetworkPermission()) {
                discovery.setMulticastLockHeld(true)
            }
        }
        syncLanRuntime(engineHost.lanMeta.value)
    }

    fun visitPeer(host: String, port: Int, labelVillage: String) {
        startConnect(host, port, role = "visit", labelVillage = labelVillage)
    }

    fun attackPeer(host: String, port: Int, labelVillage: String) {
        startConnect(host, port, role = "attack", labelVillage = labelVillage)
    }

    fun cancelConnect() {
        connectJob?.cancel()
        connectJob = null
        try {
            pendingConnectSocket?.close()
        } catch (_: Throwable) {
        }
        pendingConnectSocket = null
        _connectingVillage.value = null
    }

    fun sendEmote(emoteIndex: Int) {
        val session = visitSession ?: return
        scope.launch {
            try {
                session.sendEmote(emoteIndex)
            } catch (_: Throwable) {
            }
        }
    }

    fun leaveVisit() {
        try {
            visitSession?.close()
        } catch (_: Throwable) {
        }
        visitSession = null
        toastClearJob?.cancel()
        _visitState.value = null
        engineHost.exitVisitSession()
    }

    private fun startConnect(host: String, port: Int, role: String, labelVillage: String) {
        cancelConnect()
        _connectingVillage.value = labelVillage
        connectJob = scope.launch {
            val outcome = client.connectAndFetchSnapshot(
                host = host,
                port = port,
                role = role,
                identity = currentIdentity(engineHost.lanMeta.value),
                config = engineHost.lanConfig.value,
                activeSocketSink = { pendingConnectSocket = it },
            )
            _connectingVillage.value = null
            when (outcome) {
                is LanClientOutcome.Rejected -> {
                    _notice.value = mapRejectReason(outcome.reason)
                }

                is LanClientOutcome.Failed -> {
                    _notice.value = LanNoticeKind.CONNECTION_FAILED
                }

                is LanClientOutcome.VisitConnected -> {
                    val loaded = engineHost.prepareVisitSnapshot(outcome.snapshotJson)
                    if (loaded == null) {
                        outcome.connection.close()
                        _notice.value = LanNoticeKind.SNAPSHOT_INVALID
                    } else {
                        visitSession?.close()
                        visitSession = outcome.connection
                        _visitState.value = LanVisitUiState(
                            villageName = loaded.villageName,
                            chiefName = loaded.chiefName,
                            crestId = loaded.crestId,
                            thLevel = loaded.thLevel,
                            bds = loaded.bds,
                        )
                    }
                }

                is LanClientOutcome.AttackSnapshotDownloaded -> {
                    val res = engineHost.startLanAttack(
                        snapshotJson = outcome.snapshotJson,
                        peerHost = host,
                        peerPort = port,
                        peerVillageName = labelVillage,
                    )
                    if (!res.ok) {
                        _notice.value = when (res.code) {
                            "ERR_COOLDOWN" -> LanNoticeKind.COOLDOWN
                            "ERR_SNAPSHOT_INVALID" -> LanNoticeKind.SNAPSHOT_INVALID
                            else -> LanNoticeKind.NO_TROOPS
                        }
                    }
                }
            }
        }
    }

    private suspend fun submitLanBattleResult(info: EngineHost.LanBattleCompletionInfo) {
        val ack = if (!info.peerHost.isNullOrEmpty() && info.peerPort > 0) {
            withContext(Dispatchers.IO) {
                client.sendBattleResult(
                    host = info.peerHost,
                    port = info.peerPort,
                    identity = currentIdentity(engineHost.lanMeta.value),
                    payload = BattleResultPayload(
                        battleId = info.battleId,
                        attackerId = info.attackerId,
                        defenderId = info.defenderId,
                        seed = info.seed,
                        endTick = info.endTick,
                        stars = info.stars,
                        destructionPct = info.destructionPct,
                        deployments = info.deployments.map {
                            LanDeploymentDto(it.tick, it.typeId, it.level, it.xMt, it.yMt)
                        },
                        rallyTicks = info.rallyTicks,
                        resultHash = info.resultHash,
                    ),
                    config = engineHost.lanConfig.value,
                )
            }
        } else {
            null
        }
        val accepted = ack?.accepted == true
        val shieldUntil = ack?.shieldUntilEpochMs ?: 0L
        engineHost.applyLanResultAck(
            battleId = info.battleId,
            defenderId = info.defenderId,
            stars = info.stars,
            accepted = accepted,
            shieldUntilEpochMs = shieldUntil,
        )
    }

    private fun syncLanRuntime(meta: LanMetaUiState) {
        if (!isForeground || !meta.lanEnabled || meta.playerId.isEmpty()) {
            discovery.stopAll()
            server.stop()
            return
        }
        if (!discovery.hasLocalNetworkPermission()) {
            discovery.stopAll()
            server.stop()
            return
        }
        val port = server.start()
        discovery.registerService(
            port = port,
            playerId = meta.playerId,
            chiefName = meta.chiefName,
            villageName = meta.villageName,
            crestId = meta.crestId,
            thLevel = meta.thLevel,
            bdsScore = meta.bdsScore,
            shieldUntilEpochMs = meta.shieldUntilEpochMs,
            protoVer = meta.protoVer,
            engineVer = meta.engineVer,
            cfgHash8 = meta.cfgHash8,
        )
        discovery.startDiscovery(meta.playerId)
        discovery.setMulticastLockHeld(drawerOpen)
    }

    private fun showIncomingToast(message: String) {
        _incomingEmoteToast.value = message
        val cur = _visitState.value
        if (cur != null) {
            _visitState.value = cur.copy(incomingEmoteToast = message)
        }
        toastClearJob?.cancel()
        toastClearJob = scope.launch {
            delay(3000L)
            _incomingEmoteToast.value = null
            _visitState.value = _visitState.value?.copy(incomingEmoteToast = null)
        }
    }

    private fun mapRejectReason(reason: String): LanNoticeKind = when (reason) {
        LanProtocol.REASON_VERSION -> LanNoticeKind.VERSION_MISMATCH
        LanProtocol.REASON_SHIELD -> LanNoticeKind.SHIELDED
        LanProtocol.REASON_COOLDOWN -> LanNoticeKind.COOLDOWN
        LanProtocol.REASON_BUSY -> LanNoticeKind.BUSY
        LanProtocol.REASON_DISABLED -> LanNoticeKind.DISABLED
        else -> LanNoticeKind.CONNECTION_FAILED
    }

    private fun currentIdentity(meta: LanMetaUiState): LocalLanIdentity = LocalLanIdentity(
        playerId = meta.playerId,
        chiefName = meta.chiefName,
        villageName = meta.villageName,
        crestId = meta.crestId,
        appVerCode = BuildConfig.VERSION_CODE,
        engineVer = meta.engineVer,
        schemaVer = meta.schemaVer,
        cfgHash = meta.cfgHash,
        lanEnabled = meta.lanEnabled,
        shieldUntilEpochMs = meta.shieldUntilEpochMs,
    )
}
