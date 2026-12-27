package com.app.euristic.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Audit #6: backup carries settings, restore merges defensively. */
class SettingsBackupTest {

    @Test
    fun `round trip preserves every field`() {
        val original = EuristicSettings(
            dynamicColor = true,
            darkTheme = false,
            dataSaver = DataSaverMode.ON,
            audioQuality = AudioQualityPref.HEMAT,
            downloadQuality = AudioQualityPref.SEIMBANG,
            downloadWifiOnly = false,
            cacheLimitMb = 512,
            imageCacheLimitMb = 128,
            crossfadeSeconds = 4,
            autoplayRecommendations = false,
            playbackSpeed = 1.25f,
            reduceMotion = true,
            batteryPromptShown = true,
            eqEnabled = true,
            eqPreset = "Rock",
            bassBoost = 300,
            virtualizer = 200,
            languageTag = "zh",
            uiFontId = "inter",
            lyricsFontId = "noto",
            artworkEnhanceEnabled = true,
            japaneseLyricsEnabled = true,
            cacheWifiOnly = true,
            loudnessMb = -500,
            eqBandsCsv = "100,-100,0",
            lastTab = "library",
            lyricsStyle = "chat",
            lyricsHighlightMode = "line",
            lyricsAlignment = "center",
            lyricsDuet = true,
            lyricsFontSize = 40,
            lyricsSpacing = "loose",
            lyricsFollow = false,
            lyricsDimOthers = false,
            lyricsPauseDots = false,
            lyricsTapSeek = false,
            lyricsFullscreen = true,
            lyricsOnCover = false,
            lyricsLockscreen = true,
            lyricsOtherLanguage = true,
            lyricsTranslationMode = "translated",
            lyricsTranslationLanguage = "en",
            showStreak = false,
            streakAnimation = false,
            dynamicIsland = false,
            videoEnabled = true,
            shareVolume = true,
        )
        val restored = SettingsBackup.fromJson(
            SettingsBackup.toJson(original), EuristicSettings(),
        )
        assertEquals(original, restored)
    }

    @Test
    fun `dark theme system round trips as null`() {
        val original = EuristicSettings(darkTheme = null)
        val restored = SettingsBackup.fromJson(
            SettingsBackup.toJson(original), EuristicSettings(darkTheme = true),
        )
        assertNull(restored.darkTheme)
    }

    @Test
    fun `missing keys keep current values`() {
        val base = EuristicSettings(cacheLimitMb = 777, languageTag = "en")
        val restored = SettingsBackup.fromJson(
            JSONObject().put("reduceMotion", true), base,
        )
        assertTrue(restored.reduceMotion)
        assertEquals(777, restored.cacheLimitMb)
        assertEquals("en", restored.languageTag)
    }

    @Test
    fun `invalid values fall back or clamp instead of throwing`() {
        val base = EuristicSettings()
        val restored = SettingsBackup.fromJson(
            JSONObject()
                .put("dataSaver", "NOPE")
                .put("audioQuality", "NOPE")
                .put("languageTag", "fr")
                .put("lastTab", "settings")
                .put("lyricsHighlightMode", "syllable")
                .put("cacheLimitMb", 999_999)
                .put("imageCacheLimitMb", 1)
                .put("crossfadeSeconds", 99)
                .put("playbackSpeed", 9.0)
                .put("lyricsFontSize", 500)
                .put("unknownFutureKey", "ignored"),
            base,
        )
        assertEquals(base.dataSaver, restored.dataSaver)
        assertEquals(base.audioQuality, restored.audioQuality)
        assertEquals(base.languageTag, restored.languageTag)
        assertEquals(base.lastTab, restored.lastTab)
        assertEquals(base.lyricsHighlightMode, restored.lyricsHighlightMode)
        assertEquals(8192, restored.cacheLimitMb)
        assertEquals(32, restored.imageCacheLimitMb)
        assertEquals(12, restored.crossfadeSeconds)
        assertEquals(2f, restored.playbackSpeed, 0.001f)
        assertEquals(64, restored.lyricsFontSize)
        assertFalse(restored.reduceMotion)
    }

    @Test
    fun `legacy quality names migrate on restore`() {
        val restored = SettingsBackup.fromJson(
            JSONObject().put("audioQuality", "LOW").put("downloadQuality", "HIGH"),
            EuristicSettings(),
        )
        assertEquals(AudioQualityPref.HEMAT, restored.audioQuality)
        assertEquals(AudioQualityPref.HI_FI, restored.downloadQuality)
    }
}
