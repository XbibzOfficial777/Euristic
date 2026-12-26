package com.app.euristic.shared

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Listen-together protocol model (pure): a host shares a room code/link and
 * periodically publishes the current song + position + wall-clock timestamp;
 * guests extrapolate the position from the timestamp to stay in sync.
 */
@Serializable
data class ListenTogetherRoom(
    val code: String,
    val hostName: String = "",
    val createdAtMs: Long = 0L,
) {
    /** Deep link a guest can open to join. */
    fun inviteLink(): String = "euristic://listen-together/$code"

    companion object {
        /** Room codes are 6 chars from an unambiguous alphabet. */
        fun isValidCode(code: String): Boolean =
            code.length == 6 && code.all { it in CODE_ALPHABET }

        fun codeFromLink(link: String): String? {
            val code = link.substringAfter("listen-together/", "")
                .substringBefore('?').substringBefore('/').uppercase()
            return code.takeIf { isValidCode(it) }
        }

        /** Deterministic code from a seed (host id + creation time). */
        fun codeForSeed(seed: Long): String {
            var state = seed xor (seed ushr 33) * -49064778989728563L
            val out = StringBuilder(6)
            repeat(6) {
                state = state * 6364136223846793005L + 1442695040888963407L
                val index = ((state ushr 33) % CODE_ALPHABET.length).toInt()
                out.append(CODE_ALPHABET[index])
            }
            return out.toString()
        }

        private const val CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    }
}

@Serializable
data class ListenTogetherState(
    val roomCode: String,
    val songId: String,
    val title: String = "",
    val artist: String = "",
    /** Playback position of the host at [sentAtMs]. */
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playing: Boolean = false,
    /** Host wall-clock time (epoch ms) when this state was sent. */
    val sentAtMs: Long = 0L,
    val queueSongIds: List<String> = emptyList(),
) {
    /** Where the host should be at [nowMs], clamped to the track duration. */
    fun extrapolatedPositionMs(nowMs: Long): Long {
        if (!playing) return positionMs.coerceAtLeast(0L)
        val elapsed = (nowMs - sentAtMs).coerceAtLeast(0L)
        val position = positionMs + elapsed
        return if (durationMs > 0) position.coerceIn(0L, durationMs) else position
    }

    /** Signed drift of a guest at [guestPositionMs] versus the host. */
    fun driftMs(guestPositionMs: Long, nowMs: Long): Long =
        guestPositionMs - extrapolatedPositionMs(nowMs)

    /** Guests resync (seek) only when drift exceeds a small deadband. */
    fun needsResync(guestPositionMs: Long, nowMs: Long, deadbandMs: Long = 750L): Boolean =
        kotlin.math.abs(driftMs(guestPositionMs, nowMs)) > deadbandMs

    fun toJson(): String = listenTogetherJson.encodeToString(serializer(), this)

    companion object {
        fun fromJson(text: String): ListenTogetherState? =
            runCatching { listenTogetherJson.decodeFromString(serializer(), text) }.getOrNull()
    }
}

private val listenTogetherJson = Json { ignoreUnknownKeys = true }
