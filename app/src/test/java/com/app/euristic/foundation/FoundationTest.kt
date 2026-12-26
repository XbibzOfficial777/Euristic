package com.app.euristic.foundation

import com.app.euristic.data.EuristicSettings
import com.app.euristic.data.HistoryEntry
import com.app.euristic.data.LibraryBackupJson
import com.app.euristic.data.Playlist
import com.app.euristic.data.ProtoBackup
import com.app.euristic.data.SerializationBackup
import com.app.euristic.data.Song
import com.app.euristic.data.SongStats
import com.app.euristic.shared.StreakState
import com.app.euristic.shared.TrackRef
import com.app.euristic.util.CachePolicy
import com.app.euristic.util.Contracts
import com.app.euristic.util.GuavaMatcher
import com.app.euristic.util.ImportMatch
import com.app.euristic.util.RequestSequencer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoundationTest {

    @Test
    fun settingsDefaultsMatchContract() {
        val settings = EuristicSettings()
        assertEquals("", settings.languageTag)
        assertEquals("plus-jakarta-sans", settings.uiFontId)
        assertEquals("plus-jakarta-sans", settings.lyricsFontId)
        assertFalse(settings.artworkEnhanceEnabled)
        assertFalse(settings.japaneseLyricsEnabled)
        assertFalse(settings.cacheWifiOnly)
        assertEquals(0, settings.loudnessMb)
        assertEquals("", settings.eqBandsCsv)
        assertEquals("home", settings.lastTab)
        assertEquals("line", settings.lyricsStyle)
        assertEquals("center", settings.lyricsAlignment)
        assertFalse(settings.lyricsDuet)
        assertEquals(24, settings.lyricsFontSize)
        assertEquals("normal", settings.lyricsSpacing)
        assertTrue(settings.lyricsFollow)
        assertTrue(settings.lyricsDimOthers)
        assertTrue(settings.lyricsPauseDots)
        assertTrue(settings.lyricsTapSeek)
        assertFalse(settings.lyricsFullscreen)
        assertTrue(settings.lyricsOnCover)
        assertFalse(settings.lyricsLockscreen)
        assertFalse(settings.lyricsOtherLanguage)
        assertTrue(settings.showStreak)
        assertTrue(settings.streakAnimation)
        assertTrue(settings.dynamicIsland)
        assertFalse(settings.videoEnabled)
        assertFalse(settings.shareVolume)
        assertEquals(listOf(100, -200), settings.copy(eqBandsCsv = "100, -200").eqBandsMb)
    }

    @Test
    fun settingsProtoRoundTrip() {
        val settings = EuristicSettings(
            languageTag = "id",
            lyricsStyle = "chat",
            lyricsFontSize = 28,
            dynamicIsland = false,
            eqBandsCsv = "0,100",
        )
        val proto = settings.toProto()
        assertEquals("id", proto.languageTag)
        assertEquals("chat", proto.lyricsStyle)
        assertEquals(28, proto.lyricsFontSize)
        assertFalse(proto.dynamicIsland)
        assertEquals("0,100", proto.eqBandsCsv)
    }

    @Test
    fun guavaMatcherPicksBestCandidate() {
        val tracks = listOf(TrackRef("Midnight City", "The Band", 240_000L))
        val candidates = listOf(
            listOf(
                TrackRef("Other Song", "Someone", 100_000L),
                TrackRef("Midnight City (Official Video)", "The Band", 241_000L),
            ),
        )
        val matches = GuavaMatcher.match(tracks, candidates)
        assertEquals(1, matches.size)
        assertTrue(matches[0].matched())
        assertEquals(1, matches[0].candidateIndex())
        assertTrue(matches[0].score() >= 55)
    }

    @Test
    fun autoValueObjectsBehave() {
        val policy = CachePolicy.fromMegabytes(1024, 256, true)
        assertEquals(1024L * 1024 * 1024, policy.audioCacheBytes())
        assertFalse(policy.allowsFill(onWifi = false, metered = false))
        assertTrue(policy.allowsFill(onWifi = true, metered = false))
        assertEquals(policy, CachePolicy.create(policy.audioCacheBytes(), policy.imageCacheBytes(), true))
        assertFalse(ImportMatch.create(0, -1, 0).matched())
    }

    @Test
    fun serializationAndProtoBackupRoundTrip() {
        val song = Song(
            id = "a",
            title = "One",
            artist = "Artist",
            description = "desc",
            views = 1234L,
        )
        val backup = LibraryBackupJson(
            exportedAt = 42L,
            playlists = listOf(Playlist("pl1", "Mix", listOf(song), 1L, "spotify")),
            favorites = listOf(song),
            history = listOf(HistoryEntry(song, 100L, 3)),
            stats = listOf(SongStats("a", playCount = 3, likedAt = 50L, views = 1234L)),
            streak = StreakState(days = listOf(10L, 11L), recoveryTokens = 1),
        )
        assertEquals(backup, SerializationBackup.decodeJson(SerializationBackup.encodeJson(backup)))
        assertEquals(
            backup,
            SerializationBackup.decodeProtoBuf(SerializationBackup.encodeProtoBuf(backup)),
        )

        val proto = ProtoBackup.backupToProto(
            backup.playlists, backup.favorites, emptyList(), backup.history,
            backup.stats, backup.streak, 42L,
        )
        val restored = ProtoBackup.backupFromBytes(ProtoBackup.backupToBytes(proto))
        assertEquals("a", restored?.favoritesList?.firstOrNull()?.id)
        assertEquals(1234L, restored?.favoritesList?.firstOrNull()?.views)
        assertEquals(3, restored?.statsList?.firstOrNull()?.playCount)
        assertEquals(listOf(10L, 11L), restored?.streak?.daysList)
    }

    @Test
    fun songStatsOverridesApply() {
        val song = Song(id = "a", title = "Old", artist = "Artist")
        val stats = SongStats("a", overrideTitle = "New", description = "d", views = 9L)
        val applied = stats.applyOverrides(song)
        assertEquals("New", applied.title)
        assertEquals("Artist", applied.artist)
        assertEquals(9L, applied.views)
        assertEquals(stats, SongStats.fromJson(stats.toJson()))
    }

    @Test
    fun sequencerAndContracts() {
        val sequencer = RequestSequencer()
        val first = sequencer.next()
        val second = sequencer.next()
        assertFalse(sequencer.isLatest(first))
        assertTrue(sequencer.isLatest(second))
        assertNull(Contracts.songIdOrNull("  "))
        assertEquals("abc", Contracts.requireSongId(" abc "))
    }
}
