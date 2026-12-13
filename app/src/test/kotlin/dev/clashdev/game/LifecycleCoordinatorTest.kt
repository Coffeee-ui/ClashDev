package dev.clashdev.game

import dev.clashdev.game.engine.PauseAction
import dev.clashdev.game.engine.decideActivityPauseAction
import dev.clashdev.game.engine.dispatchActivityPause
import dev.clashdev.game.engine.postWithFallback
import dev.clashdev.game.session.GameSessionMode
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LifecycleCoordinatorTest {

    @Test
    fun onActivityPauseSavesBaseState() {
        var baseSaves = 0
        var battleCheckpoints = 0

        val baseAction = decideActivityPauseAction(
            isReady = true,
            mode = GameSessionMode.BASE,
            hasBattleResult = false,
        )
        assertEquals(PauseAction.SAVE_BASE, baseAction)
        dispatchActivityPause(
            action = baseAction,
            saveBase = { baseSaves++ },
            pauseAndCheckpointBattle = { battleCheckpoints++ },
        )
        assertEquals(1, baseSaves)
        assertEquals(0, battleCheckpoints)

        // Running battle writes checkpoint rather than overwriting home base save
        val battleAction = decideActivityPauseAction(
            isReady = true,
            mode = GameSessionMode.CAMPAIGN,
            hasBattleResult = false,
        )
        assertEquals(PauseAction.SAVE_BATTLE_CHECKPOINT, battleAction)
        dispatchActivityPause(
            action = battleAction,
            saveBase = { baseSaves++ },
            pauseAndCheckpointBattle = { battleCheckpoints++ },
        )
        assertEquals(1, baseSaves)
        assertEquals(1, battleCheckpoints)

        // Completed battle or not-ready engine performs no pause save
        assertEquals(
            PauseAction.NONE,
            decideActivityPauseAction(isReady = false, mode = GameSessionMode.BASE, hasBattleResult = false),
        )
        assertEquals(
            PauseAction.NONE,
            decideActivityPauseAction(isReady = true, mode = GameSessionMode.RAID, hasBattleResult = true),
        )
    }

    @Test
    fun postWithFallbackCompletesImmediatelyWhenHandlerRejects() = runBlocking {
        val deferred = postWithFallback(
            postFn = { false },
            fallback = "ERR_WRONG_STATE",
        ) { d ->
            d.complete("SHOULD_NOT_RUN")
        }
        assertEquals("ERR_WRONG_STATE", deferred.await())
    }
}
