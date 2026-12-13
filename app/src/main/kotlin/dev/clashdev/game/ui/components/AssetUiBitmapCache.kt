package dev.clashdev.game.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import dev.clashdev.game.render.AtlasManifest
import java.io.File

/**
 * Lazy LRU cache for UI icons, textures, crests, portraits, and screen-scoped backgrounds
 * keyed strictly by `assets/ui/ui_manifest.json` primary keys and aliases.
 */
object AssetUiBitmapCache {
    private const val MANIFEST_PATH = "ui/ui_manifest.json"
    private const val CACHE_BYTES = 8 * 1024 * 1024

    @Volatile
    private var manifest: AtlasManifest? = null

    @Volatile
    private var overrideRoot: File? = null

    private val lock = Any()
    private val cache = object : LruCache<String, CachedBitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: CachedBitmap): Int =
            value.bitmap.byteCount.coerceAtLeast(1)
    }

    private class CachedBitmap(
        val bitmap: Bitmap,
        val imageBitmap: ImageBitmap = bitmap.asImageBitmap(),
    )

    fun setOverrideDir(dir: File?) {
        overrideRoot = dir
    }

    private fun getManifest(context: Context): AtlasManifest? {
        manifest?.let { return it }
        synchronized(lock) {
            manifest?.let { return it }
            val loaded = try {
                val text = context.assets.open(MANIFEST_PATH).bufferedReader().use { it.readText() }
                AtlasManifest.parse(text)
            } catch (_: Exception) {
                null
            }
            manifest = loaded
            return loaded
        }
    }

    fun resolveAssetFilePath(context: Context, key: String): String? {
        val m = getManifest(context) ?: return null
        return m.resolve(key)?.file
    }

    fun getBitmap(context: Context, key: String): ImageBitmap? {
        val filePath = resolveAssetFilePath(context, key) ?: return null
        cache.get(filePath)?.let { return it.imageBitmap }
        val bmp = decodeStream(context, filePath, inSampleSize = 1) ?: return null
        val wrapped = CachedBitmap(bmp)
        cache.put(filePath, wrapped)
        return wrapped.imageBitmap
    }

    fun decodeSampledBackground(
        context: Context,
        key: String,
        maxWidthPx: Int,
        maxHeightPx: Int,
    ): Bitmap? {
        val filePath = resolveAssetFilePath(context, key) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openBytes(context, filePath)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val reqW = maxWidthPx.coerceAtLeast(320)
        val reqH = maxHeightPx.coerceAtLeast(180)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= reqW && bounds.outHeight / (sample * 2) >= reqH) {
            sample *= 2
        }
        return decodeStream(context, filePath, sample)
    }

    private fun openBytes(context: Context, relAssetPath: String) = try {
        val ov = overrideRoot?.let { root ->
            File(root, "assets/$relAssetPath").takeIf { it.isFile }
                ?: File(root, relAssetPath).takeIf { it.isFile }
        }
        ov?.inputStream() ?: context.assets.open(relAssetPath)
    } catch (_: Exception) {
        null
    }

    private fun decodeStream(context: Context, relAssetPath: String, inSampleSize: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize.coerceAtLeast(1)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return openBytes(context, relAssetPath)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        }
    }

    fun clearAllForTests() {
        cache.evictAll()
        manifest = null
    }
}

@Composable
fun rememberUiAssetBitmap(key: String?): ImageBitmap? {
    if (key.isNullOrBlank()) return null
    val context = LocalContext.current.applicationContext
    return remember(key) {
        AssetUiBitmapCache.getBitmap(context, key)
    }
}

@Composable
fun rememberUiBackgroundBitmap(
    key: String,
    maxWidthPx: Int,
    maxHeightPx: Int,
): ImageBitmap? {
    val context = LocalContext.current.applicationContext
    var rawBitmap by remember(key, maxWidthPx, maxHeightPx) { mutableStateOf<Bitmap?>(null) }
    DisposableEffect(key, maxWidthPx, maxHeightPx) {
        val decoded = AssetUiBitmapCache.decodeSampledBackground(context, key, maxWidthPx, maxHeightPx)
        rawBitmap = decoded
        onDispose {
            rawBitmap = null
            decoded?.recycle()
        }
    }
    return remember(rawBitmap) { rawBitmap?.asImageBitmap() }
}
