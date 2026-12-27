package com.app.euristic.data

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import androidx.datastore.dataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.app.euristic.data.proto.SettingsProto
import com.google.protobuf.InvalidProtocolBufferException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

private val Context.dataStore by preferencesDataStore(name = "euristic_settings")

/** Proto DataStore mirror of the settings (structured snapshot/backup). */
private val Context.settingsProtoStore: DataStore<SettingsProto> by dataStore(
    fileName = "euristic_settings.pb",
    serializer = SettingsProtoSerializer,
)

object SettingsProtoSerializer : Serializer<SettingsProto> {
    override val defaultValue: SettingsProto = SettingsProto.getDefaultInstance()

    override suspend fun readFrom(input: InputStream): SettingsProto = try {
        SettingsProto.parseFrom(input)
    } catch (e: InvalidProtocolBufferException) {
        throw CorruptionException("Cannot read settings proto", e)
    }

    override suspend fun writeTo(t: SettingsProto, output: OutputStream) {
        t.writeTo(output)
    }
}

enum class DataSaverMode { AUTO, ON, OFF }

/**
 * Audio bitrate tier: a *target*, not a cap. Format picking chooses the
 * available stream nearest to [targetBps] (see StreamQuality.pickIndex),
 * so the badge always shows the real format bitrate, which may differ.
 * Streaming and downloads each persist their own tier.
 */
enum class AudioQualityPref(val targetBps: Int) {
    HEMAT(64_000),
    SEIMBANG(128_000),
    JERNIH(160_000),
    HI_FI(256_000),
    ;

    val targetKbps: Int get() = targetBps / 1000

    /** Decimal MB per hour at the target bitrate (kbps * 3600 / 8 / 1000). */
    val mbPerHour: Double get() = targetKbps * 0.45

    companion object {
        /**
         * Parse a stored tier, migrating the pre-tier values: LOW/MEDIUM/
         * HIGH were caps of 64/128/320 kbps and AUTO was unlimited, so
         * AUTO/HIGH land on HI_FI (nearest to what those users actually
         * heard). Absent/unknown values get [fallback].
         */
        fun fromStored(name: String?, fallback: AudioQualityPref = JERNIH): AudioQualityPref =
            when (name) {
                "LOW" -> HEMAT
                "MEDIUM" -> SEIMBANG
                "HIGH", "AUTO" -> HI_FI
                else -> entries.firstOrNull { it.name == name } ?: fallback
            }
    }
}

/** Effective streaming bitrate request: nearest to [targetBps], never
 *  above [capBps] when a data-saver cap applies (0 = no cap). */
data class StreamBitrateRequest(val targetBps: Int, val capBps: Int = 0)

data class EuristicSettings(
    val dynamicColor: Boolean = false,
    val darkTheme: Boolean? = true,
    val dataSaver: DataSaverMode = DataSaverMode.AUTO,
    val audioQuality: AudioQualityPref = AudioQualityPref.JERNIH,
    val downloadQuality: AudioQualityPref = AudioQualityPref.HI_FI,
    val downloadWifiOnly: Boolean = true,
    val cacheLimitMb: Int = 1024,
    val imageCacheLimitMb: Int = 256,
    val crossfadeSeconds: Int = 0,
    /** Queue exhausted -> keep playing similar songs (radio of last song). */
    val autoplayRecommendations: Boolean = true,
    val playbackSpeed: Float = 1f,
    val reduceMotion: Boolean = false,
    val batteryPromptShown: Boolean = false,
    val eqEnabled: Boolean = false,
    val eqPreset: String = "Flat",
    val bassBoost: Int = 0,
    val virtualizer: Int = 0,
    val languageTag: String = "",
    val uiFontId: String = "plus-jakarta-sans",
    val lyricsFontId: String = "plus-jakarta-sans",
    val artworkEnhanceEnabled: Boolean = false,
    val japaneseLyricsEnabled: Boolean = false,
    val cacheWifiOnly: Boolean = false,
    val loudnessMb: Int = 0,
    val eqBandsCsv: String = "",
    val lastTab: String = "home",
    val lyricsStyle: String = "line",
    val lyricsHighlightMode: String = "word",
    val lyricsAlignment: String = "left",
    val lyricsDuet: Boolean = false,
    val lyricsFontSize: Int = 32,
    val lyricsSpacing: String = "normal",
    val lyricsFollow: Boolean = true,
    val lyricsDimOthers: Boolean = true,
    val lyricsPauseDots: Boolean = true,
    val lyricsTapSeek: Boolean = true,
    val lyricsFullscreen: Boolean = false,
    val lyricsOnCover: Boolean = true,
    val lyricsLockscreen: Boolean = false,
    val lyricsOtherLanguage: Boolean = false,
    /** Translation display: original | translated | both (default both). */
    val lyricsTranslationMode: String = "both",
    /** Translation target language; Indonesian by default. */
    val lyricsTranslationLanguage: String = "id",
    val showStreak: Boolean = true,
    val streakAnimation: Boolean = true,
    val dynamicIsland: Boolean = true,
    val videoEnabled: Boolean = false,
    val shareVolume: Boolean = false,
) {
    /** EQ band gains (millibels) parsed from [eqBandsCsv]; empty = flat. */
    val eqBandsMb: List<Int>
        get() = eqBandsCsv.split(',').mapNotNull { it.trim().toIntOrNull() }

    fun toProto(): SettingsProto = SettingsProto.newBuilder()
        .setDynamicColor(dynamicColor)
        .setDarkTheme(when (darkTheme) { true -> "dark"; false -> "light"; null -> "system" })
        .setDataSaver(dataSaver.name)
        .setAudioQuality(audioQuality.name)
        .setDownloadAudioQuality(downloadQuality.name)
        .setDownloadWifiOnly(downloadWifiOnly)
        .setCacheLimitMb(cacheLimitMb)
        .setImageCacheLimitMb(imageCacheLimitMb)
        .setCrossfadeSeconds(crossfadeSeconds)
        .setAutoplayRecommendations(autoplayRecommendations)
        .setPlaybackSpeed(playbackSpeed)
        .setReduceMotion(reduceMotion)
        .setBatteryPromptShown(batteryPromptShown)
        .setEqEnabled(eqEnabled)
        .setEqPreset(eqPreset)
        .setBassBoost(bassBoost)
        .setVirtualizer(virtualizer)
        .setLanguageTag(languageTag)
        .setUiFontId(uiFontId)
        .setLyricsFontId(lyricsFontId)
        .setArtworkEnhanceEnabled(artworkEnhanceEnabled)
        .setJapaneseLyricsEnabled(japaneseLyricsEnabled)
        .setCacheWifiOnly(cacheWifiOnly)
        .setLoudnessMb(loudnessMb)
        .setEqBandsCsv(eqBandsCsv)
        .setLastTab(lastTab)
        .setLyricsStyle(lyricsStyle)
        .setLyricsHighlightMode(lyricsHighlightMode)
        .setLyricsAlignment(lyricsAlignment)
        .setLyricsDuet(lyricsDuet)
        .setLyricsFontSize(lyricsFontSize)
        .setLyricsSpacing(lyricsSpacing)
        .setLyricsFollow(lyricsFollow)
        .setLyricsDimOthers(lyricsDimOthers)
        .setLyricsPauseDots(lyricsPauseDots)
        .setLyricsTapSeek(lyricsTapSeek)
        .setLyricsFullscreen(lyricsFullscreen)
        .setLyricsOnCover(lyricsOnCover)
        .setLyricsLockscreen(lyricsLockscreen)
        .setLyricsOtherLanguage(lyricsOtherLanguage)
        .setLyricsTranslationMode(lyricsTranslationMode)
        .setLyricsTranslationLanguage(lyricsTranslationLanguage)
        .setShowStreak(showStreak)
        .setStreakAnimation(streakAnimation)
        .setDynamicIsland(dynamicIsland)
        .setVideoEnabled(videoEnabled)
        .setShareVolume(shareVolume)
        .build()
}

class SettingsStore(private val context: Context) {
    private val mutex = Mutex()

    private object Keys {
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val darkTheme = stringPreferencesKey("dark_theme")
        val dataSaver = stringPreferencesKey("data_saver")
        val audioQuality = stringPreferencesKey("audio_quality")
        val downloadAudioQuality = stringPreferencesKey("download_audio_quality")
        val downloadWifiOnly = booleanPreferencesKey("download_wifi_only")
        val cacheLimitMb = intPreferencesKey("cache_limit_mb")
        val imageCacheLimitMb = intPreferencesKey("image_cache_limit_mb")
        val crossfadeSeconds = intPreferencesKey("crossfade_seconds")
        val autoplayRecommendations = booleanPreferencesKey("autoplay_recommendations")
        val playbackSpeed = stringPreferencesKey("playback_speed")
        val reduceMotion = booleanPreferencesKey("reduce_motion")
        val batteryPromptShown = booleanPreferencesKey("battery_prompt_shown")
        val eqEnabled = booleanPreferencesKey("eq_enabled")
        val eqPreset = stringPreferencesKey("eq_preset")
        val bassBoost = intPreferencesKey("bass_boost")
        val virtualizer = intPreferencesKey("virtualizer")
        val languageTag = stringPreferencesKey("language_tag")
        val uiFontId = stringPreferencesKey("ui_font_id")
        val lyricsFontId = stringPreferencesKey("lyrics_font_id")
        val artworkEnhanceEnabled = booleanPreferencesKey("artwork_enhance_enabled")
        val japaneseLyricsEnabled = booleanPreferencesKey("japanese_lyrics_enabled")
        val cacheWifiOnly = booleanPreferencesKey("cache_wifi_only")
        val loudnessMb = intPreferencesKey("loudness_mb")
        val eqBandsCsv = stringPreferencesKey("eq_bands_csv")
        val lastTab = stringPreferencesKey("last_tab")
        val lyricsStyle = stringPreferencesKey("lyrics_style")
        val lyricsHighlightMode = stringPreferencesKey("lyrics_highlight_mode")
        val lyricsAlignment = stringPreferencesKey("lyrics_alignment")
        val lyricsDuet = booleanPreferencesKey("lyrics_duet")
        val lyricsFontSize = intPreferencesKey("lyrics_font_size")
        val lyricsSpacing = stringPreferencesKey("lyrics_spacing")
        val lyricsFollow = booleanPreferencesKey("lyrics_follow")
        val lyricsDimOthers = booleanPreferencesKey("lyrics_dim_others")
        val lyricsPauseDots = booleanPreferencesKey("lyrics_pause_dots")
        val lyricsTapSeek = booleanPreferencesKey("lyrics_tap_seek")
        val lyricsFullscreen = booleanPreferencesKey("lyrics_fullscreen")
        val lyricsOnCover = booleanPreferencesKey("lyrics_on_cover")
        val lyricsLockscreen = booleanPreferencesKey("lyrics_lockscreen")
        val lyricsOtherLanguage = booleanPreferencesKey("lyrics_other_language")
        val lyricsTranslationMode = stringPreferencesKey("lyrics_translation_mode")
        val lyricsTranslationLanguage = stringPreferencesKey("lyrics_translation_language")
        val showStreak = booleanPreferencesKey("show_streak")
        val streakAnimation = booleanPreferencesKey("streak_animation")
        val dynamicIsland = booleanPreferencesKey("dynamic_island")
        val videoEnabled = booleanPreferencesKey("video_enabled")
        val shareVolume = booleanPreferencesKey("share_volume")
        val uiParityV11 = booleanPreferencesKey("ui_parity_v11")
    }

    val settings: Flow<EuristicSettings> = context.dataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { p -> p.toSettings() }

    /** Structured proto snapshot, rewritten on every [update]. */
    val settingsProto: Flow<SettingsProto> = context.settingsProtoStore.data
        .catch { e ->
            if (e is IOException) emit(SettingsProto.getDefaultInstance()) else throw e
        }

    private fun Preferences.toSettings(): EuristicSettings {
        val streamingQuality = AudioQualityPref.fromStored(this[Keys.audioQuality])
        return EuristicSettings(
        // v1.1.0 UI parity migration: the reference look is dark maroon
        // with no dynamic color. Existing v1.0.0 installs get it once;
        // afterwards the user's own theme choices are respected.
        dynamicColor = if (this[Keys.uiParityV11] == true) this[Keys.dynamicColor] ?: false else false,
        darkTheme = if (this[Keys.uiParityV11] == true) {
            when (this[Keys.darkTheme]) { "dark" -> true; "light" -> false; else -> null }
        } else true,
        dataSaver = runCatching { DataSaverMode.valueOf(this[Keys.dataSaver] ?: "AUTO") }.getOrDefault(DataSaverMode.AUTO),
        audioQuality = streamingQuality,
        // Downloads were tied to the streaming tier before they got their
        // own setting: inherit it once, then persist separately.
        downloadQuality = AudioQualityPref.fromStored(
            this[Keys.downloadAudioQuality], fallback = streamingQuality,
        ),
        downloadWifiOnly = this[Keys.downloadWifiOnly] ?: true,
        cacheLimitMb = this[Keys.cacheLimitMb] ?: 1024,
        imageCacheLimitMb = this[Keys.imageCacheLimitMb] ?: 256,
        crossfadeSeconds = this[Keys.crossfadeSeconds] ?: 0,
        autoplayRecommendations = this[Keys.autoplayRecommendations] ?: true,
        playbackSpeed = this[Keys.playbackSpeed]?.toFloatOrNull() ?: 1f,
        reduceMotion = this[Keys.reduceMotion] ?: false,
        batteryPromptShown = this[Keys.batteryPromptShown] ?: false,
        eqEnabled = this[Keys.eqEnabled] ?: false,
        eqPreset = this[Keys.eqPreset] ?: "Flat",
        bassBoost = this[Keys.bassBoost] ?: 0,
        virtualizer = this[Keys.virtualizer] ?: 0,
        languageTag = this[Keys.languageTag] ?: "",
        uiFontId = this[Keys.uiFontId] ?: "plus-jakarta-sans",
        lyricsFontId = this[Keys.lyricsFontId] ?: "plus-jakarta-sans",
        artworkEnhanceEnabled = this[Keys.artworkEnhanceEnabled] ?: false,
        japaneseLyricsEnabled = this[Keys.japaneseLyricsEnabled] ?: false,
        cacheWifiOnly = this[Keys.cacheWifiOnly] ?: false,
        loudnessMb = this[Keys.loudnessMb] ?: 0,
        eqBandsCsv = this[Keys.eqBandsCsv] ?: "",
        lastTab = this[Keys.lastTab] ?: "home",
        lyricsStyle = this[Keys.lyricsStyle] ?: "line",
        lyricsHighlightMode = this[Keys.lyricsHighlightMode] ?: "word",
        lyricsAlignment = this[Keys.lyricsAlignment] ?: "left",
        lyricsDuet = this[Keys.lyricsDuet] ?: false,
        lyricsFontSize = this[Keys.lyricsFontSize] ?: 32,
        lyricsSpacing = this[Keys.lyricsSpacing] ?: "normal",
        lyricsFollow = this[Keys.lyricsFollow] ?: true,
        lyricsDimOthers = this[Keys.lyricsDimOthers] ?: true,
        lyricsPauseDots = this[Keys.lyricsPauseDots] ?: true,
        lyricsTapSeek = this[Keys.lyricsTapSeek] ?: true,
        lyricsFullscreen = this[Keys.lyricsFullscreen] ?: false,
        lyricsOnCover = this[Keys.lyricsOnCover] ?: true,
        lyricsLockscreen = this[Keys.lyricsLockscreen] ?: false,
        lyricsOtherLanguage = this[Keys.lyricsOtherLanguage] ?: false,
        lyricsTranslationMode = this[Keys.lyricsTranslationMode] ?: "both",
        lyricsTranslationLanguage = this[Keys.lyricsTranslationLanguage] ?: "id",
        showStreak = this[Keys.showStreak] ?: true,
        streakAnimation = this[Keys.streakAnimation] ?: true,
        dynamicIsland = this[Keys.dynamicIsland] ?: true,
        videoEnabled = this[Keys.videoEnabled] ?: false,
        shareVolume = this[Keys.shareVolume] ?: false,
        )
    }

    /**
     * Apply [transform] to the latest stored settings. Serialized with a
     * mutex and re-read from DataStore so concurrent updates cannot clobber
     * each other; [current] is accepted for API compatibility but the stored
     * value wins.
     */
    @Suppress("UNUSED_PARAMETER")
    suspend fun update(transform: (EuristicSettings) -> EuristicSettings, current: EuristicSettings) {
        mutex.withLock {
            val latest = settings.first()
            val next = transform(latest)
            context.dataStore.edit { p ->
                p[Keys.uiParityV11] = true
                p[Keys.dynamicColor] = next.dynamicColor
                p[Keys.darkTheme] = when (next.darkTheme) { true -> "dark"; false -> "light"; null -> "system" }
                p[Keys.dataSaver] = next.dataSaver.name
                p[Keys.audioQuality] = next.audioQuality.name
                p[Keys.downloadAudioQuality] = next.downloadQuality.name
                p[Keys.downloadWifiOnly] = next.downloadWifiOnly
                p[Keys.cacheLimitMb] = next.cacheLimitMb
                p[Keys.imageCacheLimitMb] = next.imageCacheLimitMb
                p[Keys.crossfadeSeconds] = next.crossfadeSeconds
                p[Keys.autoplayRecommendations] = next.autoplayRecommendations
                p[Keys.playbackSpeed] = next.playbackSpeed.toString()
                p[Keys.reduceMotion] = next.reduceMotion
                p[Keys.batteryPromptShown] = next.batteryPromptShown
                p[Keys.eqEnabled] = next.eqEnabled
                p[Keys.eqPreset] = next.eqPreset
                p[Keys.bassBoost] = next.bassBoost
                p[Keys.virtualizer] = next.virtualizer
                p[Keys.languageTag] = next.languageTag
                p[Keys.uiFontId] = next.uiFontId
                p[Keys.lyricsFontId] = next.lyricsFontId
                p[Keys.artworkEnhanceEnabled] = next.artworkEnhanceEnabled
                p[Keys.japaneseLyricsEnabled] = next.japaneseLyricsEnabled
                p[Keys.cacheWifiOnly] = next.cacheWifiOnly
                p[Keys.loudnessMb] = next.loudnessMb
                p[Keys.eqBandsCsv] = next.eqBandsCsv
                p[Keys.lastTab] = next.lastTab
                p[Keys.lyricsStyle] = next.lyricsStyle
                p[Keys.lyricsHighlightMode] = next.lyricsHighlightMode
                p[Keys.lyricsAlignment] = next.lyricsAlignment
                p[Keys.lyricsDuet] = next.lyricsDuet
                p[Keys.lyricsFontSize] = next.lyricsFontSize
                p[Keys.lyricsSpacing] = next.lyricsSpacing
                p[Keys.lyricsFollow] = next.lyricsFollow
                p[Keys.lyricsDimOthers] = next.lyricsDimOthers
                p[Keys.lyricsPauseDots] = next.lyricsPauseDots
                p[Keys.lyricsTapSeek] = next.lyricsTapSeek
                p[Keys.lyricsFullscreen] = next.lyricsFullscreen
                p[Keys.lyricsOnCover] = next.lyricsOnCover
                p[Keys.lyricsLockscreen] = next.lyricsLockscreen
                p[Keys.lyricsOtherLanguage] = next.lyricsOtherLanguage
                p[Keys.lyricsTranslationMode] = next.lyricsTranslationMode
                p[Keys.lyricsTranslationLanguage] = next.lyricsTranslationLanguage
                p[Keys.showStreak] = next.showStreak
                p[Keys.streakAnimation] = next.streakAnimation
                p[Keys.dynamicIsland] = next.dynamicIsland
                p[Keys.videoEnabled] = next.videoEnabled
                p[Keys.shareVolume] = next.shareVolume
            }
            context.settingsProtoStore.updateData { next.toProto() }
        }
    }

    suspend fun update(transform: (EuristicSettings) -> EuristicSettings) {
        update(transform, EuristicSettings())
    }

    // Language application lives in util/AppLocale (blank = follow the
    // true system language, stale per-app locale overwritten). The old
    // applyAppLanguage here set an empty locale list for blank, which
    // left a stale English per-app locale in charge (verdict 18:22).
}
