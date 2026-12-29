package com.app.euristic.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Search typing/results parsing: suggestion queries, fixed-column
 * durations (artist Populer), single album == title suppression,
 * co-artist separator runs never becoming the album.
 */
class SearchParserTest {

    private fun runs(vararg texts: String): JSONObject {
        val arr = JSONArray()
        texts.forEach { arr.put(JSONObject().put("text", it)) }
        return JSONObject().put("runs", arr)
    }

    private fun column(text: JSONObject) = JSONObject().put(
        "musicResponsiveListItemFlexColumnRenderer",
        JSONObject().put("text", text),
    )

    @Test
    fun suggestionsParsedDedupedInOrder() {
        fun suggestion(text: String) = JSONObject().put(
            "searchSuggestionRenderer",
            JSONObject().put("suggestion", runs(text)),
        )
        val root = JSONObject().put(
            "contents",
            JSONArray()
                .put(suggestion("ajeng febria"))
                .put(suggestion("ajeng febria full album"))
                .put(suggestion("Ajeng Febria")),
        )
        assertEquals(
            listOf("ajeng febria", "ajeng febria full album"),
            RendererParser.parseSearchSuggestions(root),
        )
    }

    @Test
    fun fixedColumnDurationAndSingleAlbumSuppressed() {
        val item = JSONObject().put(
            "musicResponsiveListItemRenderer",
            JSONObject()
                .put(
                    "flexColumns",
                    JSONArray()
                        .put(column(runs("Keong Racun")))
                        .put(
                            column(
                                runs(
                                    "Ajeng Febria", " • ", "Keong Racun",
                                ),
                            ),
                        ),
                )
                .put(
                    "fixedColumns",
                    JSONArray().put(
                        JSONObject().put(
                            "musicResponsiveListItemFixedColumnRenderer",
                            JSONObject().put("text", runs("6:30")),
                        ),
                    ),
                )
                .put(
                    "playlistItemData",
                    JSONObject().put("videoId", "vid1"),
                ),
        )
        val song = RendererParser.collectSongs(item).single()
        assertEquals("Ajeng Febria", song.artist)
        assertEquals("", song.album)
        assertEquals(390_000L, song.durationMs)
    }

    @Test
    fun coArtistSeparatorNeverBecomesAlbum() {
        val classified = RendererParser.classifyRuns(
            runs("Ajeng Febria", " & ", "Adinda Rahma")
                .optJSONArray("runs"),
        )
        assertEquals("Ajeng Febria", classified.artist)
        assertEquals("", classified.album)
        assertTrue(classified.durationMs == 0L)
    }
}
