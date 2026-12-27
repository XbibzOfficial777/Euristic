package com.app.euristic.ask

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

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

    @Test
    fun `word boundary - hi does not fire inside other words`() {
        // "hi" inside "akhirnya" / "this" must not become a greeting.
        assertEquals(AskIntent.UNKNOWN, AskEngine.parse("akhirnya sampai juga").intent)
        assertEquals(AskIntent.UNKNOWN, AskEngine.parse("this is a nice day").intent)
        assertEquals(AskIntent.GREETING, AskEngine.parse("hi").intent)
        assertEquals(AskIntent.GREETING, AskEngine.parse("halo euristic").intent)
    }

    @Test
    fun `politeness prefix still plays, never help`() {
        assertEquals(
            AskResult(AskIntent.PLAY_QUERY, "negoro angin"),
            AskEngine.parse("tolong putar Negoro Angin"),
        )
        assertEquals(
            AskResult(AskIntent.PLAY_QUERY, "matimuda"),
            AskEngine.parse("coba tolong putarkan matimuda"),
        )
        assertEquals(AskIntent.PAUSE, AskEngine.parse("tolong jeda dulu").intent)
        assertEquals(AskIntent.HELP, AskEngine.parse("tolong bantu aku").intent)
    }

    @Test
    fun `indonesian intents`() {
        val cases = mapOf(
            "halo" to AskIntent.GREETING,
            "selamat malam" to AskIntent.GREETING,
            "kamu siapa" to AskIntent.ABOUT,
            "lagu apa ini" to AskIntent.NOW_PLAYING,
            "suka lagu ini" to AskIntent.LIKE_CURRENT,
            "statistik dengarku" to AskIntent.STATS,
            "bantuan" to AskIntent.HELP,
            "jeda dulu" to AskIntent.PAUSE,
            "lanjutkan" to AskIntent.RESUME,
            "lagu berikutnya" to AskIntent.NEXT,
            "unduh lagu ini" to AskIntent.DOWNLOAD_CURRENT,
            "buka lirik" to AskIntent.OPEN_LYRICS,
            "volume naik" to AskIntent.VOLUME_UP,
            "volume turun" to AskIntent.VOLUME_DOWN,
            "acak lagu" to AskIntent.SHUFFLE,
        )
        for ((text, intent) in cases) {
            assertEquals(text, intent, AskEngine.parse(text).intent)
        }
    }

    private fun loadHostedModel(): AskIntentModel {
        // The exact file the app downloads on demand, hosted in the repo.
        val candidates = listOf(
            File("assets-host/euristic-intent-v1.eim"),
            File("../assets-host/euristic-intent-v1.eim"),
            File("../../assets-host/euristic-intent-v1.eim"),
        )
        val file = candidates.firstOrNull { it.exists() }
        assertNotNull("assets-host model missing from repo", file)
        val bytes = file!!.readBytes()
        assertTrue("model must stay under 2 MB", bytes.size < 2 * 1024 * 1024)
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        assertEquals(
            "ec8fe3bc591ae8fa2633fb10e0a0492b93995414e3894384a9aef9f28bb5df0c",
            sha,
        )
        val model = AskIntentModel.parse(bytes)
        assertNotNull("hosted model must parse", model)
        return model!!
    }

    @Test
    fun `downloaded model understands indonesian paraphrases`() {
        val model = loadHostedModel()
        val cases = mapOf(
            "favoritin dong lagu ini" to AskIntent.LIKE_CURRENT,
            "penyanyinya siapa ini" to AskIntent.NOW_PLAYING,
            "hari ini aku dengar berapa menit" to AskIntent.STATS,
            "kerasin dong suaranya" to AskIntent.VOLUME_UP,
            "pelanin suaranya dong" to AskIntent.VOLUME_DOWN,
            "ganti ke lagu berikutnya" to AskIntent.NEXT,
            "balik lagu sebelumnya dong" to AskIntent.PREVIOUS,
            "lihat lirik dong" to AskIntent.OPEN_LYRICS,
            "cek cache dong" to AskIntent.OPEN_CACHE,
            "kamu bisa ngapain aja" to AskIntent.HELP,
            "eh kamu siapa sih" to AskIntent.ABOUT,
            "download dong lagu ini" to AskIntent.DOWNLOAD_CURRENT,
            "acak urutannya" to AskIntent.SHUFFLE,
            "ulang terus lagu ini" to AskIntent.REPEAT,
        )
        for ((text, intent) in cases) {
            assertEquals(text, intent, AskEngine.parse(text, model).intent)
        }
    }

    @Test
    fun `model keeps free text unknown and never plays it`() {
        val model = loadHostedModel()
        for (text in listOf(
            "Raim Laode",
            "aku lagi sedih banget hari ini",
            "cuaca hari ini cerah",
            "besok aku mau ke jakarta",
            "makan apa ya nanti malam",
            "resep nasi goreng enak",
        )) {
            val result = AskEngine.parse(text, model)
            assertEquals(text, AskIntent.UNKNOWN, result.intent)
        }
        // Explicit play verb still wins with the model present.
        assertEquals(
            AskResult(AskIntent.PLAY_QUERY, "raim laode"),
            AskEngine.parse("tolong putar Raim Laode", model),
        )
    }

    @Test
    fun `corrupt model bytes are rejected`() {
        assertEquals(null, AskIntentModel.parse(ByteArray(0)))
        assertEquals(null, AskIntentModel.parse("not a model".toByteArray()))
    }
}
