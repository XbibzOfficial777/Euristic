package com.app.euristic.data

/**
 * Songs explicitly saved to Pustaka from the song context menu
 * ("Ada di ✓ Pustaka"). This is its own collection, separate from
 * favorites/downloads/playlists: the menu row toggles exactly this
 * list, so every tap visibly flips the check, and saved songs show
 * up in Pustaka ("Lagu kamu" + "Yang kamu simpan") even when they
 * are not liked, downloaded, or in any playlist. Before this the
 * row was a derived indicator with no action behind it, which the
 * user reported as a dead button (verdict HP 2026-12-31).
 *
 * Pure helpers so the toggle/merge rules are unit-testable without
 * Room; [LibraryStore] owns persistence (SongCollectionEntity
 * collection "library", same table as favorites/downloads).
 */

/** Result of [toggleLibrarySongs]: new list + whether now saved. */
data class LibraryToggleResult(val songs: List<Song>, val saved: Boolean)

/**
 * Save [song] to the front, or remove it when already saved.
 * Identity is the song id; a re-save never duplicates the row.
 */
fun toggleLibrarySongs(current: List<Song>, song: Song): LibraryToggleResult =
    if (current.any { it.id == song.id }) {
        LibraryToggleResult(current.filterNot { it.id == song.id }, saved = false)
    } else {
        LibraryToggleResult(listOf(song) + current, saved = true)
    }

/** Backup merge: incoming first, existing kept, deduped by id. */
fun mergeLibrarySongs(incoming: List<Song>, existing: List<Song>): List<Song> =
    (incoming + existing).distinctBy { it.id }
