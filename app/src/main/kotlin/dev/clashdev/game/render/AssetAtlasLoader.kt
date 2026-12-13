package dev.clashdev.game.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES30
import android.util.Log
import dev.clashdev.game.BuildConfig
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger

data class LoadedAtlas(
    val name: String,
    val textureId: Int,
    val manifest: AtlasManifest,
    val fromOtaOverride: Boolean,
)

/**
 * Loads premultiplied texture atlases (`atlas_world`, `atlas_units`) into OpenGL ES 3.0.
 * Checks ConfigRepository OTA override dir atomically per `(PNG, JSON)` pair first (SPEC §27.3).
 */
class AssetAtlasLoader(
    private val context: Context,
) {
    var worldAtlas: LoadedAtlas? = null
        private set
    var unitsAtlas: LoadedAtlas? = null
        private set

    private val missingCount = AtomicInteger(0)
    private val loggedMissingKeys = HashSet<String>(32)

    fun missingKeyCount(): Int = missingCount.get()

    fun loadAll(spriteOverridesDir: File?) {
        release()
        worldAtlas = loadPair("atlas_world", spriteOverridesDir)
        unitsAtlas = loadPair("atlas_units", spriteOverridesDir)
    }

    fun release() {
        val ids = listOfNotNull(worldAtlas?.textureId, unitsAtlas?.textureId).toIntArray()
        if (ids.isNotEmpty()) {
            GLES30.glDeleteTextures(ids.size, ids, 0)
        }
        worldAtlas = null
        unitsAtlas = null
    }

    fun resolveWorld(key: String): Pair<LoadedAtlas, SpriteRegion>? {
        val atlas = worldAtlas ?: return null
        val reg = atlas.manifest.resolve(key)
        if (reg != null) return atlas to reg
        recordMissing(key)
        return null
    }

    fun resolveUnit(key: String): Pair<LoadedAtlas, SpriteRegion>? {
        val atlas = unitsAtlas ?: return null
        val reg = atlas.manifest.resolve(key)
        if (reg != null) return atlas to reg
        recordMissing(key)
        return null
    }

    private fun recordMissing(key: String) {
        missingCount.incrementAndGet()
        if (BuildConfig.DEBUG && loggedMissingKeys.add(key)) {
            Log.w(TAG, "Missing atlas sprite region: $key (falling back to PlaceholderSprites)")
        }
    }

    private fun loadPair(baseName: String, overridesDir: File?): LoadedAtlas? {
        // Attempt atomic OTA override pair first (never mix override PNG with bundled JSON)
        val overridePair = tryFindOverridePair(baseName, overridesDir)
        if (overridePair != null) {
            val (pngFile, jsonFile) = overridePair
            try {
                val manifest = AtlasManifest.parse(jsonFile.readText(Charsets.UTF_8))
                val bmp = decodeRawRgbaBitmap(pngFile.readBytes())
                if (bmp != null) {
                    val texId = uploadTexture(bmp)
                    bmp.recycle()
                    return LoadedAtlas(baseName, texId, manifest, fromOtaOverride = true)
                }
            } catch (ex: Exception) {
                if (BuildConfig.DEBUG) {
                    Log.w(TAG, "Failed OTA atlas override for $baseName; falling back to bundled", ex)
                }
            }
        }

        return try {
            val jsonText = context.assets.open("atlases/$baseName.json").bufferedReader().use { it.readText() }
            val manifest = AtlasManifest.parse(jsonText)
            val pngBytes = context.assets.open("atlases/$baseName.png").use { it.readBytes() }
            val bmp = decodeRawRgbaBitmap(pngBytes) ?: return null
            val texId = uploadTexture(bmp)
            bmp.recycle()
            LoadedAtlas(baseName, texId, manifest, fromOtaOverride = false)
        } catch (ex: Exception) {
            Log.e(TAG, "Failed to load bundled atlas $baseName", ex)
            null
        }
    }

    private fun tryFindOverridePair(baseName: String, overridesDir: File?): Pair<File, File>? {
        if (overridesDir == null || !overridesDir.isDirectory) return null
        val candidates = listOf(
            File(overridesDir, "assets/atlases"),
            File(overridesDir, "atlases"),
            overridesDir,
        )
        for (dir in candidates) {
            val png = File(dir, "$baseName.png")
            val json = File(dir, "$baseName.json")
            if (png.isFile && json.isFile) {
                return png to json
            }
        }
        return null
    }

    private fun decodeRawRgbaBitmap(bytes: ByteArray): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            // Atlases are pre-premultiplied during offline build; prevent double premultiplication.
            inPremultiplied = false
            inScaled = false
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun uploadTexture(bitmap: Bitmap): Int {
        val texIds = IntArray(1)
        GLES30.glGenTextures(1, texIds, 0)
        val texId = texIds[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        val buf = ByteBuffer.allocateDirect(bitmap.byteCount)
        bitmap.copyPixelsToBuffer(buf)
        buf.flip()
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            GLES30.GL_RGBA,
            bitmap.width,
            bitmap.height,
            0,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            buf,
        )
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return texId
    }

    companion object {
        private const val TAG = "AssetAtlasLoader"
    }
}
