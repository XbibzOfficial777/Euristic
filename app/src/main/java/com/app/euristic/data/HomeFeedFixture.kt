package com.app.euristic.data

/**
 * Debug-only KVM fixture for the rich Beranda (euristic://fixture/home-rich):
 * a fully populated feed so every section is screenshot-able offline.
 * Titles/artists say "fixture" on purpose; this data is never written to
 * the library and the fixture route only exists in debug builds.
 */
data class HomeFixture(
    val inputs: HomeLocalInputs,
    val feed: HomeFeedState,
    val accountName: String,
    val resumeSong: Song,
    val resumeFrom: String,
    val resumePositionMs: Long,
)

object HomeFeedFixture {
    private fun song(id: String, title: String, artist: String, durationMs: Long) =
        Song(
            id = "home-fixture-$id", title = title, artist = artist,
            durationMs = durationMs, source = SongSource.LOCAL,
        )

    fun build(): HomeFixture {
        val now = System.currentTimeMillis()
        val familiar = listOf(
            song("f1", "Ku Bukan Mesin Lotremu (fixture)", "The Jansen Fixture", 213_000),
            song("f2", "Oh Caroline (fixture)", "The 1975 Fixture", 213_000),
            song("f3", "Matimuda (fixture)", "Jenny Fixture", 303_000),
            song("f4", "Langit Tak Seharusnya Biru (fixture)", "Jenny Fixture", 254_000),
            song("f5", "All I Need To Hear (fixture)", "The 1975 Fixture", 208_000),
        )
        val fresh = listOf(
            song("n1", "Jefferson (fixture)", "FSTVLST Fixture", 278_000),
            song("n2", "Lebih Dari (fixture)", "Alkatiri Fixture", 231_000),
            song("n3", "Robbers (fixture)", "The 1975 Fixture", 326_000),
            song("n4", "Lemon (fixture)", "Skandal Fixture", 197_000),
        )
        val history = familiar.mapIndexed { index, s ->
            HistoryEntry(s, now - index * 3_600_000L, playCount = 9 - index)
        } + fresh.take(2).mapIndexed { index, s ->
            HistoryEntry(s, now - (index + 6) * 3_600_000L, playCount = 1)
        }
        val accountPlaylist = Playlist(
            id = "home-fixture-pl-account",
            name = "Playlist Special (fixture)",
            songs = familiar + fresh,
            origin = ImportSource.YOUTUBE.toOrigin(),
            sourcePlaylistId = "PLhomefixture",
            lastSyncedAt = now,
        )
        val localPlaylist = Playlist(
            id = "home-fixture-pl-local",
            name = "Kisahku Kabeh (fixture)",
            songs = fresh + familiar.take(3),
        )
        fun entry(
            id: String, title: String, subtitle: String,
            kind: BrowseEntry.Kind, seed: String = "",
        ) = HomeEntry("home-fixture-$id", title, subtitle, "", kind, seed)

        val feed = HomeFeedState(
            loading = false,
            settled = true,
            kenalan = fresh,
            racikan = listOf(
                entry("r1", "Jenny (fixture)", "Ada Jenny Fixture dan The 1975 Fixture", BrowseEntry.Kind.PLAYLIST),
                entry("r2", "milano (fixture)", "Ada The Jansen Fixture dan Jenny Fixture", BrowseEntry.Kind.PLAYLIST),
                entry("r3", "berobat (fixture)", "Ada The Jansen Fixture", BrowseEntry.Kind.PLAYLIST),
            ),
            rilis = listOf(
                entry("rel1", "NATSUME (fixture)", "Hindia Fixture • Single • 2026", BrowseEntry.Kind.ALBUM),
                entry("rel2", "Pariban Dari Jakarta (fixture)", "Ajeng Febria Fixture • Single • 2026", BrowseEntry.Kind.ALBUM),
                entry("rel3", "Ku Tak Bisa (fixture)", "Ajeng Febria Fixture • Single • 2026", BrowseEntry.Kind.ALBUM),
            ),
            cover = listOf(
                song("c1", "DJ Kau Goreskan Luka (fixture)", "DJ Furaya Fixture", 244_000),
                song("c2", "Amnesia (fixture)", "Ajeng Febria Fixture", 261_000),
                song("c3", "Matimuda Acoustic Cover (fixture)", "Jenny Fixture", 298_000),
            ),
            stations = listOf(
                entry(
                    "st1", "Sal Priadi Fixture", "Misteri Minggu Pagi (fixture)",
                    BrowseEntry.Kind.PLAYLIST, seed = familiar[2].id,
                ),
                entry(
                    "st2", "Jenny Fixture", "Matimuda (fixture)",
                    BrowseEntry.Kind.PLAYLIST, seed = familiar[2].id,
                ),
            ),
            albums = listOf(
                entry("a1", "Trying My Best but It's… (fixture)", "Hermione Fixture • Album • 2025", BrowseEntry.Kind.ALBUM),
                entry("a2", "Manifesto (fixture)", "Jenny Fixture • Album • 2024", BrowseEntry.Kind.ALBUM),
            ),
            similarArtist = "FSTVLST Fixture",
            similar = listOf(
                entry("s1", "Jenny Fixture", "Artis", BrowseEntry.Kind.ARTIST),
                entry("s2", "pop punk (fixture)", "Playlist", BrowseEntry.Kind.PLAYLIST),
                entry("s3", "Enjoy Drink Fixture", "Artis", BrowseEntry.Kind.ARTIST),
            ),
            youtubeSections = listOf(
                BrowseSection(
                    "Mix lagu (fixture)",
                    familiar.take(4),
                    "",
                ),
            ),
            loadedAtMs = now,
        )
        return HomeFixture(
            inputs = HomeLocalInputs(
                history = history,
                favorites = familiar.take(4),
                downloads = fresh.take(2),
                local = fresh,
                playlists = listOf(accountPlaylist, localPlaylist),
            ),
            feed = feed,
            accountName = "Xbibz Official (fixture)",
            resumeSong = song("resume", "Manifesto (fixture)", "Jenny Fixture", 286_000),
            resumeFrom = "Monster Karaoke (fixture)",
            resumePositionMs = 96_000,
        )
    }
}
