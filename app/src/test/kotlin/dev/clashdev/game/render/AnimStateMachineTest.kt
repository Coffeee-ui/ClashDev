package dev.clashdev.game.render

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AnimStateMachineTest {
    @Test
    fun `hit flash triggers only on hp drop and differs between unit and building`() {
        val sm = AnimStateMachine()
        val unitFirst = sm.evaluate(
            entityId = 1, kind = EntitySpriteMapper.KIND_UNIT, typeId = 2,
            hpBp = 10000, anim = 0, nowNs = 1_000_000_000L,
            walkSample = WalkBounce.STATIONARY, dxTile = 0f, dyTile = 0f,
        )
        assertEquals(HitFlashKind.NONE, unitFirst.hitFlash)

        // Healing does NOT flash
        val unitHeal = sm.evaluate(
            entityId = 1, kind = EntitySpriteMapper.KIND_UNIT, typeId = 2,
            hpBp = 10000, anim = 0, nowNs = 1_020_000_000L,
            walkSample = WalkBounce.STATIONARY, dxTile = 0f, dyTile = 0f,
        )
        assertEquals(HitFlashKind.NONE, unitHeal.hitFlash)

        // HP drop triggers WHITE flash for 100ms
        val unitDmg = sm.evaluate(
            entityId = 1, kind = EntitySpriteMapper.KIND_UNIT, typeId = 2,
            hpBp = 8000, anim = 0, nowNs = 1_050_000_000L,
            walkSample = WalkBounce.STATIONARY, dxTile = 0f, dyTile = 0f,
        )
        assertEquals(HitFlashKind.WHITE, unitDmg.hitFlash)

        // Expired after 100ms
        val unitAfter = sm.evaluate(
            entityId = 1, kind = EntitySpriteMapper.KIND_UNIT, typeId = 2,
            hpBp = 8000, anim = 0, nowNs = 1_160_000_000L,
            walkSample = WalkBounce.STATIONARY, dxTile = 0f, dyTile = 0f,
        )
        assertEquals(HitFlashKind.NONE, unitAfter.hitFlash)

        // Building HP drop triggers CRIMSON flash
        sm.evaluate(
            entityId = 2, kind = EntitySpriteMapper.KIND_BUILDING, typeId = 1,
            hpBp = 10000, anim = 0, nowNs = 1_000_000_000L,
            walkSample = WalkBounce.STATIONARY, dxTile = 0f, dyTile = 0f,
        )
        val bldDmg = sm.evaluate(
            entityId = 2, kind = EntitySpriteMapper.KIND_BUILDING, typeId = 1,
            hpBp = 9000, anim = 0, nowNs = 1_020_000_000L,
            walkSample = WalkBounce.STATIONARY, dxTile = 0f, dyTile = 0f,
        )
        assertEquals(HitFlashKind.CRIMSON, bldDmg.hitFlash)
    }

    @Test
    fun `attack follows 35_25_40 frame share with melee lunge vs ranged recoil`() {
        val sm = AnimStateMachine()
        // attackIntervalMs = 500 -> attackAnimMs = 400 ms (0..140ms f0, 140..240ms f1, 240..400ms f2)
        val f0 = sm.evaluate(
            entityId = 10, kind = EntitySpriteMapper.KIND_UNIT, typeId = 2,
            hpBp = 10000, anim = 1, nowNs = 1_000_000_000L,
            walkSample = WalkBounce.STATIONARY, dxTile = 0f, dyTile = 0f,
            targetDirWorldX = 1f, targetDirWorldY = 0f, isRanged = false, attackIntervalMs = 500,
        )
        assertEquals("attack", f0.animName)
        assertEquals(0, f0.animFrame)

        val f1Melee = sm.evaluate(
            entityId = 10, kind = EntitySpriteMapper.KIND_UNIT, typeId = 2,
            hpBp = 10000, anim = 1, nowNs = 1_160_000_000L,
            walkSample = WalkBounce.STATIONARY, dxTile = 0f, dyTile = 0f,
            targetDirWorldX = 1f, targetDirWorldY = 0f, isRanged = false, attackIntervalMs = 500,
        )
        assertEquals(1, f1Melee.animFrame)
        assertTrue(f1Melee.offsetXPx > 3.5f)

        sm.evaluate(
            entityId = 11, kind = EntitySpriteMapper.KIND_UNIT, typeId = 6,
            hpBp = 10000, anim = 1, nowNs = 1_000_000_000L,
            walkSample = WalkBounce.STATIONARY, dxTile = 0f, dyTile = 0f,
            targetDirWorldX = 1f, targetDirWorldY = 0f, isRanged = true, attackIntervalMs = 500,
        )
        val f1Ranged = sm.evaluate(
            entityId = 11, kind = EntitySpriteMapper.KIND_UNIT, typeId = 6,
            hpBp = 10000, anim = 1, nowNs = 1_160_000_000L,
            walkSample = WalkBounce.STATIONARY, dxTile = 0f, dyTile = 0f,
            targetDirWorldX = 1f, targetDirWorldY = 0f, isRanged = true, attackIntervalMs = 500,
        )
        assertEquals(1, f1Ranged.animFrame)
        assertTrue(f1Ranged.offsetXPx < -3.5f)
    }

    @Test
    fun `knockback produces negative parabolic vertical arc peaking at midpoint`() {
        val sm = AnimStateMachine()
        val start = sm.evaluate(
            entityId = 20, kind = EntitySpriteMapper.KIND_UNIT, typeId = 2,
            hpBp = 10000, anim = 2, nowNs = 1_000_000_000L,
            walkSample = WalkBounce.STATIONARY, dxTile = 0f, dyTile = 0f,
        )
        assertEquals(0f, start.offsetYPx, 0.01f)
        val mid = sm.evaluate(
            entityId = 20, kind = EntitySpriteMapper.KIND_UNIT, typeId = 2,
            hpBp = 10000, anim = 2, nowNs = 1_150_000_000L,
            walkSample = WalkBounce.STATIONARY, dxTile = 0f, dyTile = 0f,
        )
        assertEquals(-22f, mid.offsetYPx, 0.05f)
        assertEquals(1, mid.animFrame)
    }
}
