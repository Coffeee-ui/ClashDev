package dev.clashdev.game.session

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import dev.clashdev.game.engine.EngineHost

enum class GameSessionMode {
    BASE,
    RAID,
    CAMPAIGN,
    LAN_ATTACK,
    LAN_VISIT,
}

class GameSession {
    @Volatile
    var mode: GameSessionMode = GameSessionMode.BASE
}

class LifecycleCoordinator(
    private val engineHost: EngineHost,
) : DefaultLifecycleObserver {
    override fun onStart(owner: LifecycleOwner) {
        engineHost.onForegroundStart()
    }

    override fun onStop(owner: LifecycleOwner) {
        engineHost.onBackgroundStop()
    }
}
