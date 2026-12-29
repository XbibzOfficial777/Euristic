package com.app.euristic.update

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * Blocking HTTP + file engine for the updater. No Android types: the
 * transport is an interface so resume/retry logic is unit-tested with a
 * fake, no MockWebServer dependency needed. Callers run this on IO.
 */
class UntrustedHostException(url: String) : IOException("Untrusted host: $url")

class TransportResponse(
    val status: Int,
    /** Header names lower-cased, first value wins. */
    val headers: Map<String, String>,
    val body: InputStream,
) : Closeable {
    fun header(name: String): String? = headers[name.lowercase()]
    override fun close() {
        try {
            body.close()
        } catch (e: IOException) {
            // Closing a consumed/cancelled body; nothing actionable.
        }
    }
}

interface UpdateTransport {
    /**
     * GET [url] following redirects manually: every hop (including the
     * first) must be https on [allowedHosts], else [UntrustedHostException].
     */
    fun get(url: String, headers: Map<String, String>, allowedHosts: Set<String>): TransportResponse

    /** Aborts the in-flight request so pause/cancel react immediately. */
    fun cancelInFlight()
}

class OkHttpUpdateTransport : UpdateTransport {
    // Redirects are followed by hand so each hop's host is validated;
    // OkHttp's automatic following would silently leave the allowlist.
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    @Volatile
    private var currentCall: okhttp3.Call? = null

    override fun cancelInFlight() {
        currentCall?.cancel()
    }

    override fun get(
        url: String,
        headers: Map<String, String>,
        allowedHosts: Set<String>,
    ): TransportResponse {
        var currentUrl = url
        var hops = 0
        while (true) {
            if (!UpdateLogic.isTrustedUrl(currentUrl, allowedHosts)) {
                throw UntrustedHostException(currentUrl)
            }
            val request = Request.Builder().url(currentUrl).apply {
                headers.forEach { (name, value) -> header(name, value) }
            }.build()
            val call = client.newCall(request)
            currentCall = call
            val response = try {
                call.execute()
            } finally {
                if (currentCall === call) currentCall = null
            }
            val location = response.header("Location")
            val isRedirect = response.code in REDIRECT_CODES && !location.isNullOrBlank()
            if (!isRedirect) {
                val body = response.body
                    ?: throw IOException("Empty response body for $currentUrl")
                val headerMap = mutableMapOf<String, String>()
                for (name in response.headers.names()) {
                    headerMap.putIfAbsent(name.lowercase(), response.header(name).orEmpty())
                }
                return TransportResponse(response.code, headerMap, body.byteStream())
            }
            response.close()
            hops++
            if (hops > MAX_REDIRECTS) throw IOException("Too many redirects for $url")
            // Resolve relative Locations against the current URL, then the
            // loop re-validates scheme+host before issuing the next request.
            currentUrl = request.url.resolve(location)?.toString()
                ?: throw IOException("Unresolvable redirect: $location")
        }
    }

    private companion object {
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        const val MAX_REDIRECTS = 5
    }
}

enum class DownloadStop { NONE, PAUSE, CANCEL }

sealed interface DownloadOutcome {
    data class Completed(val etag: String?) : DownloadOutcome
    data class Paused(val downloadedBytes: Long) : DownloadOutcome
    data object Cancelled : DownloadOutcome

    /** [resumable] keeps the .part file; non-resumable failures delete it. */
    data class Failed(val error: UpdateError, val resumable: Boolean) : DownloadOutcome
}

/**
 * Resumable download of one asset into a .part file, verified by size and
 * SHA-256 before it may be renamed to .apk by the caller.
 *
 * Resume rules: send Range + If-Range (when an ETag is known). A 200 reply
 * means the server ignored/refused the range (including ETag change), so
 * restart from zero. A 206 whose Content-Range does not start exactly at
 * the local offset, whose total disagrees with the metadata size, or whose
 * ETag changed mid-resume also restarts from zero. Restarts consume retry
 * attempts, so a hostile/broken server cannot loop forever.
 */
class UpdateDownloader(
    private val transport: UpdateTransport,
    private val sleeper: (Long) -> Unit = { Thread.sleep(it) },
    private val maxAttempts: Int = MAX_ATTEMPTS,
) {
    fun download(
        info: UpdateInfo,
        partFile: File,
        initialEtag: String?,
        stopSignal: () -> DownloadStop,
        onEtag: (String?) -> Unit,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): DownloadOutcome {
        partFile.parentFile?.mkdirs()
        if (partFile.length() > info.sizeBytes) partFile.delete()
        var etag = initialEtag
        var attempt = 0
        while (true) {
            when (stopSignal()) {
                DownloadStop.PAUSE -> return DownloadOutcome.Paused(partFile.length())
                DownloadStop.CANCEL -> return DownloadOutcome.Cancelled
                DownloadStop.NONE -> Unit
            }
            val offset = if (partFile.exists()) partFile.length() else 0L
            if (offset == info.sizeBytes && offset > 0L) {
                return verify(info, partFile, etag)
            }
            attempt++
            val outcome = try {
                attemptOnce(info, partFile, offset, etag, stopSignal, onProgress)
            } catch (e: UntrustedHostException) {
                return DownloadOutcome.Failed(UpdateError.UNTRUSTED_HOST, resumable = false)
            } catch (e: IOException) {
                when (stopSignal()) {
                    DownloadStop.PAUSE -> return DownloadOutcome.Paused(partFile.length())
                    DownloadStop.CANCEL -> return DownloadOutcome.Cancelled
                    DownloadStop.NONE -> AttemptResult.Retry(null)
                }
            }
            when (outcome) {
                is AttemptResult.Done -> {
                    etag = outcome.etag
                    onEtag(etag)
                    return verify(info, partFile, etag)
                }
                is AttemptResult.Stopped -> return outcome.outcome
                is AttemptResult.Fatal -> return outcome.outcome
                is AttemptResult.Restart -> {
                    etag = outcome.etag
                    onEtag(etag)
                    partFile.delete()
                    if (attempt >= maxAttempts) {
                        return DownloadOutcome.Failed(UpdateError.NETWORK, resumable = true)
                    }
                    // Restart immediately; the server already answered.
                }
                is AttemptResult.Retry -> {
                    if (outcome.etag != null) {
                        etag = outcome.etag
                        onEtag(etag)
                    }
                    if (attempt >= maxAttempts) {
                        return DownloadOutcome.Failed(UpdateError.NETWORK, resumable = true)
                    }
                    sleeper(UpdateLogic.backoffDelayMs(attempt))
                }
            }
        }
    }

    private sealed interface AttemptResult {
        data class Done(val etag: String?) : AttemptResult
        data class Restart(val etag: String?) : AttemptResult
        data class Stopped(val outcome: DownloadOutcome) : AttemptResult
        data class Fatal(val outcome: DownloadOutcome.Failed) : AttemptResult
        data class Retry(val etag: String?) : AttemptResult
    }

    private fun attemptOnce(
        info: UpdateInfo,
        partFile: File,
        offset: Long,
        etag: String?,
        stopSignal: () -> DownloadStop,
        onProgress: (Long, Long) -> Unit,
    ): AttemptResult {
        val headers = mutableMapOf("User-Agent" to "Euristic")
        if (offset > 0L) {
            headers["Range"] = "bytes=$offset-"
            if (!etag.isNullOrBlank()) headers["If-Range"] = etag
        }
        transport.get(info.downloadUrl, headers, UpdateLogic.trustedHosts()).use { response ->
            val responseEtag = response.header("etag")?.takeIf { it.isNotBlank() }
            when (response.status) {
                200 -> {
                    // Full body: either a fresh download or the server
                    // refused our range (ETag changed / no range support).
                    return copyBody(
                        response, partFile, startAt = 0L, info, stopSignal, onProgress,
                    ).withEtag(responseEtag)
                }
                206 -> {
                    val range = UpdateLogic.parseContentRange(response.header("content-range"))
                    val etagChanged = offset > 0L && etag != null && responseEtag != null &&
                        responseEtag != etag
                    if (range == null || range.start != offset ||
                        (range.total != null && range.total != info.sizeBytes) || etagChanged
                    ) {
                        return AttemptResult.Restart(responseEtag)
                    }
                    return copyBody(
                        response, partFile, startAt = offset, info, stopSignal, onProgress,
                    ).withEtag(responseEtag ?: etag)
                }
                416 -> {
                    // Range not satisfiable: complete already, or stale part.
                    return if (offset == info.sizeBytes) {
                        AttemptResult.Done(responseEtag ?: etag)
                    } else {
                        AttemptResult.Restart(responseEtag)
                    }
                }
                404, 410 -> return AttemptResult.Fatal(
                    DownloadOutcome.Failed(UpdateError.NO_RELEASE, resumable = false),
                )
                403, 408, 429, in 500..599 -> return AttemptResult.Retry(responseEtag)
                else -> return AttemptResult.Fatal(
                    DownloadOutcome.Failed(UpdateError.NETWORK, resumable = true),
                )
            }
        }
    }

    private fun AttemptResult.withEtag(etag: String?): AttemptResult = when (this) {
        is AttemptResult.Done -> copy(etag = etag)
        is AttemptResult.Restart -> copy(etag = etag)
        is AttemptResult.Retry -> copy(etag = etag)
        else -> this
    }

    private fun copyBody(
        response: TransportResponse,
        partFile: File,
        startAt: Long,
        info: UpdateInfo,
        stopSignal: () -> DownloadStop,
        onProgress: (Long, Long) -> Unit,
    ): AttemptResult {
        var downloaded = startAt
        FileOutputStream(partFile, startAt > 0L).use { out ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                when (stopSignal()) {
                    DownloadStop.PAUSE ->
                        return AttemptResult.Stopped(DownloadOutcome.Paused(downloaded))
                    DownloadStop.CANCEL ->
                        return AttemptResult.Stopped(DownloadOutcome.Cancelled)
                    DownloadStop.NONE -> Unit
                }
                val read = response.body.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                downloaded += read
                if (downloaded > info.sizeBytes) {
                    out.close()
                    partFile.delete()
                    return AttemptResult.Fatal(
                        DownloadOutcome.Failed(UpdateError.SIZE_MISMATCH, resumable = false),
                    )
                }
                out.write(buffer, 0, read)
                onProgress(downloaded, info.sizeBytes)
            }
            out.flush()
        }
        return if (downloaded == info.sizeBytes) {
            AttemptResult.Done(null)
        } else {
            // Clean EOF short of the metadata size: resume from here.
            AttemptResult.Retry(null)
        }
    }

    private fun verify(info: UpdateInfo, partFile: File, etag: String?): DownloadOutcome {
        if (partFile.length() != info.sizeBytes) {
            partFile.delete()
            return DownloadOutcome.Failed(UpdateError.SIZE_MISMATCH, resumable = false)
        }
        val actual = UpdateLogic.sha256Hex(partFile)
        if (!actual.equals(info.sha256, ignoreCase = true)) {
            partFile.delete()
            return DownloadOutcome.Failed(UpdateError.HASH_MISMATCH, resumable = false)
        }
        return DownloadOutcome.Completed(etag)
    }

    companion object {
        const val MAX_ATTEMPTS: Int = 8
    }
}

/**
 * Persisted updater state in filesDir/updates/state.json: the offered
 * update, its ETag, download status, and check bookkeeping. One small JSON
 * file, written atomically (temp + rename); a corrupt file reads as empty
 * rather than crashing the updater.
 */
data class PersistedUpdate(
    val info: UpdateInfo? = null,
    val etag: String? = null,
    /** "available" | "paused" | "downloaded" */
    val status: String? = null,
    val lastCheckMs: Long = 0L,
    val lastOfferedVersion: String? = null,
)

class UpdateStateStore(private val file: File) {
    @Synchronized
    fun load(): PersistedUpdate {
        if (!file.exists()) return PersistedUpdate()
        return try {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val infoJson = root.optJSONObject("info")
            val info = infoJson?.let {
                UpdateInfo(
                    versionName = it.optString("versionName"),
                    changelog = it.optString("changelog"),
                    assetName = it.optString("assetName"),
                    abi = it.optString("abi"),
                    sizeBytes = it.optLong("sizeBytes", 0L),
                    sha256 = it.optString("sha256"),
                    downloadUrl = it.optString("downloadUrl"),
                    // Absent in state.json from before the manifest
                    // updater: 0, which the validation below rejects, so
                    // the old offer is dropped (its download host is no
                    // longer trusted either) and re-offered by the next
                    // check if it still applies. The rest of the file
                    // (check bookkeeping) still loads.
                    versionCode = it.optLong("versionCode", 0L),
                )
            }?.takeIf { info ->
                // assetName becomes a path under updates/ (part/apk file,
                // installer write name): a tampered state.json must not
                // smuggle "../evil.apk", an asset that disagrees with the
                // stored version/abi, a versionCode whose ABI offset
                // disagrees with the stored abi, or a download URL off
                // the trusted host / expected path past load.
                val parsed = UpdateLogic.parseAssetFileName(info.assetName)
                info.versionName.isNotEmpty() &&
                    parsed != null && !parsed.isPart &&
                    parsed.version.toString() == info.versionName &&
                    parsed.abi == info.abi &&
                    info.sizeBytes > 0L && UpdateLogic.isSha256Hex(info.sha256) &&
                    info.versionCode > 0L &&
                    info.versionCode % 10L == UpdateLogic.abiOffset(info.abi).toLong() &&
                    UpdateLogic.isTrustedDownloadUrl(
                        info.downloadUrl, info.versionName, info.assetName,
                    )
            }
            PersistedUpdate(
                info = info,
                etag = root.optString("etag").takeIf { it.isNotBlank() },
                status = root.optString("status").takeIf { it.isNotBlank() },
                lastCheckMs = root.optLong("lastCheckMs", 0L),
                lastOfferedVersion = root.optString("lastOfferedVersion")
                    .takeIf { it.isNotBlank() },
            )
        } catch (e: Exception) {
            PersistedUpdate()
        }
    }

    @Synchronized
    fun save(state: PersistedUpdate) {
        val root = JSONObject()
        state.info?.let { info ->
            root.put(
                "info",
                JSONObject()
                    .put("versionName", info.versionName)
                    .put("changelog", info.changelog)
                    .put("assetName", info.assetName)
                    .put("abi", info.abi)
                    .put("sizeBytes", info.sizeBytes)
                    .put("sha256", info.sha256)
                    .put("downloadUrl", info.downloadUrl)
                    .put("versionCode", info.versionCode),
            )
        }
        root.put("etag", state.etag ?: JSONObject.NULL)
        root.put("status", state.status ?: JSONObject.NULL)
        root.put("lastCheckMs", state.lastCheckMs)
        root.put("lastOfferedVersion", state.lastOfferedVersion ?: JSONObject.NULL)
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(root.toString(), Charsets.UTF_8)
        if (!temp.renameTo(file)) {
            // Same-directory rename should not fail; fall back to a copy so
            // state is not silently lost.
            file.writeText(root.toString(), Charsets.UTF_8)
            temp.delete()
        }
    }
}
