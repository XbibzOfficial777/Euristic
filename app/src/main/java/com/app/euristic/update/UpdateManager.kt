package com.app.euristic.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile

/**
 * Auto-updater engine: realtime checks (start / foreground / 45-minute
 * foreground loop / 6-hour WorkManager), resumable verified download in a
 * foreground service, and PackageInstaller install after strict APK
 * validation. All network/file work runs on Dispatchers.IO; nothing here
 * touches playback or holds a wakelock.
 */
class UpdateManager private constructor(context: Context) {
    private val appContext: Context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val transport = OkHttpUpdateTransport()
    private val updatesDir = File(appContext.filesDir, "updates")
    private val store = UpdateStateStore(File(updatesDir, "state.json"))

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    @Volatile
    private var persisted: PersistedUpdate = PersistedUpdate()

    @Volatile
    private var downloadJob: Job? = null

    @Volatile
    private var checkJob: Job? = null

    @Volatile
    private var stopRequest: DownloadStop = DownloadStop.NONE

    private val checkMutex = Mutex()

    // Held from the synchronous install() tap until the install coroutine
    // exits on any path; state only becomes Installing after validation,
    // so without this a double tap starts two PackageInstaller sessions.
    private val installGuard = AtomicBoolean(false)

    private val restoreDeferred: Deferred<Unit> = scope.async { restore() }

    init {
        // Realtime while the process lives: re-check every 45 minutes.
        // The 15-minute foreground throttle and the busy-state guard keep
        // this from ever stacking requests.
        scope.launch {
            while (isActive) {
                delay(FOREGROUND_LOOP_MS)
                check(manual = false)
            }
        }
    }

    // ------------------------------------------------------------------ API

    fun check(manual: Boolean = false) {
        if (checkJob?.isActive == true) return
        checkJob = scope.launch { checkInternal(manual, fromWorker = false) }
    }

    fun startDownload() {
        val info = currentInfo() ?: return
        if (_state.value is UpdateState.Downloaded) return
        if (_state.value is UpdateState.Failed) {
            _state.value = UpdateState.Available(info)
        }
        // The service owns the foreground notification; beginDownload is
        // also called by the service, and is a no-op if already running.
        val intent = Intent(appContext, UpdateDownloadService::class.java)
            .setAction(UpdateDownloadService.ACTION_START)
        val started = runCatching {
            ContextCompat.startForegroundService(appContext, intent)
        }.isSuccess
        if (!started) {
            // Background-start restriction: still download in-process; the
            // state flow drives the UI, notification just is not foreground.
            beginDownload()
        }
    }

    fun pauseDownload() {
        if (downloadJob?.isActive != true) return
        stopRequest = DownloadStop.PAUSE
        transport.cancelInFlight()
    }

    fun resumeDownload() = startDownload()

    fun cancelDownload() {
        val info = currentInfo()
        if (downloadJob?.isActive == true) {
            stopRequest = DownloadStop.CANCEL
            transport.cancelInFlight()
            // The download coroutine performs cleanup on the Cancelled
            // outcome; state returns to Available so the user can retry.
        } else {
            scope.launch {
                restoreDeferred.await()
                if (info != null) {
                    partFile(info).delete()
                    apkFile(info).delete()
                }
                persist { it.copy(info = info, etag = null, status = STATUS_AVAILABLE) }
                UpdateNotifications.cancel(appContext)
                _state.value = if (info != null) {
                    UpdateState.Available(info)
                } else {
                    UpdateState.Idle
                }
            }
        }
    }

    fun install(context: Context) {
        // Capture info + take the guard atomically against a check
        // applying a newer offer (same lock), synchronously on the tap:
        // a second tap loses the CAS and never launches a second session.
        // After commit the guard releases but state is Installing, which
        // blocks taps until the receiver reports success/failure/abort.
        val info = synchronized(this) {
            if (_state.value is UpdateState.Installing) return
            val current = currentInfo() ?: return
            if (!installGuard.compareAndSet(false, true)) return
            current
        }
        scope.launch {
            try {
                restoreDeferred.await()
                installInternal(context, info)
            } finally {
                installGuard.set(false)
            }
        }
    }

    fun cleanupOldApks() {
        scope.launch {
            restoreDeferred.await()
            cleanupInternal()
        }
    }

    fun onAppForeground() {
        scope.launch {
            restoreDeferred.await()
            cleanupInternal()
            val lastCheck = persisted.lastCheckMs
            if (System.currentTimeMillis() - lastCheck >= FOREGROUND_THROTTLE_MS) {
                checkInternal(manual = false, fromWorker = false)
            }
        }
    }

    fun schedulePeriodicChecks() {
        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(6, TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        // KEEP: re-scheduling on every app start must not push the period out.
        WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    // ------------------------------------------------------------- internal

    internal fun currentInfo(): UpdateInfo? = when (val current = _state.value) {
        is UpdateState.Available -> current.info
        is UpdateState.Downloading -> current.info
        is UpdateState.Paused -> current.info
        is UpdateState.Downloaded -> current.info
        is UpdateState.Failed -> current.info
        else -> persisted.info
    }

    internal suspend fun checkFromWorker(): Boolean {
        // Returns true when WorkManager should retry (transient network).
        val outcome = checkInternal(manual = false, fromWorker = true)
        return outcome == UpdateError.NETWORK
    }

    /**
     * Download/install in flight, including the windows before state
     * becomes Downloading/Installing. Call under synchronized(this) when
     * the verdict must stay true while acting on it (check start/apply).
     */
    private fun downloadOrInstallBusy(): Boolean =
        downloadJob?.isActive == true || installGuard.get() ||
            _state.value is UpdateState.Downloading ||
            _state.value is UpdateState.Installing

    /** Starts the download coroutine if not already running. Service entry. */
    internal fun beginDownload() {
        synchronized(this) {
            if (downloadJob?.isActive == true) return
            val info = currentInfo() ?: return
            if (_state.value is UpdateState.Downloaded) return
            stopRequest = DownloadStop.NONE
            // Downloading synchronously, before the coroutine/restore
            // await: a check starting or applying meanwhile must see the
            // download as in flight, not replace the offer under it.
            _state.value = UpdateState.Downloading(info, partFile(info).length(), info.sizeBytes)
            downloadJob = scope.launch {
                restoreDeferred.await()
                downloadInternal(info)
            }
        }
    }

    internal fun onInstallResult(success: Boolean, aborted: Boolean) {
        scope.launch {
            restoreDeferred.await()
            val info = currentInfo()
            when {
                success -> {
                    // The new version normally replaces this process; if we
                    // are still alive (debug side-by-side install), clean up.
                    cleanupInternal()
                    _state.value = UpdateState.UpToDate
                }
                aborted -> _state.value =
                    UpdateState.Failed(UpdateError.CANCELLED, info)
                else -> {
                    _state.value = UpdateState.Failed(UpdateError.INSTALL_FAILED, info)
                    UpdateNotifications.notifyFailed(appContext, info)
                }
            }
        }
    }

    private fun restore() {
        updatesDir.mkdirs()
        persisted = store.load()
        cleanupInternal()
        val info = persisted.info ?: return
        val installed = installedVersion() ?: return
        val offered = SemVer.parseVersionName(info.versionName) ?: return
        if (offered <= installed) {
            persist { it.copy(info = null, etag = null, status = null) }
            return
        }
        _state.value = when {
            apkFile(info).exists() -> UpdateState.Downloaded(info)
            partFile(info).length() > 0L -> UpdateState.Paused(
                info, partFile(info).length(), info.sizeBytes,
            )
            else -> UpdateState.Available(info)
        }
    }

    private suspend fun checkInternal(manual: Boolean, fromWorker: Boolean): UpdateError? {
        if (!checkMutex.tryLock()) return null
        try {
            return checkInternalLocked(manual, fromWorker)
        } finally {
            checkMutex.unlock()
        }
    }

    private suspend fun checkInternalLocked(manual: Boolean, fromWorker: Boolean): UpdateError? {
        restoreDeferred.await()
        // Never disturb an in-flight download/install. Paused/Downloaded
        // still re-check: a newer release must replace the old offer, and
        // the Available branch rebuilds Paused/Downloaded for the same one.
        // Busy check + Checking under the same lock beginDownload/install
        // take, so neither can slip between the check and the state set.
        val previous = synchronized(this) {
            if (downloadOrInstallBusy()) return null
            _state.value.also { _state.value = UpdateState.Checking }
        }
        val result = try {
            fetchLatest()
        } catch (e: UntrustedHostException) {
            CheckFetch.Err(UpdateError.UNTRUSTED_HOST)
        } catch (e: IOException) {
            CheckFetch.Err(UpdateError.NETWORK)
        }
        persist { it.copy(lastCheckMs = System.currentTimeMillis()) }
        // Apply under the beginDownload/install lock: if either started
        // during the fetch it owns state + persisted info, and this result
        // (possibly a newer offer) must not replace it mid-flight; the
        // next check re-offers it. Without this, downloadInternal would
        // later overwrite the new offer with its captured old info.
        synchronized(this) {
            if (downloadOrInstallBusy()) return null
            return when (result) {
                is CheckFetch.Err -> {
                    // Automatic checks fail quietly (keep prior state); only a
                    // manual check surfaces the error to the user.
                    _state.value = if (manual) {
                        UpdateState.Failed(result.error, currentInfo())
                    } else if (previous is UpdateState.Checking) {
                        UpdateState.Idle
                    } else {
                        previous
                    }
                    result.error
                }
                CheckFetch.UpToDate -> {
                    // cleanupInternal also drops a persisted offer that is no
                    // longer newer than the installed version.
                    cleanupInternal()
                    _state.value = UpdateState.UpToDate
                    null
                }
                is CheckFetch.Available -> {
                    val info = result.info
                    val sameAsPersisted = persisted.info?.assetName == info.assetName &&
                        persisted.info?.sha256 == info.sha256
                    val etag = if (sameAsPersisted) persisted.etag else null
                    if (!sameAsPersisted) {
                        // A different asset than the partial on disk: the old
                        // offer's files must not resume or linger.
                        partFile(info).delete()
                        persisted.info?.let { old ->
                            if (old.assetName != info.assetName) {
                                partFile(old).delete()
                                apkFile(old).delete()
                            }
                        }
                    }
                    val nextState = when {
                        apkFile(info).exists() -> UpdateState.Downloaded(info)
                        partFile(info).length() > 0L -> UpdateState.Paused(
                            info, partFile(info).length(), info.sizeBytes,
                        )
                        else -> UpdateState.Available(info)
                    }
                    persist {
                        it.copy(
                            info = info,
                            etag = etag,
                            status = when (nextState) {
                                is UpdateState.Downloaded -> STATUS_DOWNLOADED
                                is UpdateState.Paused -> STATUS_PAUSED
                                else -> STATUS_AVAILABLE
                            },
                        )
                    }
                    _state.value = nextState
                    if (fromWorker && persisted.lastOfferedVersion != info.versionName) {
                        UpdateNotifications.notifyAvailable(appContext, info)
                        persist { it.copy(lastOfferedVersion = info.versionName) }
                    }
                    null
                }
            }
        }
    }

    private sealed interface CheckFetch {
        data class Available(val info: UpdateInfo) : CheckFetch
        data object UpToDate : CheckFetch
        data class Err(val error: UpdateError) : CheckFetch
    }

    /** Blocking; call on IO. Throws IOException on transport failure. */
    private fun fetchLatest(): CheckFetch {
        val installed = installedVersion()
            ?: return CheckFetch.Err(UpdateError.UNKNOWN)
        val metadataJson = transport.get(
            UpdateLogic.LATEST_RELEASE_URL,
            mapOf(
                "Accept" to "application/vnd.github+json",
                "User-Agent" to "Euristic",
            ),
            UpdateLogic.apiHosts(),
        ).use { response ->
            when (response.status) {
                200 -> readCapped(response.body).toString(Charsets.UTF_8)
                404 -> return CheckFetch.Err(UpdateError.NO_RELEASE)
                else -> return CheckFetch.Err(UpdateError.NETWORK)
            }
        }
        val metadata = when (val parsed = UpdateLogic.parseReleaseMetadata(metadataJson)) {
            is UpdateLogic.MetadataResult.Ok -> parsed.metadata
            is UpdateLogic.MetadataResult.Err -> return CheckFetch.Err(parsed.error)
        }
        if (metadata.version <= installed) return CheckFetch.UpToDate
        // Fail before the second request when no asset fits this device.
        if (UpdateLogic.selectAsset(metadata, Build.SUPPORTED_ABIS.toList()) == null) {
            return CheckFetch.Err(UpdateError.NO_ASSET_FOR_ABI)
        }
        val sums = UpdateLogic.sumsAsset(metadata)
            ?: return CheckFetch.Err(UpdateError.INVALID_METADATA)
        if (!UpdateLogic.isTrustedDownloadUrl(sums.downloadUrl)) {
            return CheckFetch.Err(UpdateError.UNTRUSTED_HOST)
        }
        val sumsText = transport.get(
            sums.downloadUrl,
            mapOf("User-Agent" to "Euristic"),
            UpdateLogic.downloadHosts(),
        ).use { response ->
            if (response.status != 200) return CheckFetch.Err(UpdateError.NETWORK)
            readCapped(response.body).toString(Charsets.UTF_8)
        }
        return when (
            val built = UpdateLogic.buildUpdateInfo(
                metadata, sumsText, Build.SUPPORTED_ABIS.toList(), installed,
            )
        ) {
            is UpdateLogic.InfoResult.Ok -> CheckFetch.Available(built.info)
            UpdateLogic.InfoResult.UpToDate -> CheckFetch.UpToDate
            is UpdateLogic.InfoResult.Err -> CheckFetch.Err(built.error)
        }
    }

    /** Metadata/SHA256SUMS are small; cap reads so a hostile body cannot OOM. */
    private fun readCapped(input: java.io.InputStream): ByteArray {
        val buffer = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(chunk)
            if (read < 0) break
            if (buffer.size() + read > MAX_METADATA_BYTES) {
                throw IOException("Response too large")
            }
            buffer.write(chunk, 0, read)
        }
        return buffer.toByteArray()
    }

    private fun downloadInternal(info: UpdateInfo) {
        val part = partFile(info)
        _state.value = UpdateState.Downloading(info, part.length(), info.sizeBytes)
        var lastEmitMs = 0L
        val downloader = UpdateDownloader(transport, sleeper = { delayMs ->
            // Interruptible backoff: pause/cancel react within 100 ms even
            // while waiting out a 60 s retry delay.
            var remaining = delayMs
            while (remaining > 0L && stopRequest == DownloadStop.NONE) {
                val slice = minOf(remaining, 100L)
                Thread.sleep(slice)
                remaining -= slice
            }
        })
        val outcome = downloader.download(
            info = info,
            partFile = part,
            initialEtag = persisted.etag,
            stopSignal = { stopRequest },
            onEtag = { etag -> persist { it.copy(etag = etag) } },
            onProgress = { downloaded, total ->
                // Throttle state emissions: progress UI/notification update
                // at most twice a second, never per network chunk.
                val now = System.currentTimeMillis()
                if (now - lastEmitMs >= PROGRESS_THROTTLE_MS || downloaded == total) {
                    lastEmitMs = now
                    _state.value = UpdateState.Downloading(info, downloaded, total)
                }
            },
        )
        when (outcome) {
            is DownloadOutcome.Completed -> {
                val apk = apkFile(info)
                if (apk.exists()) apk.delete()
                val renamed = part.renameTo(apk)
                if (!renamed) {
                    _state.value = UpdateState.Failed(UpdateError.UNKNOWN, info)
                    UpdateNotifications.notifyFailed(appContext, info)
                    return
                }
                persist { it.copy(info = info, etag = outcome.etag, status = STATUS_DOWNLOADED) }
                _state.value = UpdateState.Downloaded(info)
                UpdateNotifications.notifyReady(appContext, info)
            }
            is DownloadOutcome.Paused -> {
                persist { it.copy(info = info, status = STATUS_PAUSED) }
                _state.value = UpdateState.Paused(info, outcome.downloadedBytes, info.sizeBytes)
            }
            DownloadOutcome.Cancelled -> {
                part.delete()
                persist { it.copy(info = info, etag = null, status = STATUS_AVAILABLE) }
                UpdateNotifications.cancel(appContext)
                _state.value = UpdateState.Available(info)
            }
            is DownloadOutcome.Failed -> {
                if (!outcome.resumable) part.delete()
                persist {
                    it.copy(
                        info = info,
                        etag = if (outcome.resumable) it.etag else null,
                        status = if (outcome.resumable) STATUS_PAUSED else STATUS_AVAILABLE,
                    )
                }
                _state.value = UpdateState.Failed(outcome.error, info)
                UpdateNotifications.notifyFailed(appContext, info)
            }
        }
    }

    private fun installInternal(context: Context, info: UpdateInfo) {
        val apk = apkFile(info)
        if (!apk.exists()) {
            _state.value = UpdateState.Failed(UpdateError.UNKNOWN, info)
            return
        }
        // API 26+ (minSdk 26): unknown-sources permission per app.
        if (!context.packageManager.canRequestPackageInstalls()) {
            _state.value = UpdateState.Failed(UpdateError.INSTALL_PERMISSION, info)
            return
        }
        val validationError = validateApk(apk, info)
        if (validationError != null) {
            if (validationError == UpdateError.HASH_MISMATCH ||
                validationError == UpdateError.SIZE_MISMATCH
            ) {
                apk.delete()
                persist { it.copy(info = info, etag = null, status = STATUS_AVAILABLE) }
            }
            _state.value = UpdateState.Failed(validationError, info)
            UpdateNotifications.notifyFailed(appContext, info)
            return
        }
        _state.value = UpdateState.Installing
        try {
            val installer = appContext.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL,
            ).apply {
                setAppPackageName(UpdateLogic.RELEASE_PACKAGE)
                setSize(apk.length())
            }
            val sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                FileInputStream(apk).use { input ->
                    session.openWrite(info.assetName, 0L, apk.length()).use { output ->
                        input.copyTo(output, 64 * 1024)
                        session.fsync(output)
                    }
                }
                val receiverIntent = Intent(appContext, UpdateInstallReceiver::class.java)
                // FLAG_MUTABLE is required here: PackageInstaller fills the
                // status extras into this intent. The receiver is explicit
                // and exported=false, so no other app can send to it.
                val pendingIntent = PendingIntent.getBroadcast(
                    appContext,
                    sessionId,
                    receiverIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                session.commit(pendingIntent.intentSender)
            }
        } catch (e: IOException) {
            _state.value = UpdateState.Failed(UpdateError.INSTALL_FAILED, info)
            UpdateNotifications.notifyFailed(appContext, info)
        } catch (e: SecurityException) {
            _state.value = UpdateState.Failed(UpdateError.INSTALL_FAILED, info)
            UpdateNotifications.notifyFailed(appContext, info)
        }
        // Result arrives in UpdateInstallReceiver, which launches the
        // confirmation intent with FLAG_ACTIVITY_NEW_TASK.
    }

    /** Null = valid. Re-verifies size/hash, then archive metadata + ABI. */
    private fun validateApk(apk: File, info: UpdateInfo): UpdateError? {
        if (apk.length() != info.sizeBytes) return UpdateError.SIZE_MISMATCH
        if (!UpdateLogic.sha256Hex(apk).equals(info.sha256, ignoreCase = true)) {
            return UpdateError.HASH_MISMATCH
        }
        val archive = archivePackageInfo(apk.absolutePath)
            ?: return UpdateError.INVALID_METADATA
        val installed = installedPackageInfo()
        val metadataError = UpdateLogic.validateApkMetadata(
            info = info,
            apkPackage = archive.packageName,
            apkVersionName = archive.versionName,
            apkVersionCode = longVersionCode(archive),
            apkSigners = signerHashes(archive, currentOnly = true),
            installedPackage = appContext.packageName,
            installedVersionName = installed?.versionName,
            installedVersionCode = installed?.let { longVersionCode(it) } ?: 0L,
            installedSignerHistory = installed?.let {
                signerHashes(it, currentOnly = false)
            } ?: emptySet(),
        )
        if (metadataError != null) return metadataError
        val entryAbis = try {
            ZipFile(apk).use { zip ->
                zip.entries().asSequence()
                    .map { it.name }
                    .filter { it.startsWith("lib/") }
                    .mapNotNull { it.split('/').getOrNull(1) }
                    .toSet()
            }
        } catch (e: IOException) {
            return UpdateError.INVALID_METADATA
        }
        return if (
            UpdateLogic.nativeAbiOk(entryAbis, info.abi, Build.SUPPORTED_ABIS.toList())
        ) {
            null
        } else {
            UpdateError.NO_ASSET_FOR_ABI
        }
    }

    private fun cleanupInternal() {
        val installed = installedVersion() ?: return
        updatesDir.listFiles()?.forEach { file ->
            if (file.isFile && UpdateLogic.shouldDeleteCachedFile(file.name, installed)) {
                file.delete()
            }
        }
        val info = persisted.info
        if (info != null) {
            val offered = SemVer.parseVersionName(info.versionName)
            if (offered == null || offered <= installed) {
                persist { it.copy(info = null, etag = null, status = null) }
                if (_state.value is UpdateState.Downloaded ||
                    _state.value is UpdateState.Available ||
                    _state.value is UpdateState.Paused
                ) {
                    _state.value = UpdateState.UpToDate
                }
            }
        }
    }

    // ------------------------------------------------------------ plumbing

    private fun partFile(info: UpdateInfo): File = File(updatesDir, info.assetName + ".part")

    private fun apkFile(info: UpdateInfo): File = File(updatesDir, info.assetName)

    @Synchronized
    private fun persist(transform: (PersistedUpdate) -> PersistedUpdate) {
        persisted = transform(persisted)
        store.save(persisted)
    }

    private fun installedVersion(): SemVer? =
        SemVer.parseVersionName(installedPackageInfo()?.versionName)

    private fun installedPackageInfo(): PackageInfo? = try {
        packageInfo(appContext.packageName)
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    private fun packageInfo(packageName: String): PackageInfo {
        val pm = appContext.packageManager
        val flags = signingFlags()
        return if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, flags)
        }
    }

    private fun archivePackageInfo(path: String): PackageInfo? {
        val pm = appContext.packageManager
        val flags = signingFlags()
        return if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(path, flags)
        }
    }

    private fun signingFlags(): Int = if (Build.VERSION.SDK_INT >= 28) {
        PackageManager.GET_SIGNING_CERTIFICATES
    } else {
        @Suppress("DEPRECATION")
        PackageManager.GET_SIGNATURES
    }

    private fun longVersionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }

    /**
     * SHA-256 of signer certs on API 28+. Candidate: current signers only
     * (its history may contain a rotated-to key the installed app has never
     * seen). Installed: full history, so a legitimately rotated candidate
     * signer is recognised.
     */
    private fun signerHashes(info: PackageInfo, currentOnly: Boolean): Set<String> {
        val certs: List<ByteArray> = if (Build.VERSION.SDK_INT >= 28) {
            val signingInfo = info.signingInfo ?: return emptySet()
            val signers = if (currentOnly || signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
            signers.map { it.toByteArray() }
        } else {
            @Suppress("DEPRECATION")
            info.signatures?.map { it.toByteArray() } ?: emptyList()
        }
        return certs.map { UpdateLogic.sha256Hex(it) }.toSet()
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "euristic-update-check"
        private const val FOREGROUND_THROTTLE_MS = 15L * 60L * 1000L
        private const val FOREGROUND_LOOP_MS = 45L * 60L * 1000L
        private const val PROGRESS_THROTTLE_MS = 500L
        private const val MAX_METADATA_BYTES = 4 * 1024 * 1024
        private const val STATUS_AVAILABLE = "available"
        private const val STATUS_PAUSED = "paused"
        private const val STATUS_DOWNLOADED = "downloaded"

        @Volatile
        private var instance: UpdateManager? = null

        fun get(context: Context): UpdateManager =
            instance ?: synchronized(this) {
                instance ?: UpdateManager(context).also { instance = it }
            }
    }
}
