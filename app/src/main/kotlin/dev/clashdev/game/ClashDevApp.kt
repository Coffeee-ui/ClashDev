package dev.clashdev.game

import android.app.Application
import androidx.lifecycle.ProcessLifecycleOwner
import dev.clashdev.game.audio.AudioManager
import dev.clashdev.game.data.AtomicSaveRepository
import dev.clashdev.game.data.ConfigRepository
import dev.clashdev.game.engine.EngineHost
import dev.clashdev.game.lan.LanService
import dev.clashdev.game.ota.UpdateManager
import dev.clashdev.game.session.GameSession
import dev.clashdev.game.session.LifecycleCoordinator
import dev.clashdev.game.util.AndroidClock

/**
 * Application root wiring core repositories, lifecycle observer, LAN service, and single-thread EngineHost (SPEC §29.2).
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
    lateinit var lanService: LanService
        private set
    lateinit var updateManager: UpdateManager
        private set
    lateinit var audioManager: AudioManager
        private set

    override fun onCreate() {
        super.onCreate()
        val clock = AndroidClock(this)
        configRepository = ConfigRepository(this)
        saveRepository = AtomicSaveRepository(filesDir)
        audioManager = AudioManager(this)
        gameSession = GameSession()
        engineHost = EngineHost(
            configRepo = configRepository,
            saveRepo = saveRepository,
            clock = clock,
            session = gameSession,
            audioManager = audioManager,
        )
        lanService = LanService(
            context = this,
            engineHost = engineHost,
            clock = clock,
        )
        updateManager = UpdateManager(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(LifecycleCoordinator(engineHost, lanService))
        engineHost.boot()
    }
}
