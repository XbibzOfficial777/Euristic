package com.app.euristic.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.app.euristic.data.AudioQualityPref
import com.app.euristic.data.DataSaverMode
import com.app.euristic.data.EuristicSettings
import com.app.euristic.data.NetworkQuality
import com.app.euristic.data.QualityPreset
import com.app.euristic.data.StreamBitrateRequest
import kotlinx.coroutines.ensureActive
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

object Http {
    const val USER_AGENT = "Euristic/1.0.0 (Android; +https://github.com/XbibzOfficial777/Euristic)"

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val fastClient: OkHttpClient = client.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private var cachedClient: OkHttpClient? = null

    /** HTTP disk cache (cacheDir/http) sized by the user's artwork limit. */
    @Synchronized
    fun cachedClient(context: Context, limitMb: Int): OkHttpClient {
        val bytes = limitMb.coerceIn(8, 1024) * 1024L * 1024L
        cachedClient?.takeIf { it.cache?.maxSize() == bytes }?.let { return it }
        val dir = java.io.File(context.cacheDir, "http").apply { mkdirs() }
        return client.newBuilder().cache(Cache(dir, bytes)).build()
            .also { cachedClient = it }
    }

    /** Cache-Control for public GETs only; data saver prefers stale cache. */
    fun cachePolicy(dataSaverActive: Boolean, maxAgeSeconds: Int = 3600): CacheControl =
        if (dataSaverActive) {
            CacheControl.Builder().maxStale(7, TimeUnit.DAYS).build()
        } else {
            CacheControl.Builder().maxAge(maxAgeSeconds, TimeUnit.SECONDS).build()
        }

    fun publicGet(url: String, dataSaverActive: Boolean): Request =
        Request.Builder().url(url).header("User-Agent", USER_AGENT)
            .cacheControl(cachePolicy(dataSaverActive)).build()
}

fun Context.isMeteredNetwork(): Boolean {
    val cm = getSystemService(ConnectivityManager::class.java) ?: return false
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
}

fun Context.isOnline(): Boolean {
    val cm = getSystemService(ConnectivityManager::class.java) ?: return false
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

fun Context.isWifi(): Boolean {
    val cm = getSystemService(ConnectivityManager::class.java) ?: return false
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
}

/** Data-saver policy: pure logic, unit-tested. */
object DataSaverPolicy {
    fun isActive(mode: DataSaverMode, metered: Boolean): Boolean = when (mode) {
        DataSaverMode.ON -> true
        DataSaverMode.OFF -> false
        DataSaverMode.AUTO -> metered
    }

    /** Hard streaming cap while data saver is active (metered in AUTO). */
    const val SAVER_CAP_BPS = 96_000

    /**
     * Effective streaming request for [quality]: the tier target, with a
     * hard [SAVER_CAP_BPS] cap while data saver is active. The cap only
     * ever lowers the target -- a HEMAT user stays at 64 kbps instead of
     * being raised to the saver cap.
     */
    fun streamingRequest(
        mode: DataSaverMode,
        metered: Boolean,
        quality: AudioQualityPref,
    ): StreamBitrateRequest =
        if (isActive(mode, metered)) {
            StreamBitrateRequest(
                targetBps = minOf(quality.targetBps, SAVER_CAP_BPS),
                capBps = SAVER_CAP_BPS,
            )
        } else {
            StreamBitrateRequest(targetBps = quality.targetBps)
        }

    /**
     * Download target: the separate download tier, uncapped by data
     * saver. Metered data-saver downloads are already blocked outright
     * by [canDownload]; on unmetered Wi-Fi the chosen tier wins.
     */
    fun downloadTargetBps(quality: AudioQualityPref): Int = quality.targetBps

    fun artworkSizePx(mode: DataSaverMode, metered: Boolean): Int =
        if (isActive(mode, metered)) 256 else 720

    fun shouldPrefetch(mode: DataSaverMode, metered: Boolean): Boolean = !isActive(mode, metered)

    fun canDownload(mode: DataSaverMode, metered: Boolean, wifiOnly: Boolean, onWifi: Boolean): Boolean {
        if (wifiOnly && !onWifi) return false
        if (isActive(mode, metered) && metered) return false
        return true
    }

    /**
     * Effective streaming request from the Pemutaran quality choices.
     * Pure logic, unit-tested. The result is a *target*: format picking
     * chooses the nearest real YTM format (StreamQuality.pickIndex) and
     * the badge shows that format's true codec+bitrate.
     *
     * - OTOMATIS preset: Wi-Fi unmetered 256k, cellular unmetered 160k,
     *   any metered network 70k capped at [SAVER_CAP_BPS].
     * - Presets map to (Wi-Fi, cellular) targets; KUSTOM uses the
     *   per-network choices, whose own OTOMATIS resolves the same way
     *   for that network kind.
     * - Data saver active still caps at [SAVER_CAP_BPS] on top, except
     *   it never raises a lower explicit choice.
     */
    fun qualityRequest(
        settings: EuristicSettings,
        metered: Boolean,
        onWifi: Boolean,
    ): StreamBitrateRequest {
        fun automatic(wifi: Boolean): Int = when {
            metered -> 70_000
            wifi -> 256_000
            else -> 160_000
        }
        fun perNetwork(choice: NetworkQuality, wifi: Boolean): Int =
            if (choice == NetworkQuality.OTOMATIS) automatic(wifi)
            else choice.targetBps
        val target = when (settings.qualityPreset) {
            QualityPreset.OTOMATIS -> automatic(onWifi)
            QualityPreset.HEMAT -> if (onWifi) 70_000 else 50_000
            QualityPreset.SEIMBANG -> if (onWifi) 160_000 else 70_000
            QualityPreset.JERNIH -> 160_000
            QualityPreset.HI_FI -> if (onWifi) 320_000 else 256_000
            QualityPreset.KUSTOM -> if (onWifi) {
                perNetwork(settings.wifiQuality, wifi = true)
            } else {
                perNetwork(settings.cellularQuality, wifi = false)
            }
        }
        val saverActive = isActive(settings.dataSaver, metered)
        val meteredAuto = metered &&
            (settings.qualityPreset == QualityPreset.OTOMATIS ||
                (settings.qualityPreset == QualityPreset.KUSTOM &&
                    (if (onWifi) settings.wifiQuality else settings.cellularQuality) ==
                    NetworkQuality.OTOMATIS))
        return if (saverActive || meteredAuto) {
            StreamBitrateRequest(
                targetBps = minOf(target, SAVER_CAP_BPS),
                capBps = SAVER_CAP_BPS,
            )
        } else {
            StreamBitrateRequest(targetBps = target)
        }
    }

    /** On-demand assets are opt-in; Wi-Fi-only / data-saver gates still apply. */
    fun canFetchAsset(wifiOnly: Boolean, onWifi: Boolean, dataSaverActive: Boolean, metered: Boolean): Boolean {
        if (wifiOnly && !onWifi) return false
        if (dataSaverActive && metered) return false
        return true
    }

    /** Per-provider lyrics timeout; data saver fails fast instead of hanging. */
    fun lyricsTimeoutMs(dataSaverActive: Boolean): Long = if (dataSaverActive) 4_000L else 9_000L
}

/** Streaming download to a temp file with SHA-256 verification (Okio). */
object AssetDownloader {
    suspend fun download(
        url: String,
        target: java.io.File,
        expectedSha256: String? = null,
        maxBytes: Long = 128L * 1024 * 1024,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
    ): Result<java.io.File> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            target.parentFile?.mkdirs()
            val tmp = java.io.File(target.parentFile, target.name + ".part")
            val request = okhttp3.Request.Builder().url(url)
                .header("User-Agent", Http.USER_AGENT)
                .cacheControl(okhttp3.CacheControl.Builder().noStore().build())
                .build()
            val assetClient = Http.client.newBuilder()
                .readTimeout(120, java.util.concurrent.TimeUnit.SECONDS).build()
            assetClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("HTTP ${response.code}")
                val body = response.body ?: error("empty body")
                val total = body.contentLength()
                if (total > maxBytes) error("asset too large: $total")
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                var copied = 0L
                body.byteStream().use { input ->
                    tmp.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            kotlinx.coroutines.currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            copied += read
                            if (copied > maxBytes) error("asset too large")
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                            onProgress(copied, total)
                        }
                    }
                }
                if (expectedSha256 != null) {
                    val actual = digest.digest().joinToString("") { "%02x".format(it) }
                    if (!actual.equals(expectedSha256, ignoreCase = true)) {
                        tmp.delete()
                        error("SHA-256 mismatch")
                    }
                }
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            target
        }
    }

    fun sha256(file: java.io.File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/** Read a response body as text but never beyond [maxBytes] (import safety). */
fun okhttp3.ResponseBody.readTextLimited(maxBytes: Long): String {
    val src = source()
    val buffer = okio.Buffer()
    var total = 0L
    while (true) {
        val read = src.read(buffer, 8192L)
        if (read == -1L) break
        total += read
        if (total > maxBytes) error("response too large")
    }
    return buffer.readUtf8()
}
