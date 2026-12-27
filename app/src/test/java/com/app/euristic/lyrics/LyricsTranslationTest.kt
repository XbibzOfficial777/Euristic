package com.app.euristic.lyrics

import com.app.euristic.data.CaptionChoiceKind
import com.app.euristic.data.Captions
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTranslationTest {

    private fun playerJson(): JSONObject = JSONObject(
        """
        {
          "captions": {
            "playerCaptionsTracklistRenderer": {
              "captionTracks": [
                {
                  "baseUrl": "https://www.youtube.com/api/timedtext?v=x&lang=en&fmt=srv3",
                  "name": {"simpleText": "English"},
                  "vssId": ".en",
                  "languageCode": "en",
                  "isTranslatable": true
                },
                {
                  "baseUrl": "https://www.youtube.com/api/timedtext?v=x&lang=en&kind=asr",
                  "name": {"runs": [{"text": "English (auto-generated)"}]},
                  "vssId": "a.en",
                  "languageCode": "en",
                  "kind": "asr",
                  "isTranslatable": true
                },
                {
                  "baseUrl": "https://www.youtube.com/api/timedtext?v=x&lang=id",
                  "name": {"simpleText": "Bahasa Indonesia"},
                  "vssId": ".id",
                  "languageCode": "id",
                  "isTranslatable": true
                },
                {"baseUrl": "", "languageCode": "fr"}
              ],
              "translationLanguages": [
                {"languageCode": "id", "languageName": {"simpleText": "Indonesian"}},
                {"languageCode": "zh-Hans", "languageName": {"simpleText": "Chinese"}}
              ]
            }
          }
        }
        """.trimIndent(),
    )

    @Test
    fun `tracklist parses manual asr and translation languages`() {
        val tracklist = Captions.parseTracklist(playerJson())!!
        assertEquals(3, tracklist.tracks.size) // blank baseUrl dropped
        assertEquals(listOf("id", "zh-Hans"), tracklist.translationLanguages)
        val asr = tracklist.tracks.first { it.isAsr }
        assertEquals("English (auto-generated)", asr.name)
        assertTrue(tracklist.tracks.first { it.languageCode == "id" }.isTranslatable)
    }

    @Test
    fun `no captions section is null not an invented track`() {
        assertNull(Captions.parseTracklist(JSONObject("""{"videoDetails":{}}""")))
        val empty = Captions.parseTracklist(
            JSONObject("""{"captions":{"playerCaptionsTracklistRenderer":{}}}"""),
        )!!
        assertTrue(empty.isEmpty)
        assertNull(Captions.chooseTrack(empty, "id"))
    }

    @Test
    fun `choose prefers direct manual target track`() {
        val choice = Captions.chooseTrack(Captions.parseTracklist(playerJson())!!, "id")!!
        assertEquals(CaptionChoiceKind.DIRECT, choice.kind)
        assertEquals("id", choice.track.languageCode)
    }

    @Test
    fun `choose falls back to youtube auto translate of manual track`() {
        val json = playerJson()
        // Remove the Indonesian track: only en manual + en ASR remain.
        val renderer = json.getJSONObject("captions")
            .getJSONObject("playerCaptionsTracklistRenderer")
        val tracks = renderer.getJSONArray("captionTracks")
        tracks.remove(2)
        val choice = Captions.chooseTrack(Captions.parseTracklist(json)!!, "id")!!
        assertEquals(CaptionChoiceKind.AUTO_TRANSLATE, choice.kind)
        assertEquals("en", choice.track.languageCode)
        assertTrue(!choice.track.isAsr)
    }

    @Test
    fun `choose returns null when target not offered for auto translate`() {
        val json = playerJson()
        val renderer = json.getJSONObject("captions")
            .getJSONObject("playerCaptionsTracklistRenderer")
        renderer.getJSONArray("captionTracks").remove(2)
        // Target ko is not in translationLanguages and has no direct track.
        assertNull(Captions.chooseTrack(Captions.parseTracklist(json)!!, "ko"))
    }

    @Test
    fun `timed text url forces json3 and tlang without duplicates`() {
        val track = Captions.parseTracklist(playerJson())!!.tracks.first()
        val url = Captions.timedTextUrl(track, translateTo = "id")
        assertTrue(url.contains("fmt=json3"))
        assertTrue(!url.contains("fmt=srv3"))
        assertEquals(1, Regex("fmt=").findAll(url).count())
        assertTrue(url.endsWith("&tlang=id"))
        val direct = Captions.timedTextUrl(track)
        assertTrue(!direct.contains("tlang="))
    }

    @Test
    fun `json3 cues parse clean annotations and merge rolling duplicates`() {
        val body = """
        {"events":[
          {"tStartMs":0,"dDurationMs":2000,"segs":[{"utf8":"[Music]"}]},
          {"tStartMs":1000,"dDurationMs":3000,"segs":[{"utf8":"Hello "},{"utf8":"world","tOffsetMs":500}]},
          {"tStartMs":1500,"dDurationMs":3000,"segs":[{"utf8":"Hello world"}]},
          {"tStartMs":5000,"dDurationMs":2000,"segs":[{"utf8":"♪ second line ♪"}]},
          {"tStartMs":9000}
        ]}
        """.trimIndent()
        val cues = LyricsTranslation.parseTimedText(body)
        assertEquals(2, cues.size)
        assertEquals("Hello world", cues[0].text)
        assertEquals(1_000L, cues[0].startMs)
        assertEquals(4_500L, cues[0].endMs) // rolling duplicate extended it
        assertEquals("second line", cues[1].text)
    }

    @Test
    fun `srv3 and classic xml cues parse`() {
        val srv3 = """
            <timedtext format="3"><body>
            <p t="1000" d="2500"><s>Hello</s><s> there</s></p>
            <p t="4000" d="2000">second &amp; line</p>
            </body></timedtext>
        """.trimIndent()
        val cues = LyricsTranslation.parseTimedText(srv3)
        assertEquals(listOf("Hello there", "second & line"), cues.map { it.text })
        assertEquals(3_500L, cues[0].endMs)

        val classic = """
            <transcript>
            <text start="1.5" dur="2.0">halo dunia</text>
            <text start="4" dur="1">baris dua</text>
            </transcript>
        """.trimIndent()
        val classicCues = LyricsTranslation.parseTimedText(classic)
        assertEquals(1_500L, classicCues[0].startMs)
        assertEquals("baris dua", classicCues[1].text)
    }

    private fun original(): LyricsResult = LyricsResult(
        lines = listOf(
            LyricLine(0L, 3_000L, "first line"),
            LyricLine(3_000L, 6_000L, "second line"),
            LyricLine(6_000L, 9_000L, "third line"),
            LyricLine(9_000L, 12_000L, "fourth line"),
        ),
        sync = LyricsSync.LINE,
        provider = "LRCLib",
    )

    @Test
    fun `caption cues align by timing overlap and join per line`() {
        val cues = listOf(
            TimedCaptionLine(0L, 1_500L, "baris"),
            TimedCaptionLine(1_500L, 3_000L, "pertama"),
            TimedCaptionLine(3_100L, 5_900L, "baris kedua"),
            TimedCaptionLine(6_000L, 9_000L, "baris ketiga"),
            // Instrumental-gap cue: overlaps nothing, must be dropped.
            TimedCaptionLine(20_000L, 21_000L, "bukan lirik"),
        )
        val result = LyricsTranslation.alignTimedTranslation(
            original(), cues, LyricsTranslationSource.YOUTUBE_AUTO, "id", "en",
        )!!
        assertEquals("baris pertama", result.lines[0].translation)
        assertEquals("baris kedua", result.lines[1].translation)
        assertEquals("", result.lines[3].translation)
        assertEquals("youtube_auto", result.translationSource)
        assertEquals("id", result.translationLanguage)
        assertEquals("en", result.translationSourceLanguage)
        // Original timing/text untouched: sync is the provider's own.
        assertEquals(original().lines.map { it.startMs }, result.lines.map { it.startMs })
    }

    @Test
    fun `low coverage and same language translations are rejected`() {
        val sparse = listOf(TimedCaptionLine(0L, 3_000L, "satu saja"))
        assertNull(
            LyricsTranslation.alignTimedTranslation(
                original(), sparse, LyricsTranslationSource.YOUTUBE_CAPTION, "id",
            ),
        )
        val identical = original().lines.map {
            TimedCaptionLine(it.startMs, it.endMs, it.text)
        }
        assertNull(
            LyricsTranslation.alignTimedTranslation(
                original(), identical, LyricsTranslationSource.YOUTUBE_CAPTION, "en",
            ),
        )
    }

    @Test
    fun `plain lyrics never get caption alignment`() {
        val plain = original().copy(sync = LyricsSync.PLAIN)
        val cues = original().lines.map {
            TimedCaptionLine(it.startMs, it.endMs, "terjemahan " + it.startMs)
        }
        assertNull(
            LyricsTranslation.alignTimedTranslation(
                plain, cues, LyricsTranslationSource.YOUTUBE_CAPTION, "id",
            ),
        )
    }

    @Test
    fun `embedded translation needs coverage`() {
        val withEmbedded = original().copy(
            lines = original().lines.mapIndexed { index, line ->
                line.copy(translation = if (index < 3) "terjemahan $index" else "")
            },
        )
        val result = LyricsTranslation.embeddedTranslation(withEmbedded, "id")!!
        assertEquals("embedded", result.translationSource)
        assertNull(LyricsTranslation.embeddedTranslation(original(), "id"))
    }

    @Test
    fun `mode parsing defaults to both and keeps stored choices`() {
        assertEquals(LyricsTranslationMode.BOTH, lyricsTranslationModeOf(""))
        assertEquals(LyricsTranslationMode.BOTH, lyricsTranslationModeOf("", true))
        assertEquals(LyricsTranslationMode.ORIGINAL, lyricsTranslationModeOf("original"))
        assertEquals(
            LyricsTranslationMode.TRANSLATED, lyricsTranslationModeOf("translated"),
        )
        assertEquals(LyricsTranslationMode.BOTH, lyricsTranslationModeOf("both"))
        assertEquals("id", LyricsTranslationLanguages.DEFAULT)
        assertEquals("id", LyricsTranslationLanguages.normalize(""))
        assertEquals("zh-CN", LyricsTranslationLanguages.normalize("zh-cn"))
    }

    @Test
    fun `mymemory chunks respect byte limit and split exactly`() {
        val lines = listOf("a".repeat(300), "b".repeat(300), "pendek")
        val chunks = LyricsTranslation.myMemoryChunks(lines)
        assertEquals(listOf(listOf(0), listOf(1, 2)), chunks)
        assertEquals(
            listOf("satu", "dua"),
            LyricsTranslation.splitChunkTranslation("satu\ndua", 2),
        )
        // Merged lines would misalign the rest: discard the chunk.
        assertNull(LyricsTranslation.splitChunkTranslation("satu dua", 2))
    }

    @Test
    fun `mymemory quota and error bodies are not lyrics`() {
        val ok = """{"responseData":{"translatedText":"halo dunia"},
            "responseStatus":200,"quotaFinished":false}"""
        assertEquals("halo dunia", LyricsTranslation.parseMyMemoryResponse(ok))
        val quota = """{"responseData":{"translatedText":
            "MYMEMORY WARNING: YOU USED ALL AVAILABLE FREE TRANSLATIONS FOR TODAY"},
            "responseStatus":403,"quotaFinished":true}"""
        assertNull(LyricsTranslation.parseMyMemoryResponse(quota))
        assertNull(LyricsTranslation.parseMyMemoryResponse("not json"))
    }
}
