package dev.clashdev.game

import android.app.Application
import androidx.lifecycle.ProcessLifecycleOwner
import dev.clashdev.game.data.AtomicSaveRepository
import dev.clashdev.game.data.ConfigRepository
import dev.clashdev.game.engine.EngineHost
import dev.clashdev.game.session.GameSession
import dev.clashdev.game.session.LifecycleCoordinator
import dev.clashdev.game.util.AndroidClock

/**
 * Application root wiring core repositories, lifecycle observer, and single-thread EngineHost (SPEC §29.2).
 */
class ClashDevApp : Application() {
    lateinit var configRepository: ConfigRepository
        private set
    lateinit var saveRepository: AtomicSaveRepository
        private set
    lateinit var gameSession: GameSession
        private set
    lateinit var engineHost: EngineHost
        private set

    override fun onCreate() {
        super.onCreate()
        configRepository = ConfigRepository(this)
        saveRepository = AtomicSaveRepository(filesDir)
        gameSession = GameSession()
        engineHost = EngineHost(
            configRepo = configRepository,
            saveRepo = saveRepository,
            clock = AndroidClock(this),
            session = gameSession,
        )
        ProcessLifecycleOwner.get().lifecycle.addObserver(LifecycleCoordinator(engineHost))
        engineHost.boot()
    }
}
