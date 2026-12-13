package dev.clashdev.game.ota

data class OtaFileEntry(
    val path: String,
    val sha256: String,
)

data class OtaManifest(
    val manifestVersion: Int,
    val appVersionCode: Int,
    val appVersionName: String,
    val minAppVersionCode: Int,
    val schemaVersion: Int,
    val dataPatchVersion: Int,
    val engineVersion: Int,
    val apkUrl: String?,
    val apkSha256: String?,
    val dataFiles: List<OtaFileEntry>,
    val assetPacks: List<OtaFileEntry>,
)

sealed interface ManifestVerifyResult {
    data class Accepted(val manifest: OtaManifest) : ManifestVerifyResult

    sealed interface Rejected : ManifestVerifyResult {
        val reason: String
    }

    data class InvalidSignature(override val reason: String) : Rejected
    data class UnsupportedSchema(override val reason: String) : Rejected
    data class UnsupportedEngine(override val reason: String) : Rejected
    data class AppTooOld(override val reason: String) : Rejected
    data class InvalidManifest(override val reason: String) : Rejected
}

sealed interface BundleInstallResult {
    data class Success(val patchVersion: Int) : BundleInstallResult
    data class Failure(val reason: String) : BundleInstallResult
}

data class AvailableAppUpdate(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String?,
    val apkSha256: String?,
    val supportsInAppInstall: Boolean,
)

sealed interface OtaStatus {
    data object Idle : OtaStatus
    data object Checking : OtaStatus
    data object UpToDate : OtaStatus
    data class BundleReadyNextRestart(val patchVersion: Int) : OtaStatus
    data object DownloadingApk : OtaStatus
    data class InstallError(val detail: String) : OtaStatus
    data object OfflineOrUnavailable : OtaStatus
}

sealed interface ApkInstallResult {
    data object Launched : ApkInstallResult
    data class Failed(val reason: String) : ApkInstallResult
}
