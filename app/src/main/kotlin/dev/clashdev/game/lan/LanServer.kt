package dev.clashdev.game.lan

import dev.clashdev.game.data.LanNetworkConfig
import dev.clashdev.game.util.Clock
import java.io.EOFException
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class LocalLanIdentity(
    val playerId: String,
    val chiefName: String,
    val villageName: String,
    val crestId: String,
    val appVerCode: Int,
    val engineVer: Int,
    val schemaVer: Int,
    val cfgHash: String,
    val lanEnabled: Boolean,
    val shieldUntilEpochMs: Long,
)

/**
 * Defender-side TCP LAN host (`ServerSocket(0)`) serving up to 2 concurrent peers (SPEC §25.2, §25.4, §25.6).
 */
class LanServer(
    private val clock: Clock,
    private val networkConfigProvider: () -> LanNetworkConfig,
    private val identityProvider: () -> LocalLanIdentity,
    private val buildSnapshotGzip: () -> ByteArray,
    private val verifyLanResult: (snapshotJson: String, resultJson: String) -> Boolean,
    private val onApplyDefenderShield: (battleId: String, shieldUntilEpochMs: Long) -> Unit,
    private val onIncomingEmote: (chiefName: String, emoteId: Int) -> Unit,
    private val maxVisitIdleTimeouts: Int = DEFAULT_MAX_VISIT_IDLE_TIMEOUTS,
) {
    private data class IssuedSnapshot(
        val rawJson: String,
        val issuedAtMs: Long,
    )

    private val running = AtomicBoolean(false)
    private val activePeers = AtomicInteger(0)
    private var serverSocket: ServerSocket? = null
    private var acceptExecutor: ExecutorService? = null
    private var peerExecutor: ExecutorService? = null
    private val issuedSnapshotsByAttacker = ConcurrentHashMap<String, IssuedSnapshot>()

    @Volatile
    var boundPort: Int = 0
        private set

    internal fun activePeerCount(): Int = activePeers.get()

    internal fun issuedSnapshotCount(): Int = issuedSnapshotsByAttacker.size

    internal fun evictExpiredIssuedSnapshots(nowMs: Long = clock.wallMs()) {
        val it = issuedSnapshotsByAttacker.entries.iterator()
        while (it.hasNext()) {
            val entry = it.next()
            if (nowMs - entry.value.issuedAtMs > SNAPSHOT_TTL_MS) {
                it.remove()
            }
        }
    }

    internal fun recordIssuedSnapshot(attackerId: String, rawSnap: String, nowMs: Long = clock.wallMs()) {
        evictExpiredIssuedSnapshots(nowMs)
        if (!issuedSnapshotsByAttacker.containsKey(attackerId) &&
            issuedSnapshotsByAttacker.size >= MAX_ISSUED_SNAPSHOTS
        ) {
            val oldest = issuedSnapshotsByAttacker.entries.minByOrNull { it.value.issuedAtMs }
            if (oldest != null) {
                issuedSnapshotsByAttacker.remove(oldest.key, oldest.value)
            }
        }
        issuedSnapshotsByAttacker[attackerId] = IssuedSnapshot(rawSnap, nowMs)
    }

    internal fun consumeIssuedSnapshot(attackerId: String, nowMs: Long = clock.wallMs()): String? {
        evictExpiredIssuedSnapshots(nowMs)
        val entry = issuedSnapshotsByAttacker.remove(attackerId) ?: return null
        return if (nowMs - entry.issuedAtMs <= SNAPSHOT_TTL_MS) entry.rawJson else null
    }

    fun start(): Int {
        if (running.get() && boundPort > 0) {
            return boundPort
        }
        stop()
        val ss = ServerSocket(0)
        serverSocket = ss
        boundPort = ss.localPort
        running.set(true)
        acceptExecutor = Executors.newSingleThreadExecutor()
        peerExecutor = Executors.newFixedThreadPool(MAX_CONCURRENT_PEERS + 2)
        acceptExecutor?.execute {
            while (running.get() && !ss.isClosed) {
                val client = try {
                    ss.accept()
                } catch (_: Throwable) {
                    break
                }
                peerExecutor?.execute { handlePeerSocket(client) }
            }
        }
        return boundPort
    }

    fun stop() {
        running.set(false)
        boundPort = 0
        try {
            serverSocket?.close()
        } catch (_: Throwable) {
        }
        serverSocket = null
        acceptExecutor?.shutdownNow()
        peerExecutor?.shutdownNow()
        acceptExecutor = null
        peerExecutor = null
    }

    private fun handlePeerSocket(socket: Socket) {
        val cfg = networkConfigProvider()
        val slot = activePeers.incrementAndGet()
        try {
            socket.soTimeout = cfg.readTimeoutMs
            val input = socket.getInputStream()
            val output = socket.getOutputStream()

            if (slot > MAX_CONCURRENT_PEERS) {
                try {
                    LanProtocol.readFrame(input, LanProtocol.CONTROL_MAX_BYTES, cfg.snapshotMaxCompressedBytes)
                } catch (_: Throwable) {
                }
                LanProtocol.writeControlJson(
                    output,
                    LanProtocol.TYPE_HELLO_ACK,
                    LanProtocol.encodeHelloAck(HelloAckPayload(accept = false, reason = LanProtocol.REASON_BUSY)),
                )
                return
            }

            val helloFrame = LanProtocol.readFrame(
                input,
                LanProtocol.CONTROL_MAX_BYTES,
                cfg.snapshotMaxCompressedBytes,
            )
            if (helloFrame.type != LanProtocol.TYPE_HELLO) {
                sendError(output, "ERR_PROTOCOL", "Expected HELLO frame")
                return
            }
            val hello = LanProtocol.parseHello(String(helloFrame.payload, StandardCharsets.UTF_8))
            val id = identityProvider()
            if (!id.lanEnabled) {
                LanProtocol.writeControlJson(
                    output,
                    LanProtocol.TYPE_HELLO_ACK,
                    LanProtocol.encodeHelloAck(HelloAckPayload(accept = false, reason = LanProtocol.REASON_DISABLED)),
                )
                return
            }

            val compat = LanProtocol.checkHelloCompatibility(hello, id.schemaVer, id.engineVer, id.cfgHash)
            if (!compat.accept) {
                LanProtocol.writeControlJson(
                    output,
                    LanProtocol.TYPE_HELLO_ACK,
                    LanProtocol.encodeHelloAck(compat),
                )
                return
            }

            val nowMs = clock.wallMs()
            evictExpiredIssuedSnapshots(nowMs)
            val hasIssuedSnapshot = issuedSnapshotsByAttacker.containsKey(hello.playerId)
            val shielded = id.shieldUntilEpochMs > nowMs
            if (hello.role == "attack" && shielded && !hasIssuedSnapshot) {
                LanProtocol.writeControlJson(
                    output,
                    LanProtocol.TYPE_HELLO_ACK,
                    LanProtocol.encodeHelloAck(HelloAckPayload(accept = false, reason = LanProtocol.REASON_SHIELD)),
                )
                return
            }

            LanProtocol.writeControlJson(
                output,
                LanProtocol.TYPE_HELLO_ACK,
                LanProtocol.encodeHelloAck(HelloAckPayload(accept = true, reason = null)),
            )

            var consecutiveTimeouts = 0
            while (running.get() && !socket.isClosed) {
                val frame = try {
                    LanProtocol.readFrame(input, LanProtocol.CONTROL_MAX_BYTES, cfg.snapshotMaxCompressedBytes).also {
                        consecutiveTimeouts = 0
                    }
                } catch (timeout: SocketTimeoutException) {
                    if (hello.role == "visit" && ++consecutiveTimeouts < maxVisitIdleTimeouts) {
                        continue
                    } else {
                        throw timeout
                    }
                } catch (_: EOFException) {
                    break
                }

                when (frame.type) {
                    LanProtocol.TYPE_SNAPSHOT_REQ -> {
                        val req = LanProtocol.parseSnapshotReq(String(frame.payload, StandardCharsets.UTF_8))
                        if (req.mode == "attack" && identityProvider().shieldUntilEpochMs > clock.wallMs()) {
                            sendError(output, LanProtocol.REASON_SHIELD, "Defender shield active")
                            break
                        }
                        val gz = buildSnapshotGzip()
                        if (gz.isEmpty() || gz.size > cfg.snapshotMaxCompressedBytes) {
                            sendError(output, "ERR_SNAPSHOT_TOO_LARGE", "Snapshot exceeds limit")
                            break
                        }
                        if (req.mode == "attack") {
                            val rawSnap = String(
                                LanProtocol.gunzipBounded(gz, cfg.snapshotMaxRawBytes),
                                StandardCharsets.UTF_8,
                            )
                            recordIssuedSnapshot(hello.playerId, rawSnap, clock.wallMs())
                        }
                        LanProtocol.writeFrame(
                            output,
                            LanProtocol.TYPE_SNAPSHOT,
                            gz,
                            LanProtocol.CONTROL_MAX_BYTES,
                            cfg.snapshotMaxCompressedBytes,
                        )
                        if (req.mode == "attack") {
                            break
                        }
                    }

                    LanProtocol.TYPE_EMOTE -> {
                        if (hello.role != "visit") {
                            sendError(output, "ERR_PROTOCOL", "Emotes allowed only in visit mode")
                            break
                        }
                        val emote = LanProtocol.parseEmote(String(frame.payload, StandardCharsets.UTF_8))
                        onIncomingEmote(hello.chiefName, emote.id)
                    }

                    LanProtocol.TYPE_BATTLE_RESULT -> {
                        if (hello.role != "attack") {
                            sendError(output, "ERR_PROTOCOL", "Battle result requires attack role")
                            break
                        }
                        val rawResult = String(frame.payload, StandardCharsets.UTF_8)
                        val result = LanProtocol.parseBattleResult(rawResult)
                        val snapJson = consumeIssuedSnapshot(hello.playerId, clock.wallMs())
                        val valid = snapJson != null &&
                            result.attackerId == hello.playerId &&
                            result.defenderId == id.playerId &&
                            verifyLanResult(snapJson, rawResult)

                        val shieldUntil = if (valid && result.stars >= 1) {
                            clock.wallMs() + cfg.shieldSec * 1000L
                        } else {
                            0L
                        }
                        if (valid && shieldUntil > 0L) {
                            onApplyDefenderShield(result.battleId, shieldUntil)
                        }
                        LanProtocol.writeControlJson(
                            output,
                            LanProtocol.TYPE_RESULT_ACK,
                            LanProtocol.encodeResultAck(ResultAckPayload(accepted = valid, shieldUntilEpochMs = shieldUntil)),
                        )
                        break
                    }

                    else -> {
                        sendError(output, "ERR_PROTOCOL", "Unsupported frame type ${frame.type}")
                        break
                    }
                }
            }
        } catch (ex: LanFrameException) {
            try {
                sendError(socket.getOutputStream(), ex.code, ex.message)
            } catch (_: Throwable) {
            }
        } catch (_: Throwable) {
        } finally {
            activePeers.decrementAndGet()
            try {
                socket.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun sendError(output: java.io.OutputStream, code: String, message: String) {
        LanProtocol.writeControlJson(
            output,
            LanProtocol.TYPE_ERROR,
            LanProtocol.encodeError(ErrorPayload(code, message)),
        )
    }

    companion object {
        const val MAX_CONCURRENT_PEERS = 2
        const val MAX_ISSUED_SNAPSHOTS = 32
        const val SNAPSHOT_TTL_MS = 10L * 60L * 1000L
        const val DEFAULT_MAX_VISIT_IDLE_TIMEOUTS = 60
    }
}
