package dev.clashdev.game.session

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import dev.clashdev.game.engine.EngineHost
import dev.clashdev.game.lan.LanService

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
    private val lanService: LanService,
) : DefaultLifecycleObserver {
    override fun onStart(owner: LifecycleOwner) {
        engineHost.onForegroundStart()
        lanService.onForegroundChanged(true)
    }

    override fun onStop(owner: LifecycleOwner) {
        lanService.onForegroundChanged(false)
        engineHost.onBackgroundStop()
    }
}
