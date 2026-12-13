package dev.clashdev.game.render

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GhostCacheTest {
    @Test
    fun `dying units fade and topple for 400ms then expire while buildings are excluded`() {
        val cache = GhostCache()
        val unit = RenderEntity(id = 1, kind = EntitySpriteMapper.KIND_UNIT, typeId = 2, xMt = 5000, yMt = 5000, hpBp = 5000)
        val bld = RenderEntity(id = 2, kind = EntitySpriteMapper.KIND_BUILDING, typeId = 1, xMt = 18000, yMt = 18000, hpBp = 5000)

        assertTrue(cache.update(listOf(unit, bld), { it.xMt / 1000f }, { it.yMt / 1000f }, { false }, 1_000_000_000L).isEmpty())

        // Both disappear/reach 0 HP; only unit should enter ghost cache
        val midGhosts = cache.update(emptyList(), { it.xMt / 1000f }, { it.yMt / 1000f }, { false }, 1_200_000_000L)
        assertEquals(1, midGhosts.size)
        assertEquals(1, midGhosts[0].snapshot.id)
        // Elapsed 0ms when inserted at t=1.2s -> after +200ms check alpha & 45 deg tilt
        val fadeGhosts = cache.update(emptyList(), { it.xMt / 1000f }, { it.yMt / 1000f }, { false }, 1_400_000_000L)
        assertEquals(1, fadeGhosts.size)
        assertEquals(0.5f, fadeGhosts[0].alpha, 0.02f)
        assertEquals(45f, fadeGhosts[0].tiltDeg, 0.5f)

        // Past 400ms expires completely
        val expired = cache.update(emptyList(), { it.xMt / 1000f }, { it.yMt / 1000f }, { false }, 1_650_000_000L)
        assertTrue(expired.isEmpty())
    }
}
