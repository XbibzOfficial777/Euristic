package com.app.euristic.japanese

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JapaneseLyricsTest {
    @Test
    fun `detects japanese text`() {
        assertTrue(JapaneseLyrics.containsJapanese("さくら"))
        assertTrue(JapaneseLyrics.containsJapanese("寿司"))
        assertFalse(JapaneseLyrics.containsJapanese("hello"))
        assertTrue(JapaneseLyrics.containsKanji("寿司"))
        assertFalse(JapaneseLyrics.containsKanji("すし"))
    }

    @Test
    fun `kana converts to romaji`() {
        assertEquals("sakura", JapaneseLyrics.kanaToRomaji("さくら").trim())
        assertTrue(JapaneseLyrics.kanaToRomaji("とうきょう").contains("tou"))
        assertTrue(JapaneseLyrics.kanaToRomaji("ずっと").contains("zutto"))
    }

    @Test
    fun `katakana and hiragana round trip`() {
        assertEquals("さくら", JapaneseLyrics.katakanaToHiragana("サクラ"))
        assertEquals("サクラ", JapaneseLyrics.hiraganaToKatakana("さくら"))
    }

    @Test
    fun `fixture annotates without dictionary`() {
        val annotated = JapaneseLyrics.annotateLine(JapaneseLyrics.FIXTURE_LINE)
        assertEquals(JapaneseLyrics.FIXTURE_LINE, annotated.original)
        assertTrue(annotated.romajiText.contains("sakura"))
    }

    @Test
    fun `search variants include romaji for japanese titles`() {
        val variants = JapaneseLyrics.searchVariants("さくら", "")
        assertTrue(variants.size >= 2)
        assertEquals(listOf("hello world"), JapaneseLyrics.searchVariants("hello", "world"))
    }
}
