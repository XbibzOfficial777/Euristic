package com.app.euristic.data

import com.app.euristic.shared.StreakState
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf

/**
 * kotlinx.serialization backup format (JSON) plus a ProtoBuf-encoded variant
 * of the same model. This is the typed twin of the legacy org.json export;
 * both remain importable.
 */
@Serializable
data class LibraryBackupJson(
    val app: String = "Euristic",
    val version: Int = 2,
    val exportedAt: Long = 0L,
    val playlists: List<Playlist> = emptyList(),
    val favorites: List<Song> = emptyList(),
    val downloads: List<Song> = emptyList(),
    val history: List<HistoryEntry> = emptyList(),
    val stats: List<SongStats> = emptyList(),
    val streak: StreakState = StreakState(),
)

@OptIn(ExperimentalSerializationApi::class)
object SerializationBackup {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun encodeJson(backup: LibraryBackupJson): String =
        json.encodeToString(LibraryBackupJson.serializer(), backup)

    fun decodeJson(text: String): LibraryBackupJson? = runCatching {
        json.decodeFromString(LibraryBackupJson.serializer(), text)
    }.getOrNull()

    /** Same model encoded with kotlinx ProtoBuf (compact binary cache form). */
    fun encodeProtoBuf(backup: LibraryBackupJson): ByteArray =
        ProtoBuf.encodeToByteArray(LibraryBackupJson.serializer(), backup)

    fun decodeProtoBuf(bytes: ByteArray): LibraryBackupJson? = runCatching {
        ProtoBuf.decodeFromByteArray(LibraryBackupJson.serializer(), bytes)
    }.getOrNull()

    /** Cache form for a parsed import track list. */
    fun encodeImportTracks(tracks: List<ImportTrack>): String =
        json.encodeToString(
            kotlinx.serialization.builtins.ListSerializer(ImportTrack.serializer()),
            tracks,
        )

    fun decodeImportTracks(text: String): List<ImportTrack> = runCatching {
        json.decodeFromString(
            kotlinx.serialization.builtins.ListSerializer(ImportTrack.serializer()),
            text,
        )
    }.getOrDefault(emptyList())
}
