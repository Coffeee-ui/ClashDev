package dev.clashdev.game.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import java.util.concurrent.ConcurrentHashMap
import android.media.AudioManager as AndroidAudioManager

enum class SfxEvent(val rawName: String) {
    UI_TAP("sfx_ui_tap"),
    BUILD_START("sfx_build_start"),
    BUILD_COMPLETE("sfx_build_complete"),
    UPGRADE_COMPLETE("sfx_upgrade_complete"),
    TRAIN_COMPLETE("sfx_train_complete"),
    BATTLE_START("sfx_battle_start"),
    ARROW("sfx_arrow"),
    CANNON("sfx_cannon"),
    MORTAR("sfx_mortar"),
    HIT("sfx_hit"),
    UNIT_DIE("sfx_unit_die"),
    BUILDING_DESTROYED("sfx_building_destroyed"),
    BOSS_ROAR("sfx_boss_roar"),
    STAR("sfx_star"),
    VICTORY("sfx_victory"),
    DEFEAT("sfx_defeat"),
    RAID_WARNING("sfx_raid_warning"),
    LAN_FOUND("sfx_lan_found"),
    ERROR("sfx_error"),
}

enum class MusicTrack(val rawName: String) {
    BASE("music_base"),
    BATTLE("music_battle"),
    MENU("music_menu"),
}

internal interface AudioBackend {
    fun resolveRawId(rawName: String): Int
    fun playSound(resId: Int, volume: Float)
    fun playMusic(resId: Int, volume: Float)
    fun updateMusicVolume(volume: Float)
    fun pauseMusic()
    fun resumeMusic()
    fun stopMusic()
    fun triggerHaptic(durationMs: Long)
    fun release()
}

/**
 * SoundPool SFX + looped MediaPlayer music + audio-focus ducking + optional haptics (SPEC §30.5, DESIGN §14).
 * Missing res/raw audio files silently no-op.
 */
class AudioManager internal constructor(
    private val backend: AudioBackend,
) {
    constructor(context: Context) : this(AndroidAudioBackend(context.applicationContext)) {
        (backend as AndroidAudioBackend).focusListener = focusListener
    }

    private val rawIdCache = HashMap<String, Int>()
    private var sfxVolumePct: Int = DEFAULT_SFX_VOL
    private var musicVolumePct: Int = DEFAULT_MUSIC_VOL
    private var hapticsEnabled: Boolean = true
    private var paused: Boolean = false
    private var duckMultiplier: Float = 1.0f
    private var activeTrack: MusicTrack? = null
    private var activeTrackResId: Int = 0

    internal val focusListener = AndroidAudioManager.OnAudioFocusChangeListener { focusChange ->
        onAudioFocusChange(focusChange)
    }

    val currentMusicVolumeScale: Float
        get() = if (paused) 0f else (musicVolumePct.coerceIn(0, 100) / 100f) * duckMultiplier

    fun updateSettings(sfxVolume: Int, musicVolume: Int, haptics: Boolean) {
        sfxVolumePct = sfxVolume.coerceIn(0, 100)
        musicVolumePct = musicVolume.coerceIn(0, 100)
        hapticsEnabled = haptics
        if (activeTrackResId != 0) {
            backend.updateMusicVolume(currentMusicVolumeScale)
        }
    }

    fun playSfx(event: SfxEvent) {
        if (sfxVolumePct <= 0) return
        val resId = resolveCached(event.rawName)
        if (resId == 0) return
        backend.playSound(resId, sfxVolumePct / 100f)
    }

    fun playMusic(track: MusicTrack) {
        if (activeTrack == track && activeTrackResId != 0) return
        activeTrack = track
        val resId = resolveCached(track.rawName)
        if (resId == 0) {
            activeTrackResId = 0
            backend.stopMusic()
            return
        }
        activeTrackResId = resId
        backend.playMusic(resId, currentMusicVolumeScale)
        if (paused) {
            backend.pauseMusic()
        }
    }

    fun hapticTap(durationMs: Long = DEFAULT_HAPTIC_MS) {
        if (!hapticsEnabled || durationMs <= 0L) return
        backend.triggerHaptic(durationMs)
    }

    fun onPause() {
        paused = true
        backend.pauseMusic()
    }

    fun onResume() {
        paused = false
        if (activeTrackResId != 0 && duckMultiplier > 0f) {
            backend.updateMusicVolume(currentMusicVolumeScale)
            backend.resumeMusic()
        }
    }

    internal fun onAudioFocusChange(focusChange: Int) {
        when (focusChange) {
            AndroidAudioManager.AUDIOFOCUS_GAIN -> {
                duckMultiplier = 1.0f
                if (!paused && activeTrackResId != 0) {
                    backend.updateMusicVolume(currentMusicVolumeScale)
                    backend.resumeMusic()
                }
            }
            AndroidAudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                duckMultiplier = DUCK_MULTIPLIER
                if (activeTrackResId != 0) {
                    backend.updateMusicVolume(currentMusicVolumeScale)
                }
            }
            AndroidAudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AndroidAudioManager.AUDIOFOCUS_LOSS -> {
                duckMultiplier = 0.0f
                backend.pauseMusic()
            }
        }
    }

    fun release() {
        activeTrack = null
        activeTrackResId = 0
        backend.release()
    }

    private fun resolveCached(rawName: String): Int =
        rawIdCache.getOrPut(rawName) { backend.resolveRawId(rawName) }

    private companion object {
        const val DEFAULT_SFX_VOL = 80
        const val DEFAULT_MUSIC_VOL = 60
        const val DEFAULT_HAPTIC_MS = 15L
        const val DUCK_MULTIPLIER = 0.3f
    }
}

private class AndroidAudioBackend(
    private val context: Context,
) : AudioBackend {
    var focusListener: AndroidAudioManager.OnAudioFocusChangeListener? = null

    private val sysAudio = context.getSystemService(Context.AUDIO_SERVICE) as? AndroidAudioManager
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private val audioAttrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private val loadedSampleIds = ConcurrentHashMap.newKeySet<Int>()
    private val resToSampleId = ConcurrentHashMap<Int, Int>()
    private val pendingPlayVolume = ConcurrentHashMap<Int, Float>()

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(MAX_SFX_STREAMS)
        .setAudioAttributes(audioAttrs)
        .build().apply {
            setOnLoadCompleteListener { pool, sampleId, status ->
                if (status == 0) {
                    loadedSampleIds.add(sampleId)
                    val vol = pendingPlayVolume.remove(sampleId)
                    if (vol != null) {
                        pool.play(sampleId, vol, vol, 1, 0, 1.0f)
                    }
                } else {
                    pendingPlayVolume.remove(sampleId)
                }
            }
        }

    private var mediaPlayer: MediaPlayer? = null
    private var focusRequest: AudioFocusRequest? = null

    @SuppressLint("DiscouragedApi")
    override fun resolveRawId(rawName: String): Int =
        try {
            context.resources.getIdentifier(rawName, "raw", context.packageName)
        } catch (_: Throwable) {
            0
        }

    override fun playSound(resId: Int, volume: Float) {
        if (resId == 0) return
        val existingId = resToSampleId[resId]
        if (existingId != null) {
            if (loadedSampleIds.contains(existingId)) {
                soundPool.play(existingId, volume, volume, 1, 0, 1.0f)
            } else {
                pendingPlayVolume[existingId] = volume
            }
            return
        }
        val sampleId = try {
            soundPool.load(context, resId, 1)
        } catch (_: Throwable) {
            0
        }
        if (sampleId != 0) {
            resToSampleId[resId] = sampleId
            pendingPlayVolume[sampleId] = volume
        }
    }

    override fun playMusic(resId: Int, volume: Float) {
        stopMusic()
        if (resId == 0) return
        requestFocus()
        val player = try {
            MediaPlayer.create(context, resId)
        } catch (_: Throwable) {
            null
        } ?: return
        try {
            player.isLooping = true
            player.setVolume(volume, volume)
            player.start()
            mediaPlayer = player
        } catch (_: Throwable) {
            try {
                player.release()
            } catch (_: Throwable) {
            }
        }
    }

    override fun updateMusicVolume(volume: Float) {
        val player = mediaPlayer ?: return
        try {
            player.setVolume(volume, volume)
        } catch (_: Throwable) {
        }
    }

    override fun pauseMusic() {
        val player = mediaPlayer ?: return
        try {
            if (player.isPlaying) {
                player.pause()
            }
        } catch (_: Throwable) {
        }
    }

    override fun resumeMusic() {
        val player = mediaPlayer ?: return
        try {
            if (!player.isPlaying) {
                player.start()
            }
        } catch (_: Throwable) {
        }
    }

    override fun stopMusic() {
        val player = mediaPlayer
        mediaPlayer = null
        if (player != null) {
            try {
                player.stop()
            } catch (_: Throwable) {
            }
            try {
                player.release()
            } catch (_: Throwable) {
            }
        }
        abandonFocus()
    }

    override fun triggerHaptic(durationMs: Long) {
        val vib = vibrator ?: return
        try {
            if (vib.hasVibrator()) {
                vib.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (_: Throwable) {
        }
    }

    override fun release() {
        stopMusic()
        try {
            soundPool.release()
        } catch (_: Throwable) {
        }
    }

    private fun requestFocus() {
        val listener = focusListener ?: return
        val audioSys = sysAudio ?: return
        val musicAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val req = AudioFocusRequest.Builder(AndroidAudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(musicAttrs)
            .setOnAudioFocusChangeListener(listener)
            .build()
        focusRequest = req
        try {
            audioSys.requestAudioFocus(req)
        } catch (_: Throwable) {
        }
    }

    private fun abandonFocus() {
        val req = focusRequest ?: return
        focusRequest = null
        try {
            sysAudio?.abandonAudioFocusRequest(req)
        } catch (_: Throwable) {
        }
    }

    private companion object {
        const val MAX_SFX_STREAMS = 8
    }
}
