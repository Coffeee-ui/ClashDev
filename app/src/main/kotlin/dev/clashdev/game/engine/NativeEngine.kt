package dev.clashdev.game.engine

import java.nio.ByteBuffer

/**
 * Closed JNI boundary matching SPEC §29.3.
 */
object NativeEngine {
    init {
        System.loadLibrary("clashdev_core")
    }

    external fun create(configJson: String, campaignJson: String): Long
    external fun destroy(h: Long)
    external fun loadSave(h: Long, saveJson: String): Int
    external fun serializeSave(h: Long): String
    external fun execute(h: Long, commandJson: String): String
    external fun advance(h: Long, dtMs: Long): String
    external fun resolveOffline(h: Long, rawDeltaSec: Long): String
    external fun query(h: Long, name: String, argsJson: String): String
    external fun battleStep(h: Long, ticks: Int): String
    external fun battleResult(h: Long): String
    external fun buildSnapshot(h: Long): ByteArray
    external fun verifyLanResult(h: Long, snapshotJson: String, resultJson: String): Boolean
    external fun fillRenderBuffer(h: Long, buf: ByteBuffer): Int
    external fun configHash(h: Long): String
    external fun stateHash(h: Long): Long
    external fun engineVersion(): Int
}
