package dev.clashdev.game.render

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.roundToInt

enum class HitFlashKind {
    NONE,
    WHITE,
    CRIMSON,
}

data class EntityVisualState(
    val animName: String,
    val animFrame: Int,
    val offsetXPx: Float,
    val offsetYPx: Float,
    val flipX: Boolean,
    val hitFlash: HitFlashKind,
    val turretFiring: Boolean,
    val turretDirIndex: Int,
    val muzzleFlash: Boolean,
)

private class AnimTrack(
    var lastHpBp: Int,
    var lastAnim: Int,
    var attackStartNs: Long = 0L,
    var attackDurationNs: Long = 320_000_000L,
    var knockbackStartNs: Long = 0L,
    var hitFlashUntilNs: Long = 0L,
    var turretFireUntilNs: Long = 0L,
    var turretRecoilUntilNs: Long = 0L,
    var muzzleFlashUntilNs: Long = 0L,
    var targetDirX: Float = 1f,
    var targetDirY: Float = 0f,
    var flipX: Boolean = false,
)

/**
 * Pure-Kotlin per-entity animation state machine handling hit flashes, attack lunge/recoil,
 * turret firing/direction, knockback parabolic arc, and horizontal flip.
 */
class AnimStateMachine {
    private val tracks = HashMap<Int, AnimTrack>(128)

    fun evaluate(
        entityId: Int,
        kind: Int,
        typeId: Int,
        hpBp: Int,
        anim: Int,
        nowNs: Long,
        walkSample: WalkBounceSample,
        dxTile: Float,
        dyTile: Float,
        targetDirWorldX: Float = 0f,
        targetDirWorldY: Float = 0f,
        isRanged: Boolean = EntitySpriteMapper.isRangedUnit(typeId),
        attackIntervalMs: Int = DEFAULT_ATTACK_INTERVAL_MS,
        forceFlee: Boolean = false,
    ): EntityVisualState {
        val isCivilian = EntitySpriteMapper.isCivilian(kind, typeId)
        val track = tracks.getOrPut(entityId) {
            AnimTrack(lastHpBp = hpBp, lastAnim = anim)
        }

        // Hit flash ONLY when hpBp drops
        if (hpBp < track.lastHpBp) {
            track.hitFlashUntilNs = nowNs + HIT_FLASH_NS
        }
        track.lastHpBp = hpBp

        val hitFlash = if (nowNs < track.hitFlashUntilNs) {
            if (kind == EntitySpriteMapper.KIND_BUILDING || isCivilian) {
                HitFlashKind.CRIMSON
            } else {
                HitFlashKind.WHITE
            }
        } else {
            HitFlashKind.NONE
        }

        // Update facing (in screen space X: tile (dx - dy))
        val screenMoveX = dxTile - dyTile
        if (screenMoveX < -0.002f) {
            track.flipX = true
        } else if (screenMoveX > 0.002f) {
            track.flipX = false
        }

        val intervalNs = (attackIntervalMs.coerceAtLeast(100)) * 1_000_000L
        val attackAnimNs = ((attackIntervalMs * 0.8f).coerceIn(240f, 600f) * 1_000_000f).toLong()

        val hasTargetDir = (targetDirWorldX * targetDirWorldX + targetDirWorldY * targetDirWorldY) > 0.0001f
        if (hasTargetDir) {
            track.targetDirX = targetDirWorldX
            track.targetDirY = targetDirWorldY
            if (anim == 1 && !EntitySpriteMapper.isCivilian(kind, typeId)) {
                track.flipX = targetDirWorldX < 0f
            }
        }

        if (kind == EntitySpriteMapper.KIND_BUILDING) {
            if (anim == 1 && track.lastAnim != 1) {
                track.turretFireUntilNs = nowNs + TURRET_FIRE_NS
                track.turretRecoilUntilNs = nowNs + TURRET_RECOIL_NS
                track.muzzleFlashUntilNs = nowNs + MUZZLE_FLASH_NS
            } else if (anim == 1 && nowNs >= track.turretRecoilUntilNs + intervalNs) {
                track.turretFireUntilNs = nowNs + TURRET_FIRE_NS
                track.turretRecoilUntilNs = nowNs + TURRET_RECOIL_NS
                track.muzzleFlashUntilNs = nowNs + MUZZLE_FLASH_NS
            }
            track.lastAnim = anim

            val firing = nowNs < track.turretFireUntilNs
            val muzzle = nowNs < track.muzzleFlashUntilNs
            val recoilRem = (track.turretRecoilUntilNs - nowNs).coerceAtLeast(0L)
            val recoilFrac = recoilRem.toFloat() / TURRET_RECOIL_NS.toFloat()
            val offsetX = -track.targetDirX * 4f * recoilFrac
            val offsetY = -track.targetDirY * 4f * recoilFrac

            val angleDeg = (atan2(track.targetDirY.toDouble(), track.targetDirX.toDouble()) * 180.0 / PI).toFloat()
            val dirIdx = (((angleDeg / 45f).roundToInt() % 8) + 8) % 8

            return EntityVisualState(
                animName = "idle",
                animFrame = if (firing) 1 else 0,
                offsetXPx = offsetX,
                offsetYPx = offsetY,
                flipX = track.flipX,
                hitFlash = hitFlash,
                turretFiring = firing,
                turretDirIndex = dirIdx,
                muzzleFlash = muzzle,
            )
        }

        // Civilian flee override
        if (isCivilian && (forceFlee || anim == 2)) {
            if (track.lastAnim != 2) {
                track.knockbackStartNs = nowNs
            }
            track.lastAnim = 2
            val elapsedMs = ((nowNs - track.knockbackStartNs).coerceAtLeast(0L) / 1_000_000L).toInt()
            val frame = (elapsedMs / 140) and 1
            return EntityVisualState(
                animName = "flee",
                animFrame = frame,
                offsetXPx = 0f,
                offsetYPx = walkSample.offsetY,
                flipX = track.flipX,
                hitFlash = hitFlash,
                turretFiring = false,
                turretDirIndex = 0,
                muzzleFlash = false,
            )
        }

        // Knockback (anim == 2)
        if (anim == 2) {
            if (track.lastAnim != 2) {
                track.knockbackStartNs = nowNs
            }
            track.lastAnim = 2
            val elapsedNs = (nowNs - track.knockbackStartNs).coerceAtLeast(0L)
            val frame = ((elapsedNs / 100_000_000L).toInt()).coerceIn(0, 1)
            val u = (elapsedNs.toFloat() / KNOCKBACK_ARC_NS.toFloat()).coerceIn(0f, 1f)
            val arcY = -4f * u * (1f - u) * KNOCKBACK_ARC_HEIGHT_PX
            return EntityVisualState(
                animName = "knockback",
                animFrame = frame,
                offsetXPx = 0f,
                offsetYPx = arcY,
                flipX = track.flipX,
                hitFlash = hitFlash,
                turretFiring = false,
                turretDirIndex = 0,
                muzzleFlash = false,
            )
        }

        // Attack / Work (anim == 1)
        if (anim == 1) {
            if (track.lastAnim != 1 || nowNs - track.attackStartNs >= intervalNs) {
                track.attackStartNs = nowNs
                track.attackDurationNs = attackAnimNs
            }
            track.lastAnim = 1
            val elapsedNs = (nowNs - track.attackStartNs).coerceAtLeast(0L)
            val p = (elapsedNs.toFloat() / track.attackDurationNs.toFloat()).coerceIn(0f, 1f)
            // 35% / 25% / 40%
            val frame = when {
                p < 0.35f -> 0
                p < 0.60f -> 1
                else -> 2
            }
            val lungeMag = when (frame) {
                1 -> 4f
                2 -> {
                    val recT = ((p - 0.60f) / 0.40f).coerceIn(0f, 1f)
                    4f * (1f - recT)
                }
                else -> 0f
            }
            val sign = if (isRanged) -1f else 1f
            val dirX = if (hasTargetDir || track.targetDirX != 0f || track.targetDirY != 0f) {
                track.targetDirX
            } else {
                if (track.flipX) -1f else 1f
            }
            val dirY = track.targetDirY
            return EntityVisualState(
                animName = if (isCivilian) "work" else "attack",
                animFrame = frame,
                offsetXPx = dirX * lungeMag * sign,
                offsetYPx = dirY * lungeMag * sign * 0.5f,
                flipX = track.flipX,
                hitFlash = hitFlash,
                turretFiring = false,
                turretDirIndex = 0,
                muzzleFlash = false,
            )
        }

        // Walk / Idle (anim == 0)
        track.lastAnim = anim
        return EntityVisualState(
            animName = "walk",
            animFrame = walkSample.frame,
            offsetXPx = 0f,
            offsetYPx = walkSample.offsetY,
            flipX = track.flipX,
            hitFlash = hitFlash,
            turretFiring = false,
            turretDirIndex = 0,
            muzzleFlash = false,
        )
    }

    fun retainOnly(activeIds: Set<Int>) {
        val it = tracks.keys.iterator()
        while (it.hasNext()) {
            if (!activeIds.contains(it.next())) {
                it.remove()
            }
        }
    }

    companion object {
        const val DEFAULT_ATTACK_INTERVAL_MS = 800
        const val HIT_FLASH_NS = 100_000_000L
        const val TURRET_FIRE_NS = 120_000_000L
        const val TURRET_RECOIL_NS = 200_000_000L
        const val MUZZLE_FLASH_NS = 100_000_000L
        const val KNOCKBACK_ARC_NS = 300_000_000L
        const val KNOCKBACK_ARC_HEIGHT_PX = 22f
    }
}
