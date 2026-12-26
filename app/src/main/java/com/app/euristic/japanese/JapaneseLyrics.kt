package com.app.euristic.japanese

import android.content.Context
import com.app.euristic.data.OnDemandAssets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

data class JapaneseToken(
    val surface: String,
    val readingKatakana: String,
    val furigana: String,
    val romaji: String,
    val baseForm: String,
    val partOfSpeech: String,
)

data class AnnotatedLine(
    val original: String,
    val tokens: List<JapaneseToken>,
    val furiganaText: String,
    val romajiText: String,
    val dictionaryBacked: Boolean,
)

/**
 * Japanese lyrics support with Kuromoji + IPADIC.
 *
 * The ~31.9 MB dictionary is an opt-in on-demand download (Maven jar,
 * extracted .bin files); the tokenizer is built with an external
 * ResourceResolver rooted at the extracted directory, so nothing heavy is
 * bundled. If the dictionary is absent or fails to load, a kana-table
 * fallback still produces romaji for kana text and never crashes.
 * IPADIC data keeps its own attribution (see Licenses screen).
 */
object JapaneseLyrics {
    @Volatile
    private var tokenizer: com.atilika.kuromoji.ipadic.Tokenizer? = null

    @Volatile
    private var tokenizerFailed: Boolean = false

    fun containsJapanese(text: String): Boolean = text.any { ch ->
        ch in '\u3040'..'\u30FF' || ch in '\u4E00'..'\u9FFF' || ch in '\uFF66'..'\uFF9D'
    }

    fun containsKanji(text: String): Boolean = text.any { it in '\u4E00'..'\u9FFF' }

    fun dictionaryReady(context: Context): Boolean = OnDemandAssets.dictionaryReady(context)

    /**
     * Build (once) the Kuromoji tokenizer from the extracted external
     * dictionary. Falls back to a classpath dictionary if the artifact
     * happens to bundle one, then to null (kana fallback).
     */
    suspend fun ensureTokenizer(context: Context): Boolean = withContext(Dispatchers.Default) {
        if (tokenizer != null) return@withContext true
        if (tokenizerFailed && !dictionaryReady(context)) return@withContext false
        val built = runCatching {
            val dir = OnDemandAssets.dictionaryDir(context)
            if (dictionaryReady(context)) {
                // Kuromoji 0.9.0 has no public dictionary(resolver) API:
                // TokenizerBase.Builder.resolver is protected and set to a
                // classpath SimpleResourceResolver. Point it at the
                // extracted on-demand dictionary via reflection before
                // build() loads the .bin resources; any failure degrades
                // to the kana fallback instead of crashing.
                val builder = com.atilika.kuromoji.ipadic.Tokenizer.Builder()
                val resolverField = com.atilika.kuromoji.TokenizerBase.Builder::class.java
                    .getDeclaredField("resolver")
                resolverField.isAccessible = true
                resolverField.set(builder, FileResourceResolver(dir))
                builder.build()
            } else {
                // Only succeeds if a dictionary is on the classpath; the
                // release build excludes it, so this normally throws -> fallback.
                com.atilika.kuromoji.ipadic.Tokenizer()
            }
        }.getOrNull()
        tokenizer = built
        tokenizerFailed = built == null
        built != null
    }

    fun resetTokenizer() {
        tokenizer = null
        tokenizerFailed = false
    }

    /** Tokenize one line; dictionary-backed when available, kana fallback else. */
    fun annotateLine(text: String): AnnotatedLine {
        val active = tokenizer
        if (active != null && containsJapanese(text)) {
            val tokens = runCatching {
                active.tokenize(text).map { token ->
                    val reading = token.reading.orEmpty().takeIf { it != "*" }.orEmpty()
                    val pronunciation = token.pronunciation.orEmpty().takeIf { it != "*" }.orEmpty()
                    val kana = pronunciation.ifBlank { reading }
                    JapaneseToken(
                        surface = token.surface,
                        readingKatakana = reading,
                        furigana = katakanaToHiragana(kana),
                        romaji = kanaToRomaji(kana),
                        baseForm = token.baseForm.orEmpty().takeIf { it != "*" } ?: token.surface,
                        partOfSpeech = token.partOfSpeechLevel1.orEmpty(),
                    )
                }
            }.getOrNull()
            if (!tokens.isNullOrEmpty()) {
                return AnnotatedLine(
                    original = text,
                    tokens = tokens,
                    furiganaText = tokens.joinToString("") { token ->
                        if (containsKanji(token.surface) && token.furigana.isNotBlank()) {
                            "${token.surface}(${token.furigana})"
                        } else {
                            token.surface
                        }
                    },
                    romajiText = tokens.joinToString(" ") { it.romaji }
                        .replace(Regex("\\s+"), " ").trim(),
                    dictionaryBacked = true,
                )
            }
        }
        return fallbackAnnotate(text)
    }

    fun annotateLines(lines: List<String>): List<AnnotatedLine> = lines.map(::annotateLine)

    /** Search-query expansion for Japanese titles: surface + romaji variants. */
    fun searchVariants(title: String, artist: String): List<String> {
        val base = "$title $artist".trim()
        if (!containsJapanese(base)) return listOf(base)
        val romaji = annotateLine(base).romajiText
        return listOf(base, romaji).filter { it.isNotBlank() }.distinct()
    }

    private fun fallbackAnnotate(text: String): AnnotatedLine {
        val tokens = mutableListOf<JapaneseToken>()
        var index = 0
        while (index < text.length) {
            val ch = text[index]
            when {
                ch in '\u3040'..'\u30FF' -> {
                    var end = index
                    while (end < text.length && text[end] in '\u3040'..'\u30FF') end++
                    val surface = text.substring(index, end)
                    tokens += JapaneseToken(
                        surface = surface,
                        readingKatakana = hiraganaToKatakana(surface),
                        furigana = katakanaToHiragana(surface),
                        romaji = kanaToRomaji(surface),
                        baseForm = surface,
                        partOfSpeech = "",
                    )
                    index = end
                }
                ch.isWhitespace() -> index++
                else -> {
                    tokens += JapaneseToken(ch.toString(), "", "", "", ch.toString(), "")
                    index++
                }
            }
        }
        return AnnotatedLine(
            original = text,
            tokens = tokens,
            furiganaText = text,
            romajiText = tokens.joinToString(" ") { it.romaji }
                .replace(Regex("\\s+"), " ").trim(),
            dictionaryBacked = false,
        )
    }

    fun katakanaToHiragana(text: String): String = buildString {
        for (ch in text) {
            append(if (ch in '\u30A1'..'\u30F6') (ch.code - 0x60).toChar() else ch)
        }
    }

    fun hiraganaToKatakana(text: String): String = buildString {
        for (ch in text) {
            append(if (ch in '\u3041'..'\u3096') (ch.code + 0x60).toChar() else ch)
        }
    }

    /** Hepburn romaji for kana (hiragana or katakana), sokuon + long vowels. */
    fun kanaToRomaji(text: String): String {
        val kana = katakanaToHiragana(text)
        val out = StringBuilder()
        var i = 0
        var doubleNext = false
        while (i < kana.length) {
            val two = if (i + 1 < kana.length) kana.substring(i, i + 2) else ""
            val one = kana[i].toString()
            when {
                one == "っ" -> { doubleNext = true; i++ }
                one == "ー" -> {
                    val last = out.lastOrNull()
                    if (last != null && last in "aiueo") out.append(last)
                    i++
                }
                DIGRAPHS.containsKey(two) -> {
                    appendRomaji(out, DIGRAPHS.getValue(two), doubleNext)
                    doubleNext = false
                    i += 2
                }
                KANA.containsKey(one) -> {
                    appendRomaji(out, KANA.getValue(one), doubleNext)
                    doubleNext = false
                    i++
                }
                else -> {
                    if (one.isNotBlank()) out.append(one)
                    doubleNext = false
                    i++
                }
            }
        }
        return out.toString()
    }

    private fun appendRomaji(out: StringBuilder, romaji: String, doubleNext: Boolean) {
        if (doubleNext && romaji.isNotEmpty()) {
            // っち -> tchi, otherwise double the first consonant.
            if (romaji.startsWith("ch")) out.append('t') else out.append(romaji.first())
        }
        out.append(romaji)
    }

    /** ResourceResolver rooted at the extracted IPADIC directory. */
    private class FileResourceResolver(private val root: File) :
        com.atilika.kuromoji.util.ResourceResolver {
        override fun resolve(resourceName: String): InputStream {
            val file = File(root, resourceName.substringAfterLast('/'))
            check(file.exists()) { "dictionary resource missing: $resourceName" }
            return FileInputStream(file)
        }
    }

    private val KANA: Map<String, String> = mapOf(
        "あ" to "a", "い" to "i", "う" to "u", "え" to "e", "お" to "o",
        "か" to "ka", "き" to "ki", "く" to "ku", "け" to "ke", "こ" to "ko",
        "さ" to "sa", "し" to "shi", "す" to "su", "せ" to "se", "そ" to "so",
        "た" to "ta", "ち" to "chi", "つ" to "tsu", "て" to "te", "と" to "to",
        "な" to "na", "に" to "ni", "ぬ" to "nu", "ね" to "ne", "の" to "no",
        "は" to "ha", "ひ" to "hi", "ふ" to "fu", "へ" to "he", "ほ" to "ho",
        "ま" to "ma", "み" to "mi", "む" to "mu", "め" to "me", "も" to "mo",
        "や" to "ya", "ゆ" to "yu", "よ" to "yo",
        "ら" to "ra", "り" to "ri", "る" to "ru", "れ" to "re", "ろ" to "ro",
        "わ" to "wa", "を" to "wo", "ん" to "n",
        "が" to "ga", "ぎ" to "gi", "ぐ" to "gu", "げ" to "ge", "ご" to "go",
        "ざ" to "za", "じ" to "ji", "ず" to "zu", "ぜ" to "ze", "ぞ" to "zo",
        "だ" to "da", "ぢ" to "ji", "づ" to "zu", "で" to "de", "ど" to "do",
        "ば" to "ba", "び" to "bi", "ぶ" to "bu", "べ" to "be", "ぼ" to "bo",
        "ぱ" to "pa", "ぴ" to "pi", "ぷ" to "pu", "ぺ" to "pe", "ぽ" to "po",
        "ぁ" to "a", "ぃ" to "i", "ぅ" to "u", "ぇ" to "e", "ぉ" to "o",
        "ゃ" to "ya", "ゅ" to "yu", "ょ" to "yo", "ゎ" to "wa",
        "ゐ" to "i", "ゑ" to "e", "ゔ" to "vu",
    )

    private val DIGRAPHS: Map<String, String> = mapOf(
        "きゃ" to "kya", "きゅ" to "kyu", "きょ" to "kyo",
        "しゃ" to "sha", "しゅ" to "shu", "しょ" to "sho",
        "ちゃ" to "cha", "ちゅ" to "chu", "ちょ" to "cho",
        "にゃ" to "nya", "にゅ" to "nyu", "にょ" to "nyo",
        "ひゃ" to "hya", "ひゅ" to "hyu", "ひょ" to "hyo",
        "みゃ" to "mya", "みゅ" to "myu", "みょ" to "myo",
        "りゃ" to "rya", "りゅ" to "ryu", "りょ" to "ryo",
        "ぎゃ" to "gya", "ぎゅ" to "gyu", "ぎょ" to "gyo",
        "じゃ" to "ja", "じゅ" to "ju", "じょ" to "jo",
        "ぢゃ" to "ja", "ぢゅ" to "ju", "ぢょ" to "jo",
        "びゃ" to "bya", "びゅ" to "byu", "びょ" to "byo",
        "ぴゃ" to "pya", "ぴゅ" to "pyu", "ぴょ" to "pyo",
        "ふぁ" to "fa", "ふぃ" to "fi", "ふぇ" to "fe", "ふぉ" to "fo",
        "うぃ" to "wi", "うぇ" to "we", "うぉ" to "wo",
        "てぃ" to "ti", "でぃ" to "di", "とぅ" to "tu", "どぅ" to "du",
        "しぇ" to "she", "ちぇ" to "che", "じぇ" to "je",
    )

    /** Fixture for KVM/unit tests: tokenizes without any dictionary download. */
    const val FIXTURE_LINE: String = "さくら さくら"
}
