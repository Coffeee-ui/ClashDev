package dev.clashdev.game.lan

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

class LanFrameException(
    val code: String,
    override val message: String,
) : Exception(message)

data class LanFrame(
    val type: Byte,
    val payload: ByteArray,
)

data class HelloPayload(
    val protoVer: Int,
    val playerId: String,
    val chiefName: String,
    val appVerCode: Int,
    val engineVer: Int,
    val schemaVer: Int,
    val cfgHash: String,
    val role: String,
)

data class HelloAckPayload(
    val accept: Boolean,
    val reason: String? = null,
)

data class SnapshotReqPayload(
    val mode: String,
)

data class EmotePayload(
    val id: Int,
)

data class LanDeploymentDto(
    val tick: Int,
    val typeId: Int,
    val level: Int,
    val xMt: Int,
    val yMt: Int,
)

data class BattleResultPayload(
    val battleId: String,
    val attackerId: String,
    val defenderId: String,
    val seed: String,
    val endTick: Int,
    val stars: Int,
    val destructionPct: Int,
    val deployments: List<LanDeploymentDto>,
    val rallyTicks: List<Int>,
    val resultHash: String,
)

data class ResultAckPayload(
    val accepted: Boolean,
    val shieldUntilEpochMs: Long,
)

data class ErrorPayload(
    val code: String,
    val message: String,
)

/**
 * Pure framing, bounded GZIP decompression, and JSON DTO codec for LAN multiplayer (SPEC §25.2).
 */
object LanProtocol {
    const val PROTO_VER: Int = 1
    const val CONTROL_MAX_BYTES: Int = 4096
    const val DEFAULT_SNAPSHOT_MAX_COMPRESSED_BYTES: Int = 15360
    const val DEFAULT_SNAPSHOT_MAX_RAW_BYTES: Int = 65536

    const val TYPE_HELLO: Byte = 0x01
    const val TYPE_HELLO_ACK: Byte = 0x02
    const val TYPE_SNAPSHOT_REQ: Byte = 0x10
    const val TYPE_SNAPSHOT: Byte = 0x11
    const val TYPE_EMOTE: Byte = 0x20
    const val TYPE_BATTLE_RESULT: Byte = 0x30
    const val TYPE_RESULT_ACK: Byte = 0x31
    const val TYPE_ERROR: Byte = 0x7F

    const val REASON_VERSION = "VERSION"
    const val REASON_SHIELD = "SHIELD"
    const val REASON_COOLDOWN = "COOLDOWN"
    const val REASON_BUSY = "BUSY"
    const val REASON_DISABLED = "DISABLED"

    private val strictJson = Json { ignoreUnknownKeys = true }

    fun encodeFrame(
        type: Byte,
        payload: ByteArray,
        maxControlBytes: Int = CONTROL_MAX_BYTES,
        maxSnapshotCompressedBytes: Int = DEFAULT_SNAPSHOT_MAX_COMPRESSED_BYTES,
    ): ByteArray {
        val frameLength = 1 + payload.size
        if (type == TYPE_SNAPSHOT) {
            if (payload.size > maxSnapshotCompressedBytes) {
                throw LanFrameException(
                    "ERR_SNAPSHOT_TOO_LARGE",
                    "Compressed snapshot ${payload.size} B exceeds $maxSnapshotCompressedBytes B",
                )
            }
        } else if (frameLength > maxControlBytes) {
            throw LanFrameException(
                "ERR_FRAME_TOO_LARGE",
                "Control frame $frameLength B exceeds $maxControlBytes B",
            )
        }
        val buf = ByteBuffer.allocate(4 + frameLength).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(frameLength)
        buf.put(type)
        buf.put(payload)
        return buf.array()
    }

    fun writeFrame(
        out: OutputStream,
        type: Byte,
        payload: ByteArray,
        maxControlBytes: Int = CONTROL_MAX_BYTES,
        maxSnapshotCompressedBytes: Int = DEFAULT_SNAPSHOT_MAX_COMPRESSED_BYTES,
    ) {
        val bytes = encodeFrame(type, payload, maxControlBytes, maxSnapshotCompressedBytes)
        out.write(bytes)
        out.flush()
    }

    fun writeControlJson(
        out: OutputStream,
        type: Byte,
        json: String,
        maxControlBytes: Int = CONTROL_MAX_BYTES,
    ) {
        writeFrame(out, type, json.toByteArray(StandardCharsets.UTF_8), maxControlBytes)
    }

    fun readFrame(
        input: InputStream,
        maxControlBytes: Int = CONTROL_MAX_BYTES,
        maxSnapshotCompressedBytes: Int = DEFAULT_SNAPSHOT_MAX_COMPRESSED_BYTES,
    ): LanFrame {
        val header = readExact(input, 5)
        val n = ByteBuffer.wrap(header, 0, 4).order(ByteOrder.BIG_ENDIAN).int
        val type = header[4]
        if (n < 1) {
            throw LanFrameException("ERR_FRAME_INVALID", "Frame length N=$n must be >= 1")
        }
        val payloadLen = n - 1
        if (type == TYPE_SNAPSHOT) {
            if (payloadLen > maxSnapshotCompressedBytes) {
                throw LanFrameException(
                    "ERR_SNAPSHOT_TOO_LARGE",
                    "Snapshot compressed payload $payloadLen B exceeds $maxSnapshotCompressedBytes B",
                )
            }
        } else {
            if (n > maxControlBytes) {
                throw LanFrameException(
                    "ERR_FRAME_TOO_LARGE",
                    "Control frame N=$n exceeds $maxControlBytes B",
                )
            }
        }
        val payload = readExact(input, payloadLen)
        return LanFrame(type, payload)
    }

    fun gzipCompress(raw: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream(raw.size)
        GZIPOutputStream(baos).use { gzip ->
            gzip.write(raw)
        }
        return baos.toByteArray()
    }

    fun gunzipBounded(
        compressed: ByteArray,
        maxRawBytes: Int = DEFAULT_SNAPSHOT_MAX_RAW_BYTES,
    ): ByteArray {
        if (compressed.isEmpty()) {
            throw LanFrameException("ERR_SNAPSHOT_INVALID", "Empty compressed snapshot")
        }
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        GZIPInputStream(ByteArrayInputStream(compressed)).use { gzip ->
            while (true) {
                val allowed = (maxRawBytes + 1) - total
                if (allowed <= 0) {
                    throw LanFrameException(
                        "ERR_SNAPSHOT_TOO_LARGE",
                        "Decompressed snapshot exceeds $maxRawBytes B",
                    )
                }
                val read = gzip.read(buf, 0, minOf(buf.size, allowed))
                if (read < 0) break
                total += read
                if (total > maxRawBytes) {
                    throw LanFrameException(
                        "ERR_SNAPSHOT_TOO_LARGE",
                        "Decompressed snapshot exceeds $maxRawBytes B",
                    )
                }
                out.write(buf, 0, read)
            }
        }
        return out.toByteArray()
    }

    fun checkHelloCompatibility(
        hello: HelloPayload,
        localSchemaVer: Int,
        localEngineVer: Int,
        localCfgHash: String,
    ): HelloAckPayload {
        if (hello.role != "visit" && hello.role != "attack") {
            return HelloAckPayload(accept = false, reason = REASON_VERSION)
        }
        if (hello.protoVer != PROTO_VER || hello.schemaVer != localSchemaVer) {
            return HelloAckPayload(accept = false, reason = REASON_VERSION)
        }
        if (hello.role == "attack") {
            if (hello.engineVer != localEngineVer || hello.cfgHash != localCfgHash) {
                return HelloAckPayload(accept = false, reason = REASON_VERSION)
            }
        }
        return HelloAckPayload(accept = true, reason = null)
    }

    fun encodeHello(p: HelloPayload): String = buildJsonObject {
        put("proto_ver", p.protoVer)
        put("player_id", p.playerId)
        put("chief_name", p.chiefName)
        put("app_ver_code", p.appVerCode)
        put("engine_ver", p.engineVer)
        put("schema_ver", p.schemaVer)
        put("cfg_hash", p.cfgHash)
        put("role", p.role)
    }.toString()

    fun parseHello(rawJson: String): HelloPayload {
        val obj = parseObject(rawJson)
        return HelloPayload(
            protoVer = obj["proto_ver"]?.jsonPrimitive?.intOrNull ?: throw badJson("proto_ver"),
            playerId = obj["player_id"]?.jsonPrimitive?.content ?: throw badJson("player_id"),
            chiefName = obj["chief_name"]?.jsonPrimitive?.content ?: throw badJson("chief_name"),
            appVerCode = obj["app_ver_code"]?.jsonPrimitive?.intOrNull ?: 1,
            engineVer = obj["engine_ver"]?.jsonPrimitive?.intOrNull ?: throw badJson("engine_ver"),
            schemaVer = obj["schema_ver"]?.jsonPrimitive?.intOrNull ?: throw badJson("schema_ver"),
            cfgHash = obj["cfg_hash"]?.jsonPrimitive?.content ?: throw badJson("cfg_hash"),
            role = obj["role"]?.jsonPrimitive?.content ?: throw badJson("role"),
        )
    }

    fun encodeHelloAck(p: HelloAckPayload): String = buildJsonObject {
        put("accept", p.accept)
        put("reason", p.reason)
    }.toString()

    fun parseHelloAck(rawJson: String): HelloAckPayload {
        val obj = parseObject(rawJson)
        val accept = obj["accept"]?.jsonPrimitive?.booleanOrNull ?: throw badJson("accept")
        val rEl = obj["reason"]
        val reason = if (rEl == null || rEl.toString() == "null") null else rEl.jsonPrimitive.content
        return HelloAckPayload(accept, reason)
    }

    fun encodeSnapshotReq(p: SnapshotReqPayload): String = buildJsonObject {
        put("mode", p.mode)
    }.toString()

    fun parseSnapshotReq(rawJson: String): SnapshotReqPayload {
        val obj = parseObject(rawJson)
        val mode = obj["mode"]?.jsonPrimitive?.content ?: throw badJson("mode")
        if (mode != "visit" && mode != "attack") throw badJson("mode")
        return SnapshotReqPayload(mode)
    }

    fun encodeEmote(p: EmotePayload): String = buildJsonObject {
        put("id", p.id)
    }.toString()

    fun parseEmote(rawJson: String): EmotePayload {
        val obj = parseObject(rawJson)
        val id = obj["id"]?.jsonPrimitive?.intOrNull ?: throw badJson("id")
        return EmotePayload(id)
    }

    fun encodeBattleResult(p: BattleResultPayload): String = buildJsonObject {
        put("battle_id", p.battleId)
        put("attacker_id", p.attackerId)
        put("defender_id", p.defenderId)
        put("seed", p.seed)
        put("end_tick", p.endTick)
        put("stars", p.stars)
        put("destruction_pct", p.destructionPct)
        put(
            "deployments",
            buildJsonArray {
                p.deployments.forEach { d ->
                    add(
                        buildJsonObject {
                            put("tick", d.tick)
                            put("type_id", d.typeId)
                            put("level", d.level)
                            put("x_mt", d.xMt)
                            put("y_mt", d.yMt)
                        },
                    )
                }
            },
        )
        put("rally_ticks", JsonArray(p.rallyTicks.map { kotlinx.serialization.json.JsonPrimitive(it) }))
        put("result_hash", p.resultHash)
    }.toString()

    fun parseBattleResult(rawJson: String): BattleResultPayload {
        val obj = parseObject(rawJson)
        val deps = obj["deployments"]?.jsonArray?.map { el ->
            val d = el.jsonObject
            LanDeploymentDto(
                tick = d["tick"]?.jsonPrimitive?.intOrNull ?: throw badJson("tick"),
                typeId = d["type_id"]?.jsonPrimitive?.intOrNull ?: throw badJson("type_id"),
                level = d["level"]?.jsonPrimitive?.intOrNull ?: throw badJson("level"),
                xMt = d["x_mt"]?.jsonPrimitive?.intOrNull ?: throw badJson("x_mt"),
                yMt = d["y_mt"]?.jsonPrimitive?.intOrNull ?: throw badJson("y_mt"),
            )
        } ?: throw badJson("deployments")
        val rallies = obj["rally_ticks"]?.jsonArray?.map {
            it.jsonPrimitive.intOrNull ?: throw badJson("rally_ticks")
        } ?: emptyList()
        return BattleResultPayload(
            battleId = obj["battle_id"]?.jsonPrimitive?.content ?: throw badJson("battle_id"),
            attackerId = obj["attacker_id"]?.jsonPrimitive?.content ?: throw badJson("attacker_id"),
            defenderId = obj["defender_id"]?.jsonPrimitive?.content ?: throw badJson("defender_id"),
            seed = obj["seed"]?.jsonPrimitive?.content ?: throw badJson("seed"),
            endTick = obj["end_tick"]?.jsonPrimitive?.intOrNull ?: throw badJson("end_tick"),
            stars = obj["stars"]?.jsonPrimitive?.intOrNull ?: throw badJson("stars"),
            destructionPct = obj["destruction_pct"]?.jsonPrimitive?.intOrNull ?: throw badJson("destruction_pct"),
            deployments = deps,
            rallyTicks = rallies,
            resultHash = obj["result_hash"]?.jsonPrimitive?.content ?: throw badJson("result_hash"),
        )
    }

    fun encodeResultAck(p: ResultAckPayload): String = buildJsonObject {
        put("accepted", p.accepted)
        put("shield_until_epoch_ms", p.shieldUntilEpochMs)
    }.toString()

    fun parseResultAck(rawJson: String): ResultAckPayload {
        val obj = parseObject(rawJson)
        return ResultAckPayload(
            accepted = obj["accepted"]?.jsonPrimitive?.booleanOrNull ?: throw badJson("accepted"),
            shieldUntilEpochMs = obj["shield_until_epoch_ms"]?.jsonPrimitive?.longOrNull ?: 0L,
        )
    }

    fun encodeError(p: ErrorPayload): String = buildJsonObject {
        put("code", p.code)
        put("message", p.message)
    }.toString()

    fun parseError(rawJson: String): ErrorPayload {
        val obj = parseObject(rawJson)
        return ErrorPayload(
            code = obj["code"]?.jsonPrimitive?.content ?: "ERR_INTERNAL",
            message = obj["message"]?.jsonPrimitive?.content ?: "",
        )
    }

    private fun parseObject(rawJson: String): JsonObject = try {
        strictJson.parseToJsonElement(rawJson).jsonObject
    } catch (t: Throwable) {
        throw LanFrameException("ERR_BAD_JSON", t.message ?: "Invalid JSON")
    }

    private fun badJson(field: String): LanFrameException =
        LanFrameException("ERR_BAD_JSON", "Missing or invalid field: $field")

    private fun readExact(input: InputStream, length: Int): ByteArray {
        val buf = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(buf, offset, length - offset)
            if (read < 0) {
                throw EOFException("Unexpected EOF after $offset/$length bytes")
            }
            offset += read
        }
        return buf
    }
}
