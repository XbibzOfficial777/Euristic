package com.app.euristic.data

import org.json.JSONObject

/**
 * Settings inside the JSON backup (audit #6): the export used to carry
 * only the library, so a restore on a new phone lost every preference.
 *
 * Pure mapping, unit-tested. Restore is defensive: unknown keys are
 * ignored, missing keys keep the current value ([base]), enums fall back
 * instead of throwing, and numbers are clamped to the ranges the UI can
 * produce — a hand-edited or future-version backup can never put the app
 * into a state its own sliders cannot reach. No secrets live in
 * [EuristicSettings] (account cookies stay in SecureStore), so the whole
 * object is safe to export.
 */
object SettingsBackup {

    fun toJson(s: EuristicSettings): JSONObject = JSONObject()
        .put("dynamicColor", s.dynamicColor)
        .put("darkTheme", when (s.darkTheme) { true -> "dark"; false -> "light"; null -> "system" })
        .put("dataSaver", s.dataSaver.name)
        .put("audioQuality", s.audioQuality.name)
        .put("downloadQuality", s.downloadQuality.name)
        .put("downloadWifiOnly", s.downloadWifiOnly)
        .put("cacheLimitMb", s.cacheLimitMb)
        .put("imageCacheLimitMb", s.imageCacheLimitMb)
        .put("crossfadeSeconds", s.crossfadeSeconds)
        .put("autoplayRecommendations", s.autoplayRecommendations)
        .put("playbackSpeed", s.playbackSpeed.toDouble())
        .put("reduceMotion", s.reduceMotion)
        .put("batteryPromptShown", s.batteryPromptShown)
        .put("eqEnabled", s.eqEnabled)
        .put("eqPreset", s.eqPreset)
        .put("bassBoost", s.bassBoost)
        .put("virtualizer", s.virtualizer)
        .put("languageTag", s.languageTag)
        .put("uiFontId", s.uiFontId)
        .put("lyricsFontId", s.lyricsFontId)
        .put("artworkEnhanceEnabled", s.artworkEnhanceEnabled)
        .put("japaneseLyricsEnabled", s.japaneseLyricsEnabled)
        .put("cacheWifiOnly", s.cacheWifiOnly)
        .put("loudnessMb", s.loudnessMb)
        .put("eqBandsCsv", s.eqBandsCsv)
        .put("lastTab", s.lastTab)
        .put("lyricsStyle", s.lyricsStyle)
        .put("lyricsHighlightMode", s.lyricsHighlightMode)
        .put("lyricsAlignment", s.lyricsAlignment)
        .put("lyricsDuet", s.lyricsDuet)
        .put("lyricsFontSize", s.lyricsFontSize)
        .put("lyricsSpacing", s.lyricsSpacing)
        .put("lyricsFollow", s.lyricsFollow)
        .put("lyricsDimOthers", s.lyricsDimOthers)
        .put("lyricsPauseDots", s.lyricsPauseDots)
        .put("lyricsTapSeek", s.lyricsTapSeek)
        .put("lyricsFullscreen", s.lyricsFullscreen)
        .put("lyricsOnCover", s.lyricsOnCover)
        .put("lyricsLockscreen", s.lyricsLockscreen)
        .put("lyricsOtherLanguage", s.lyricsOtherLanguage)
        .put("lyricsTranslationMode", s.lyricsTranslationMode)
        .put("lyricsTranslationLanguage", s.lyricsTranslationLanguage)
        .put("showStreak", s.showStreak)
        .put("streakAnimation", s.streakAnimation)
        .put("dynamicIsland", s.dynamicIsland)
        .put("videoEnabled", s.videoEnabled)
        .put("videoQuality", s.videoQuality.name)
        .put("shareVolume", s.shareVolume)
        .put("qualityPreset", s.qualityPreset.name)
        .put("wifiQuality", s.wifiQuality.name)
        .put("cellularQuality", s.cellularQuality.name)
        .put("betweenSongs", s.betweenSongs.name)
        .put("queuedSongAction", s.queuedSongAction.name)
        .put("shuffleOrderMode", s.shuffleOrderMode.name)
        .put("playbackPrecision", s.playbackPrecision.name)
        .put("loudnessMode", s.loudnessMode.name)
        .put("preferUsbDac", s.preferUsbDac)
        .put("appOpenAction", s.appOpenAction.name)
        .put("bluetoothAction", s.bluetoothAction.name)
        .put("queueEndAction", s.queueEndAction.name)
        .put("otherAppAudio", s.otherAppAudio.name)
        .put("appClosedAction", s.appClosedAction.name)
        .put("releaseNotifications", s.releaseNotifications)
        .put("seasonalMode", s.seasonalMode)
        .put("seasonalPreview", s.seasonalPreview)

    /** Merge [json] over [base]; never throws on malformed values. */
    fun fromJson(json: JSONObject, base: EuristicSettings): EuristicSettings {
        fun bool(key: String, fallback: Boolean): Boolean =
            if (json.has(key) && !json.isNull(key)) json.optBoolean(key, fallback) else fallback

        fun int(key: String, fallback: Int, range: IntRange): Int =
            if (json.has(key) && !json.isNull(key)) {
                json.optInt(key, fallback).coerceIn(range)
            } else {
                fallback
            }

        fun str(key: String, fallback: String, allowed: Set<String>? = null): String {
            if (!json.has(key) || json.isNull(key)) return fallback
            val value = json.optString(key, fallback)
            return if (allowed == null || value in allowed) value else fallback
        }

        return base.copy(
            dynamicColor = bool("dynamicColor", base.dynamicColor),
            darkTheme = when (str("darkTheme", "")) {
                "dark" -> true
                "light" -> false
                "system" -> null
                else -> base.darkTheme
            },
            dataSaver = runCatching {
                DataSaverMode.valueOf(str("dataSaver", base.dataSaver.name))
            }.getOrDefault(base.dataSaver),
            audioQuality = AudioQualityPref.fromStored(
                str("audioQuality", base.audioQuality.name), fallback = base.audioQuality,
            ),
            downloadQuality = AudioQualityPref.fromStored(
                str("downloadQuality", base.downloadQuality.name), fallback = base.downloadQuality,
            ),
            downloadWifiOnly = bool("downloadWifiOnly", base.downloadWifiOnly),
            cacheLimitMb = int("cacheLimitMb", base.cacheLimitMb, 64..8192),
            imageCacheLimitMb = int("imageCacheLimitMb", base.imageCacheLimitMb, 32..2048),
            crossfadeSeconds = int("crossfadeSeconds", base.crossfadeSeconds, 0..12),
            autoplayRecommendations = bool("autoplayRecommendations", base.autoplayRecommendations),
            playbackSpeed = if (json.has("playbackSpeed") && !json.isNull("playbackSpeed")) {
                json.optDouble("playbackSpeed", base.playbackSpeed.toDouble())
                    .toFloat().coerceIn(0.5f, 2f)
            } else {
                base.playbackSpeed
            },
            reduceMotion = bool("reduceMotion", base.reduceMotion),
            batteryPromptShown = bool("batteryPromptShown", base.batteryPromptShown),
            eqEnabled = bool("eqEnabled", base.eqEnabled),
            eqPreset = str("eqPreset", base.eqPreset).take(64),
            bassBoost = int("bassBoost", base.bassBoost, 0..1000),
            virtualizer = int("virtualizer", base.virtualizer, 0..1000),
            // Only the languages the app ships; anything else keeps current.
            languageTag = str(
                "languageTag", base.languageTag,
                allowed = setOf("", "system", "id", "en", "zh", "zh-CN", "in"),
            ),
            uiFontId = str("uiFontId", base.uiFontId).take(64),
            lyricsFontId = str("lyricsFontId", base.lyricsFontId).take(64),
            artworkEnhanceEnabled = bool("artworkEnhanceEnabled", base.artworkEnhanceEnabled),
            japaneseLyricsEnabled = bool("japaneseLyricsEnabled", base.japaneseLyricsEnabled),
            cacheWifiOnly = bool("cacheWifiOnly", base.cacheWifiOnly),
            loudnessMb = int("loudnessMb", base.loudnessMb, -1500..1500),
            eqBandsCsv = str("eqBandsCsv", base.eqBandsCsv).take(256),
            lastTab = str("lastTab", base.lastTab, allowed = setOf("home", "library", "you")),
            lyricsStyle = str("lyricsStyle", base.lyricsStyle).take(32),
            lyricsHighlightMode = str(
                "lyricsHighlightMode", base.lyricsHighlightMode,
                allowed = setOf("word", "line"),
            ),
            lyricsAlignment = str(
                "lyricsAlignment", base.lyricsAlignment,
                allowed = setOf("left", "center", "right"),
            ),
            lyricsDuet = bool("lyricsDuet", base.lyricsDuet),
            lyricsFontSize = int("lyricsFontSize", base.lyricsFontSize, 16..64),
            lyricsSpacing = str("lyricsSpacing", base.lyricsSpacing).take(32),
            lyricsFollow = bool("lyricsFollow", base.lyricsFollow),
            lyricsDimOthers = bool("lyricsDimOthers", base.lyricsDimOthers),
            lyricsPauseDots = bool("lyricsPauseDots", base.lyricsPauseDots),
            lyricsTapSeek = bool("lyricsTapSeek", base.lyricsTapSeek),
            lyricsFullscreen = bool("lyricsFullscreen", base.lyricsFullscreen),
            lyricsOnCover = bool("lyricsOnCover", base.lyricsOnCover),
            lyricsLockscreen = bool("lyricsLockscreen", base.lyricsLockscreen),
            lyricsOtherLanguage = bool("lyricsOtherLanguage", base.lyricsOtherLanguage),
            lyricsTranslationMode = str(
                "lyricsTranslationMode", base.lyricsTranslationMode,
                allowed = setOf("original", "translated", "both"),
            ),
            lyricsTranslationLanguage = str(
                "lyricsTranslationLanguage", base.lyricsTranslationLanguage,
            ).take(8),
            showStreak = bool("showStreak", base.showStreak),
            streakAnimation = bool("streakAnimation", base.streakAnimation),
            dynamicIsland = bool("dynamicIsland", base.dynamicIsland),
            videoEnabled = bool("videoEnabled", base.videoEnabled),
            videoQuality = enumOr(str("videoQuality", ""), base.videoQuality),
            shareVolume = bool("shareVolume", base.shareVolume),
            qualityPreset = enumOr(str("qualityPreset", ""), base.qualityPreset),
            wifiQuality = enumOr(str("wifiQuality", ""), base.wifiQuality),
            cellularQuality = enumOr(str("cellularQuality", ""), base.cellularQuality),
            betweenSongs = enumOr(str("betweenSongs", ""), base.betweenSongs),
            queuedSongAction = enumOr(str("queuedSongAction", ""), base.queuedSongAction),
            shuffleOrderMode = enumOr(str("shuffleOrderMode", ""), base.shuffleOrderMode),
            playbackPrecision = enumOr(str("playbackPrecision", ""), base.playbackPrecision),
            loudnessMode = enumOr(str("loudnessMode", ""), base.loudnessMode),
            preferUsbDac = bool("preferUsbDac", base.preferUsbDac),
            appOpenAction = enumOr(str("appOpenAction", ""), base.appOpenAction),
            bluetoothAction = enumOr(str("bluetoothAction", ""), base.bluetoothAction),
            queueEndAction = enumOr(str("queueEndAction", ""), base.queueEndAction),
            otherAppAudio = enumOr(str("otherAppAudio", ""), base.otherAppAudio),
            appClosedAction = enumOr(str("appClosedAction", ""), base.appClosedAction),
            releaseNotifications = bool("releaseNotifications", base.releaseNotifications),
            seasonalMode = str(
                "seasonalMode", base.seasonalMode,
                allowed = setOf("auto", "off"),
            ),
            seasonalPreview = str(
                "seasonalPreview", base.seasonalPreview,
                allowed = setOf(
                    "", "CHRISTMAS", "NEW_YEAR", "IMLEK", "RAMADAN",
                    "EID_FITRI", "VALENTINE", "INDEPENDENCE_ID",
                    "HALLOWEEN",
                ),
            ),
        )
    }
}
