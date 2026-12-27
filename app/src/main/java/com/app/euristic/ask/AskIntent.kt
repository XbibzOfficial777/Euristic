package com.app.euristic.ask

import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream
import kotlin.math.sqrt

/**
 * Tanya Euristic: original on-device intent engine.
 *
 * Two layers, both fully offline:
 * 1. Rule layer (always available, zero download): explicit play verbs and
 *    strong keywords in Indonesian / English / Chinese. Bare free text
 *    NEVER falls through to PLAY — only an explicit play verb plays a song.
 * 2. [AskIntentModel]: a tiny statistical model (hashed word + char n-gram
 *    embedding centroids, IDF-weighted, int8-quantized, gzip-compressed)
 *    trained from an original hand-written id/en/zh phrase dataset. It is
 *    downloaded on demand (see OnDemandAssets.askIntentModel, < 2 MB),
 *    cached on disk, deletable from cache management, and only ever runs
 *    on a background thread from the UI. Without it the rule layer alone
 *    answers; with it paraphrases ("favoritin dong lagu ini",
 *    "penyanyinya siapa ini") resolve too.
 */
enum class AskIntent {
    PLAY_QUERY, PAUSE, RESUME, NEXT, PREVIOUS, LIKE_CURRENT, DOWNLOAD_CURRENT,
    OPEN_LYRICS, OPEN_SETTINGS, OPEN_EQUALIZER, OPEN_CACHE, OPEN_LIBRARY,
    STATS, NOW_PLAYING, VOLUME_UP, VOLUME_DOWN, SHUFFLE, REPEAT,
    GREETING, HELP, ABOUT, UNKNOWN,
}

data class AskResult(val intent: AskIntent, val query: String = "")

/** One scored model prediction; [score] is cosine similarity in [-1, 1]. */
data class AskPrediction(val intent: AskIntent, val score: Float, val margin: Float)

/**
 * Parsed `euristic-intent-v1.eim` model.
 *
 * Binary format (gzip-compressed): magic `EIM1`, u8 version, u16 dims,
 * u8 class count, u8 IDF scale, dims u8 IDF weights, then per class:
 * u8 name length, UTF-8 intent name, dims int8 centroid weights
 * (dequantize with /127). Feature hashing must stay in lock-step with the
 * training script that produced assets-host/euristic-intent-v1.eim.
 */
class AskIntentModel private constructor(
    private val dims: Int,
    private val idf: FloatArray,
    private val classes: List<AskIntent>,
    private val centroids: List<FloatArray>,
) {
    /** Best prediction, or null when confidence is too low (free text). */
    fun predict(raw: String): AskPrediction? {
        val vector = vectorize(raw) ?: return null
        var best = -2f
        var second = -2f
        var bestIndex = -1
        for (index in classes.indices) {
            val centroid = centroids[index]
            var dot = 0f
            for (i in 0 until dims) dot += vector[i] * centroid[i]
            if (dot > best) {
                second = best
                best = dot
                bestIndex = index
            } else if (dot > second) {
                second = dot
            }
        }
        if (bestIndex < 0) return null
        val margin = best - second
        // Thresholds tuned on held-out paraphrases vs free-text negatives:
        // chatter ("aku lagi sedih hari ini", "makan apa ya nanti") stays
        // UNKNOWN instead of triggering an action.
        val confident = (best >= 0.16f && margin >= 0.02f) ||
            (best >= 0.075f && margin >= 0.045f) ||
            (best >= 0.045f && margin >= 0.035f && best >= second * 2.5f)
        return if (confident) {
            AskPrediction(classes[bestIndex], best, margin)
        } else {
            null
        }
    }

    private fun vectorize(raw: String): FloatArray? {
        val tokens = normalize(raw).split(' ').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return null
        val vector = FloatArray(dims)
        fun add(feature: String, weight: Float) {
            val hash = fnv1a(feature)
            val bucket = (hash % dims.toUInt()).toInt()
            val sign = if (((hash shr 16) and 1u) == 0u) 1f else -1f
            vector[bucket] += sign * weight * idf[bucket]
        }
        for (token in tokens) {
            val cjk = token.any { it in '一'..'鿿' }
            add("w:$token", if (cjk && token.length > 2) 0.3f else 1.0f)
            val padded = "^$token$"
            if (cjk) {
                for ((n, weight) in listOf(2 to 0.8f, 3 to 0.45f)) {
                    for (i in 0..padded.length - n) {
                        add("c$n:" + padded.substring(i, i + n), weight)
                    }
                }
            } else {
                for (n in 3..4) {
                    for (i in 0..padded.length - n) {
                        add("c$n:" + padded.substring(i, i + n), 0.35f)
                    }
                }
            }
        }
        for (i in 0 until tokens.size - 1) add("b:${tokens[i]}_${tokens[i + 1]}", 1.2f)
        var norm = 0f
        for (value in vector) norm += value * value
        norm = sqrt(norm)
        if (norm == 0f) return null
        for (i in vector.indices) vector[i] /= norm
        return vector
    }

    companion object {
        private const val MAX_MODEL_BYTES = 2 * 1024 * 1024

        /** Parse model bytes; null on any corruption / unknown format. */
        fun parse(bytes: ByteArray): AskIntentModel? = runCatching {
            require(bytes.isNotEmpty() && bytes.size <= MAX_MODEL_BYTES)
            val raw = GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
            var pos = 0
            fun u8(): Int = raw[pos++].toInt() and 0xFF
            require(raw.size > 16)
            require(String(raw, 0, 4, Charsets.US_ASCII) == "EIM1")
            pos = 4
            require(u8() == 1)
            val dims = (u8() shl 8) or u8()
            require(dims in 256..65536)
            val classCount = u8()
            require(classCount in 1..64)
            val idfScale = u8().toFloat()
            require(idfScale > 0f)
            require(raw.size >= pos + dims)
            val idf = FloatArray(dims) { u8() / idfScale }
            val classes = mutableListOf<AskIntent>()
            val centroids = mutableListOf<FloatArray>()
            repeat(classCount) {
                val nameLength = u8()
                require(raw.size >= pos + nameLength + dims)
                val name = String(raw, pos, nameLength, Charsets.UTF_8)
                pos += nameLength
                // Unknown intent names (future model) are skipped, not fatal.
                val intent = AskIntent.entries.firstOrNull { it.name == name }
                val centroid = FloatArray(dims) { raw[pos++].toFloat() / 127f }
                if (intent != null && intent != AskIntent.PLAY_QUERY &&
                    intent != AskIntent.UNKNOWN
                ) {
                    classes += intent
                    centroids += centroid
                }
            }
            require(classes.isNotEmpty())
            AskIntentModel(dims, idf, classes, centroids)
        }.getOrNull()

        internal fun normalize(raw: String): String = buildString(raw.length) {
            for (char in raw.lowercase()) {
                append(if (char.isLetterOrDigit()) char else ' ')
            }
        }

        private fun fnv1a(feature: String): UInt {
            var hash = 0x811c9dc5u
            for (byte in feature.toByteArray(Charsets.UTF_8)) {
                hash = hash xor (byte.toInt() and 0xFF).toUInt()
                hash *= 0x01000193u
            }
            return hash
        }
    }
}

object AskEngine {
    private val rules: List<Pair<AskIntent, List<String>>> = listOf(
        AskIntent.PAUSE to listOf("jeda", "pause", "berhenti", "stop", "暂停", "停一下"),
        AskIntent.RESUME to listOf(
            "lanjut", "lanjutkan", "resume", "continue", "putar lagi", "mainkan lagi",
            "play lagi", "继续", "接着放",
        ),
        AskIntent.NEXT to listOf(
            "berikutnya", "next", "selanjutnya", "skip", "下一首", "切歌", "换歌",
        ),
        AskIntent.PREVIOUS to listOf("sebelumnya", "previous", "lagu tadi", "上一首"),
        AskIntent.LIKE_CURRENT to listOf(
            "suka lagu ini", "like lagu ini", "favoritkan", "favoritin",
            "tambah ke favorit", "喜欢这首", "收藏这首",
        ),
        AskIntent.DOWNLOAD_CURRENT to listOf("unduh", "download", "下载"),
        AskIntent.OPEN_LYRICS to listOf("lirik", "lyrics", "歌词"),
        AskIntent.OPEN_EQUALIZER to listOf("equalizer", "eq", "均衡器"),
        AskIntent.OPEN_CACHE to listOf("cache", "缓存", "penyimpanan"),
        AskIntent.OPEN_SETTINGS to listOf("pengaturan", "settings", "setting", "设置"),
        AskIntent.OPEN_LIBRARY to listOf("pustaka", "library", "音乐库"),
        AskIntent.STATS to listOf(
            "statistik", "berapa menit", "menit hari ini", "lagu teratas",
            "paling sering", "stats", "听了多久", "统计",
        ),
        AskIntent.NOW_PLAYING to listOf(
            "lagu apa ini", "lagu apa", "judulnya apa", "what song", "now playing",
            "whats playing", "what is playing", "这是什么歌", "正在播放",
        ),
        AskIntent.VOLUME_UP to listOf("volume naik", "keraskan", "volume up", "louder", "大声"),
        AskIntent.VOLUME_DOWN to listOf(
            "volume turun", "pelankan", "volume down", "quieter", "小声",
        ),
        AskIntent.SHUFFLE to listOf("acak", "shuffle", "随机"),
        AskIntent.REPEAT to listOf("ulangi", "repeat", "ulang lagu", "loop", "循环"),
        AskIntent.GREETING to listOf(
            "halo", "hai", "hello", "hi", "你好", "selamat pagi", "selamat siang",
            "selamat sore", "selamat malam", "apa kabar",
        ),
        AskIntent.HELP to listOf(
            "bantuan", "bantu", "help", "bisa apa", "帮助", "tolong bantu", "daftar perintah",
        ),
        AskIntent.ABOUT to listOf(
            "kamu siapa", "siapa kamu", "siapa namamu", "namamu siapa",
            "euristic itu apa", "tentang euristic", "who are you", "你是谁",
        ),
    )

    private val playPrefixes = listOf(
        "putar lagu", "putarkan", "putar", "mainkan", "play song", "play",
        "播放歌曲", "播放", "听",
    )

    /** Rule layer only; safe on any thread, no model needed. */
    fun parse(raw: String): AskResult = parse(raw, null)

    /**
     * Rule layer first (explicit verbs / strong keywords win), then the
     * downloaded [model] for paraphrases. Call from a background dispatcher
     * when a model is supplied so inference never blocks the UI.
     */
    private val politenessPrefixes = listOf(
        "tolong ", "coba ", "please ", "hei euristic ", "halo euristic ",
        "euristic ", "请帮我", "帮我", "请",
    )

    fun parse(raw: String, model: AskIntentModel?): AskResult {
        var text = raw.trim().lowercase()
        if (text.isBlank()) return AskResult(AskIntent.UNKNOWN)
        // "tolong putar X" is a play command, not HELP: strip politeness
        // prefixes before verb detection (repeatedly, e.g. "tolong coba").
        var stripped = true
        while (stripped) {
            stripped = false
            for (prefix in politenessPrefixes) {
                if (text.startsWith(prefix) && text.length > prefix.length) {
                    text = text.removePrefix(prefix).trim()
                    stripped = true
                }
            }
        }
        // Explicit play query wins when a song name follows the verb.
        for (prefix in playPrefixes) {
            if (text.startsWith(prefix)) {
                val query = text.removePrefix(prefix).trim(' ', ':', '"')
                if (query.isNotBlank() && query !in listOf("lagi", "again")) {
                    return AskResult(AskIntent.PLAY_QUERY, query)
                }
            }
        }
        // Word-boundary matching for Latin keywords ("hi" must not fire on
        // "this"), substring for CJK (no word spacing).
        val padded = " " + AskIntentModel.normalize(text).trim()
            .replace(Regex(" +"), " ") + " "
        var best: AskIntent? = null
        var bestScore = 0
        for ((intent, keywords) in rules) {
            val score = keywords.count { keyword ->
                if (keyword.any { it in '一'..'鿿' }) {
                    text.contains(keyword)
                } else {
                    padded.contains(" $keyword ")
                }
            }
            if (score > bestScore) {
                bestScore = score
                best = intent
            }
        }
        if (best != null) return AskResult(best)
        model?.predict(text)?.let { return AskResult(it.intent) }
        // Bare text must not fall through to PLAY: "kamu siapa" once
        // searched and played a song. Only an explicit play verb plays.
        return AskResult(AskIntent.UNKNOWN)
    }
}
