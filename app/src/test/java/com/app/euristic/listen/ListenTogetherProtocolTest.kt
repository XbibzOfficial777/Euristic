package com.app.euristic.listen

import com.app.euristic.data.HistoryEntry
import com.app.euristic.data.Song
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenTogetherProtocolTest {

    // ------------------------------------------------------------ invite

    @Test
    fun `invite code parses from raw code and both link shapes`() {
        assertEquals("ABCD2345", ListenTogetherProtocol.parseInviteCode("ABCD2345"))
        assertEquals("ABCD2345", ListenTogetherProtocol.parseInviteCode(" abcd2345 "))
        assertEquals(
            "ABCD2345",
            ListenTogetherProtocol.parseInviteCode(
                "https://euristic.xbibzsubdo.web.id/join/ABCD2345",
            ),
        )
        assertEquals(
            "ABCD2345",
            ListenTogetherProtocol.parseInviteCode("euristic://join/ABCD2345"),
        )
        assertEquals(
            "ABCD2345",
            ListenTogetherProtocol.parseInviteCode(
                "Gabung yuk https://euristic.xbibzsubdo.web.id/join/ABCD2345 sekarang",
            ),
        )
        assertEquals(
            "ABCD2345",
            ListenTogetherProtocol.parseInviteCode("ABCD-2345"),
        )
    }

    @Test
    fun `deep link join code is sanitized`() {
        assertEquals("6RM4B65G", ListenTogetherProtocol.sanitizeJoinCode("6rm4b65g"))
        assertEquals("", ListenTogetherProtocol.sanitizeJoinCode("!!!"))
        assertEquals("", ListenTogetherProtocol.sanitizeJoinCode(null))
        assertEquals("", ListenTogetherProtocol.sanitizeJoinCode(""))
        assertEquals("", ListenTogetherProtocol.sanitizeJoinCode("a".repeat(64)))
    }

    @Test
    fun `junk join link still routes to blank join form`() {
        // Regression 52671395676: euristic://join/!!! sanitized to ""
        // and RootScreen treated blank as "no join intent", landing
        // on Beranda. The contract: null = no join link, "" = join
        // link with junk segment -> blank Dengar Bersama form.
        val junk = com.app.euristic.ui.RootIntent(
            id = 1,
            joinCode = ListenTogetherProtocol.sanitizeJoinCode("!!!"),
        )
        assertEquals("", junk.joinCode)
        assertTrue(junk.joinCode != null)
        assertNull(com.app.euristic.ui.RootIntent(id = 2).joinCode)
    }

    @Test
    fun `legacy payload and junk are not invite codes`() {
        assertNull(
            ListenTogetherProtocol.parseInviteCode(
                "euristic://listen?room=ABC234&song=xyz&pos=0&at=0&playing=1",
            ),
        )
        assertNull(ListenTogetherProtocol.parseInviteCode(""))
        assertNull(ListenTogetherProtocol.parseInviteCode("halo dunia ini bukan kode"))
        assertNull(
            ListenTogetherProtocol.parseInviteCode(
                "https://example.com/join/ABCD2345",
            ),
        )
        assertTrue(
            ListenTogetherProtocol.isLegacyPayload(
                "euristic://listen?room=ABC234&song=xyz",
            ),
        )
    }

    @Test
    fun `invite and ws urls follow the locked protocol`() {
        assertEquals(
            "https://euristic.xbibzsubdo.web.id/join/ABCD2345",
            ListenTogetherProtocol.inviteUrl("abcd2345"),
        )
        assertEquals(
            "wss://euristic.xbibzsubdo.web.id/api/rooms/ABCD2345/ws?name=Budi+Santoso",
            ListenTogetherProtocol.wsUrl("ABCD2345", "Budi Santoso", null),
        )
        assertEquals(
            "wss://euristic.xbibzsubdo.web.id/api/rooms/ABCD2345/ws" +
                "?name=Budi&token=tok123",
            ListenTogetherProtocol.wsUrl("ABCD2345", "Budi", "tok123"),
        )
    }

    // ------------------------------------------------------- server parse

    @Test
    fun `welcome parses participants state and host flag`() {
        val message = ServerMessageParser.parse(
            """
            {"type":"welcome","participantId":"p1","isHost":true,"code":"ABCD2345",
             "participants":[{"id":"p1","name":"Budi","isHost":true},
                             {"id":"p2","name":"Sari","isHost":false}],
             "state":{"songId":"s1","title":"Lagu","artist":"Artis","album":"Album",
                      "durationMs":200000,"artworkUrl":"https://img","positionMs":30000,
                      "playing":true,"sentAtMs":1000},
             "serverTime":2000}
            """.trimIndent(),
        ) as ServerMessage.Welcome
        assertEquals("p1", message.participantId)
        assertTrue(message.isHost)
        assertEquals("ABCD2345", message.code)
        assertEquals(2, message.participants.size)
        assertEquals("Sari", message.participants[1].name)
        assertFalse(message.participants[1].isHost)
        assertEquals("s1", message.state?.songId)
        assertEquals(30_000L, message.state?.positionMs)
        assertEquals(2_000L, message.serverTimeMs)
    }

    @Test
    fun `welcome without state and participants update parse`() {
        val welcome = ServerMessageParser.parse(
            """{"type":"welcome","participantId":"p2","isHost":false,"code":"ABCD2345",
                "participants":[],"state":null,"serverTime":5}""",
        ) as ServerMessage.Welcome
        assertNull(welcome.state)
        assertFalse(welcome.isHost)

        val participants = ServerMessageParser.parse(
            """{"type":"participants","participants":[{"id":"p1","name":"Budi","isHost":true}]}""",
        ) as ServerMessage.Participants
        assertEquals(1, participants.participants.size)
        assertTrue(participants.participants[0].isHost)
    }

    @Test
    fun `state pong error host_left and unknown parse`() {
        val state = ServerMessageParser.parse(
            """{"type":"state","state":{"songId":"s9","positionMs":1000,"playing":false,"sentAtMs":50},"serverTime":60}""",
        ) as ServerMessage.State
        assertEquals("s9", state.state.songId)
        assertFalse(state.state.playing)
        assertEquals(60L, state.serverTimeMs)

        val pong = ServerMessageParser.parse(
            """{"type":"pong","t":123,"serverTime":456}""",
        ) as ServerMessage.Pong
        assertEquals(123L, pong.t)
        assertEquals(456L, pong.serverTimeMs)

        val error = ServerMessageParser.parse(
            """{"type":"error","code":"room_not_found","message":"nope"}""",
        ) as ServerMessage.Error
        assertEquals("room_not_found", error.code)

        assertEquals(
            ServerMessage.HostLeft,
            ServerMessageParser.parse("""{"type":"host_left"}"""),
        )
        assertTrue(
            ServerMessageParser.parse("""{"type":"sesuatu"}""")
                is ServerMessage.Unknown,
        )
        assertNull(ServerMessageParser.parse("bukan json"))
        // State without a song id is not a usable state.
        assertTrue(
            ServerMessageParser.parse("""{"type":"state","state":{}}""")
                is ServerMessage.Unknown,
        )
    }

    @Test
    fun `created room response parses with invite fallback`() {
        val created = CreatedRoom.fromJson(
            """{"code":"abcd2345","hostToken":"tok","inviteUrl":"https://euristic.xbibzsubdo.web.id/join/ABCD2345","wsUrl":"wss://x"}""",
        )
        assertEquals("ABCD2345", created?.code)
        assertEquals("tok", created?.hostToken)
        assertNull(CreatedRoom.fromJson("""{"code":"ABCD2345"}"""))
        assertNull(CreatedRoom.fromJson("junk"))
    }

    // ---------------------------------------------------- state -> payload

    @Test
    fun `state maps to payload anchored by server time`() {
        val state = RoomPlaybackState(
            songId = "s1", title = "Lagu", artist = "Artis",
            positionMs = 30_000, playing = true, sentAtMs = 1_000,
        )
        // Server relayed 2s after host sent; local now is unrelated epoch.
        val payload = state.toPayload(serverTimeMs = 3_000, nowMs = 100_000)
        assertEquals(98_000L, payload.timestampMs)
        assertEquals(30_000L, payload.positionMs)
        assertTrue(payload.playing)
        assertEquals("Lagu", payload.title)
    }

    @Test
    fun `skewed host clock cannot push payload age negative or huge`() {
        val state = RoomPlaybackState(
            songId = "s1", positionMs = 0, playing = true, sentAtMs = 999_999,
        )
        val payload = state.toPayload(serverTimeMs = 1_000, nowMs = 50_000)
        assertEquals(50_000L, payload.timestampMs)

        val ancient = RoomPlaybackState(
            songId = "s1", positionMs = 0, playing = true, sentAtMs = 1,
        )
        val clamped = ancient.toPayload(serverTimeMs = 999_999_999, nowMs = 50_000)
        assertEquals(50_000L - 10 * 60_000L, clamped.timestampMs)

        // sentAtMs = 0 means unknown: age is 0, never invented.
        val unknown = RoomPlaybackState(
            songId = "s1", positionMs = 0, playing = true, sentAtMs = 0,
        )
        assertEquals(
            50_000L,
            unknown.toPayload(serverTimeMs = 999_999_999, nowMs = 50_000).timestampMs,
        )
    }

    // ------------------------------------------------------ host sending

    private fun roomState(
        songId: String = "s1",
        positionMs: Long = 10_000,
        playing: Boolean = true,
        sentAtMs: Long = 0,
    ) = RoomPlaybackState(
        songId = songId, positionMs = positionMs,
        playing = playing, sentAtMs = sentAtMs,
    )

    @Test
    fun `host sends on song change play pause and seek only`() {
        val sent = roomState(sentAtMs = 0)
        // Normal playback tick 1s later: predicted position, no send.
        assertFalse(
            HostSendPolicy.shouldSend(
                sent, roomState(positionMs = 11_000, sentAtMs = 1_000),
                nowMs = 1_000, lastSentAtMs = 0,
            ),
        )
        // Song change sends immediately.
        assertTrue(
            HostSendPolicy.shouldSend(
                sent, roomState(songId = "s2", positionMs = 0, sentAtMs = 1_000),
                nowMs = 1_000, lastSentAtMs = 0,
            ),
        )
        // Pause sends immediately.
        assertTrue(
            HostSendPolicy.shouldSend(
                sent, roomState(positionMs = 11_000, playing = false, sentAtMs = 1_000),
                nowMs = 1_000, lastSentAtMs = 0,
            ),
        )
        // Seek forward >2s from predicted sends.
        assertTrue(
            HostSendPolicy.shouldSend(
                sent, roomState(positionMs = 30_000, sentAtMs = 1_000),
                nowMs = 1_000, lastSentAtMs = 0,
            ),
        )
        // Seek backward while paused sends too.
        val paused = roomState(playing = false, sentAtMs = 0)
        assertTrue(
            HostSendPolicy.shouldSend(
                paused,
                roomState(positionMs = 2_000, playing = false, sentAtMs = 1_000),
                nowMs = 1_000, lastSentAtMs = 0,
            ),
        )
        // First state ever sends.
        assertTrue(
            HostSendPolicy.shouldSend(null, roomState(), nowMs = 0, lastSentAtMs = 0),
        )
    }

    @Test
    fun `host heartbeat every five seconds while playing only`() {
        val sent = roomState(sentAtMs = 0)
        assertFalse(
            HostSendPolicy.shouldSend(
                sent, roomState(positionMs = 14_900, sentAtMs = 4_900),
                nowMs = 4_900, lastSentAtMs = 0,
            ),
        )
        assertTrue(
            HostSendPolicy.shouldSend(
                sent, roomState(positionMs = 15_000, sentAtMs = 5_000),
                nowMs = 5_000, lastSentAtMs = 0,
            ),
        )
        val paused = roomState(playing = false, sentAtMs = 0)
        assertFalse(
            HostSendPolicy.shouldSend(
                paused, roomState(playing = false, sentAtMs = 60_000),
                nowMs = 60_000, lastSentAtMs = 0,
            ),
        )
    }

    @Test
    fun `reconnect backoff is bounded`() {
        assertEquals(1_000L, ReconnectPolicy.delayMs(1))
        assertEquals(30_000L, ReconnectPolicy.delayMs(6))
        assertNull(ReconnectPolicy.delayMs(7))
        assertNull(ReconnectPolicy.delayMs(0))
    }

    // ------------------------------------------------------------- taste

    private fun historyEntry(
        artist: String,
        playCount: Int,
        durationMs: Long = 180_000,
        id: String = artist + playCount,
    ) = HistoryEntry(
        Song(id = id, title = "Lagu $id", artist = artist, durationMs = durationMs),
        playedAt = 0L,
        playCount = playCount,
    )

    @Test
    fun `taste profile ranks real history by plays and duration`() {
        val profile = TasteProfile.fromHistory(
            listOf(
                historyEntry("Ajeng Febria", playCount = 10),
                historyEntry("Hindia", playCount = 4),
                historyEntry("Hindia", playCount = 4, id = "hindia-2"),
                historyEntry("Sekali Putar", playCount = 1),
            ),
        )
        assertEquals(
            listOf("Ajeng Febria", "Hindia", "Sekali Putar"),
            profile.artists.map { it.name },
        )
        assertEquals(1.0, profile.artists[0].weight, 0.0001)
        assertTrue(profile.artists[1].weight < 1.0)
        assertTrue(profile.artists[1].weight > profile.artists[2].weight)
        // No genre metadata exists on songs: honestly empty, never invented.
        assertTrue(profile.genres.isEmpty())
    }

    @Test
    fun `taste profile credits featured artists and caps at twenty`() {
        val history = (1..30).map { i ->
            historyEntry("Artis $i", playCount = 31 - i, id = "a$i")
        } + historyEntry("Duet feat. Tamu", playCount = 100, id = "duet")
        val profile = TasteProfile.fromHistory(history)
        assertEquals(20, profile.artists.size)
        assertTrue(profile.artists.any { it.name == "Duet" })
        assertTrue(profile.artists.any { it.name == "Tamu" })
        assertEquals(
            listOf("A", "B", "C"),
            TasteProfile.splitArtists("A, B & C"),
        )
    }

    @Test
    fun `empty history gives empty taste never dummy artists`() {
        assertTrue(TasteProfile.fromHistory(emptyList()).isEmpty)
        assertTrue(
            TasteProfile.fromHistory(
                listOf(historyEntry("", playCount = 5, id = "blank")),
            ).isEmpty,
        )
    }

    @Test
    fun `taste wire shape is exact and genres only from real metadata`() {
        val profile = TasteProfile.fromHistory(
            listOf(historyEntry("Hindia", playCount = 3, id = "h1")),
            genreBySongId = mapOf("h1" to "Indie"),
        )
        assertEquals(listOf("Indie"), profile.genres.map { it.name })
        val wire = JSONObject(ClientMessages.taste(profile))
        assertEquals("taste", wire.getString("type"))
        val taste = wire.getJSONObject("taste")
        val artists = taste.getJSONArray("artists")
        assertEquals(1, artists.length())
        assertEquals("Hindia", artists.getJSONObject(0).getString("name"))
        assertEquals(1.0, artists.getJSONObject(0).getDouble("weight"), 0.0001)
        assertEquals("Indie", taste.getJSONArray("genres").getJSONObject(0).getString("name"))
    }

    // ------------------------------------------------------------- blend

    @Test
    fun `blend parses and orders shared artists first then score`() {
        val message = ServerMessageParser.parse(
            """
            {"type":"blend","blend":{"artists":[
              {"name":"Solo Tinggi","score":0.95,"fromBoth":false},
              {"name":"Bersama Rendah","score":0.40,"fromBoth":true},
              {"name":"Bersama Tinggi","score":0.80,"fromBoth":true},
              {"name":"Solo Rendah","score":0.10,"fromBoth":false}],
             "participants":2}}
            """.trimIndent(),
        ) as ServerMessage.Blend
        assertEquals(
            listOf("Bersama Tinggi", "Bersama Rendah", "Solo Tinggi", "Solo Rendah"),
            message.blend.artists.map { it.name },
        )
        assertEquals(2, message.blend.participantCount)
        assertTrue(message.blend.artists[0].fromBoth)
    }

    @Test
    fun `blend participants may arrive as a list`() {
        val blend = RoomBlend.fromJson(
            JSONObject(
                """{"artists":[{"name":"Hindia","score":1,"fromBoth":true}],
                    "participants":[{"id":"p1"},{"id":"p2"},{"id":"p3"}]}""",
            ),
        )
        assertEquals(3, blend?.participantCount)
        assertEquals(1, blend?.artists?.size)
    }

    // ---------------------------------------------------- client messages

    @Test
    fun `blank artwork is omitted so server validation accepts state`() {
        val json = JSONObject(
            ClientMessages.state(
                RoomPlaybackState(songId = "s1", title = "", artworkUrl = ""),
            ),
        ).getJSONObject("state")
        assertFalse(json.has("artworkUrl"))
        assertFalse(json.has("title"))
        val withArt = JSONObject(
            ClientMessages.state(
                RoomPlaybackState(
                    songId = "s1", artworkUrl = "https://img.example/x.jpg",
                ),
            ),
        ).getJSONObject("state")
        assertEquals("https://img.example/x.jpg", withArt.getString("artworkUrl"))
    }

    @Test
    fun `typed crockford look-alikes normalize like the server`() {
        assertEquals("ABCD2345", ListenTogetherProtocol.parseInviteCode("ABCD2345"))
        assertEquals("0BJWX7XA", ListenTogetherProtocol.normalizeCode("OBJWX7XA"))
        assertEquals("1BJWX7XA", ListenTogetherProtocol.normalizeCode("IBJWX7XA"))
    }

    @Test
    fun `welcome carries the current blend`() {
        val welcome = ServerMessageParser.parse(
            """{"type":"welcome","participantId":"p2","isHost":false,"code":"ABCD2345",
                "participants":[],"state":null,"serverTime":5,
                "blend":{"artists":[{"name":"Hindia","score":2.85,"fromBoth":true}],
                         "genres":[],"participants":2}}""",
        ) as ServerMessage.Welcome
        assertEquals("Hindia", welcome.blend?.artists?.firstOrNull()?.name)
        assertEquals(2, welcome.blend?.participantCount)
    }

    @Test
    fun `client messages follow the locked wire shapes`() {
        val state = JSONObject(
            ClientMessages.state(roomState(sentAtMs = 42)),
        )
        assertEquals("state", state.getString("type"))
        assertEquals("s1", state.getJSONObject("state").getString("songId"))
        assertEquals(42L, state.getJSONObject("state").getLong("sentAtMs"))

        val ping = JSONObject(ClientMessages.ping(777))
        assertEquals("ping", ping.getString("type"))
        assertEquals(777L, ping.getLong("t"))

        assertEquals("leave", JSONObject(ClientMessages.leave()).getString("type"))
        assertEquals(
            "Budi",
            JSONObject(ClientMessages.createRoomBody(" Budi ")).getString("name"),
        )
    }

    @Test
    fun `join deadline countdown math and expiry messages parse`() {
        // Welcome while waiting carries the deadline; guest-joined
        // participants update carries expiresAt null (countdown off).
        val welcome = ServerMessageParser.parse(
            """{"type":"welcome","participantId":"p1","isHost":true,
                "code":"ABCD2345","participants":[],"state":null,
                "serverTime":1000,"expiresAt":601000}""",
        ) as ServerMessage.Welcome
        assertEquals(601_000L, welcome.expiresAtMs)
        val joined = ServerMessageParser.parse(
            """{"type":"participants","participants":[],"expiresAt":null,
                "serverTime":2000}""",
        ) as ServerMessage.Participants
        assertEquals(0L, joined.expiresAtMs)
        val expired = ServerMessageParser.parse(
            """{"type":"room_expired","message":"kedaluwarsa"}""",
        )
        assertTrue(expired is ServerMessage.RoomExpired)

        // Server-clock deadline re-anchored to a skewed local clock.
        assertEquals(
            5_000L + 600_000L,
            RoomExpiry.localExpiresAtMs(601_000L, 1_000L, 5_000L),
        )
        assertEquals(0L, RoomExpiry.localExpiresAtMs(0L, 1_000L, 5_000L))
        assertEquals("10:00", RoomExpiry.formatRemaining(600_000L))
        assertEquals("9:59", RoomExpiry.formatRemaining(599_000L))
        assertEquals("0:01", RoomExpiry.formatRemaining(1L))
        assertEquals("0:00", RoomExpiry.formatRemaining(0L))
    }
}
