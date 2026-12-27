package com.app.euristic.ask

import org.junit.Assert.assertEquals
import org.junit.Test

class AskEngineTest {
    @Test
    fun `play query in three languages`() {
        assertEquals(
            AskResult(AskIntent.PLAY_QUERY, "negoro angin"),
            AskEngine.parse("Putar Negoro Angin"),
        )
        assertEquals(
            AskResult(AskIntent.PLAY_QUERY, "hello"),
            AskEngine.parse("play hello"),
        )
        assertEquals(AskIntent.PLAY_QUERY, AskEngine.parse("播放 晴天").intent)
    }

    @Test
    fun `controls and navigation`() {
        assertEquals(AskIntent.PAUSE, AskEngine.parse("jeda dulu").intent)
        assertEquals(AskIntent.NEXT, AskEngine.parse("lagu berikutnya").intent)
        assertEquals(AskIntent.LIKE_CURRENT, AskEngine.parse("suka lagu ini").intent)
        assertEquals(AskIntent.OPEN_LYRICS, AskEngine.parse("tampilkan lirik").intent)
        assertEquals(AskIntent.OPEN_EQUALIZER, AskEngine.parse("buka equalizer").intent)
        assertEquals(AskIntent.STATS, AskEngine.parse("berapa menit hari ini").intent)
        assertEquals(AskIntent.NOW_PLAYING, AskEngine.parse("lagu apa ini?").intent)
        assertEquals(AskIntent.HELP, AskEngine.parse("bantuan").intent)
        assertEquals(AskIntent.GREETING, AskEngine.parse("halo").intent)
    }

    @Test
    fun `bare text does not fall through to play`() {
        assertEquals(AskIntent.UNKNOWN, AskEngine.parse("Raim Laode").intent)
        assertEquals(AskIntent.ABOUT, AskEngine.parse("kamu siapa").intent)
        assertEquals(AskIntent.ABOUT, AskEngine.parse("siapa kamu?").intent)
        assertEquals(AskIntent.GREETING, AskEngine.parse("halo").intent)
        assertEquals(AskIntent.NOW_PLAYING, AskEngine.parse("lagu apa ini").intent)
        assertEquals(AskIntent.LIKE_CURRENT, AskEngine.parse("suka lagu ini").intent)
        assertEquals(AskIntent.STATS, AskEngine.parse("lagu teratas bulan ini").intent)
        assertEquals(
            AskResult(AskIntent.PLAY_QUERY, "matimuda"),
            AskEngine.parse("putar matimuda"),
        )
    }
}
