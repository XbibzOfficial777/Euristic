package com.app.euristic.update


/**
 * Public contract of the in-app updater (engine side).
 *
 * The UI layer depends on these types exactly as declared here. All heavy
 * work (network, hashing, PackageInstaller) happens off the main thread;
 * [UpdateState] is emitted through a StateFlow whose download-progress
 * emissions are throttled (see UpdateManager), so collecting it in Compose
 * never recomposes per network chunk.
 */
enum class UpdateError {
    NETWORK,
    NO_RELEASE,
    INVALID_METADATA,
    PRERELEASE,
    NOT_NEWER,
    NO_ASSET_FOR_ABI,
    SIZE_MISMATCH,
    HASH_MISMATCH,
    PACKAGE_MISMATCH,
    VERSION_MISMATCH,
    SIGNER_MISMATCH,
    UNTRUSTED_HOST,
    INSTALL_PERMISSION,
    INSTALL_FAILED,
    CANCELLED,
    UNKNOWN,
}

/**
 * One downloadable release asset, fully validated against the update
 * manifest (exact asset name for the chosen ABI, size, SHA-256, and a
 * download URL on the trusted update host with the exact expected path).
 *
 * [versionCode] is the candidate APK's split versionCode
 * (baseVersionCode * 10 + ABI offset; universal offset 0), derived from
 * the manifest and re-checked against the downloaded APK before install.
 * It defaults to 0 only so state.json files written before the manifest
 * updater existed still load; such an offer is never treated as newer
 * and is dropped in favour of a fresh check.
 *
 * [changelog] is the manifest changelog verbatim; the UI renders it as-is
 * in the update sheet.
 */
data class UpdateInfo(
    val versionName: String,
    val changelog: String,
    val assetName: String,
    val abi: String,
    val sizeBytes: Long,
    val sha256: String,
    val downloadUrl: String,
    val versionCode: Long = 0L,
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(
        val info: UpdateInfo,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : UpdateState

    data class Paused(
        val info: UpdateInfo,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : UpdateState

    data class Downloaded(val info: UpdateInfo) : UpdateState
    data object Installing : UpdateState
    data class Failed(val error: UpdateError, val info: UpdateInfo?) : UpdateState
}

/** Extra read by MainActivity to open the update sheet from a notification tap. */
const val EXTRA_OPEN_UPDATE: String = "euristic_open_update"

