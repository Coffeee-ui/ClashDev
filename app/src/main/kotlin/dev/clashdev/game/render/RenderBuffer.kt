package dev.clashdev.game.render

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class RenderEntity(
    var id: Int = 0,
    var kind: Int = 0,
    var typeId: Int = 0,
    var xMt: Int = 0,
    var yMt: Int = 0,
    var wTiles: Int = 1,
    var hTiles: Int = 1,
    var hpBp: Int = 10000,
    var level: Int = 1,
    var team: Int = 0,
    var state: Int = 0,
    var anim: Int = 0,
    var flags: Int = 0,
)

/**
 * Parser for the 64 KB CDRB little-endian render buffer (SPEC §29.4, DESIGN §7).
 */
class RenderBuffer {
    var tick: Int = 0
        private set
    val entities: MutableList<RenderEntity> = ArrayList(128)
    private val pool: MutableList<RenderEntity> = ArrayList(256)

    fun parse(bytes: ByteArray, length: Int): Boolean {
        if (length < HEADER_BYTES || bytes.size < length) {
            entities.clear()
            return false
        }
        val buf = ByteBuffer.wrap(bytes, 0, length).order(ByteOrder.LITTLE_ENDIAN)
        val magic = buf.getInt(0)
        val version = buf.getInt(4)
        val count = buf.getInt(8)
        tick = buf.getInt(12)
        if (magic != CDRB_MAGIC || version != CDRB_VERSION || count < 0) {
            entities.clear()
            return false
        }
        val maxFit = (length - HEADER_BYTES) / RECORD_BYTES
        val actualCount = minOf(count, maxFit)
        while (pool.size < actualCount) {
            pool.add(RenderEntity())
        }
        entities.clear()
        for (i in 0 until actualCount) {
            val base = HEADER_BYTES + i * RECORD_BYTES
            val e = pool[i]
            e.id = buf.getInt(base + 0)
            e.kind = buf.getShort(base + 4).toInt() and 0xFFFF
            e.typeId = buf.getShort(base + 6).toInt() and 0xFFFF
            e.xMt = buf.getInt(base + 8)
            e.yMt = buf.getInt(base + 12)
            e.wTiles = buf.getShort(base + 16).toInt() and 0xFFFF
            e.hTiles = buf.getShort(base + 18).toInt() and 0xFFFF
            e.hpBp = buf.getShort(base + 20).toInt() and 0xFFFF
            e.level = buf.get(base + 22).toInt() and 0xFF
            e.team = buf.get(base + 23).toInt() and 0xFF
            e.state = buf.get(base + 24).toInt() and 0xFF
            e.anim = buf.get(base + 25).toInt() and 0xFF
            e.flags = buf.getShort(base + 26).toInt() and 0xFFFF
            entities.add(e)
        }
        return true
    }

    companion object {
        const val CDRB_MAGIC = 0x43445242
        const val CDRB_VERSION = 1
        const val HEADER_BYTES = 16
        const val RECORD_BYTES = 32
    }
}
