package com.app.euristic.ask

/**
 * Tanya Euristic: original on-device intent engine (rule + keyword scoring,
 * no network, no bundled third-party model). Understands Indonesian,
 * English and Chinese commands for playback control, search/play, lyrics,
 * settings navigation, stats, download, like and help — and executes real
 * actions through the caller, never a canned chat.
 */
enum class AskIntent {
    PLAY_QUERY, PAUSE, RESUME, NEXT, PREVIOUS, LIKE_CURRENT, DOWNLOAD_CURRENT,
    OPEN_LYRICS, OPEN_SETTINGS, OPEN_EQUALIZER, OPEN_CACHE, OPEN_LIBRARY,
    STATS, NOW_PLAYING, VOLUME_UP, VOLUME_DOWN, SHUFFLE, REPEAT,
    GREETING, HELP, ABOUT, UNKNOWN,
}

data class AskResult(val intent: AskIntent, val query: String = "")

object AskEngine {
    private val rules: List<Pair<AskIntent, List<String>>> = listOf(
        AskIntent.PAUSE to listOf("jeda", "pause", "berhenti", "stop", "暂停", "停"),
        AskIntent.RESUME to listOf("lanjut", "resume", "putar lagi", "play lagi", "继续", "播放"),
        AskIntent.NEXT to listOf("berikutnya", "next", "selanjutnya", "skip", "下一首", "切歌"),
        AskIntent.PREVIOUS to listOf("sebelumnya", "previous", "lagu tadi", "上一首"),
        AskIntent.LIKE_CURRENT to listOf("suka lagu ini", "like", "favoritkan", "喜欢这首", "收藏"),
        AskIntent.DOWNLOAD_CURRENT to listOf("unduh", "download", "下载"),
        AskIntent.OPEN_LYRICS to listOf("lirik", "lyrics", "歌词"),
        AskIntent.OPEN_EQUALIZER to listOf("equalizer", "eq", "均衡器"),
        AskIntent.OPEN_CACHE to listOf("cache", "缓存", "penyimpanan"),
        AskIntent.OPEN_SETTINGS to listOf("pengaturan", "settings", "设置"),
        AskIntent.OPEN_LIBRARY to listOf("pustaka", "library", "音乐库"),
        AskIntent.STATS to listOf(
            "statistik", "berapa menit", "menit hari ini", "lagu teratas", "paling sering", "stats", "听了多久", "统计",
        ),
        AskIntent.NOW_PLAYING to listOf(
            "lagu apa ini", "lagu apa", "what song", "now playing", "这是什么歌", "正在播放",
        ),
        AskIntent.VOLUME_UP to listOf("volume naik", "keraskan", "volume up", "大声"),
        AskIntent.VOLUME_DOWN to listOf("volume turun", "pelankan", "volume down", "小声"),
        AskIntent.SHUFFLE to listOf("acak", "shuffle", "随机"),
        AskIntent.REPEAT to listOf("ulangi", "repeat", "ulang lagu", "循环"),
        AskIntent.GREETING to listOf("halo", "hai", "hello", "hi", "你好", "selamat pagi", "selamat malam"),
        AskIntent.HELP to listOf("bantuan", "help", "bisa apa", "帮助", "tolong"),
        AskIntent.ABOUT to listOf("tentang", "about", "siapa kamu", "kamu siapa", "siapa namamu", "namamu siapa", "who are you", "你是谁", "关于"),
    )

    private val playPrefixes = listOf(
        "putar lagu", "putarkan", "putar", "mainkan", "play song", "play",
        "播放歌曲", "播放", "听",
    )

    fun parse(raw: String): AskResult {
        val text = raw.trim().lowercase()
        if (text.isBlank()) return AskResult(AskIntent.UNKNOWN)
        // Explicit play query wins when a song name follows the verb.
        for (prefix in playPrefixes) {
            if (text.startsWith(prefix)) {
                val query = text.removePrefix(prefix).trim(' ', ':', '"')
                if (query.isNotBlank() && query !in listOf("lagi", "again")) {
                    return AskResult(AskIntent.PLAY_QUERY, query)
                }
            }
        }
        var best: AskIntent? = null
        var bestScore = 0
        for ((intent, keywords) in rules) {
            val score = keywords.count { keyword -> text.contains(keyword) }
            if (score > bestScore) {
                bestScore = score
                best = intent
            }
        }
        if (best != null) return AskResult(best)
        // Bare text must not fall through to PLAY: "kamu siapa" once
        // searched and played a song. Only an explicit play verb plays.
        return AskResult(AskIntent.UNKNOWN)
    }
}
