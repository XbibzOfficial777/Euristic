package com.app.euristic.data

import org.json.JSONObject

/**
 * YouTube caption tracks from the InnerTube player response
 * (`captions.playerCaptionsTracklistRenderer`). A track is either
 * human-authored, auto-generated (`kind == "asr"`), or absent entirely:
 * most official-audio uploads on YouTube Music carry no captions at all,
 * and nothing here invents one. [baseUrl] is signed and short-lived, so it
 * is fetched and used immediately, never persisted.
 */
data class CaptionTrack(
    val languageCode: String,
    val name: String,
    val baseUrl: String,
    val vssId: String = "",
    /** True for YouTube's auto-generated (speech recognition) track. */
    val isAsr: Boolean = false,
    /** True when YouTube offers machine translation (`tlang=`) of this track. */
    val isTranslatable: Boolean = false,
) {
    /** Primary language subtag, e.g. `zh` for `zh-CN`, `id` for `id`. */
    val primaryLanguage: String get() = languageCode.substringBefore('-').lowercase()
}

data class CaptionTracklist(
    val tracks: List<CaptionTrack>,
    /** Language codes YouTube will machine-translate a track into. */
    val translationLanguages: List<String>,
) {
    val isEmpty: Boolean get() = tracks.isEmpty()
}

/** How a chosen track yields text in the target language. */
enum class CaptionChoiceKind {
    /** A real caption track already in the target language. */
    DIRECT,

    /** Another language's track machine-translated by YouTube (`tlang=`). */
    AUTO_TRANSLATE,
}

data class CaptionChoice(val track: CaptionTrack, val kind: CaptionChoiceKind)

object Captions {
    /**
     * Parse `captions.playerCaptionsTracklistRenderer` out of a player
     * response. Returns null when the response has no captions section at
     * all (the common case for official audio), an empty tracklist when the
     * section exists but lists no usable track.
     */
    fun parseTracklist(playerJson: JSONObject): CaptionTracklist? {
        val renderer = playerJson.optJSONObject("captions")
            ?.optJSONObject("playerCaptionsTracklistRenderer") ?: return null
        val tracksArray = renderer.optJSONArray("captionTracks")
        val tracks = mutableListOf<CaptionTrack>()
        if (tracksArray != null) {
            for (i in 0 until tracksArray.length()) {
                val item = tracksArray.optJSONObject(i) ?: continue
                val baseUrl = item.optString("baseUrl")
                val language = item.optString("languageCode")
                if (baseUrl.isBlank() || language.isBlank()) continue
                tracks += CaptionTrack(
                    languageCode = language,
                    name = trackName(item.optJSONObject("name")),
                    baseUrl = baseUrl,
                    vssId = item.optString("vssId"),
                    isAsr = item.optString("kind") == "asr" ||
                        item.optString("vssId").startsWith("a."),
                    isTranslatable = item.optBoolean("isTranslatable"),
                )
            }
        }
        val languagesArray = renderer.optJSONArray("translationLanguages")
        val languages = mutableListOf<String>()
        if (languagesArray != null) {
            for (i in 0 until languagesArray.length()) {
                val code = languagesArray.optJSONObject(i)?.optString("languageCode").orEmpty()
                if (code.isNotBlank()) languages += code
            }
        }
        return CaptionTracklist(tracks, languages)
    }

    private fun trackName(name: JSONObject?): String {
        if (name == null) return ""
        name.optString("simpleText").takeIf { it.isNotBlank() }?.let { return it }
        val runs = name.optJSONArray("runs") ?: return ""
        val builder = StringBuilder()
        for (i in 0 until runs.length()) {
            builder.append(runs.optJSONObject(i)?.optString("text").orEmpty())
        }
        return builder.toString().trim()
    }

    fun primaryLanguage(code: String): String =
        code.substringBefore('-').trim().lowercase()

    /** Same primary language (`zh-CN` matches a `zh` track and vice versa). */
    fun sameLanguage(a: String, b: String): Boolean =
        a.isNotBlank() && b.isNotBlank() && primaryLanguage(a) == primaryLanguage(b)

    /**
     * Pick how to get [targetLanguage] text, best first: a human track in
     * the target language, an ASR track in it, then a translatable track in
     * another language (human before ASR) for YouTube machine translation.
     * Auto-translate is only offered when YouTube lists the target in
     * [CaptionTracklist.translationLanguages] (or lists nothing, in which
     * case the timedtext request itself decides). Null = no honest route.
     */
    fun chooseTrack(tracklist: CaptionTracklist, targetLanguage: String): CaptionChoice? {
        val target = targetLanguage.trim()
        if (target.isBlank() || tracklist.tracks.isEmpty()) return null
        val direct = tracklist.tracks.filter { sameLanguage(it.languageCode, target) }
        direct.firstOrNull { !it.isAsr }?.let { return CaptionChoice(it, CaptionChoiceKind.DIRECT) }
        direct.firstOrNull()?.let { return CaptionChoice(it, CaptionChoiceKind.DIRECT) }

        val targetOffered = tracklist.translationLanguages.isEmpty() ||
            tracklist.translationLanguages.any { sameLanguage(it, target) }
        if (!targetOffered) return null
        val translatable = tracklist.tracks.filter { it.isTranslatable }
        translatable.firstOrNull { !it.isAsr }
            ?.let { return CaptionChoice(it, CaptionChoiceKind.AUTO_TRANSLATE) }
        translatable.firstOrNull()
            ?.let { return CaptionChoice(it, CaptionChoiceKind.AUTO_TRANSLATE) }
        return null
    }

    /**
     * A track to read the *original* sung text from (used only when no
     * lyrics provider found anything): human before ASR, preferring a
     * language other than [avoidLanguage] so a translation can sit under it.
     */
    fun chooseOriginalTrack(
        tracklist: CaptionTracklist,
        avoidLanguage: String,
    ): CaptionTrack? {
        val others = tracklist.tracks.filter { !sameLanguage(it.languageCode, avoidLanguage) }
        val pool = others.ifEmpty { tracklist.tracks }
        return pool.firstOrNull { !it.isAsr } ?: pool.firstOrNull()
    }

    /**
     * Timedtext URL for [track]: forces `fmt=json3` (word-offset segments)
     * and adds `tlang=` only for machine translation. Existing `fmt`/`tlang`
     * parameters in the signed base URL are replaced, never duplicated.
     */
    fun timedTextUrl(track: CaptionTrack, translateTo: String? = null): String {
        var url = track.baseUrl
            .replace(Regex("([?&])fmt=[^&]*&?"), "$1")
            .replace(Regex("([?&])tlang=[^&]*&?"), "$1")
            .trimEnd('?', '&')
        val separator = if (url.contains('?')) "&" else "?"
        url += separator + "fmt=json3"
        if (!translateTo.isNullOrBlank()) url += "&tlang=" + translateTo.trim()
        return url
    }
}
