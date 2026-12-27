package com.app.euristic.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.StatFs
import com.app.euristic.fonts.FontCatalog
import com.app.euristic.playback.PlaybackCache
import kotlinx.coroutines.flow.first
import java.io.File

enum class CacheCategory {
    AUDIO, ARTWORK, LYRICS, DOWNLOADS, MODELS, FONTS, DICTIONARY, SHARE, OTHER,
}

data class CacheEntry(val category: CacheCategory, val bytes: Long, val files: Int)

data class CacheReport(
    val entries: List<CacheEntry>,
    val totalBytes: Long,
    val freeBytes: Long,
    val deviceTotalBytes: Long,
    /** Bytes in unfinished `.part` downloads (subset of DOWNLOADS). */
    val partialDownloadBytes: Long = 0L,
) {
    fun bytes(category: CacheCategory): Long =
        entries.firstOrNull { it.category == category }?.bytes ?: 0L

    fun files(category: CacheCategory): Int =
        entries.firstOrNull { it.category == category }?.files ?: 0

    /** Temporary cache only — downloads/models/fonts/dictionary excluded. */
    val temporaryBytes: Long
        get() = entries
            .filter { it.category in CacheManager.temporaryCategories }
            .sumOf { it.bytes }

    /** True when the device is close to full (< 500 MB or < 5% free). */
    val lowStorage: Boolean
        get() = freeBytes in 1 until LOW_STORAGE_BYTES ||
            (deviceTotalBytes > 0 && freeBytes * 20 < deviceTotalBytes)

    companion object {
        const val LOW_STORAGE_BYTES = 500L * 1024 * 1024
    }
}

/** Pure LRU eviction planning, unit-tested without Android. */
object LruEviction {
    data class Candidate(val path: String, val bytes: Long, val lastModified: Long)

    /**
     * Pick oldest-first victims until [currentBytes] fits [limitBytes].
     * Never evicts entries in [protectedPaths] (e.g. the playing song).
     */
    fun plan(
        candidates: List<Candidate>,
        currentBytes: Long,
        limitBytes: Long,
        protectedPaths: Set<String> = emptySet(),
    ): List<Candidate> {
        if (limitBytes <= 0 || currentBytes <= limitBytes) return emptyList()
        var remaining = currentBytes
        val victims = mutableListOf<Candidate>()
        for (candidate in candidates.sortedBy { it.lastModified }) {
            if (remaining <= limitBytes) break
            if (candidate.path in protectedPaths) continue
            victims += candidate
            remaining -= candidate.bytes
        }
        return victims
    }
}

/** Pure throttle decision for cache enforcement. Unit-tested. */
object CacheEnforcePolicy {
    /** Minimum gap between automatic (non-forced) enforcements. */
    const val MIN_INTERVAL_MS = 60_000L

    /**
     * Automatic enforcement (after a download) is skipped when one ran
     * less than [minIntervalMs] ago: a 100-song playlist download must
     * not walk the whole cache 100 times. Forced runs (app start, the
     * end of a playlist batch, slider changes) always run.
     */
    fun shouldEnforce(
        lastEnforcedMs: Long,
        nowMs: Long,
        force: Boolean,
        minIntervalMs: Long = MIN_INTERVAL_MS,
    ): Boolean = force || lastEnforcedMs <= 0L || nowMs - lastEnforcedMs >= minIntervalMs
}

/**
 * Real on-disk accounting for every byte the app owns. Directory layout:
 * cacheDir/audio (Media3 SimpleCache stream cache), cacheDir/artwork
 * (Coil), cacheDir/lyrics, cacheDir/http (counted in OTHER), cacheDir/share,
 * filesDir/downloads (offline songs + `.part`), filesDir/ondemand (Tanya
 * intent model + ONNX models = MODELS, symbol font = FONTS, IPADIC =
 * DICTIONARY), filesDir/fonts (downloaded typefaces = FONTS).
 *
 * Safety rule: downloads, models, fonts and the dictionary are user data
 * fetched on demand — [clear] refuses them unless the caller passes
 * [confirmedUserData] after an explicit confirmation dialog, and
 * [clearTemporary] never touches them.
 */
object CacheManager {
    val temporaryCategories: Set<CacheCategory> = setOf(
        CacheCategory.AUDIO, CacheCategory.ARTWORK, CacheCategory.LYRICS,
        CacheCategory.SHARE, CacheCategory.OTHER,
    )

    /** Categories that need explicit user confirmation before clearing. */
    val userDataCategories: Set<CacheCategory> = setOf(
        CacheCategory.DOWNLOADS, CacheCategory.MODELS,
        CacheCategory.FONTS, CacheCategory.DICTIONARY,
    )

    private val knownCacheDirs = setOf("audio", "artwork", "lyrics", "share")

    fun categoryDir(context: Context, category: CacheCategory): File? = when (category) {
        CacheCategory.AUDIO -> File(context.cacheDir, "audio")
        CacheCategory.ARTWORK -> File(context.cacheDir, "artwork")
        CacheCategory.LYRICS -> File(context.cacheDir, "lyrics")
        CacheCategory.DOWNLOADS -> File(context.filesDir, "downloads")
        CacheCategory.MODELS -> OnDemandAssets.dir(context)
        CacheCategory.FONTS -> FontCatalog.dir(context)
        CacheCategory.DICTIONARY -> OnDemandAssets.dictionaryDir(context).parentFile
        CacheCategory.SHARE -> File(context.cacheDir, "share")
        CacheCategory.OTHER -> null
    }

    private fun dirStats(dir: File?): Pair<Long, Int> {
        if (dir == null || !dir.exists()) return 0L to 0
        if (dir.isFile) return dir.length() to 1
        var bytes = 0L
        var files = 0
        dir.walkTopDown().forEach { if (it.isFile) { bytes += it.length(); files++ } }
        return bytes to files
    }

    private fun onDemandStats(context: Context, kind: AssetKind): Pair<Long, Int> {
        var bytes = 0L
        var files = 0
        OnDemandAssets.all.filter { it.kind == kind }.forEach { asset ->
            val file = OnDemandAssets.file(context, asset)
            if (file.exists()) {
                bytes += file.length()
                files++
            }
            val part = File(file.parentFile, file.name + ".part")
            if (part.exists()) bytes += part.length()
        }
        return bytes to files
    }

    fun report(context: Context): CacheReport {
        val entries = CacheCategory.entries.map { category ->
            val (bytes, files) = when (category) {
                CacheCategory.MODELS -> onDemandStats(context, AssetKind.MODEL)
                CacheCategory.FONTS -> {
                    val (dirBytes, dirFiles) = dirStats(FontCatalog.dir(context))
                    val (assetBytes, assetFiles) = onDemandStats(context, AssetKind.FONT)
                    (dirBytes + assetBytes) to (dirFiles + assetFiles)
                }
                CacheCategory.DICTIONARY -> {
                    val (jarBytes, jarFiles) =
                        onDemandStats(context, AssetKind.DICTIONARY)
                    val (extractedBytes, extractedFiles) =
                        dirStats(File(OnDemandAssets.dir(context), "ipadic"))
                    (jarBytes + extractedBytes) to (jarFiles + extractedFiles)
                }
                CacheCategory.OTHER -> otherStats(context)
                else -> dirStats(categoryDir(context, category))
            }
            CacheEntry(category, bytes, files)
        }
        val stat = runCatching { StatFs(context.filesDir.absolutePath) }.getOrNull()
        val downloadsDir = categoryDir(context, CacheCategory.DOWNLOADS)
        val partial = downloadsDir?.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".part") }
            ?.sumOf { it.length() } ?: 0L
        return CacheReport(
            entries = entries,
            totalBytes = entries.sumOf { it.bytes },
            freeBytes = stat?.availableBytes ?: 0L,
            deviceTotalBytes = stat?.totalBytes ?: 0L,
            partialDownloadBytes = partial,
        )
    }

    /** Everything in cacheDir not owned by a named category (incl. http). */
    private fun otherStats(context: Context): Pair<Long, Int> {
        var bytes = 0L
        var files = 0
        context.cacheDir.listFiles()?.forEach { child ->
            if (child.name !in knownCacheDirs) {
                val (b, f) = dirStats(child)
                bytes += b
                files += f
            }
        }
        return bytes to files
    }

    /**
     * Clear one category. Returns false (and deletes nothing) for user-data
     * categories unless [confirmedUserData] is true — downloads in
     * particular must never vanish from a generic "clear cache" tap.
     * Audio goes through the Media3 cache index so it stays consistent.
     */
    fun clear(
        context: Context,
        category: CacheCategory,
        confirmedUserData: Boolean = false,
    ): Boolean {
        if (category in userDataCategories && !confirmedUserData) return false
        when (category) {
            CacheCategory.AUDIO -> PlaybackCache.clear(context)
            CacheCategory.MODELS -> OnDemandAssets.all
                .filter { it.kind == AssetKind.MODEL }
                .forEach { OnDemandAssets.delete(context, it) }
            CacheCategory.FONTS -> {
                FontCatalog.clear(context)
                OnDemandAssets.all
                    .filter { it.kind == AssetKind.FONT }
                    .forEach { OnDemandAssets.delete(context, it) }
            }
            CacheCategory.DICTIONARY -> OnDemandAssets.all
                .filter { it.kind == AssetKind.DICTIONARY }
                .forEach { OnDemandAssets.delete(context, it) }
            CacheCategory.OTHER -> context.cacheDir.listFiles()
                ?.filter { it.name !in knownCacheDirs }
                ?.forEach { it.deleteRecursively() }
            else -> categoryDir(context, category)?.listFiles()
                ?.forEach { it.deleteRecursively() }
        }
        return true
    }

    /** Clear temporary cache only; downloads/models/fonts are kept. */
    fun clearTemporary(context: Context) {
        temporaryCategories.forEach { clear(context, it) }
    }

    /**
     * Enforce the user's limits with real LRU eviction: stream audio via
     * the Media3 cache index (oldest-accessed resources first, the most
     * recent — presumably playing — resource is protected), artwork and
     * HTTP cache to the image limit, lyrics/share to fixed caps. Called
     * when the sliders change and on Cache screen entry. Downloads and
     * on-demand assets are never evicted here. Returns bytes freed.
     */
    fun enforceLimits(
        context: Context,
        audioLimitMb: Int,
        imageLimitMb: Int,
        protectedPaths: Set<String> = emptySet(),
    ): Long = synchronized(enforceLock) {
        // Serialized: startup, post-download and Cache-screen enforcements
        // can race, and two LRU walks evicting at once would double-count
        // and fight over the Media3 cache index.
        var freed = 0L
        freed += trimAudioCache(context, audioLimitMb)
        freed += evictDir(categoryDir(context, CacheCategory.ARTWORK), imageLimitMb, protectedPaths)
        freed += evictDir(File(context.cacheDir, "http"), imageLimitMb, protectedPaths)
        freed += evictDir(categoryDir(context, CacheCategory.LYRICS), 32, protectedPaths)
        freed += pruneShare(context)
        lastEnforcedMs = System.currentTimeMillis()
        freed
    }

    private val enforceLock = Any()

    @Volatile
    private var lastEnforcedMs: Long = 0L

    /**
     * Share renders are throwaway: delete anything older than
     * [SHARE_TTL_MS] regardless of size, then LRU-cap the rest. Call after
     * every share render as well as from [enforceLimits], so cache/share
     * can never grow without bound between Cache-screen visits.
     */
    fun pruneShare(context: Context): Long {
        val dir = categoryDir(context, CacheCategory.SHARE) ?: return 0L
        if (!dir.exists()) return 0L
        val cutoff = System.currentTimeMillis() - SHARE_TTL_MS
        var freed = 0L
        dir.walkTopDown().filter { it.isFile && it.lastModified() < cutoff }
            .toList()
            .forEach { val bytes = it.length(); if (it.delete()) freed += bytes }
        freed += evictDir(dir, 64, emptySet())
        return freed
    }

    private const val SHARE_TTL_MS = 24L * 60 * 60 * 1000

    /**
     * Enforcement with the user's saved limits (audit #11: limits used to
     * be enforced only when the Cache screen opened). Callers: app start
     * ([enforceOnStartup], forced), after each finished download
     * ([enforceAfterDownload], throttled by [CacheEnforcePolicy] so a
     * playlist batch walks the cache once, not per song), and forced at
     * the end of a playlist download batch. Always call off the main
     * thread; returns bytes freed (0 when throttled away).
     */
    suspend fun enforceWithSavedLimits(context: Context, force: Boolean): Long {
        if (!CacheEnforcePolicy.shouldEnforce(
                lastEnforcedMs, System.currentTimeMillis(), force,
            )
        ) {
            return 0L
        }
        val settings = runCatching {
            SettingsStore(context).settings.first()
        }.getOrNull() ?: return 0L
        return enforceLimits(context, settings.cacheLimitMb, settings.imageCacheLimitMb)
    }

    /** App-start enforcement; EuristicApp launches this once on IO. */
    suspend fun enforceOnStartup(context: Context): Long =
        enforceWithSavedLimits(context, force = true)

    /** Post-download enforcement, throttled (see [CacheEnforcePolicy]). */
    suspend fun enforceAfterDownload(context: Context): Long =
        enforceWithSavedLimits(context, force = false)

    /**
     * Trim the Media3 stream cache to [limitMb] by removing
     * least-recently-accessed resources through the cache's own index —
     * never by deleting files behind its back.
     */
    @SuppressLint("UnsafeOptInUsageError")
    private fun trimAudioCache(context: Context, limitMb: Int): Long {
        if (limitMb <= 0) return 0L
        return runCatching {
            val cache = PlaybackCache.get(context, limitMb)
            val limitBytes = limitMb.coerceIn(64, 8192) * 1024L * 1024L
            var current = cache.cacheSpace
            if (current <= limitBytes) return@runCatching 0L
            val resources = cache.keys.map { key ->
                val spans = cache.getCachedSpans(key)
                val bytes = spans.sumOf { it.length }
                val lastAccess = spans.maxOfOrNull { it.lastTouchTimestamp } ?: 0L
                Triple(key, bytes, lastAccess)
            }.sortedBy { it.third }
            var freed = 0L
            // Protect the most recently accessed resource (likely playing).
            for ((key, bytes, _) in resources.dropLast(1)) {
                if (current <= limitBytes) break
                cache.removeResource(key)
                current -= bytes
                freed += bytes
            }
            freed
        }.getOrDefault(0L)
    }

    private fun evictDir(dir: File?, limitMb: Int, protectedPaths: Set<String>): Long {
        if (dir == null || !dir.exists() || limitMb <= 0) return 0L
        val files = dir.walkTopDown().filter { it.isFile }.toList()
        val current = files.sumOf { it.length() }
        val victims = LruEviction.plan(
            candidates = files.map {
                LruEviction.Candidate(it.absolutePath, it.length(), it.lastModified())
            },
            currentBytes = current,
            limitBytes = limitMb * 1024L * 1024L,
            protectedPaths = protectedPaths,
        )
        var freed = 0L
        victims.forEach { if (File(it.path).delete()) freed += it.bytes }
        return freed
    }
}
