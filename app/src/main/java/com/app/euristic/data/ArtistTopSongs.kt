package com.app.euristic.data

import java.text.Normalizer
import java.util.Locale

/**
 * "Lagu teratas" assembly (verdict 2026-12-29 23:22: Raim Laode cuma
 * 5 lagu). The artist page SONGS shelf is a fixed 5-song preview --
 * its continuation never grows it -- so the full list merges three
 * real sources, in popularity order:
 *
 * 1. the shelf itself (server-ranked popular),
 * 2. song search for the artist, paged (relevance order),
 * 3. every album/single track from the discography.
 *
 * Dedupe by id and by normalized title+artist (audio/video twins,
 * "(Official ...)" suffixes), keeping the richest metadata of each
 * twin (duration/artwork/album/views) so rows always show duration.
 */
object ArtistTopSongsLogic {

    fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()

    /** Title key without parenthetical/bracket suffixes and feat. tails. */
    fun titleKey(title: String): String = normalize(
        title.substringBefore("(").substringBefore("[")
            .replace(Regex("(?i)\\b(feat\\.?|ft\\.?|featuring)\\b.*"), ""),
    )

    private fun key(song: Song): String =
        titleKey(song.title) + "|" + normalize(song.artist)

    /**
     * Does a search hit belong to this artist? Exact channel id wins;
     * otherwise the normalized artist field must contain the artist
     * name as whole words (collabs "A & Raim Laode" count, a different
     * artist merely mentioning the name in a title does not).
     */
    fun belongsTo(song: Song, artistName: String, artistId: String): Boolean {
        if (artistId.isNotBlank() && song.artistId.isNotBlank()) {
            return song.artistId == artistId
        }
        val name = normalize(artistName)
        if (name.isBlank()) return false
        val artist = " ${normalize(song.artist)} "
        return artist.contains(" $name ")
    }

    private fun richer(a: Song, b: Song): Song = a.copy(
        album = a.album.ifBlank { b.album },
        durationMs = if (a.durationMs > 0) a.durationMs else b.durationMs,
        artworkUrl = a.artworkUrl.ifBlank { b.artworkUrl },
        views = maxOf(a.views, b.views),
        artistId = a.artistId.ifBlank { b.artistId },
    )

    /**
     * Merge sources in popularity order. Discography tracks keep
     * their release order except known-view tracks float up within
     * that tail. [artistName]/[artistId] fill blank fields so every
     * row renders artist + duration.
     */
    fun merge(
        shelf: List<Song>,
        search: List<Song>,
        discography: List<Song>,
        artistName: String,
        artistId: String,
        artistArtworkUrl: String = "",
        limit: Int = 300,
    ): List<Song> {
        val byKey = LinkedHashMap<String, Song>()
        val seenIds = mutableSetOf<String>()
        fun add(song: Song) {
            if (song.id.isBlank() || song.title.isBlank() || song.isPodcastEpisode) return
            val filled = song.copy(
                artist = song.artist.ifBlank { artistName },
                artistId = song.artistId.ifBlank { artistId },
                // No placeholder note: album artwork is filled by the
                // discography caller; artist photo is last fallback.
                artworkUrl = song.artworkUrl.ifBlank { artistArtworkUrl },
            )
            val k = key(filled)
            val existing = byKey[k]
            if (existing != null) {
                byKey[k] = richer(existing, filled)
                seenIds += filled.id
                return
            }
            if (!seenIds.add(filled.id)) return
            byKey[k] = filled
        }
        shelf.forEach(::add)
        search.filter { belongsTo(it, artistName, artistId) }.forEach(::add)
        discography
            .sortedWith(compareByDescending<Song> { it.views }.thenBy { 0 })
            .forEach(::add)
        return byKey.values.take(limit)
    }
}
