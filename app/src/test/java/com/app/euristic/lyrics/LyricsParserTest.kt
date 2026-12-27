package com.app.euristic.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsParserTest {

    private fun <T> T?.orFail(): T = this ?: throw AssertionError("expected a non-null result")

    // ---- LRC: line sync ----

    @Test
    fun `lrc parses lines, sorts them and chains end times`() {
        val result = LyricsParser.parseLrc(
            """
            [00:10.00]second line
            [00:05.50]first line
            [00:20.00]third line
            """.trimIndent(),
            "LRCLib",
        ).orFail()

        assertEquals(LyricsSync.LINE, result.sync)
        assertEquals("LRCLib", result.provider)
        assertEquals(3, result.lines.size)
        assertEquals("first line", result.lines[0].text)
        assertEquals(5_500L, result.lines[0].startMs)
        assertEquals(10_000L, result.lines[0].endMs) // ends where the next line starts
        assertEquals(10_000L, result.lines[1].startMs)
        assertEquals(20_000L, result.lines[1].endMs)
        assertEquals(20_000L, result.lines[2].startMs)
        assertEquals(24_000L, result.lines[2].endMs) // last line gets +4s
        assertTrue(result.lines.all { it.words.isEmpty() })
        assertEquals("first line\nsecond line\nthird line", result.plainText)
    }

    @Test
    fun `lrc fraction digits scale by their length`() {
        val result = LyricsParser.parseLrc(
            """
            [00:01.5]one digit
            [00:02.05]two digits
            [00:03.005]three digits
            [01:04]no fraction
            [00:05:25]colon fraction
            """.trimIndent(),
            "test",
        ).orFail()

        val starts = result.lines.associate { it.text to it.startMs }
        assertEquals(1_500L, starts["one digit"])
        assertEquals(2_050L, starts["two digits"])
        assertEquals(3_005L, starts["three digits"])
        assertEquals(64_000L, starts["no fraction"])
        assertEquals(5_250L, starts["colon fraction"])
    }

    @Test
    fun `lrc ignores metadata, untimed and blank lines`() {
        val result = LyricsParser.parseLrc(
            """
            [ti:Some Title]
            [ar:Some Artist]
            a line without a timestamp
            [00:07.00]
            [00:08.00]   real lyric
            """.trimIndent(),
            "test",
        ).orFail()

        assertEquals(1, result.lines.size)
        assertEquals("real lyric", result.lines[0].text)
        assertEquals(8_000L, result.lines[0].startMs)
    }

    @Test
    fun `lrc returns null when nothing is timed`() {
        assertNull(LyricsParser.parseLrc("", "test"))
        assertNull(LyricsParser.parseLrc("[ti:Only Metadata]\nplain text", "test"))
        assertNull(LyricsParser.parseLrc("[00:01.00]   ", "test"))
    }

    // ---- LRC: offset ----

    @Test
    fun `lrc positive offset shifts lines earlier`() {
        val result = LyricsParser.parseLrc(
            "[offset:500]\n[00:10.00]hello\n[00:12.00]world",
            "test",
        ).orFail()

        assertEquals(9_500L, result.lines[0].startMs)
        assertEquals(11_500L, result.lines[1].startMs)
    }

    @Test
    fun `lrc negative offset shifts lines later and is case insensitive`() {
        val result = LyricsParser.parseLrc(
            "[OFFSET:-500]\n[00:10.00]hello",
            "test",
        ).orFail()

        assertEquals(10_500L, result.lines[0].startMs)
    }

    @Test
    fun `lrc offset larger than the timestamp clamps to zero`() {
        val result = LyricsParser.parseLrc(
            "[offset:20000]\n[00:10.00]hello",
            "test",
        ).orFail()

        assertEquals(0L, result.lines[0].startMs)
    }

    @Test
    fun `lrc malformed offset is treated as zero`() {
        val result = LyricsParser.parseLrc(
            "[offset:abc]\n[00:10.00]hello",
            "test",
        ).orFail()

        assertEquals(10_000L, result.lines[0].startMs)
    }

    // ---- LRC: multiple timestamps on one line ----

    @Test
    fun `lrc line with multiple timestamps repeats at each time`() {
        val result = LyricsParser.parseLrc(
            """
            [00:05.00][00:15.00]chorus
            [00:10.00]verse
            """.trimIndent(),
            "test",
        ).orFail()

        assertEquals(3, result.lines.size)
        assertEquals(listOf(5_000L, 10_000L, 15_000L), result.lines.map { it.startMs })
        assertEquals(listOf("chorus", "verse", "chorus"), result.lines.map { it.text })
        assertEquals(10_000L, result.lines[0].endMs)
        assertEquals(15_000L, result.lines[1].endMs)
        assertEquals(19_000L, result.lines[2].endMs)
    }

    // ---- LRC: enhanced (word timed) ----

    @Test
    fun `enhanced lrc parses word timings and reports word sync`() {
        val result = LyricsParser.parseLrc(
            "[00:10.00]<00:10.00>Hello <00:10.50>brave <00:11.00>world",
            "test",
        ).orFail()

        assertEquals(LyricsSync.WORD, result.sync)
        val line = result.lines.single()
        assertEquals("Hello brave world", line.text)
        assertEquals(10_000L, line.startMs)
        assertEquals(listOf("Hello", "brave", "world"), line.words.map { it.text })
        assertEquals(listOf(10_000L, 10_500L, 11_000L), line.words.map { it.startMs })
        assertEquals(listOf(10_500L, 11_000L, 11_400L), line.words.map { it.endMs })
        // No following line: the line keeps its default +4s end.
        assertEquals(14_000L, line.endMs)
    }

    @Test
    fun `enhanced lrc line ends at the next line when that is later than the words`() {
        val result = LyricsParser.parseLrc(
            """
            [00:10.00]<00:10.00>Hello <00:10.50>world
            [00:12.00]next line
            """.trimIndent(),
            "test",
        ).orFail()

        assertEquals(LyricsSync.WORD, result.sync)
        assertEquals(12_000L, result.lines[0].endMs)
        assertEquals(12_000L, result.lines[1].startMs)
    }

    @Test
    fun `enhanced lrc offset applies to words as well as the line`() {
        val result = LyricsParser.parseLrc(
            "[offset:500]\n[00:10.00]<00:10.00>Hello <00:10.50>world",
            "test",
        ).orFail()

        val line = result.lines.single()
        assertEquals(9_500L, line.startMs)
        assertEquals(listOf(9_500L, 10_000L), line.words.map { it.startMs })
    }

    @Test
    fun `single enhanced word is not enough for word sync`() {
        val result = LyricsParser.parseLrc(
            "[00:10.00]<00:10.00>Hello",
            "test",
        ).orFail()

        assertEquals(LyricsSync.LINE, result.sync)
        assertEquals("Hello", result.lines.single().text)
        assertEquals(1, result.lines.single().words.size)
    }

    // ---- TTML ----

    @Test
    fun `ttml time accepts clock, seconds and milliseconds forms`() {
        assertEquals(83_456L, LyricsParser.parseTtmlTime("00:01:23.456"))
        assertEquals(83_456L, LyricsParser.parseTtmlTime("01:23.456"))
        assertEquals(83_456L, LyricsParser.parseTtmlTime("83.456s"))
        assertEquals(83_456L, LyricsParser.parseTtmlTime("83456ms"))
        assertEquals(5_000L, LyricsParser.parseTtmlTime("5s"))
        assertEquals(62_000L, LyricsParser.parseTtmlTime("01:02"))
        assertEquals(0L, LyricsParser.parseTtmlTime(""))
        assertEquals(0L, LyricsParser.parseTtmlTime("not-a-time"))
    }

    @Test
    fun `ttml parses word spans and reports word sync`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"><body><div>
            <p begin="00:00:10.000" end="00:00:12.000"><span begin="00:00:10.000" end="00:00:10.500">Hello</span> <span begin="00:00:10.500" end="00:00:11.000">world</span></p>
            <p begin="00:00:12.000" end="00:00:14.000"><span begin="00:00:12.000" end="00:00:12.400">Again</span> <span begin="00:00:12.400" end="00:00:12.900">now</span></p>
            </div></body></tt>
        """.trimIndent()

        val result = LyricsParser.parseTtml(ttml, "Unison").orFail()

        assertEquals(LyricsSync.WORD, result.sync)
        assertEquals("Unison", result.provider)
        assertEquals(2, result.lines.size)
        val first = result.lines[0]
        assertEquals("Hello world", first.text)
        assertEquals(10_000L, first.startMs)
        assertEquals(12_000L, first.endMs)
        assertEquals(listOf("Hello", "world"), first.words.map { it.text })
        assertEquals(10_000L, first.words[0].startMs)
        assertEquals(10_500L, first.words[0].endMs)
        assertEquals(10_500L, first.words[1].startMs)
        assertEquals(11_000L, first.words[1].endMs)
        assertEquals("Again now", result.lines[1].text)
    }

    @Test
    fun `ttml multi word span is split evenly across its timing`() {
        val ttml = """<tt><body><div><p begin="10.000s" end="11.000s">""" +
            """<span begin="10.000s" end="11.000s">hello brave world</span></p></div></body></tt>"""

        val line = LyricsParser.parseTtml(ttml, "test").orFail().lines.single()

        assertEquals("hello brave world", line.text)
        assertEquals(3, line.words.size)
        assertEquals(listOf(10_000L, 10_333L, 10_666L), line.words.map { it.startMs })
        assertEquals(listOf(10_333L, 10_666L, 10_999L), line.words.map { it.endMs })
    }

    @Test
    fun `ttml line without spans is line synced and entities are decoded`() {
        val ttml = """<tt><body><div>""" +
            """<p begin="00:00:05.000" end="00:00:08.000">Fish &amp; Chips &#39;til dawn</p>""" +
            """</div></body></tt>"""

        val result = LyricsParser.parseTtml(ttml, "test").orFail()

        assertEquals(LyricsSync.LINE, result.sync)
        val line = result.lines.single()
        assertEquals("Fish & Chips 'til dawn", line.text)
        assertEquals(5_000L, line.startMs)
        assertEquals(8_000L, line.endMs)
        assertTrue(line.words.isEmpty())
    }

    @Test
    fun `ttml sorts lines, skips paragraphs without begin and extends end to last word`() {
        val ttml = """
            <tt><body><div>
            <p end="00:00:09.000">no begin, skipped</p>
            <p begin="00:00:20.000" end="00:00:21.000"><span begin="00:00:20.000" end="00:00:22.500">late word</span></p>
            <p begin="00:00:05.000" end="00:00:07.000">early line</p>
            </div></body></tt>
        """.trimIndent()

        val result = LyricsParser.parseTtml(ttml, "test").orFail()

        assertEquals(2, result.lines.size)
        assertEquals("early line", result.lines[0].text)
        assertEquals(5_000L, result.lines[0].startMs)
        // The span "late word" splits into two words ending at 22_500, past the p end.
        assertEquals(20_000L, result.lines[1].startMs)
        assertEquals(22_500L, result.lines[1].endMs)
    }

    @Test
    fun `ttml returns null without timed paragraphs`() {
        assertNull(LyricsParser.parseTtml("", "test"))
        assertNull(LyricsParser.parseTtml("<tt><body><div></div></body></tt>", "test"))
        assertNull(LyricsParser.parseTtml("<p>untimed</p>", "test"))
    }

    @Test
    fun `decodeXml handles named and numeric entities`() {
        assertEquals(
            "a & b <c> \"d\" 'e' 'f' A",
            LyricsParser.decodeXml("a &amp; b &lt;c&gt; &quot;d&quot; &apos;e&apos; &#39;f&#39; &#65;"),
        )
    }

    // ---- Plain ----

    @Test
    fun `plain lyrics trim lines, drop blanks and carry no timing`() {
        val result = LyricsParser.parsePlain(
            "  first line  \n\n\nsecond line\n   \nthird line",
            "LRCLib",
        ).orFail()

        assertEquals(LyricsSync.PLAIN, result.sync)
        assertEquals("LRCLib", result.provider)
        assertEquals(listOf("first line", "second line", "third line"), result.lines.map { it.text })
        assertTrue(result.lines.all { it.startMs == 0L && it.endMs == 0L && it.words.isEmpty() })
        assertEquals("first line\nsecond line\nthird line", result.plainText)
    }

    @Test
    fun `ttml syllable spans merge into whole words without syllable spaces`() {
        // Better Lyrics times syllables; word boundary is the whitespace
        // between spans. Verdict 2026-12-28 rendered "Se ri bu ta hun".
        val ttml = """
            <tt><body><div>
            <p begin="00:01.000" end="00:05.000"><span begin="00:01.000" end="00:01.300">Se</span><span begin="00:01.300" end="00:01.600">ri</span><span begin="00:01.600" end="00:02.000">bu</span> <span begin="00:02.000" end="00:02.400">ta</span><span begin="00:02.400" end="00:02.800">hun</span> <span begin="00:02.800" end="00:03.200">la</span><span begin="00:03.200" end="00:03.600">gi</span></p>
            </div></body></tt>
        """.trimIndent()
        val result = LyricsParser.parseTtml(ttml, "Better Lyrics").orFail()
        assertEquals("Seribu tahun lagi", result.lines.single().text)
        assertEquals(
            listOf("Seribu", "tahun", "lagi"),
            result.lines.single().words.map { it.text },
        )
        assertEquals(1000L, result.lines.single().words.first().startMs)
        assertEquals(2000L, result.lines.single().words.first().endMs)
    }

    @Test
    fun `plain lyrics return null for empty input`() {
        assertNull(LyricsParser.parsePlain("", "test"))
        assertNull(LyricsParser.parsePlain("  \n \n\t", "test"))
    }
}
