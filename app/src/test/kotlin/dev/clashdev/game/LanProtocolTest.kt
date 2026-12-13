package dev.clashdev.game

import dev.clashdev.game.lan.BattleResultPayload
import dev.clashdev.game.lan.HelloPayload
import dev.clashdev.game.lan.LanDeploymentDto
import dev.clashdev.game.lan.LanFrameException
import dev.clashdev.game.lan.LanProtocol
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class LanProtocolTest {

    @Test
    fun `binary frame round trip uses big endian length and type byte`() {
        val helloJson = LanProtocol.encodeHello(
            HelloPayload(
                protoVer = 1,
                playerId = "p-123",
                chiefName = "Chief_One",
                appVerCode = 1,
                engineVer = 1,
                schemaVer = 1,
                cfgHash = "abcd1234",
                role = "attack",
            ),
        )
        val out = ByteArrayOutputStream()
        LanProtocol.writeControlJson(out, LanProtocol.TYPE_HELLO, helloJson)
        val wire = out.toByteArray()

        val n = ByteBuffer.wrap(wire, 0, 4).order(ByteOrder.BIG_ENDIAN).int
        assertEquals(1 + helloJson.toByteArray().size, n)
        assertEquals(LanProtocol.TYPE_HELLO, wire[4])

        val decoded = LanProtocol.readFrame(ByteArrayInputStream(wire))
        assertEquals(LanProtocol.TYPE_HELLO, decoded.type)
        val parsed = LanProtocol.parseHello(String(decoded.payload))
        assertEquals("p-123", parsed.playerId)
        assertEquals("attack", parsed.role)
    }

    @Test
    fun `control frame exceeding 4096 bytes is rejected before reading payload`() {
        val header = ByteBuffer.allocate(5).order(ByteOrder.BIG_ENDIAN)
            .putInt(LanProtocol.CONTROL_MAX_BYTES + 1)
            .put(LanProtocol.TYPE_HELLO)
            .array()

        val ex = assertThrows(LanFrameException::class.java) {
            LanProtocol.readFrame(ByteArrayInputStream(header))
        }
        assertEquals("ERR_FRAME_TOO_LARGE", ex.code)
    }

    @Test
    fun `compressed snapshot exceeding 15360 bytes is rejected before reading payload`() {
        val header = ByteBuffer.allocate(5).order(ByteOrder.BIG_ENDIAN)
            .putInt(1 + LanProtocol.DEFAULT_SNAPSHOT_MAX_COMPRESSED_BYTES + 1)
            .put(LanProtocol.TYPE_SNAPSHOT)
            .array()

        val ex = assertThrows(LanFrameException::class.java) {
            LanProtocol.readFrame(ByteArrayInputStream(header))
        }
        assertEquals("ERR_SNAPSHOT_TOO_LARGE", ex.code)
    }

    @Test
    fun `gzip decompression rejects bomb exceeding 65536 raw bytes`() {
        val bigRaw = ByteArray(LanProtocol.DEFAULT_SNAPSHOT_MAX_RAW_BYTES + 1024) { 'A'.code.toByte() }
        val compressed = LanProtocol.gzipCompress(bigRaw)
        assertTrue(compressed.size < LanProtocol.DEFAULT_SNAPSHOT_MAX_COMPRESSED_BYTES)

        val ex = assertThrows(LanFrameException::class.java) {
            LanProtocol.gunzipBounded(compressed, LanProtocol.DEFAULT_SNAPSHOT_MAX_RAW_BYTES)
        }
        assertEquals("ERR_SNAPSHOT_TOO_LARGE", ex.code)

        val validRaw = ByteArray(1024) { 'B'.code.toByte() }
        val validGz = LanProtocol.gzipCompress(validRaw)
        assertArrayEquals(validRaw, LanProtocol.gunzipBounded(validGz, LanProtocol.DEFAULT_SNAPSHOT_MAX_RAW_BYTES))
    }

    @Test
    fun `hello compatibility checks schema for visit and schema engine cfgHash for attack`() {
        val visitDiffHash = HelloPayload(1, "p2", "Chief2", 1, 99, 1, "different_hash", "visit")
        val ackVisitOk = LanProtocol.checkHelloCompatibility(
            visitDiffHash,
            localSchemaVer = 1,
            localEngineVer = 1,
            localCfgHash = "local_hash",
        )
        assertTrue(ackVisitOk.accept)
        assertNull(ackVisitOk.reason)

        val visitBadSchema = visitDiffHash.copy(schemaVer = 2)
        val ackVisitFail = LanProtocol.checkHelloCompatibility(visitBadSchema, 1, 1, "local_hash")
        assertFalse(ackVisitFail.accept)
        assertEquals(LanProtocol.REASON_VERSION, ackVisitFail.reason)

        val attackSame = HelloPayload(1, "p2", "Chief2", 1, 1, 1, "local_hash", "attack")
        assertTrue(LanProtocol.checkHelloCompatibility(attackSame, 1, 1, "local_hash").accept)

        val attackBadCfg = attackSame.copy(cfgHash = "other_hash")
        val ackBadCfg = LanProtocol.checkHelloCompatibility(attackBadCfg, 1, 1, "local_hash")
        assertFalse(ackBadCfg.accept)
        assertEquals(LanProtocol.REASON_VERSION, ackBadCfg.reason)

        val attackBadEngine = attackSame.copy(engineVer = 2)
        val ackBadEng = LanProtocol.checkHelloCompatibility(attackBadEngine, 1, 1, "local_hash")
        assertFalse(ackBadEng.accept)
        assertEquals(LanProtocol.REASON_VERSION, ackBadEng.reason)
    }

    @Test
    fun `battle result payload ignores unknown json keys per SPEC 25_7`() {
        val p = BattleResultPayload(
            battleId = "b-1",
            attackerId = "a-1",
            defenderId = "d-1",
            seed = "42",
            endTick = 120,
            stars = 2,
            destructionPct = 65,
            deployments = listOf(LanDeploymentDto(0, 2, 1, 1500, 1500)),
            rallyTicks = listOf(20),
            resultHash = "0123456789abcdef",
        )
        val encoded = LanProtocol.encodeBattleResult(p)
        val withUnknown = encoded.dropLast(1) + ""","extra_future_field":"ignored"}"""
        val decoded = LanProtocol.parseBattleResult(withUnknown)
        assertEquals(p, decoded)
    }
}
