package com.app.euristic.listen

import com.app.euristic.data.HistoryEntry
import com.app.euristic.playback.ListenTogetherPayload
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.math.abs

/**
 * Titik Temu / Dengar Bersama wire protocol (backend
 * https://euristic.xbibzsubdo.web.id). Pure parsing + policy so every
 * message shape is unit-tested without a socket:
 *
 * - POST /api/rooms {name} -> 201 {code,hostToken,inviteUrl,wsUrl}
 * - WS /api/rooms/CODE/ws?name=..&token=.. (token only for the host)
 * - Server -> client: welcome / participants / state / pong / error /
 *   host_left / blend
 * - Client -> server: {type:"state",state} (host only), {type:"ping",t},
 *   {type:"leave"}, {type:"taste",taste:{artists,genres}} (opt-in only)
 */
object ListenTogetherProtocol {
    const val BASE_URL = "https://euristic.xbibzsubdo.web.id"
    const val HOST = "euristic.xbibzsubdo.web.id"
    const val CODE_LENGTH = 8
    const val MAX_TASTE_ARTISTS = 20

    /** Idle deadline: codes wait 10 minutes whenever no participant is in. */
    const val JOIN_DEADLINE_MS = 10 * 60 * 1000L

    fun inviteUrl(code: String): String = "$BASE_URL/join/${code.trim().uppercase()}"

    fun deepLink(code: String): String = "euristic://join/${code.trim().uppercase()}"

    fun wsUrl(code: String, name: String, hostToken: String?): String {
        fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
        val base = "wss://$HOST/api/rooms/${enc(code.trim().uppercase())}/ws" +
            "?name=${enc(name.trim())}"
        return if (hostToken.isNullOrBlank()) base else base + "&token=${enc(hostToken)}"
    }

    private val codePattern = Regex("^[A-Za-z0-9]{4,16}$")
    private val inviteInText = Regex(
        """(?:https?://euristic\.xbibzsubdo\.web\.id/join/|euristic://join/)([A-Za-z0-9]{4,16})""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Extract a room code from anything a friend might paste or scan:
     * the raw code, the https invite link, the euristic:// deep link, or
     * a chat message containing one of those links. Returns null for the
     * legacy manual payload (euristic://listen?...) and anything else, so
     * callers can fall back to the manual-sync decoder.
     */
    fun parseInviteCode(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        inviteInText.find(trimmed)?.let { return normalizeCode(it.groupValues[1]) }
        // Raw code, possibly with spaces/dashes a human typed between groups.
        val compact = trimmed.replace(Regex("[\\s-]"), "")
        if (codePattern.matches(compact)) return normalizeCode(compact)
        return null
    }

    /**
     * Server codes are Crockford base32 (no I/L/O/U); typed look-alikes
     * normalize the same way the server does (O->0, I/L->1).
     */
    /**
     * Deep-link path segment -> safe join code, or "" when it is not a
     * plausible room code. The join screen must never receive junk
     * (user verdict 2026-12-29: tapping the landing button force-closed
     * the release app; invalid segments now land on a blank join form).
     */
    fun sanitizeJoinCode(raw: String?): String {
        val code = normalizeCode(raw.orEmpty())
        return if (codePattern.matches(code)) code else ""
    }

    fun normalizeCode(raw: String): String = raw.trim().uppercase()
        .replace('O', '0').replace('I', '1').replace('L', '1')
        .replace(Regex("[\\s-]"), "")

    /** True when [text] is a legacy manual-sync payload, not a room invite. */
    fun isLegacyPayload(text: String): Boolean =
        text.trim().startsWith("euristic://listen", ignoreCase = true)

    fun decodeComponent(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}

/** One participant in a room, as the server reports them. */
data class RoomParticipant(
    val id: String,
    val name: String,
    val isHost: Boolean,
)

/** Playback state the host broadcasts; mirrors the server `state` object. */
data class RoomPlaybackState(
    val songId: String,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val artworkUrl: String = "",
    val positionMs: Long = 0L,
    val playing: Boolean = false,
    val sentAtMs: Long = 0L,
) {
    fun toJson(): JSONObject {
        // Omit blank optional fields: the server validates artworkUrl as
        // an http(s) URL when present, so an empty string would reject
        // the whole state and silently break sync for artwork-less songs.
        val o = JSONObject().put("songId", songId)
        if (title.isNotBlank()) o.put("title", title)
        if (artist.isNotBlank()) o.put("artist", artist)
        if (album.isNotBlank()) o.put("album", album)
        o.put("durationMs", durationMs)
        if (artworkUrl.startsWith("http://") || artworkUrl.startsWith("https://")) {
            o.put("artworkUrl", artworkUrl)
        }
        return o.put("positionMs", positionMs)
            .put("playing", playing)
            .put("sentAtMs", sentAtMs)
    }

    /**
     * Map to the existing [ListenTogetherPayload] so guests reuse
     * PlayerController.applyListenTogether (drift tolerance + stale
     * guard) instead of duplicating sync logic. [serverTimeMs] is the
     * server clock when it relayed the state; the payload age is derived
     * from server time, then re-anchored to the local clock, so a host
     * with a skewed clock cannot push guests minutes ahead/behind.
     */
    fun toPayload(serverTimeMs: Long, nowMs: Long): ListenTogetherPayload {
        val ageMs = if (serverTimeMs > 0 && sentAtMs > 0) {
            (serverTimeMs - sentAtMs).coerceIn(0L, 10 * 60_000L)
        } else {
            0L
        }
        return ListenTogetherPayload(
            songId = songId,
            positionMs = positionMs.coerceAtLeast(0),
            timestampMs = nowMs - ageMs,
            playing = playing,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            artworkUrl = artworkUrl,
        )
    }

    companion object {
        fun fromJson(o: JSONObject?): RoomPlaybackState? {
            if (o == null) return null
            val songId = o.optString("songId").takeIf { it.isNotBlank() } ?: return null
            return RoomPlaybackState(
                songId = songId,
                title = o.optString("title"),
                artist = o.optString("artist"),
                album = o.optString("album"),
                durationMs = o.optLong("durationMs").coerceAtLeast(0),
                artworkUrl = o.optString("artworkUrl"),
                positionMs = o.optLong("positionMs").coerceAtLeast(0),
                playing = o.optBoolean("playing"),
                sentAtMs = o.optLong("sentAtMs"),
            )
        }

        fun fromPayload(payload: ListenTogetherPayload): RoomPlaybackState =
            RoomPlaybackState(
                songId = payload.songId,
                title = payload.title,
                artist = payload.artist,
                album = payload.album,
                durationMs = payload.durationMs,
                artworkUrl = payload.artworkUrl,
                positionMs = payload.positionMs,
                playing = payload.playing,
                sentAtMs = payload.timestampMs,
            )
    }
}

/** One artist in a taste profile / blend, weighted 0..1 (top artist = 1). */
data class TasteArtist(val name: String, val weight: Double)

/**
 * Local taste profile computed from the REAL play history
 * (LibraryStore/Room [HistoryEntry] rows). Nothing here is invented:
 * with no history the profile is empty and the UI shows an honest
 * empty state instead of dummy artists.
 */
data class TasteProfile(
    val artists: List<TasteArtist> = emptyList(),
    val genres: List<TasteArtist> = emptyList(),
) {
    val isEmpty: Boolean get() = artists.isEmpty()

    fun toJson(): JSONObject = JSONObject()
        .put(
            "artists",
            JSONArray().also { arr ->
                artists.forEach { artist ->
                    arr.put(
                        JSONObject()
                            .put("name", artist.name)
                            .put("weight", artist.weight),
                    )
                }
            },
        )
        .put(
            "genres",
            JSONArray().also { arr ->
                genres.forEach { genre ->
                    arr.put(
                        JSONObject()
                            .put("name", genre.name)
                            .put("weight", genre.weight),
                    )
                }
            },
        )

    companion object {
        /**
         * Rank artists by weighted plays: each history entry contributes
         * playCount plus listening time (duration x playCount, in hours),
         * so a song replayed often and listened to long counts more than
         * a single short skip. Featured artists ("A feat. B", "A, B")
         * credit every named artist. Weights normalize to the top artist.
         *
         * Genres are included only when real genre metadata is supplied
         * via [genreBySongId]; Euristic songs carry no genre field today,
         * so the default honestly sends an empty genre list rather than
         * inventing one.
         */
        fun fromHistory(
            history: List<HistoryEntry>,
            genreBySongId: Map<String, String> = emptyMap(),
            maxArtists: Int = ListenTogetherProtocol.MAX_TASTE_ARTISTS,
        ): TasteProfile {
            val artistScore = LinkedHashMap<String, Double>()
            val artistDisplay = HashMap<String, String>()
            val genreScore = LinkedHashMap<String, Double>()
            for (entry in history) {
                val plays = entry.playCount.coerceAtLeast(1).toDouble()
                val hours = entry.song.durationMs.coerceAtLeast(0) * plays / 3_600_000.0
                val contribution = plays + hours
                for (name in splitArtists(entry.song.artist)) {
                    val key = name.lowercase()
                    artistScore[key] = (artistScore[key] ?: 0.0) + contribution
                    // Keep the most complete casing seen for display.
                    val existing = artistDisplay[key]
                    if (existing == null || name.length > existing.length) {
                        artistDisplay[key] = name
                    }
                }
                val genre = genreBySongId[entry.song.id]?.trim().orEmpty()
                if (genre.isNotEmpty()) {
                    genreScore[genre] = (genreScore[genre] ?: 0.0) + contribution
                }
            }
            if (artistScore.isEmpty()) return TasteProfile()
            val top = artistScore.values.max()
            val artists = artistScore.entries
                .sortedWith(
                    compareByDescending<Map.Entry<String, Double>> { it.value }
                        .thenBy { artistDisplay[it.key]?.lowercase().orEmpty() },
                )
                .take(maxArtists.coerceAtLeast(0))
                .map { (key, score) ->
                    TasteArtist(
                        name = artistDisplay[key] ?: key,
                        weight = if (top > 0) score / top else 0.0,
                    )
                }
            val topGenre = genreScore.values.maxOrNull() ?: 0.0
            val genres = genreScore.entries
                .sortedByDescending { it.value }
                .take(10)
                .map { (name, score) ->
                    TasteArtist(name, if (topGenre > 0) score / topGenre else 0.0)
                }
            return TasteProfile(artists = artists, genres = genres)
        }

        /** "A feat. B" / "A, B" / "A & B" credit each named artist. */
        fun splitArtists(raw: String): List<String> {
            val cleaned = raw.trim()
            if (cleaned.isEmpty()) return emptyList()
            return cleaned
                .split(Regex("""\s+(?:feat\.?|ft\.?|featuring)\s+|,\s*|\s+&\s+""", RegexOption.IGNORE_CASE))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }
        }
    }
}

/** One blended artist from the server: score + whether both sides share it. */
data class BlendArtist(
    val name: String,
    val score: Double,
    val fromBoth: Boolean,
)

/** Server-computed Titik Temu blend for the room. */
data class RoomBlend(
    val artists: List<BlendArtist> = emptyList(),
    val participantCount: Int = 0,
) {
    val isEmpty: Boolean get() = artists.isEmpty()

    companion object {
        fun fromJson(o: JSONObject?): RoomBlend? {
            if (o == null) return null
            val arr = o.optJSONArray("artists") ?: JSONArray()
            val artists = (0 until arr.length()).mapNotNull { i ->
                val item = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = item.optString("name").takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                BlendArtist(
                    name = name,
                    score = item.optDouble("score", 0.0),
                    fromBoth = item.optBoolean("fromBoth"),
                )
            }
            // participants may arrive as a count or as a participant list.
            val count = when {
                o.has("participants") && o.opt("participants") is Number ->
                    o.optInt("participants")
                o.optJSONArray("participants") != null ->
                    o.optJSONArray("participants")!!.length()
                else -> 0
            }
            return RoomBlend(artists = sorted(artists), participantCount = count)
        }

        /** Shared artists first, then score, then name: stable + explainable. */
        fun sorted(artists: List<BlendArtist>): List<BlendArtist> =
            artists.sortedWith(
                compareByDescending<BlendArtist> { it.fromBoth }
                    .thenByDescending { it.score }
                    .thenBy { it.name.lowercase() },
            )
    }
}

/** Parsed server -> client message. Unknown types parse to [Unknown]. */
sealed interface ServerMessage {
    data class Welcome(
        val participantId: String,
        val isHost: Boolean,
        val code: String,
        val participants: List<RoomParticipant>,
        val state: RoomPlaybackState?,
        val serverTimeMs: Long,
        val blend: RoomBlend? = null,
        /** Idle deadline (server clock) while the room has no
         *  participant; 0 while a guest is in / unknown. */
        val expiresAtMs: Long = 0L,
    ) : ServerMessage

    data class Participants(
        val participants: List<RoomParticipant>,
        /** Join deadline; null in JSON = guest joined, countdown off.
         *  -1 = field absent (old server), keep current value. */
        val expiresAtMs: Long = -1L,
        val serverTimeMs: Long = 0L,
    ) : ServerMessage

    data class State(val state: RoomPlaybackState, val serverTimeMs: Long) : ServerMessage

    data class Blend(val blend: RoomBlend) : ServerMessage

    data class Pong(val t: Long, val serverTimeMs: Long) : ServerMessage

    data class Error(val code: String, val message: String) : ServerMessage

    data object HostLeft : ServerMessage

    /** No participant for 10 minutes; server deleted the room. */
    data class RoomExpired(val message: String = "") : ServerMessage

    data class Unknown(val type: String) : ServerMessage
}

object ServerMessageParser {
    fun parse(text: String): ServerMessage? {
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
        return when (val type = o.optString("type")) {
            "welcome" -> ServerMessage.Welcome(
                participantId = o.optString("participantId"),
                isHost = o.optBoolean("isHost"),
                code = o.optString("code"),
                participants = parseParticipants(o.optJSONArray("participants")),
                state = RoomPlaybackState.fromJson(o.optJSONObject("state")),
                serverTimeMs = o.optLong("serverTime"),
                blend = RoomBlend.fromJson(o.optJSONObject("blend")),
                expiresAtMs = o.optLong("expiresAt"),
            )
            "participants" -> ServerMessage.Participants(
                parseParticipants(o.optJSONArray("participants")),
                expiresAtMs = when {
                    !o.has("expiresAt") -> -1L
                    o.isNull("expiresAt") -> 0L
                    else -> o.optLong("expiresAt")
                },
                serverTimeMs = o.optLong("serverTime"),
            )
            "state" -> {
                val state = RoomPlaybackState.fromJson(o.optJSONObject("state"))
                    ?: return ServerMessage.Unknown(type)
                ServerMessage.State(state, o.optLong("serverTime"))
            }
            "blend" -> {
                val blend = RoomBlend.fromJson(o.optJSONObject("blend"))
                    ?: return ServerMessage.Unknown(type)
                ServerMessage.Blend(blend)
            }
            "pong" -> ServerMessage.Pong(o.optLong("t"), o.optLong("serverTime"))
            "error" -> ServerMessage.Error(
                code = o.optString("code").ifBlank { "unknown" },
                message = o.optString("message"),
            )
            "host_left" -> ServerMessage.HostLeft
            "room_expired" -> ServerMessage.RoomExpired(o.optString("message"))
            else -> ServerMessage.Unknown(type)
        }
    }

    fun parseParticipants(arr: JSONArray?): List<RoomParticipant> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val item = arr.optJSONObject(i) ?: return@mapNotNull null
            RoomParticipant(
                id = item.optString("id"),
                name = item.optString("name"),
                isHost = item.optBoolean("isHost"),
            )
        }
    }
}

/** Client -> server message builders (exact wire shapes, unit-tested). */
object ClientMessages {
    fun state(state: RoomPlaybackState): String = JSONObject()
        .put("type", "state")
        .put("state", state.toJson())
        .toString()

    fun ping(t: Long): String = JSONObject()
        .put("type", "ping")
        .put("t", t)
        .toString()

    fun leave(): String = JSONObject().put("type", "leave").toString()

    fun taste(profile: TasteProfile): String = JSONObject()
        .put("type", "taste")
        .put("taste", profile.toJson())
        .toString()

    /** Create-room request body: POST /api/rooms {name}. */
    fun createRoomBody(name: String): String = JSONObject()
        .put("name", name.trim())
        .toString()
}

/** Parsed POST /api/rooms 201 response. */
data class CreatedRoom(
    val code: String,
    val hostToken: String,
    val inviteUrl: String,
    val wsUrl: String,
    /** Join deadline (server clock), 0 when unknown. */
    val expiresAtMs: Long = 0L,
) {
    companion object {
        fun fromJson(text: String): CreatedRoom? {
            val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
            val code = o.optString("code").takeIf { it.isNotBlank() } ?: return null
            val token = o.optString("hostToken").takeIf { it.isNotBlank() } ?: return null
            return CreatedRoom(
                code = code.uppercase(),
                hostToken = token,
                inviteUrl = o.optString("inviteUrl")
                    .ifBlank { ListenTogetherProtocol.inviteUrl(code) },
                wsUrl = o.optString("wsUrl"),
                expiresAtMs = o.optLong("expiresAt"),
            )
        }
    }
}

/**
 * When the host should broadcast state. Send on song change, play/pause
 * change, or a seek (position jumps >2s away from where the last sent
 * state predicts), plus a 5s heartbeat while playing so late joiners
 * and drifted guests converge. Position ticks alone never send.
 */
object HostSendPolicy {
    const val HEARTBEAT_MS = 5_000L
    const val SEEK_JUMP_MS = 2_000L

    fun shouldSend(
        lastSent: RoomPlaybackState?,
        current: RoomPlaybackState,
        nowMs: Long,
        lastSentAtMs: Long,
    ): Boolean {
        if (lastSent == null) return true
        if (lastSent.songId != current.songId) return true
        if (lastSent.playing != current.playing) return true
        val predicted = if (lastSent.playing) {
            lastSent.positionMs + (nowMs - lastSent.sentAtMs).coerceAtLeast(0)
        } else {
            lastSent.positionMs
        }
        if (abs(current.positionMs - predicted) > SEEK_JUMP_MS) return true
        return current.playing && nowMs - lastSentAtMs >= HEARTBEAT_MS
    }
}

/** Bounded exponential reconnect backoff: 1s,2s,4s,8s,15s,30s then stop. */
object ReconnectPolicy {
    const val MAX_ATTEMPTS = 6
    private val delaysMs = longArrayOf(1_000, 2_000, 4_000, 8_000, 15_000, 30_000)

    /** Delay before reconnect attempt [attempt] (1-based), null = give up. */
    fun delayMs(attempt: Int): Long? =
        delaysMs.getOrNull(attempt - 1)?.takeIf { attempt <= MAX_ATTEMPTS }
}

/** Countdown math for the 10-minute idle deadline (pure, unit-tested). */
object RoomExpiry {
    /**
     * Convert a server-clock expiry to the local clock using the
     * serverTime stamped on the same message, so a skewed phone clock
     * cannot show a wrong countdown. 0 = unknown expiry.
     */
    fun localExpiresAtMs(expiresAtMs: Long, serverTimeMs: Long, nowMs: Long): Long =
        if (expiresAtMs <= 0L) 0L
        else if (serverTimeMs > 0L) nowMs + (expiresAtMs - serverTimeMs)
        else expiresAtMs

    fun remainingMs(localExpiresAtMs: Long, nowMs: Long): Long =
        if (localExpiresAtMs <= 0L) 0L else (localExpiresAtMs - nowMs).coerceAtLeast(0L)

    /** "9:59" style countdown text; rounds up so 0:01 shows before death. */
    fun formatRemaining(remainingMs: Long): String {
        val totalSeconds = (remainingMs.coerceAtLeast(0L) + 999L) / 1000L
        return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
    }
}
