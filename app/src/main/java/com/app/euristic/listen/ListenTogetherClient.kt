package com.app.euristic.listen

import android.content.Context
import androidx.core.content.edit
import com.app.euristic.data.Song
import com.app.euristic.playback.ListenTogetherPolicy
import com.app.euristic.playback.PlayerController
import com.app.euristic.util.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** Why a room session is not connected; UI maps each to localized text. */
enum class ListenErrorKind {
    NETWORK,
    ROOM_NOT_FOUND,
    ROOM_EXPIRED,
    ROOM_FULL,
    HOST_LEFT,
    INVALID_CODE,
    SERVER,
}

/** Honest connection status for the Dengar Bersama screen. */
sealed interface ListenStatus {
    data object Disconnected : ListenStatus

    data class Connecting(
        val code: String,
        /** 0 = first attempt, >0 = automatic reconnect attempt number. */
        val reconnectAttempt: Int = 0,
    ) : ListenStatus

    data class Connected(
        val code: String,
        val isHost: Boolean,
        val participantId: String,
        val participants: List<RoomParticipant> = emptyList(),
        val blend: RoomBlend? = null,
        val hostState: RoomPlaybackState? = null,
        /** Local-clock idle deadline while the room has no
         *  participant; 0 while a guest is in / unknown. */
        val expiresAtMs: Long = 0L,
    ) : ListenStatus

    data class Error(
        val kind: ListenErrorKind,
        val code: String = "",
        val canRetry: Boolean = true,
    ) : ListenStatus
}

/** Result of the Putar blend action, for honest UI feedback. */
sealed interface BlendPlayResult {
    data class Played(val songCount: Int, val leftRoom: Boolean) : BlendPlayResult
    data object NoBlend : BlendPlayResult
    data object NoResults : BlendPlayResult
    data object Failed : BlendPlayResult
}

/**
 * Real online Titik Temu / Dengar Bersama session.
 *
 * Owns the OkHttp WebSocket, bounded reconnect, 25s app ping, host state
 * broadcast (song/play-pause/seek + 5s heartbeat while playing), guest
 * sync through the existing [PlayerController.applyListenTogether], and
 * opt-in taste sharing. Lives in AppViewModel scope so sync keeps
 * working while the user browses other screens; the screen only renders
 * [status] and forwards taps.
 *
 * The host token is kept only in private SharedPreferences for the last
 * session so a reconnect can reclaim the host role; leaving the room
 * clears it.
 */
class ListenTogetherClient(
    context: Context,
    private val scope: CoroutineScope,
    private val player: PlayerController,
    private val displayNameProvider: () -> String,
    private val tasteProvider: () -> TasteProfile,
    private val searchSongs: suspend (String) -> List<Song>,
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _status = MutableStateFlow<ListenStatus>(ListenStatus.Disconnected)
    val status: StateFlow<ListenStatus> = _status.asStateFlow()

    /** Explicit opt-in for taste sharing. Default OFF, never persisted on. */
    private val _shareTaste = MutableStateFlow(false)
    val shareTaste: StateFlow<Boolean> = _shareTaste.asStateFlow()

    /** Measured guest drift (target - local position) at last sync, ms. */
    private val _lastDriftMs = MutableStateFlow<Long?>(null)
    val lastDriftMs: StateFlow<Long?> = _lastDriftMs.asStateFlow()

    private val _lastSyncAtMs = MutableStateFlow(0L)
    val lastSyncAtMs: StateFlow<Long> = _lastSyncAtMs.asStateFlow()

    /**
     * Non-fatal notice while connected (host left but room stays alive
     * for their reconnect, rate limit, rejected state). Cleared when the
     * situation resolves; never replaces the Connected status.
     */
    private val _notice = MutableStateFlow<ListenErrorKind?>(null)
    val notice: StateFlow<ListenErrorKind?> = _notice.asStateFlow()

    /** Code of the last session (for prefill / retry), blank when none. */
    val lastRoomCode: String get() = prefs.getString(KEY_CODE, "").orEmpty()

    private val httpClient = Http.client.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    @Volatile private var socket: WebSocket? = null
    @Volatile private var generation = 0L
    @Volatile private var intentionalClose = false
    @Volatile private var fatalClose = false

    private var roomCode: String = ""
    private var displayName: String = ""
    private var hostToken: String? = null
    private var reconnectAttempt = 0
    private var reconnectJob: Job? = null
    private var pingJob: Job? = null
    private var lastSentState: RoomPlaybackState? = null
    private var lastSentAtMs = 0L

    init {
        // Host broadcast: player state ticks ~2x/s while playing, but
        // HostSendPolicy filters to real changes + heartbeat, so this
        // collector is cheap and idle-quiet when paused/disconnected.
        scope.launch {
            player.state.collect { maybeSendHostState(force = false) }
        }
    }

    // ------------------------------------------------------------------ API

    /** POST /api/rooms, then connect as host with the returned token. */
    fun createRoom(name: String) {
        val resolvedName = resolveName(name)
        disconnectSocket()
        _status.value = ListenStatus.Connecting(code = "")
        val request = Request.Builder()
            .url("${ListenTogetherProtocol.BASE_URL}/api/rooms")
            .header("User-Agent", Http.USER_AGENT)
            .post(
                ClientMessages.createRoomBody(resolvedName)
                    .toRequestBody("application/json".toMediaType()),
            )
            .build()
        httpClient.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                _status.value = ListenStatus.Error(ListenErrorKind.NETWORK)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    val body = it.body?.string().orEmpty()
                    if (!it.isSuccessful) {
                        _status.value = ListenStatus.Error(
                            kind = errorKindFor(it.code, body),
                        )
                        return
                    }
                    val created = CreatedRoom.fromJson(body)
                    if (created == null) {
                        _status.value = ListenStatus.Error(ListenErrorKind.SERVER)
                        return
                    }
                    saveSession(created.code, created.hostToken, resolvedName)
                    connect(created.code, resolvedName, created.hostToken)
                }
            }
        })
    }

    /** Join by raw code or invite link text. Reclaims host when the
     *  stored last-session token matches this code. */
    fun join(codeOrLink: String, name: String) {
        val code = ListenTogetherProtocol.parseInviteCode(codeOrLink)
        if (code == null) {
            _status.value = ListenStatus.Error(
                ListenErrorKind.INVALID_CODE, canRetry = false,
            )
            return
        }
        val resolvedName = resolveName(name)
        val storedToken = prefs.getString(KEY_TOKEN, "").orEmpty()
        val token = storedToken.takeIf {
            it.isNotBlank() && lastRoomCode.equals(code, ignoreCase = true)
        }
        connect(code, resolvedName, token)
    }

    /** Manual retry after an error / exhausted reconnects. */
    fun retry() {
        val code = when (val current = _status.value) {
            is ListenStatus.Error -> current.code.ifBlank { lastRoomCode }
            is ListenStatus.Connecting -> current.code
            is ListenStatus.Connected -> current.code
            ListenStatus.Disconnected -> lastRoomCode
        }
        if (code.isBlank()) {
            _status.value = ListenStatus.Disconnected
            return
        }
        reconnectAttempt = 0
        join(code, displayName)
    }

    /** Leave the room: tell the server, close, forget the session. */
    fun leave() {
        intentionalClose = true
        reconnectJob?.cancel()
        pingJob?.cancel()
        val _ = runCatching { socket?.send(ClientMessages.leave()) }
        disconnectSocket()
        clearSession()
        _lastDriftMs.value = null
        _lastSyncAtMs.value = 0L
        _notice.value = null
        _status.value = ListenStatus.Disconnected
    }

    /**
     * Opt-in taste sharing. Turning it on sends the current real-history
     * profile (and re-sends after every reconnect); turning it off sends
     * an empty profile so the server drops the previous one.
     */
    fun setShareTaste(enabled: Boolean) {
        _shareTaste.value = enabled
        if (_status.value is ListenStatus.Connected) {
            sendTaste(if (enabled) tasteProvider() else TasteProfile())
        }
    }

    /**
     * KVM fixture only: seed a status without network so screenshots can
     * cover waiting-countdown / joined / expired states. Never called
     * from production UI paths.
     */
    fun fixtureStatus(status: ListenStatus) {
        disconnectSocket()
        _status.value = status
    }

    /** Name the room will use when the field is left blank (profile name). */
    fun suggestedName(): String = resolveName("")

    /** Current local taste profile (for the honest preview in the UI). */
    fun localTaste(): TasteProfile = tasteProvider()

    /**
     * Putar blend: search YouTube Music for the top blend artists and
     * play a real queue of their songs. As host the guests follow via
     * state sync; as guest this leaves the room first (explicit tap =
     * choose the blend over host sync) and reports that honestly.
     */
    suspend fun playBlend(): BlendPlayResult {
        val connected = _status.value as? ListenStatus.Connected
            ?: return BlendPlayResult.NoBlend
        val blend = connected.blend?.takeIf { !it.isEmpty }
            ?: return BlendPlayResult.NoBlend
        val songs = mutableListOf<Song>()
        for (artist in blend.artists.take(5)) {
            val results = runCatching { searchSongs(artist.name) }
                .getOrDefault(emptyList())
                .filter { !it.isPodcastEpisode }
            val pick = results.firstOrNull {
                it.artist.contains(artist.name, ignoreCase = true)
            } ?: results.firstOrNull()
            if (pick != null && songs.none { it.id == pick.id }) songs += pick
        }
        if (songs.isEmpty()) return BlendPlayResult.NoResults
        val leftRoom = !connected.isHost
        if (leftRoom) leave()
        player.play(songs, 0, source = "titik_temu_blend")
        return BlendPlayResult.Played(songs.size, leftRoom)
    }

    // ------------------------------------------------------------- internal

    private fun resolveName(name: String): String =
        name.trim().ifBlank { displayNameProvider().trim() }
            .ifBlank { prefs.getString(KEY_NAME, "").orEmpty() }
            .take(40)

    private fun connect(code: String, name: String, token: String?) {
        disconnectSocket()
        intentionalClose = false
        fatalClose = false
        roomCode = code.uppercase()
        displayName = name
        hostToken = token
        _status.value = ListenStatus.Connecting(roomCode, reconnectAttempt)
        val request = Request.Builder()
            .url(ListenTogetherProtocol.wsUrl(roomCode, name, token))
            .header("User-Agent", Http.USER_AGENT)
            .build()
        val gen = ++generation
        socket = httpClient.newWebSocket(request, Listener(gen))
    }

    private fun disconnectSocket() {
        generation++
        pingJob?.cancel()
        val _ = runCatching { socket?.close(1000, null) }
        socket = null
    }

    private inner class Listener(private val gen: Long) : WebSocketListener() {
        private fun stale(): Boolean = gen != generation

        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (stale()) return
            pingJob?.cancel()
            pingJob = scope.launch {
                while (true) {
                    delay(PING_MS)
                    if (stale()) break
                    val _ = runCatching {
                        webSocket.send(ClientMessages.ping(System.currentTimeMillis()))
                    }
                }
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (stale()) return
            val message = ServerMessageParser.parse(text) ?: return
            when (message) {
                is ServerMessage.Welcome -> onWelcome(message)
                is ServerMessage.Participants -> {
                    if (message.participants.any { it.isHost } &&
                        _notice.value == ListenErrorKind.HOST_LEFT
                    ) {
                        _notice.value = null
                    }
                    updateConnected {
                        it.copy(
                            participants = message.participants,
                            // Guest joined -> server sends expiresAt null
                            // -> countdown disappears.
                            expiresAtMs = if (message.expiresAtMs >= 0L) {
                                RoomExpiry.localExpiresAtMs(
                                    message.expiresAtMs,
                                    message.serverTimeMs,
                                    System.currentTimeMillis(),
                                )
                            } else {
                                it.expiresAtMs
                            },
                        )
                    }
                }
                is ServerMessage.State -> onRemoteState(message.state, message.serverTimeMs)
                is ServerMessage.Blend -> updateConnected {
                    it.copy(blend = message.blend)
                }
                is ServerMessage.Pong -> Unit
                is ServerMessage.Error -> onServerError(message)
                ServerMessage.HostLeft -> onHostLeft()
                is ServerMessage.RoomExpired ->
                    failTerminal(ListenErrorKind.ROOM_EXPIRED)
                is ServerMessage.Unknown -> Unit
            }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (stale()) return
            if (reason.contains("expired", ignoreCase = true)) {
                failTerminal(ListenErrorKind.ROOM_EXPIRED)
            } else {
                onSocketGone()
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (stale()) return
            // A 404/410 handshake means the room is gone/expired: honest
            // terminal error instead of pointless reconnects.
            when (response?.code) {
                404 -> return failTerminal(ListenErrorKind.ROOM_NOT_FOUND)
                410 -> return failTerminal(ListenErrorKind.ROOM_EXPIRED)
                403, 429 -> return failTerminal(ListenErrorKind.ROOM_FULL)
            }
            onSocketGone()
        }
    }

    private fun onWelcome(message: ServerMessage.Welcome) {
        reconnectAttempt = 0
        _notice.value = null
        val code = message.code.ifBlank { roomCode }.uppercase()
        roomCode = code
        if (message.isHost && !hostToken.isNullOrBlank()) {
            saveSession(code, hostToken.orEmpty(), displayName)
        } else if (!message.isHost) {
            // Joined as guest: remember the code for retry, no token.
            prefs.edit {
                putString(KEY_CODE, code)
                putString(KEY_NAME, displayName)
                remove(KEY_TOKEN)
            }
        }
        _status.value = ListenStatus.Connected(
            code = code,
            isHost = message.isHost,
            participantId = message.participantId,
            participants = message.participants,
            blend = message.blend
                ?: (_status.value as? ListenStatus.Connected)?.blend,
            hostState = message.state,
            expiresAtMs = RoomExpiry.localExpiresAtMs(
                message.expiresAtMs, message.serverTimeMs,
                System.currentTimeMillis(),
            ),
        )
        if (message.isHost) {
            lastSentState = null
            maybeSendHostState(force = true)
        } else if (message.state != null) {
            applyRemoteState(message.state, message.serverTimeMs)
        }
        if (_shareTaste.value) sendTaste(tasteProvider())
    }

    private fun onRemoteState(state: RoomPlaybackState, serverTimeMs: Long) {
        val connected = _status.value as? ListenStatus.Connected ?: return
        // The host never applies its own echoed state.
        if (connected.isHost) return
        updateConnected { it.copy(hostState = state) }
        applyRemoteState(state, serverTimeMs)
    }

    private fun applyRemoteState(state: RoomPlaybackState, serverTimeMs: Long) {
        val now = System.currentTimeMillis()
        val payload = state.toPayload(serverTimeMs, now)
        val current = player.state.value
        _lastDriftMs.value = if (current.current?.id == payload.songId) {
            ListenTogetherPolicy.compensatedPositionMs(payload, now) -
                current.positionMs
        } else {
            null
        }
        _lastSyncAtMs.value = now
        player.applyListenTogether(payload)
    }

    private fun onServerError(message: ServerMessage.Error) {
        val kind = errorKindForCode(message.code)
        val fatal = kind == ListenErrorKind.ROOM_NOT_FOUND ||
            kind == ListenErrorKind.ROOM_EXPIRED ||
            kind == ListenErrorKind.ROOM_FULL
        if (!fatal && _status.value is ListenStatus.Connected) {
            // Non-fatal (not_host, rate_limited, invalid_state, ...):
            // surface a notice, keep the session and socket alive.
            _notice.value = kind
            return
        }
        if (kind == ListenErrorKind.HOST_LEFT) {
            onHostLeft()
            return
        }
        failTerminal(kind)
    }

    private fun onHostLeft() {
        // The room stays alive server-side so the host can reconnect
        // with their token; guests keep the socket and see an honest
        // notice instead of being kicked out of a living room.
        if (_status.value is ListenStatus.Connected) {
            _notice.value = ListenErrorKind.HOST_LEFT
        } else {
            _status.value = ListenStatus.Error(
                ListenErrorKind.HOST_LEFT, code = roomCode, canRetry = false,
            )
        }
    }

    private fun failTerminal(kind: ListenErrorKind) {
        // Deliberately never touches the player: when a room expires
        // the host's music keeps playing, only the session ends.
        fatalClose = true
        reconnectJob?.cancel()
        disconnectSocket()
        if (kind == ListenErrorKind.ROOM_NOT_FOUND ||
            kind == ListenErrorKind.ROOM_EXPIRED
        ) {
            clearSession()
        }
        // An expired code can never work again: no retry, the UI offers
        // creating a fresh code instead.
        _status.value = ListenStatus.Error(
            kind, code = roomCode,
            canRetry = kind != ListenErrorKind.ROOM_EXPIRED,
        )
    }

    /**
     * Socket dropped without intent: bounded automatic reconnect.
     * Every reconnect re-handshakes with the server, which revalidates
     * the idle deadline; a room that expired meanwhile answers 410 and
     * lands in the terminal ROOM_EXPIRED state instead of looping.
     */
    private fun onSocketGone() {
        pingJob?.cancel()
        socket = null
        if (intentionalClose || fatalClose) return
        val nextAttempt = reconnectAttempt + 1
        val delayMs = ReconnectPolicy.delayMs(nextAttempt)
        if (delayMs == null || roomCode.isBlank()) {
            _status.value = ListenStatus.Error(
                ListenErrorKind.NETWORK, code = roomCode,
            )
            return
        }
        reconnectAttempt = nextAttempt
        _status.value = ListenStatus.Connecting(roomCode, reconnectAttempt)
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(delayMs)
            if (!intentionalClose && !fatalClose) {
                connect(roomCode, displayName, hostToken)
            }
        }
    }

    private fun maybeSendHostState(force: Boolean) {
        val connected = _status.value as? ListenStatus.Connected ?: return
        if (!connected.isHost) return
        val payload = player.exportListenTogether() ?: return
        val state = RoomPlaybackState.fromPayload(payload)
        val now = System.currentTimeMillis()
        if (!force && !HostSendPolicy.shouldSend(lastSentState, state, now, lastSentAtMs)) {
            return
        }
        if (socket?.send(ClientMessages.state(state)) == true) {
            lastSentState = state
            lastSentAtMs = now
        }
    }

    private fun sendTaste(profile: TasteProfile) {
        val _ = runCatching { socket?.send(ClientMessages.taste(profile)) }
    }

    private inline fun updateConnected(
        transform: (ListenStatus.Connected) -> ListenStatus.Connected,
    ) {
        val current = _status.value as? ListenStatus.Connected ?: return
        _status.value = transform(current)
    }

    private fun saveSession(code: String, token: String, name: String) {
        prefs.edit {
            putString(KEY_CODE, code.uppercase())
            putString(KEY_TOKEN, token)
            putString(KEY_NAME, name)
            putLong(KEY_SAVED_AT, System.currentTimeMillis())
        }
    }

    private fun clearSession() {
        prefs.edit { clear() }
        hostToken = null
        lastSentState = null
    }

    private fun errorKindFor(httpCode: Int, body: String): ListenErrorKind {
        val serverCode = runCatching {
            val o = JSONObject(body)
            o.optString("code").ifBlank { o.optString("error") }
        }.getOrDefault("")
        val byCode = errorKindForCode(serverCode)
        if (byCode != ListenErrorKind.SERVER) return byCode
        return when (httpCode) {
            404 -> ListenErrorKind.ROOM_NOT_FOUND
            410 -> ListenErrorKind.ROOM_EXPIRED
            403, 409 -> ListenErrorKind.ROOM_FULL
            in 500..599 -> ListenErrorKind.SERVER
            else -> ListenErrorKind.SERVER
        }
    }

    private fun errorKindForCode(code: String): ListenErrorKind {
        val normalized = code.lowercase()
        return when {
            "not_found" in normalized || "notfound" in normalized ->
                ListenErrorKind.ROOM_NOT_FOUND
            "expired" in normalized || "gone" in normalized ->
                ListenErrorKind.ROOM_EXPIRED
            "full" in normalized -> ListenErrorKind.ROOM_FULL
            "host_left" in normalized || "hostleft" in normalized ->
                ListenErrorKind.HOST_LEFT
            "invalid" in normalized -> ListenErrorKind.INVALID_CODE
            else -> ListenErrorKind.SERVER
        }
    }

    companion object {
        private const val PREFS = "euristic_listen_together"
        private const val KEY_CODE = "code"
        private const val KEY_TOKEN = "host_token"
        private const val KEY_NAME = "name"
        private const val KEY_SAVED_AT = "saved_at"
        private const val PING_MS = 25_000L

        /** Drift at/below this reads as "in sync" in the UI. */
        const val IN_SYNC_DRIFT_MS = 1_500L

        fun isInSync(driftMs: Long?): Boolean =
            driftMs != null && abs(driftMs) <= IN_SYNC_DRIFT_MS
    }
}
