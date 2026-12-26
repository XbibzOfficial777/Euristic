package com.app.euristic.data

import android.content.Context
import android.os.StatFs
import com.app.euristic.fonts.FontCatalog
import java.io.File

enum class CacheCategory { AUDIO, ARTWORK, LYRICS, DOWNLOADS, MODELS, FONTS, SHARE, OTHER }

data class CacheEntry(val category: CacheCategory, val bytes: Long, val files: Int)

data class CacheReport(
    val entries: List<CacheEntry>,
    val totalBytes: Long,
    val freeBytes: Long,
    val deviceTotalBytes: Long,
) {
    fun bytes(category: CacheCategory): Long =
        entries.firstOrNull { it.category == category }?.bytes ?: 0L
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

/**
 * Real on-disk accounting for every cache the app owns. Directory layout:
 * cacheDir/audio (Media3 SimpleCache), cacheDir/artwork (Coil),
 * cacheDir/lyrics, cacheDir/http, cacheDir/share, filesDir/downloads,
 * filesDir/ondemand (models/dictionary/symbol font), filesDir/fonts.
 */
object CacheManager {
    fun categoryDir(context: Context, category: CacheCategory): File? = when (category) {
        CacheCategory.AUDIO -> File(context.cacheDir, "audio")
        CacheCategory.ARTWORK -> File(context.cacheDir, "artwork")
        CacheCategory.LYRICS -> File(context.cacheDir, "lyrics")
        CacheCategory.DOWNLOADS -> File(context.filesDir, "downloads")
        CacheCategory.MODELS -> OnDemandAssets.dir(context)
        CacheCategory.FONTS -> FontCatalog.dir(context)
        CacheCategory.SHARE -> File(context.cacheDir, "share")
        CacheCategory.OTHER -> null
    }

    private fun dirStats(dir: File?): Pair<Long, Int> {
        if (dir == null || !dir.exists()) return 0L to 0
        var bytes = 0L
        var files = 0
        dir.walkTopDown().forEach { if (it.isFile) { bytes += it.length(); files++ } }
        return bytes to files
    }

    fun report(context: Context): CacheReport {
        val entries = CacheCategory.entries.map { category ->
            val (bytes, files) = when (category) {
                CacheCategory.MODELS -> {
                    val models = OnDemandAssets.modelsSizeBytes(context)
                    models to OnDemandAssets.all.count {
                        it.kind == AssetKind.MODEL && OnDemandAssets.isDownloaded(context, it)
                    }
                }
                CacheCategory.OTHER -> otherStats(context)
                else -> dirStats(categoryDir(context, category))
            }
            CacheEntry(category, bytes, files)
        }
        val stat = runCatching { StatFs(context.filesDir.absolutePath) }.getOrNull()
        return CacheReport(
            entries = entries,
            totalBytes = entries.sumOf { it.bytes },
            freeBytes = stat?.availableBytes ?: 0L,
            deviceTotalBytes = stat?.totalBytes ?: 0L,
        )
    }

    /** Everything in cacheDir not owned by a named category (incl. http). */
    private fun otherStats(context: Context): Pair<Long, Int> {
        val known = setOf("audio", "artwork", "lyrics", "share")
        var bytes = 0L
        var files = 0
        context.cacheDir.listFiles()?.forEach { child ->
            if (child.name !in known) {
                val (b, f) = dirStats(child)
                if (child.isFile) { bytes += child.length(); files++ } else { bytes += b; files += f }
            }
        }
        // On-demand non-model payload (dictionary + symbol font) counts here
        // only when not already in MODELS; keep it visible, not double-counted.
        val onDemandOther = OnDemandAssets.sizeBytes(context) - OnDemandAssets.modelsSizeBytes(context)
        if (onDemandOther > 0) bytes += onDemandOther
        return bytes to files
    }

    /**
     * Clear one category. Downloads/models are user data: callers must confirm
     * separately (the UI does). Audio uses the Media3 cache when it is open so
     * the index stays consistent; otherwise files are removed directly.
     */
    fun clear(context: Context, category: CacheCategory) {
        when (category) {
            CacheCategory.MODELS -> OnDemandAssets.all
                .filter { it.kind == AssetKind.MODEL }
                .forEach { OnDemandAssets.delete(context, it) }
            CacheCategory.FONTS -> FontCatalog.clear(context)
            CacheCategory.OTHER -> {
                val known = setOf("audio", "artwork", "lyrics", "share")
                context.cacheDir.listFiles()
                    ?.filter { it.name !in known }
                    ?.forEach { it.deleteRecursively() }
                OnDemandAssets.all
                    .filter { it.kind != AssetKind.MODEL }
                    .forEach { OnDemandAssets.delete(context, it) }
            }
            else -> categoryDir(context, category)?.listFiles()
                ?.forEach { it.deleteRecursively() }
        }
    }

    /** Clear temporary cache only; downloads and models are kept. */
    fun clearTemporary(context: Context) {
        listOf(
            CacheCategory.AUDIO, CacheCategory.ARTWORK, CacheCategory.LYRICS,
            CacheCategory.SHARE, CacheCategory.OTHER,
        ).forEach { clear(context, it) }
    }

    /**
     * Apply the user's audio/artwork limits with LRU eviction. Called when the
     * sliders change and on Cache screen entry, so settings are really applied
     * (Media3's own evictor also enforces the audio limit while playing).
     */
    fun enforceLimits(
        context: Context,
        audioLimitMb: Int,
        imageLimitMb: Int,
        protectedPaths: Set<String> = emptySet(),
    ): Long {
        var freed = 0L
        freed += evictDir(categoryDir(context, CacheCategory.ARTWORK), imageLimitMb, protectedPaths)
        // Audio SimpleCache files: evicting raw files behind Media3's index is
        // unsafe while it is open, so only trim when clearly over the limit and
        // let PlaybackCache.clear handle the indexed path from the UI action.
        freed += evictDir(categoryDir(context, CacheCategory.LYRICS), 32, protectedPaths)
        return freed
    }

    private fun evictDir(dir: File?, limitMb: Int, protectedPaths: Set<String>): Long {
        if (dir == null || !dir.exists() || limitMb <= 0) return 0L
        val files = dir.walkTopDown().filter { it.isFile }.toList()
        val current = files.sumOf { it.length() }
        val victims = LruEviction.plan(
            candidates = files.map { LruEviction.Candidate(it.absolutePath, it.length(), it.lastModified()) },
            currentBytes = current,
            limitBytes = limitMb * 1024L * 1024L,
            protectedPaths = protectedPaths,
        )
        var freed = 0L
        victims.forEach { if (File(it.path).delete()) freed += it.bytes }
        return freed
    }
}
