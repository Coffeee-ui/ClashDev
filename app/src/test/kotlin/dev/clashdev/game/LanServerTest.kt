package dev.clashdev.game

import dev.clashdev.game.data.LanNetworkConfig
import dev.clashdev.game.lan.HelloPayload
import dev.clashdev.game.lan.LanProtocol
import dev.clashdev.game.lan.LanServer
import dev.clashdev.game.lan.LocalLanIdentity
import dev.clashdev.game.util.Clock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.Socket

class LanServerTest {

    private class MutableClock(var nowWallMs: Long = 1_000_000L) : Clock {
        override fun wallMs(): Long = nowWallMs
        override fun elapsedRealtimeMs(): Long = nowWallMs
        override fun bootCount(): Int = 1
    }

    private fun testServer(clock: MutableClock, maxVisitIdleTimeouts: Int = 60, readTimeoutMs: Int = 5_000): LanServer =
        LanServer(
            clock = clock,
            networkConfigProvider = { LanNetworkConfig(readTimeoutMs = readTimeoutMs, connectTimeoutMs = 2_000) },
            identityProvider = {
                LocalLanIdentity(
                    playerId = "defender-1",
                    chiefName = "Defender",
                    villageName = "Keep",
                    crestId = "shield_01",
                    appVerCode = 1,
                    engineVer = 1,
                    schemaVer = 1,
                    cfgHash = "cfg123",
                    lanEnabled = true,
                    shieldUntilEpochMs = 0L,
                )
            },
            buildSnapshotGzip = { ByteArray(0) },
            verifyLanResult = { _, _ -> false },
            onApplyDefenderShield = { _, _ -> },
            onIncomingEmote = { _, _ -> },
            maxVisitIdleTimeouts = maxVisitIdleTimeouts,
        )

    @Test
    fun abortedAttackSnapshotsRespectCapacityAndEvictStaleEntries() {
        val clock = MutableClock(1_000_000L)
        val server = testServer(clock)

        // Fill up to capacity (32) + 5 more aborted attackers -> bounded to MAX_ISSUED_SNAPSHOTS (32)
        for (i in 1..37) {
            clock.nowWallMs = 1_000_000L + i * 100L
            server.recordIssuedSnapshot("attacker-$i", """{"id":$i}""", clock.nowWallMs)
        }
        assertEquals(LanServer.MAX_ISSUED_SNAPSHOTS, server.issuedSnapshotCount())

        // Oldest entries (1..5) were evicted; attacker-6..37 remain
        assertNull(server.consumeIssuedSnapshot("attacker-1", clock.nowWallMs))
        assertEquals("""{"id":6}""", server.consumeIssuedSnapshot("attacker-6", clock.nowWallMs))

        // Advancing past TTL (10 minutes) evicts all stale aborted snapshots
        clock.nowWallMs += LanServer.SNAPSHOT_TTL_MS + 5_000L
        server.evictExpiredIssuedSnapshots(clock.nowWallMs)
        assertEquals(0, server.issuedSnapshotCount())
    }

    @Test
    fun stalledVisitSocketReleasesSlotAfterMaxTimeouts() {
        val clock = MutableClock(1_000_000L)
        val server = testServer(clock = clock, maxVisitIdleTimeouts = 2, readTimeoutMs = 40)
        val port = server.start()
        try {
            Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 2_000
                val out = sock.getOutputStream()
                val inp = sock.getInputStream()
                val hello = HelloPayload(
                    protoVer = LanProtocol.PROTO_VER,
                    playerId = "visitor-1",
                    chiefName = "Visitor",
                    appVerCode = 1,
                    engineVer = 1,
                    schemaVer = 1,
                    cfgHash = "cfg123",
                    role = "visit",
                )
                LanProtocol.writeControlJson(out, LanProtocol.TYPE_HELLO, LanProtocol.encodeHello(hello))
                val ackFrame = LanProtocol.readFrame(inp, LanProtocol.CONTROL_MAX_BYTES, 15_360)
                val ack = LanProtocol.parseHelloAck(String(ackFrame.payload, Charsets.UTF_8))
                assertTrue(ack.accept)
                assertEquals(1, server.activePeerCount())

                // Do not send any further frames; wait until 2 read timeouts (~80 ms) close server side
                val deadline = System.currentTimeMillis() + 2_000L
                while (server.activePeerCount() > 0 && System.currentTimeMillis() < deadline) {
                    Thread.sleep(20L)
                }
                assertEquals(0, server.activePeerCount())
            }
        } finally {
            server.stop()
        }
    }
}
