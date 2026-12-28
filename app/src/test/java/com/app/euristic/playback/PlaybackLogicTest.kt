package com.app.euristic.playback

import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import com.app.euristic.R
import com.app.euristic.data.Song
import com.app.euristic.data.SongSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackLogicTest {

    // ---- queue resolution policy: placeholders, never expiring URLs ----

    @Test
    fun `youtube placeholder uri carries only the video id`() {
        assertEquals("euristic://stream/abc123", SongMediaItem.placeholderUri("abc123"))
    }

    // ---- queue ops ----

    @Test
    fun `move order and plan produce the target order`() {
        assertEquals(listOf(0, 2, 3, 1, 4), QueueOps.movedOrder(5, from = 1, to = 3))
        assertEquals(listOf(2, 0, 1, 3), QueueOps.movedOrder(4, from = 2, to = 0))
        assertEquals(listOf(0, 1, 2), QueueOps.movedOrder(3, from = 9, to = 0))

        val target = QueueOps.playNextOrder(size = 6, currentIndex = 1, selected = listOf(4, 5))
        assertEquals(listOf(0, 1, 4, 5, 2, 3), target)
        val order = (0 until 6).toMutableList()
        QueueOps.planMoves(target).forEach { (from, to) ->
            val item = order.removeAt(from)
            order.add(to, item)
        }
        assertEquals(target, order)
    }

    @Test
    fun `play selected next excludes current and preserves selection order`() {
        assertEquals(
            listOf(0, 1, 2, 4, 3, 5),
            QueueOps.playNextOrder(size = 6, currentIndex = 2, selected = listOf(4, 2, 99)),
        )
        assertEquals(
            listOf(0, 1, 2, 3),
            QueueOps.playNextOrder(size = 4, currentIndex = 1, selected = listOf(1)),
        )
    }

    @Test
    fun `move selected later sends selection to the end`() {
        assertEquals(
            listOf(1, 3, 4, 0, 2),
            QueueOps.moveLaterOrder(size = 5, currentIndex = 1, selected = listOf(2, 0)),
        )
        // Current is never moved away from the listener.
        assertEquals(
            listOf(1, 2, 3, 0),
            QueueOps.moveLaterOrder(size = 4, currentIndex = 1, selected = listOf(1, 0)),
        )
    }

    @Test
    fun `current index after bulk removal`() {
        assertEquals(1, QueueOps.currentIndexAfterRemoval(5, currentIndex = 2, removed = listOf(0)))
        assertEquals(2, QueueOps.currentIndexAfterRemoval(5, currentIndex = 2, removed = listOf(2)))
        assertEquals(0, QueueOps.currentIndexAfterRemoval(3, currentIndex = 2, removed = listOf(2, 1)))
        assertEquals(-1, QueueOps.currentIndexAfterRemoval(2, currentIndex = 0, removed = listOf(0, 1)))
    }

    // ---- estimated starts ----

    @Test
    fun `estimated starts account for position and speed`() {
        val estimates = QueueEstimates.startTimesMs(
            durationsMs = listOf(100_000, 200_000, 300_000, 100_000),
            currentIndex = 1,
            positionMs = 50_000,
            speed = 2f,
            repeatMode = Player.REPEAT_MODE_OFF,
            shuffle = false,
        )
        assertNull(estimates[0]) // history
        assertEquals(0L, estimates[1])
        assertEquals(75_000L, estimates[2]) // (200s-50s)/2
        assertEquals(225_000L, estimates[3]) // + 300s/2
    }

    @Test
    fun `estimated starts unknown under shuffle repeat-one or unknown duration`() {
        val shuffle = QueueEstimates.startTimesMs(
            listOf(100_000, 100_000, 100_000), 0, 0, 1f, Player.REPEAT_MODE_OFF, shuffle = true,
        )
        assertEquals(listOf(0L, null, null), shuffle)
        val repeatOne = QueueEstimates.startTimesMs(
            listOf(100_000, 100_000), 0, 0, 1f, Player.REPEAT_MODE_ONE, shuffle = false,
        )
        assertEquals(listOf(0L, null), repeatOne)
        val unknown = QueueEstimates.startTimesMs(
            listOf(100_000, 0, 100_000), 0, 0, 1f, Player.REPEAT_MODE_OFF, shuffle = false,
        )
        assertEquals(100_000L, unknown[1])
        assertNull(unknown[2])
    }

    // ---- restore serialization ----

    @Test
    fun `persisted queue round trips without stream urls`() {
        val persisted = PersistedQueue(
            songs = listOf(
                Song("a", "Satu", "Artis", durationMs = 1000),
                Song(
                    id = "local:1",
                    title = "Dua",
                    artist = "Artis",
                    source = SongSource.LOCAL,
                    localUri = "content://media/1",
                ),
            ),
            index = 1,
            positionMs = 42_000,
            shuffle = true,
            repeatMode = Player.REPEAT_MODE_ALL,
            speed = 1.25f,
            queueSource = "Playlist Saya",
        )
        val json = persisted.toJson()
        assertFalse(json.contains("googlevideo"))
        assertFalse(json.contains("euristic://"))
        val back = PersistedQueue.fromJson(json) ?: throw AssertionError("parse failed")
        assertEquals(2, back.songs.size)
        assertEquals(1, back.index)
        assertEquals(42_000L, back.positionMs)
        assertTrue(back.shuffle)
        assertEquals(Player.REPEAT_MODE_ALL, back.repeatMode)
        assertEquals(1.25f, back.speed, 0.001f)
        assertEquals("Playlist Saya", back.queueSource)
        assertEquals("content://media/1", back.songs[1].localUri)
    }

    @Test
    fun `persisted queue rejects garbage and clamps index`() {
        assertNull(PersistedQueue.fromJson("not json"))
        assertNull(PersistedQueue.fromJson("{}"))
        val clamped = PersistedQueue.fromJson(
            """{"songs":[{"id":"a","title":"t","artist":"x"}],"index":99,"speed":9}""",
        ) ?: throw AssertionError("parse failed")
        assertEquals(0, clamped.index)
        assertEquals(2f, clamped.speed, 0.001f)
    }

    // ---- crossfade ----

    @Test
    fun `crossfade factor ramps and trigger respects repeat one`() {
        assertEquals(1f, CrossfadePolicy.fadeOutFactor(10_000, 5_000), 0.001f)
        assertEquals(0.5f, CrossfadePolicy.fadeOutFactor(2_500, 5_000), 0.001f)
        assertEquals(0f, CrossfadePolicy.fadeOutFactor(0, 5_000), 0.001f)
        assertTrue(CrossfadePolicy.shouldTrigger(4_000, 5_000, hasNext = true, repeatOne = false))
        assertFalse(CrossfadePolicy.shouldTrigger(4_000, 5_000, hasNext = true, repeatOne = true))
        assertFalse(CrossfadePolicy.shouldTrigger(4_000, 5_000, hasNext = false, repeatOne = false))
        assertFalse(CrossfadePolicy.shouldTrigger(4_000, 0, hasNext = true, repeatOne = false))
    }

    // ---- Android Auto ranking + paging ----

    @Test
    fun `auto search ranks exact title first and local wins ties`() {
        val local = listOf(
            Song("l1", "Hujan", "Artis", source = SongSource.LOCAL, localUri = "content://x"),
            Song("l2", "Hujan Di Bulan Juni", "Artis"),
        )
        val online = listOf(
            Song("o1", "Hujan", "Artis Lain"),
            Song("o2", "Gerimis", "Hujan Band"),
        )
        val ranked = AutoSearchRanking.rank(local, online, "hujan")
        assertEquals("l1", ranked[0].id)
        assertEquals("o1", ranked[1].id)
        assertTrue(ranked.indexOfFirst { it.id == "l2" } < ranked.indexOfFirst { it.id == "o2" })
    }

    @Test
    fun `auto paging slices correctly`() {
        val items = (0 until 25).toList()
        assertEquals((0 until 10).toList(), AutoSearchRanking.page(items, 0, 10))
        assertEquals((20 until 25).toList(), AutoSearchRanking.page(items, 2, 10))
        assertEquals(emptyList<Int>(), AutoSearchRanking.page(items, 3, 10))
        assertEquals(items, AutoSearchRanking.page(items, 0, Int.MAX_VALUE))
        assertEquals(items, AutoSearchRanking.page(items, 0, 0))
        assertEquals(emptyList<Int>(), AutoSearchRanking.page(items, 1, 0))
    }

    // ---- record play policy ----

    @Test
    fun `record play needs genuine playback once`() {
        assertFalse(PlaybackRecordPolicy.shouldRecord(5_000, 200_000, alreadyRecorded = false))
        assertTrue(PlaybackRecordPolicy.shouldRecord(10_000, 200_000, alreadyRecorded = false))
        assertTrue(PlaybackRecordPolicy.shouldRecord(4_000, 6_000, alreadyRecorded = false))
        assertFalse(PlaybackRecordPolicy.shouldRecord(60_000, 200_000, alreadyRecorded = true))
    }

    // ---- listen together ----

    @Test
    fun `listen together compensates drift and rejects stale payloads`() {
        val payload = ListenTogetherPayload(
            songId = "a",
            positionMs = 30_000,
            timestampMs = 100_000,
            playing = true,
        )
        assertEquals(35_000L, ListenTogetherPolicy.compensatedPositionMs(payload, nowMs = 105_000))
        assertEquals(
            ListenTogetherPolicy.Action.SEEK_AND_SYNC,
            ListenTogetherPolicy.decide("a", 10_000, payload, nowMs = 105_000),
        )
        assertEquals(
            ListenTogetherPolicy.Action.SYNC_PLAY_STATE,
            ListenTogetherPolicy.decide("a", 34_500, payload, nowMs = 105_000),
        )
        assertEquals(
            ListenTogetherPolicy.Action.LOAD_SONG,
            ListenTogetherPolicy.decide("b", 0, payload, nowMs = 105_000),
        )
        assertEquals(
            ListenTogetherPolicy.Action.IGNORE_STALE,
            ListenTogetherPolicy.decide("a", 0, payload, nowMs = 100_000 + 10 * 60_000),
        )
        val roundTrip = ListenTogetherPayload.fromJson(payload.copy(title = "Judul").toJson())
        assertEquals("a", roundTrip?.songId)
        assertEquals("Judul", roundTrip?.title)
        assertNull(ListenTogetherPayload.fromJson("{}"))
    }

    // ---- lockscreen / notification media buttons ----

    @androidx.media3.common.util.UnstableApi
    @Test
    fun `media button repeat cycles off all one like the queue bar`() {
        assertEquals(Player.REPEAT_MODE_ALL, MediaButtonPolicy.nextRepeatMode(Player.REPEAT_MODE_OFF))
        assertEquals(Player.REPEAT_MODE_ONE, MediaButtonPolicy.nextRepeatMode(Player.REPEAT_MODE_ALL))
        assertEquals(Player.REPEAT_MODE_OFF, MediaButtonPolicy.nextRepeatMode(Player.REPEAT_MODE_ONE))
    }

    @androidx.media3.common.util.UnstableApi
    @Test
    fun `media button states map to distinct icons labels and vectors`() {
        val repeatIcons = listOf(Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ALL, Player.REPEAT_MODE_ONE)
            .map { MediaButtonPolicy.repeatIcon(it) }
        assertEquals(
            listOf(
                CommandButton.ICON_REPEAT_OFF,
                CommandButton.ICON_REPEAT_ALL,
                CommandButton.ICON_REPEAT_ONE,
            ),
            repeatIcons,
        )
        assertEquals(R.string.media_repeat_off, MediaButtonPolicy.repeatLabelRes(Player.REPEAT_MODE_OFF))
        assertEquals(R.string.media_repeat_all, MediaButtonPolicy.repeatLabelRes(Player.REPEAT_MODE_ALL))
        assertEquals(R.string.media_repeat_one, MediaButtonPolicy.repeatLabelRes(Player.REPEAT_MODE_ONE))
        val repeatDrawables = listOf(Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ALL, Player.REPEAT_MODE_ONE)
            .map { MediaButtonPolicy.repeatDrawableRes(it) }
        assertEquals(3, repeatDrawables.distinct().size)

        assertEquals(CommandButton.ICON_SHUFFLE_ON, MediaButtonPolicy.shuffleIcon(true))
        assertEquals(CommandButton.ICON_SHUFFLE_OFF, MediaButtonPolicy.shuffleIcon(false))
        assertEquals(R.string.media_shuffle_on, MediaButtonPolicy.shuffleLabelRes(true))
        assertEquals(R.string.media_shuffle_off, MediaButtonPolicy.shuffleLabelRes(false))
        assertTrue(
            MediaButtonPolicy.shuffleDrawableRes(true) != MediaButtonPolicy.shuffleDrawableRes(false),
        )

        assertEquals(CommandButton.ICON_HEART_FILLED, MediaButtonPolicy.favoriteIcon(true))
        assertEquals(CommandButton.ICON_HEART_UNFILLED, MediaButtonPolicy.favoriteIcon(false))
        assertTrue(
            MediaButtonPolicy.favoriteDrawableRes(true) != MediaButtonPolicy.favoriteDrawableRes(false),
        )
    }

    // ---- video fallback policy: decoder errors + first-frame watchdog ----

    @Test
    fun `decoder error range is deterministic fallback not retry`() {
        // Media3 decoding codes (4000s): init/failed/unsupported.
        assertTrue(VideoFallbackPolicy.isDecoderError(4001))
        assertTrue(VideoFallbackPolicy.isDecoderError(4002))
        assertTrue(VideoFallbackPolicy.isDecoderError(4004))
        // IO / parsing / unspecified stay on the retry path.
        assertFalse(VideoFallbackPolicy.isDecoderError(2000))
        assertFalse(VideoFallbackPolicy.isDecoderError(3003))
        assertFalse(VideoFallbackPolicy.isDecoderError(1000))
    }

    @Test
    fun `first frame watchdog only fires armed playing attached unrendered`() {
        val deadline = 12_000L
        assertTrue(
            VideoFallbackPolicy.firstFrameWatchdogDue(
                nowMs = deadline, deadlineMs = deadline,
                playWhenReady = true, surfaceAttached = true,
                frameRendered = false,
            ),
        )
        // Before the deadline: slow first segment is not a failure.
        assertFalse(
            VideoFallbackPolicy.firstFrameWatchdogDue(
                nowMs = deadline - 1, deadlineMs = deadline,
                playWhenReady = true, surfaceAttached = true,
                frameRendered = false,
            ),
        )
        // Paused, detached (mini-player), already rendered, or
        // disarmed must never trigger a fallback.
        assertFalse(
            VideoFallbackPolicy.firstFrameWatchdogDue(
                deadline, deadline, playWhenReady = false,
                surfaceAttached = true, frameRendered = false,
            ),
        )
        assertFalse(
            VideoFallbackPolicy.firstFrameWatchdogDue(
                deadline, deadline, playWhenReady = true,
                surfaceAttached = false, frameRendered = false,
            ),
        )
        assertFalse(
            VideoFallbackPolicy.firstFrameWatchdogDue(
                deadline, deadline, playWhenReady = true,
                surfaceAttached = true, frameRendered = true,
            ),
        )
        assertFalse(
            VideoFallbackPolicy.firstFrameWatchdogDue(
                deadline, deadlineMs = 0L, playWhenReady = true,
                surfaceAttached = true, frameRendered = false,
            ),
        )
    }
}
