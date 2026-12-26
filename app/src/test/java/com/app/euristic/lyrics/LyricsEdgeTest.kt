package com.app.euristic.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsEdgeTest {

    private fun <T> T?.orFail(): T = this ?: throw AssertionError("expected a non-null result")

    @Test
    fun `ttml nested spans inherit timing`() {
        val ttml = """
            <tt xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div>
            <p begin="00:00:01.000" end="00:00:05.000">
              <span begin="00:00:01.000" end="00:00:03.000"><span>halo</span> <span>dunia</span></span>
              <span begin="00:00:03.000" end="00:00:05.000">lagi</span>
            </p>
            </div></body></tt>
        """.trimIndent()
        val result = LyricsParser.parseTtml(ttml, "test").orFail()
        assertEquals(1, result.lines.size)
        assertEquals("halo dunia lagi", result.lines[0].text)
        assertTrue(result.lines[0].words.size >= 3)
        assertEquals(LyricsSync.WORD, result.sync)
    }

    @Test
    fun `ttml background vocals translation and romanization are separated`() {
        val ttml = """
            <tt xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div>
            <p begin="00:00:10.000" end="00:00:14.000" ttm:agent="v1">
              <span begin="00:00:10.000" end="00:00:11.000">main</span>
              <span begin="00:00:11.000" end="00:00:12.000">line</span>
              <span ttm:role="x-bg"><span begin="00:00:12.000" end="00:00:13.000">(ooh)</span></span>
              <span ttm:role="x-translation">baris utama</span>
              <span ttm:role="x-romanization">mein lain</span>
            </p>
            </div></body></tt>
        """.trimIndent()
        val line = LyricsParser.parseTtml(ttml, "test").orFail().lines.single()
        assertEquals("main line", line.text)
        assertEquals("(ooh)", line.backgroundText)
        assertEquals("baris utama", line.translation)
        assertEquals("mein lain", line.romanization)
        assertEquals("v1", line.agent)
        assertTrue(line.words.any { it.isBackground && it.text == "(ooh)" })
    }

    @Test
    fun `malformed ttml degrades instead of failing`() {
        val ttml = """
            <tt><body>
            <p begin="00:00:01.000" end="00:00:03.000"><span begin="00:00:01.000" end="00:00:02.000">satu</span>
            <p begin="00:00:04.000"><span begin="00:00:04.000">dua &amp; tiga</span></span></p>
            </span>
            <p begin="00:00:08.000" end="00:00:09.000">empat
            </body></tt>
        """.trimIndent()
        val result = LyricsParser.parseTtml(ttml, "test").orFail()
        assertEquals(listOf("satu", "dua & tiga", "empat"), result.lines.map { it.text })
    }

    @Test
    fun `ttml duplicate lines collapse and word tap seek data exists`() {
        val ttml = """
            <tt><body>
            <p begin="00:00:01.000" end="00:00:03.000"><span begin="00:00:01.000" end="00:00:02.000">sama</span> <span begin="00:00:02.000" end="00:00:03.000">persis</span></p>
            <p begin="00:00:01.000" end="00:00:03.000"><span begin="00:00:01.000" end="00:00:02.000">sama</span> <span begin="00:00:02.000" end="00:00:03.000">persis</span></p>
            </body></tt>
        """.trimIndent()
        val result = LyricsParser.parseTtml(ttml, "test").orFail()
        assertEquals(1, result.lines.size)
        val line = result.lines[0]
        assertEquals("persis", line.wordAt(2_500)?.text)
        assertEquals(2_000L, line.wordAt(2_500)?.seekMs)
        assertEquals(1, line.wordIndexAt(2_500))
    }

    @Test
    fun `lrc same timestamp second text becomes translation`() {
        val result = LyricsParser.parseLrc(
            """
            [00:05.00]hello world
            [00:05.00]halo dunia
            [00:05.00]hello world
            [00:10.00]next line
            """.trimIndent(),
            "test",
        ).orFail()
        assertEquals(2, result.lines.size)
        assertEquals("hello world", result.lines[0].text)
        assertEquals("halo dunia", result.lines[0].translation)
    }

    @Test
    fun `ttml time formats`() {
        assertEquals(83_456L, LyricsParser.parseTtmlTime("00:01:23.456"))
        assertEquals(83_456L, LyricsParser.parseTtmlTime("83.456s"))
        assertEquals(83_456L, LyricsParser.parseTtmlTime("83456ms"))
        assertEquals(90_000L, LyricsParser.parseTtmlTime("1.5m"))
        assertEquals(1_400L, LyricsParser.parseTtmlTime("00:00:01:12"))
        assertEquals(0L, LyricsParser.parseTtmlTime("bogus"))
        assertEquals(0L, LyricsParser.parseTtmlTime(""))
    }

    @Test
    fun `xml entities including hex decode`() {
        assertEquals("a & b <c> \"d\" 'e' A", LyricsParser.decodeXml("a &amp; b &lt;c&gt; &quot;d&quot; &#39;e&#39; &#x41;"))
    }

    @Test
    fun `chorus fallback finds repeated block start`() {
        fun line(start: Long, text: String) = LyricLine(start, start + 4000, text)
        val lines = listOf(
            line(0, "intro line here"),
            line(5_000, "verse one alpha"),
            line(10_000, "verse one beta"),
            line(20_000, "we sing together now"),
            line(25_000, "under the bright moon"),
            line(30_000, "verse two alpha"),
            line(35_000, "verse two beta"),
            line(45_000, "we sing together now"),
            line(50_000, "under the bright moon"),
        )
        assertEquals(20_000L, ChorusFallback.findChorusStartMs(lines))
    }

    @Test
    fun `chorus fallback returns null without repetition`() {
        fun line(start: Long, text: String) = LyricLine(start, start + 4000, text)
        val lines = listOf(
            line(0, "alpha one"),
            line(5_000, "beta two"),
            line(10_000, "gamma three"),
            line(15_000, "delta four"),
        )
        assertNull(ChorusFallback.findChorusStartMs(lines))
        assertNull(ChorusFallback.findChorusStartMs(emptyList()))
    }

    @Test
    fun `line at position resolves active line`() {
        val result = LyricsParser.parseLrc(
            "[00:00.00]first\n[00:05.00]second\n[00:10.00]third",
            "test",
        ).orFail()
        assertEquals("second", result.lineAt(7_000)?.text)
        assertEquals(1, result.lineIndexAt(7_000))
        assertNotNull(result.lineAt(60_000))
    }
}
