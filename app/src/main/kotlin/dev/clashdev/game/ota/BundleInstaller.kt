package dev.clashdev.game.ota

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.ZipInputStream
import javax.net.ssl.HttpsURLConnection

/**
 * Downloads, hash-verifies, safely unpacks, and atomically swaps OTA bundles (SPEC §27.3).
 */
class BundleInstaller(
    private val dlcCacheDir: File,
    private val downloader: FileDownloader = HttpsFileDownloader,
) {
    fun interface FileDownloader {
        fun downloadToFile(url: String, destFile: File, maxBytes: Long): Boolean
    }

    fun installBundle(
        manifestBytes: ByteArray,
        signatureB64: String,
        manifest: OtaManifest,
        manifestBaseUrl: String,
    ): BundleInstallResult {
        val requiredPaths = setOf("configs/game_config.json", "configs/campaign_levels.json")
        val presentPaths = manifest.dataFiles.mapTo(HashSet()) { it.path }
        if (!presentPaths.containsAll(requiredPaths)) {
            return BundleInstallResult.Failure("Bundle missing required config files")
        }

        val stagingRoot = File(dlcCacheDir, "staging")
        val stagingDir = File(stagingRoot, manifest.dataPatchVersion.toString())
        val currentDir = File(dlcCacheDir, "current")
        val previousDir = File(dlcCacheDir, "previous")

        stagingDir.deleteRecursively()
        if (!stagingDir.mkdirs()) {
            return BundleInstallResult.Failure("Failed to create staging directory")
        }

        return try {
            File(stagingDir, "manifest.json").writeBytes(manifestBytes)
            File(stagingDir, "manifest.json.sig").writeText(signatureB64.trim(), Charsets.UTF_8)

            val allEntries = manifest.dataFiles + manifest.assetPacks
            for (entry in allEntries) {
                val entryUrl = resolveEntryUrl(manifestBaseUrl, entry.path)
                    ?: return cleanupFail(stagingDir, "Invalid entry URL for ${entry.path}")
                val destFile = resolveSafeChild(stagingDir, entry.path)
                    ?: return cleanupFail(stagingDir, "Unsafe destination path ${entry.path}")
                destFile.parentFile?.mkdirs()

                if (!downloader.downloadToFile(entryUrl, destFile, MAX_SINGLE_FILE_BYTES)) {
                    return cleanupFail(stagingDir, "Failed downloading ${entry.path}")
                }
                val actualSha = ManifestVerifier.sha256Hex(destFile)
                if (!actualSha.equals(entry.sha256, ignoreCase = true)) {
                    return cleanupFail(stagingDir, "SHA-256 mismatch for ${entry.path}")
                }
            }

            if (manifest.assetPacks.isNotEmpty()) {
                val unpackedDir = File(stagingDir, "unpacked")
                for (pack in manifest.assetPacks) {
                    if (pack.path.lowercase().endsWith(".zip")) {
                        val zipFile = resolveSafeChild(stagingDir, pack.path)
                            ?: return cleanupFail(stagingDir, "Invalid pack path ${pack.path}")
                        extractZipSafely(zipFile, unpackedDir, MAX_UNPACKED_BYTES)
                    }
                }
            }

            previousDir.deleteRecursively()
            var movedCurrentToPrevious = false
            if (currentDir.exists()) {
                if (!currentDir.renameTo(previousDir)) {
                    return cleanupFail(stagingDir, "Failed moving previous bundle")
                }
                movedCurrentToPrevious = true
            }

            if (!stagingDir.renameTo(currentDir)) {
                if (movedCurrentToPrevious && previousDir.exists()) {
                    previousDir.renameTo(currentDir)
                }
                return cleanupFail(stagingDir, "Failed activating staged bundle")
            }

            previousDir.deleteRecursively()
            if (stagingRoot.exists() && stagingRoot.listFiles()?.isEmpty() == true) {
                stagingRoot.delete()
            }
            BundleInstallResult.Success(manifest.dataPatchVersion)
        } catch (e: Exception) {
            cleanupFail(stagingDir, e.message ?: "Bundle installation failed")
        }
    }

    private fun cleanupFail(stagingDir: File, reason: String): BundleInstallResult.Failure {
        stagingDir.deleteRecursively()
        return BundleInstallResult.Failure(reason)
    }

    private fun resolveSafeChild(rootDir: File, relativePath: String): File? {
        if (!ManifestVerifier.isSafeRelativePath(relativePath)) return null
        val rootCanonical = rootDir.canonicalPath
        val prefix = if (rootCanonical.endsWith(File.separator)) rootCanonical else rootCanonical + File.separator
        val candidate = File(rootDir, relativePath)
        val candCanonical = candidate.canonicalPath
        return if (candCanonical.startsWith(prefix)) candidate else null
    }

    private fun resolveEntryUrl(manifestUrl: String, entryPath: String): String? {
        if (!ManifestVerifier.isSafeRelativePath(entryPath)) return null
        return try {
            val base = URI(manifestUrl)
            if (!base.scheme.equals("https", ignoreCase = true)) return null
            val resolved = base.resolve(entryPath).toString()
            if (resolved.startsWith("https://")) resolved else null
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val FILE_TIMEOUT_MS = 15_000
        const val MAX_SINGLE_FILE_BYTES = 64L * 1024L * 1024L
        const val MAX_UNPACKED_BYTES = 64L * 1024L * 1024L
        private const val MAX_HTTPS_REDIRECTS = 5
        private const val POSIX_FILE_TYPE_MASK = 0xF000
        private const val POSIX_SYMLINK_TYPE = 0xA000
        private const val ZIP_EOCD_SIG = 0x06054B50
        private const val ZIP_CD_SIG = 0x02014B50

        object HttpsFileDownloader : FileDownloader {
            override fun downloadToFile(url: String, destFile: File, maxBytes: Long): Boolean {
                var currentUrl = url
                for (hop in 0..MAX_HTTPS_REDIRECTS) {
                    if (!currentUrl.startsWith("https://")) return false
                    val conn = (URL(currentUrl).openConnection() as? HttpsURLConnection) ?: return false
                    var redirectTarget: String? = null
                    try {
                        conn.connectTimeout = FILE_TIMEOUT_MS
                        conn.readTimeout = FILE_TIMEOUT_MS
                        conn.instanceFollowRedirects = false
                        conn.requestMethod = "GET"
                        conn.connect()
                        val code = conn.responseCode
                        if (code in listOf(
                                HttpURLConnection.HTTP_MOVED_PERM,
                                HttpURLConnection.HTTP_MOVED_TEMP,
                                307,
                                308,
                            )
                        ) {
                            val loc = conn.getHeaderField("Location") ?: return false
                            redirectTarget = URI(currentUrl).resolve(loc).toString()
                        } else if (code == HttpURLConnection.HTTP_OK) {
                            conn.inputStream.use { input ->
                                BufferedOutputStream(FileOutputStream(destFile)).use { output ->
                                    val buf = ByteArray(8192)
                                    var total = 0L
                                    while (true) {
                                        val n = input.read(buf)
                                        if (n <= 0) break
                                        total += n
                                        if (total > maxBytes) {
                                            return false
                                        }
                                        output.write(buf, 0, n)
                                    }
                                    output.flush()
                                }
                            }
                            return true
                        } else {
                            return false
                        }
                    } finally {
                        conn.disconnect()
                    }
                    currentUrl = redirectTarget
                }
                return false
            }
        }

        /**
         * Safely unpacks [zipFile] into [targetDir], rejecting zip-slip, absolute paths,
         * POSIX symlinks, and unpacked payloads exceeding [maxUnpackedBytes] (SPEC §27.3).
         */
        fun extractZipSafely(
            zipFile: File,
            targetDir: File,
            maxUnpackedBytes: Long = MAX_UNPACKED_BYTES,
        ) {
            require(zipFile.exists() && zipFile.isFile) { "Zip file does not exist" }
            assertNoZipSymlinks(zipFile)

            if (!targetDir.exists() && !targetDir.mkdirs()) {
                throw IllegalStateException("Failed creating target directory")
            }
            val targetCanonical = targetDir.canonicalPath
            val targetPrefix =
                if (targetCanonical.endsWith(File.separator)) targetCanonical else targetCanonical + File.separator

            var totalUnpacked = 0L
            val buf = ByteArray(8192)
            ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val rawName = entry.name
                    val normalized = rawName.trimEnd('/')
                    if (rawName.isEmpty() ||
                        rawName.startsWith("/") ||
                        rawName.startsWith("\\") ||
                        rawName.contains('\\') ||
                        rawName.contains('\u0000') ||
                        normalized.split('/').any { it == ".." || it == "." }
                    ) {
                        throw IllegalArgumentException("Unsafe zip entry path: $rawName")
                    }

                    val outFile = File(targetDir, rawName)
                    val outCanonical = outFile.canonicalPath
                    val validTarget = if (entry.isDirectory) {
                        outCanonical == targetCanonical || outCanonical.startsWith(targetPrefix)
                    } else {
                        outCanonical.startsWith(targetPrefix)
                    }
                    if (!validTarget) {
                        throw IllegalArgumentException("Zip entry escapes target directory: $rawName")
                    }
                    if (Files.isSymbolicLink(outFile.toPath())) {
                        throw IllegalArgumentException("Symbolic link forbidden at destination: $rawName")
                    }

                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        if (Files.isSymbolicLink(outFile.toPath())) {
                            throw IllegalArgumentException("Symbolic link forbidden: $rawName")
                        }
                        BufferedOutputStream(FileOutputStream(outFile)).use { out ->
                            while (true) {
                                val n = zis.read(buf)
                                if (n <= 0) break
                                totalUnpacked += n
                                if (totalUnpacked > maxUnpackedBytes) {
                                    throw IllegalArgumentException("Unpacked zip exceeds $maxUnpackedBytes bytes limit")
                                }
                                out.write(buf, 0, n)
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }
        }

        private fun assertNoZipSymlinks(zipFile: File) {
            RandomAccessFile(zipFile, "r").use { raf ->
                val len = raf.length()
                if (len < 22L) {
                    throw IllegalArgumentException("Invalid zip archive")
                }
                val scanSize = minOf(len, 65_557L).toInt()
                val tailOffset = len - scanSize
                raf.seek(tailOffset)
                val tail = ByteArray(scanSize)
                raf.readFully(tail)
                val bbTail = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)

                var eocdRel = -1
                for (i in (scanSize - 22) downTo 0) {
                    if (bbTail.getInt(i) == ZIP_EOCD_SIG) {
                        val commentLen = bbTail.getShort(i + 20).toInt() and 0xFFFF
                        if (i + 22 + commentLen == scanSize) {
                            eocdRel = i
                            break
                        }
                    }
                }
                if (eocdRel < 0) {
                    throw IllegalArgumentException("Zip EOCD header missing")
                }

                val totalEntries = bbTail.getShort(eocdRel + 10).toInt() and 0xFFFF
                val cdSize = bbTail.getInt(eocdRel + 12).toLong() and 0xFFFFFFFFL
                val cdOffset = bbTail.getInt(eocdRel + 16).toLong() and 0xFFFFFFFFL
                if (cdOffset + cdSize > len || cdSize > 16L * 1024L * 1024L) {
                    throw IllegalArgumentException("Corrupt zip central directory")
                }

                raf.seek(cdOffset)
                val cdBytes = ByteArray(cdSize.toInt())
                raf.readFully(cdBytes)
                val cd = ByteBuffer.wrap(cdBytes).order(ByteOrder.LITTLE_ENDIAN)
                var pos = 0
                for (idx in 0 until totalEntries) {
                    if (pos + 46 > cdBytes.size || cd.getInt(pos) != ZIP_CD_SIG) {
                        throw IllegalArgumentException("Invalid zip central directory entry")
                    }
                    val externalAttr = cd.getInt(pos + 38)
                    val unixMode = (externalAttr ushr 16) and POSIX_FILE_TYPE_MASK
                    if (unixMode == POSIX_SYMLINK_TYPE) {
                        throw IllegalArgumentException("Symlink entry forbidden in zip archive")
                    }
                    val nameLen = cd.getShort(pos + 28).toInt() and 0xFFFF
                    val extraLen = cd.getShort(pos + 30).toInt() and 0xFFFF
                    val commentLen = cd.getShort(pos + 32).toInt() and 0xFFFF
                    pos += 46 + nameLen + extraLen + commentLen
                }
            }
        }
    }
}
