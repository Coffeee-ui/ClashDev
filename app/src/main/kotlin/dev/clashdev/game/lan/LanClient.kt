package dev.clashdev.game.lan

import dev.clashdev.game.data.LanNetworkConfig
import java.io.Closeable
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets

sealed class LanClientOutcome {
    data class VisitConnected(
        val snapshotJson: String,
        val connection: VisitSocketSession,
    ) : LanClientOutcome()

    data class AttackSnapshotDownloaded(
        val snapshotJson: String,
    ) : LanClientOutcome()

    data class Rejected(val reason: String) : LanClientOutcome()

    data class Failed(val message: String) : LanClientOutcome()
}

class VisitSocketSession(
    private val socket: Socket,
) : Closeable {
    fun sendEmote(emoteId: Int) {
        synchronized(socket) {
            if (!socket.isClosed) {
                LanProtocol.writeControlJson(
                    socket.getOutputStream(),
                    LanProtocol.TYPE_EMOTE,
                    LanProtocol.encodeEmote(EmotePayload(emoteId)),
                )
            }
        }
    }

    override fun close() {
        try {
            socket.close()
        } catch (_: Throwable) {
        }
    }
}

/**
 * Attacker/visitor TCP LAN client enforcing SPEC §25.2 timeouts and frame caps.
 */
class LanClient {
    fun connectAndFetchSnapshot(
        host: String,
        port: Int,
        role: String,
        identity: LocalLanIdentity,
        config: LanNetworkConfig,
        activeSocketSink: (Socket?) -> Unit = {},
    ): LanClientOutcome {
        var socket: Socket? = null
        return try {
            val s = Socket()
            socket = s
            activeSocketSink(s)
            s.connect(InetSocketAddress(host, port), config.connectTimeoutMs)
            s.soTimeout = config.readTimeoutMs

            val output = s.getOutputStream()
            val input = s.getInputStream()

            val hello = HelloPayload(
                protoVer = LanProtocol.PROTO_VER,
                playerId = identity.playerId,
                chiefName = identity.chiefName,
                appVerCode = identity.appVerCode,
                engineVer = identity.engineVer,
                schemaVer = identity.schemaVer,
                cfgHash = identity.cfgHash,
                role = role,
            )
            LanProtocol.writeControlJson(output, LanProtocol.TYPE_HELLO, LanProtocol.encodeHello(hello))

            val ackFrame = LanProtocol.readFrame(input, LanProtocol.CONTROL_MAX_BYTES, config.snapshotMaxCompressedBytes)
            if (ackFrame.type == LanProtocol.TYPE_ERROR) {
                val err = LanProtocol.parseError(String(ackFrame.payload, StandardCharsets.UTF_8))
                return LanClientOutcome.Rejected(err.code)
            }
            if (ackFrame.type != LanProtocol.TYPE_HELLO_ACK) {
                return LanClientOutcome.Failed("Unexpected response frame")
            }
            val ack = LanProtocol.parseHelloAck(String(ackFrame.payload, StandardCharsets.UTF_8))
            if (!ack.accept) {
                return LanClientOutcome.Rejected(ack.reason ?: LanProtocol.REASON_DISABLED)
            }

            LanProtocol.writeControlJson(
                output,
                LanProtocol.TYPE_SNAPSHOT_REQ,
                LanProtocol.encodeSnapshotReq(SnapshotReqPayload(mode = role)),
            )
            val snapFrame = LanProtocol.readFrame(input, LanProtocol.CONTROL_MAX_BYTES, config.snapshotMaxCompressedBytes)
            if (snapFrame.type == LanProtocol.TYPE_ERROR) {
                val err = LanProtocol.parseError(String(snapFrame.payload, StandardCharsets.UTF_8))
                return LanClientOutcome.Rejected(err.code)
            }
            if (snapFrame.type != LanProtocol.TYPE_SNAPSHOT) {
                return LanClientOutcome.Failed("Expected SNAPSHOT frame")
            }
            val rawBytes = LanProtocol.gunzipBounded(snapFrame.payload, config.snapshotMaxRawBytes)
            val snapshotJson = String(rawBytes, StandardCharsets.UTF_8)

            if (role == "visit") {
                activeSocketSink(null)
                LanClientOutcome.VisitConnected(snapshotJson, VisitSocketSession(s))
            } else {
                activeSocketSink(null)
                try {
                    s.close()
                } catch (_: Throwable) {
                }
                LanClientOutcome.AttackSnapshotDownloaded(snapshotJson)
            }
        } catch (t: Throwable) {
            activeSocketSink(null)
            try {
                socket?.close()
            } catch (_: Throwable) {
            }
            LanClientOutcome.Failed(t.message ?: "Connection failed")
        }
    }

    fun sendBattleResult(
        host: String,
        port: Int,
        identity: LocalLanIdentity,
        payload: BattleResultPayload,
        config: LanNetworkConfig,
    ): ResultAckPayload? {
        val socket = Socket()
        return try {
            socket.connect(InetSocketAddress(host, port), config.connectTimeoutMs)
            socket.soTimeout = config.resultAckTimeoutMs
            val output = socket.getOutputStream()
            val input = socket.getInputStream()

            val hello = HelloPayload(
                protoVer = LanProtocol.PROTO_VER,
                playerId = identity.playerId,
                chiefName = identity.chiefName,
                appVerCode = identity.appVerCode,
                engineVer = identity.engineVer,
                schemaVer = identity.schemaVer,
                cfgHash = identity.cfgHash,
                role = "attack",
            )
            LanProtocol.writeControlJson(output, LanProtocol.TYPE_HELLO, LanProtocol.encodeHello(hello))
            val ackFrame = LanProtocol.readFrame(input, LanProtocol.CONTROL_MAX_BYTES, config.snapshotMaxCompressedBytes)
            if (ackFrame.type != LanProtocol.TYPE_HELLO_ACK) {
                return null
            }
            val ack = LanProtocol.parseHelloAck(String(ackFrame.payload, StandardCharsets.UTF_8))
            if (!ack.accept) {
                return null
            }

            LanProtocol.writeControlJson(
                output,
                LanProtocol.TYPE_BATTLE_RESULT,
                LanProtocol.encodeBattleResult(payload),
            )
            val resAckFrame = LanProtocol.readFrame(input, LanProtocol.CONTROL_MAX_BYTES, config.snapshotMaxCompressedBytes)
            if (resAckFrame.type != LanProtocol.TYPE_RESULT_ACK) {
                return null
            }
            LanProtocol.parseResultAck(String(resAckFrame.payload, StandardCharsets.UTF_8))
        } catch (_: Throwable) {
            null
        } finally {
            try {
                socket.close()
            } catch (_: Throwable) {
            }
        }
    }
}
