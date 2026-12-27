package com.app.euristic.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Artist browse parsing: header audience strings verbatim, sections
 * classified by localized shelf titles, discography more-endpoints,
 * latest release, related artists. Fixture mirrors the renderer shapes
 * InnerTube serves (immersive header, carousel shelves, card shelf).
 */
class ArtistParserTest {

    private fun runs(vararg texts: String): JSONObject {
        val arr = org.json.JSONArray()
        texts.forEach { arr.put(JSONObject().put("text", it)) }
        return JSONObject().put("runs", arr)
    }

    private fun artistRun(text: String, browseId: String): JSONObject =
        JSONObject().put("text", text).put(
            "navigationEndpoint",
            JSONObject().put(
                "browseEndpoint",
                JSONObject().put("browseId", browseId).put(
                    "browseEndpointContextSupportedConfigs",
                    JSONObject().put(
                        "browseEndpointContextMusicConfig",
                        JSONObject().put(
                            "pageType",
                            "MUSIC_PAGE_TYPE_ARTIST",
                        ),
                    ),
                ),
            ),
        )

    private fun songItem(id: String, title: String, duration: String): JSONObject {
        val subtitle = JSONObject().put(
            "runs",
            org.json.JSONArray()
                .put(artistRun("FSTVLST", "UCartist"))
                .put(JSONObject().put("text", " • "))
                .put(JSONObject().put("text", duration)),
        )
        fun column(text: JSONObject) = JSONObject().put(
            "musicResponsiveListItemFlexColumnRenderer",
            JSONObject().put("text", text),
        )
        return JSONObject().put(
            "musicResponsiveListItemRenderer",
            JSONObject()
                .put(
                    "flexColumns",
                    org.json.JSONArray()
                        .put(column(runs(title)))
                        .put(column(subtitle)),
                )
                .put(
                    "playlistItemData",
                    JSONObject().put("videoId", id),
                ),
        )
    }

    private fun entryItem(
        browseId: String,
        title: String,
        subtitle: String,
        pageType: String,
    ): JSONObject {
        val titleRuns = JSONObject().put(
            "runs",
            org.json.JSONArray().put(
                JSONObject().put("text", title).put(
                    "navigationEndpoint",
                    JSONObject().put(
                        "browseEndpoint",
                        JSONObject().put("browseId", browseId).put(
                            "browseEndpointContextSupportedConfigs",
                            JSONObject().put(
                                "browseEndpointContextMusicConfig",
                                JSONObject().put("pageType", pageType),
                            ),
                        ),
                    ),
                ),
            ),
        )
        return JSONObject().put(
            "musicTwoRowItemRenderer",
            JSONObject()
                .put("title", titleRuns)
                .put("subtitle", runs(subtitle))
                .put(
                    "navigationEndpoint",
                    JSONObject().put(
                        "browseEndpoint",
                        JSONObject().put("browseId", browseId),
                    ),
                ),
        )
    }

    private fun shelf(
        title: String,
        items: List<JSONObject>,
        moreParams: String? = null,
    ): JSONObject {
        val headerRenderer = JSONObject().put("title", runs(title))
        if (moreParams != null) {
            headerRenderer.put(
                "moreContentButton",
                JSONObject().put(
                    "buttonRenderer",
                    JSONObject().put(
                        "navigationEndpoint",
                        JSONObject().put(
                            "browseEndpoint",
                            JSONObject()
                                .put("browseId", "UCartist")
                                .put("params", moreParams),
                        ),
                    ),
                ),
            )
        }
        val contents = org.json.JSONArray()
        items.forEach { contents.put(it) }
        return JSONObject().put(
            "musicCarouselShelfRenderer",
            JSONObject()
                .put(
                    "header",
                    JSONObject().put(
                        "musicCarouselShelfBasicHeaderRenderer",
                        headerRenderer,
                    ),
                )
                .put("contents", contents),
        )
    }

    private fun artistResponse(): JSONObject {
        val header = JSONObject().put(
            "musicImmersiveHeaderRenderer",
            JSONObject()
                .put("title", runs("FSTVLST"))
                .put("description", runs("Grup musik rock dari Yogyakarta."))
                .put(
                    "subscriptionButton",
                    JSONObject().put(
                        "subscribeButtonRenderer",
                        JSONObject().put(
                            "subscriberCountText",
                            runs("30,9 rb pengikut"),
                        ),
                    ),
                )
                .put("monthlyListenerCount", runs("512 rb pendengar bulanan"))
                .put(
                    "startRadioButton",
                    JSONObject().put(
                        "buttonRenderer",
                        JSONObject().put(
                            "navigationEndpoint",
                            JSONObject().put(
                                "watchEndpoint",
                                JSONObject()
                                    .put("videoId", "vid1")
                                    .put("playlistId", "RDEMartist"),
                            ),
                        ),
                    ),
                )
                .put(
                    "thumbnail",
                    JSONObject().put(
                        "musicThumbnailRenderer",
                        JSONObject().put(
                            "thumbnail",
                            JSONObject().put(
                                "thumbnails",
                                org.json.JSONArray().put(
                                    JSONObject()
                                        .put(
                                            "url",
                                            "https://lh3.googleusercontent.com/a=w1080-h1080",
                                        )
                                        .put("width", 1080),
                                ),
                            ),
                        ),
                    ),
                ),
        )
        val sections = org.json.JSONArray()
            .put(
                shelf(
                    "Lagu",
                    listOf(
                        songItem("vid1", "Jefferson", "4:38"),
                        songItem("vid2", "Rock Jelek", "2:49"),
                    ),
                ),
            )
            .put(
                shelf(
                    "Album",
                    listOf(
                        entryItem(
                            "MPREalbum1", "Paradoks Diametral",
                            "Album • 2026", "MUSIC_PAGE_TYPE_ALBUM",
                        ),
                        entryItem(
                            "MPREalbum2", "Fstvlst II",
                            "Album • 2020", "MUSIC_PAGE_TYPE_ALBUM",
                        ),
                    ),
                    moreParams = "albums-params",
                ),
            )
            .put(
                shelf(
                    "Single & EP",
                    listOf(
                        entryItem(
                            "MPREsingle1", "Hits Kitsch",
                            "Single • 2014", "MUSIC_PAGE_TYPE_ALBUM",
                        ),
                    ),
                ),
            )
            .put(
                shelf(
                    "Video",
                    listOf(songItem("vidv1", "Jefferson (Video)", "4:40")),
                ),
            )
            .put(
                shelf(
                    "Pertunjukan langsung",
                    listOf(songItem("vidl1", "Live at Jogja", "5:01")),
                ),
            )
            .put(
                shelf(
                    "Playlist",
                    listOf(
                        entryItem(
                            "VLPL123", "Rock Indonesia",
                            "YouTube Music", "MUSIC_PAGE_TYPE_PLAYLIST",
                        ),
                    ),
                ),
            )
            .put(
                shelf(
                    "Penggemar mungkin juga suka",
                    listOf(
                        entryItem(
                            "UCjenny", "Jenny", "Artis",
                            "MUSIC_PAGE_TYPE_ARTIST",
                        ),
                        entryItem(
                            "UCartist", "FSTVLST", "Artis",
                            "MUSIC_PAGE_TYPE_ARTIST",
                        ),
                    ),
                ),
            )
        return JSONObject().put(
            "header", header,
        ).put(
            "contents",
            JSONObject().put(
                "singleColumnBrowseResultsRenderer",
                JSONObject().put(
                    "tabs",
                    org.json.JSONArray().put(
                        JSONObject().put(
                            "tabRenderer",
                            JSONObject().put(
                                "content",
                                JSONObject().put(
                                    "sectionListRenderer",
                                    JSONObject().put("contents", sections),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `header audience strings are verbatim and radio is parsed`() {
        val detail = RendererParser.parseArtist(artistResponse(), "UCartist")
        assertEquals("FSTVLST", detail.name)
        assertEquals("30,9 rb pengikut", detail.subscribersText)
        assertEquals("512 rb pendengar bulanan", detail.monthlyAudienceText)
        assertEquals("Grup musik rock dari Yogyakarta.", detail.description)
        assertEquals("RDEMartist", detail.radioPlaylistId)
        assertEquals("vid1", detail.radioVideoId)
        assertTrue(detail.artworkUrl.contains("w1080"))
    }

    @Test
    fun `sections classify into popular discography playlists related`() {
        val detail = RendererParser.parseArtist(artistResponse(), "UCartist")
        assertEquals(listOf("Jefferson", "Rock Jelek"), detail.topSongs.map { it.title })
        assertEquals(278_000L, detail.topSongs.first().durationMs)
        assertEquals("UCartist", detail.topSongs.first().artistId)
        assertEquals(
            listOf("Paradoks Diametral", "Fstvlst II"),
            detail.albums.map { it.title },
        )
        assertEquals("2026", detail.albums.first().year)
        assertEquals(listOf("Hits Kitsch"), detail.singles.map { it.title })
        assertEquals(listOf("Jefferson (Video)"), detail.videos.map { it.title })
        assertEquals(listOf("Live at Jogja"), detail.livePerformances.map { it.title })
        assertEquals(listOf("Rock Indonesia"), detail.playlists.map { it.title })
        // Self is filtered out of related artists.
        assertEquals(listOf("Jenny"), detail.relatedArtists.map { it.title })
        assertEquals(
            "albums-params",
            detail.moreEndpoints["ALBUMS"]?.params,
        )
    }

    @Test
    fun `latest release falls back to newest dated album`() {
        val detail = RendererParser.parseArtist(artistResponse(), "UCartist")
        assertEquals("Paradoks Diametral", detail.latestEntry?.title)
        assertNull(detail.latestSong)
    }

    @Test
    fun `missing header data stays empty never invented`() {
        val detail = RendererParser.parseArtist(JSONObject(), "UCx")
        assertEquals("", detail.name)
        assertEquals("", detail.subscribersText)
        assertEquals("", detail.monthlyAudienceText)
        assertEquals("", detail.description)
        assertTrue(detail.topSongs.isEmpty())
        assertTrue(detail.albums.isEmpty())
        assertNull(detail.latestEntry)
    }

    @Test
    fun `song artistId survives json round trip`() {
        val song = Song(
            id = "v1", title = "T", artist = "A", artistId = "UCartist",
        )
        assertEquals("UCartist", Song.fromJson(song.toJson()).artistId)
        assertEquals("", Song.fromJson(JSONObject().put("id", "v2")).artistId)
    }
}
