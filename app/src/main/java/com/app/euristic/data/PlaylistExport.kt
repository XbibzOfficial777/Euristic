package com.app.euristic.data

/**
 * Playlist export / share payloads (playlist context menu, reference
 * 2026-12-27 "Ekspor ke file" + "Bagikan"). Pure functions so the exact
 * file bytes are unit-testable without Android.
 *
 * Export format is extended M3U (written as UTF-8 `.m3u8` via SAF):
 * `#EXTM3U`, a `#PLAYLIST:` name line, then per song an
 * `#EXTINF:<seconds>,<artist> - <title>` line followed by a playable
 * reference — the YouTube Music watch URL for streamed songs, the local
 * content/file URI for on-device songs. Euristic-specific ids ride along
 * in `#EXT-X-EURISTIC-ID:` comments so a future import can match exactly
 * while other players simply ignore them.
 */
fun playlistToM3u(playlist: Playlist): String = buildString {
    appendLine("#EXTM3U")
    appendLine("#PLAYLIST:${playlist.name.oneLine()}")
    playlist.songs.forEach { song ->
        val seconds = if (song.durationMs > 0) song.durationMs / 1000 else -1
        val label = listOf(song.artist, song.title)
            .filter { it.isNotBlank() }
            .joinToString(" - ")
            .oneLine()
        appendLine("#EXTINF:$seconds,$label")
        if (song.album.isNotBlank()) appendLine("#EXTALB:${song.album.oneLine()}")
        appendLine("#EXT-X-EURISTIC-ID:${song.id.oneLine()}")
        appendLine(songExportReference(song))
    }
}

/** Playable reference line for one song in an M3U export. */
fun songExportReference(song: Song): String = when {
    song.localUri.isNotBlank() -> song.localUri
    song.source == SongSource.YOUTUBE && song.id.isNotBlank() ->
        "https://music.youtube.com/watch?v=${song.id}"
    else -> song.id
}

/**
 * Public link for an imported playlist, or empty when the origin service
 * has no constructible URL from the stored id alone (local playlists and
 * Apple Music, whose URLs need a slug we do not store). Never fabricates
 * a link that would 404.
 */
fun playlistPublicLink(playlist: Playlist): String {
    val id = playlist.sourcePlaylistId.trim()
    if (id.isBlank()) return ""
    return when (playlist.origin.uppercase()) {
        "YOUTUBE_MUSIC", "YOUTUBE", "YTMUSIC" ->
            "https://music.youtube.com/playlist?list=$id"
        "SPOTIFY" -> "https://open.spotify.com/playlist/$id"
        else -> ""
    }
}

/** Plain-text share payload: name, public link when known, numbered songs. */
fun playlistShareText(playlist: Playlist): String = buildString {
    appendLine(playlist.name)
    val link = playlistPublicLink(playlist)
    if (link.isNotBlank()) appendLine(link)
    playlist.songs.forEachIndexed { index, song ->
        val label = listOf(song.title, song.artist)
            .filter { it.isNotBlank() }
            .joinToString(" — ")
        appendLine("${index + 1}. $label")
    }
}.trimEnd()

/** Safe SAF file name for the export, e.g. `berobat.m3u8`. */
fun playlistExportFileName(playlist: Playlist): String {
    val base = playlist.name
        .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(80)
        .trim()
        .ifBlank { "playlist" }
    return "$base.m3u8"
}

private fun String.oneLine(): String = replace(Regex("[\\r\\n]+"), " ").trim()
