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
import kotlinx.coroutines.flow.onEach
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

/** Quality preset card (Pemutaran referensi 2026-12-28). OTOMATIS picks
 *  by network, KUSTOM uses the per-network choices below. */
enum class QualityPreset { OTOMATIS, HEMAT, SEIMBANG, JERNIH, HI_FI, KUSTOM }

/** Per-network streaming choice. [targetBps] is a target: the nearest
 *  real YTM format wins and the badge shows its true bitrate. OTOMATIS
 *  resolves by network type/metered (see QualityPolicy). No lossless
 *  entry: YTM audio formats are AAC/Opus; FLAC only comes from local
 *  files, never relabelled. */
enum class NetworkQuality(val targetBps: Int) {
    OTOMATIS(0),
    HEMAT_DATA(50_000),
    SEDANG(70_000),
    TINGGI(160_000),
    HI_FI_256(256_000),
    HI_FI_320(320_000),
    ;
    val targetKbps: Int get() = targetBps / 1000
}

/** Output precision request. FLOAT32 enables Media3 float output; the
 *  final DAC conversion is the device's, stated honestly in the UI. */
enum class PlaybackPrecision { BIT16, FLOAT32 }

/** Loudness target; ORIGINAL = per-song level untouched. Others are
 *  LUFS targets applied from the source loudness data when present. */
enum class LoudnessMode(val targetLufs: Int?) {
    ORIGINAL(null), STANDARD(-16), QUIET(-20), NIGHT(-23),
}

enum class ShuffleOrderMode { SMART, PLAIN }
enum class QueuedSongAction { MOVE, ADD_AGAIN }
enum class BetweenSongs { INSTANT, TIGHT, BLEND }
enum class AppOpenAction { RESUME_QUEUE, WAIT }

/**
 * "Saat aplikasi dibuka": opening the app must NOT start music by
 * itself. The restored queue stays paused until the user presses play,
 * unless the user explicitly picked "Lanjutkan antrean" in Settings.
 *
 * One-time migration: the old default was RESUME_QUEUE and every
 * settings write persisted all keys, so a stored RESUME_QUEUE from
 * before this fix is indistinguishable from an explicit choice — it
 * was materialized by any incidental settings change. Until a choice
 * is recorded under the new explicit-choice flag, the stored value is
 * therefore ignored and WAIT wins; the first settings write after the
 * fix records the flag, so a RESUME_QUEUE picked from then on (or
 * restored from a backup) is honored. A pre-fix explicit RESUME_QUEUE
 * must be picked once more — the price of guaranteeing no autoplay.
 */
object AppOpenPolicy {
    val DEFAULT: AppOpenAction = AppOpenAction.WAIT

    fun resolve(stored: String?, explicitChoiceRecorded: Boolean): AppOpenAction =
        if (!explicitChoiceRecorded) {
            DEFAULT
        } else {
            enumOr(stored, DEFAULT)
        }

    /** Only an explicit RESUME_QUEUE may play on open; unknown = wait. */
    fun shouldResumeOnOpen(action: AppOpenAction?): Boolean =
        action == AppOpenAction.RESUME_QUEUE
}

enum class BluetoothAction { WAIT, PLAY }
enum class QueueEndAction { SIMILAR, STOP }
enum class OtherAppAudio { KEEP_PLAYING, PAUSE }
enum class AppClosedAction { KEEP_PLAYING, STOP }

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
    /** "" = never picked (Indonesian default); "system"/id/en/zh-CN = explicit. */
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
    /** Show real ChordPro chord markers above lyric lines when present. */
    val lyricsShowChords: Boolean = false,
    /** Per-song timing offset "songId=ms;..." (see LyricsTiming). */
    val lyricsTimingOffsetsCsv: String = "",
    /** Per-line timing corrections "songId:index=delta;...". */
    val lyricsLineCorrectionsCsv: String = "",
    val showStreak: Boolean = true,
    val streakAnimation: Boolean = true,
    val dynamicIsland: Boolean = false,
    val videoEnabled: Boolean = false,
    /** Video quality (Settings + Now Playing card); OTOMATIS = ABR. */
    val videoQuality: VideoQuality = VideoQuality.OTOMATIS,
    /** Manual pick from the real source ladder (height px); 0 = none. */
    val videoQualityHeight: Int = 0,
    val shareVolume: Boolean = false,
    // --- Pengaturan Pemutaran (referensi video 2026-12-28) ---
    val qualityPreset: QualityPreset = QualityPreset.JERNIH,
    val wifiQuality: NetworkQuality = NetworkQuality.TINGGI,
    val cellularQuality: NetworkQuality = NetworkQuality.TINGGI,
    val betweenSongs: BetweenSongs = BetweenSongs.INSTANT,
    val queuedSongAction: QueuedSongAction = QueuedSongAction.MOVE,
    val shuffleOrderMode: ShuffleOrderMode = ShuffleOrderMode.SMART,
    val playbackPrecision: PlaybackPrecision = PlaybackPrecision.BIT16,
    val loudnessMode: LoudnessMode = LoudnessMode.ORIGINAL,
    val preferUsbDac: Boolean = false,
    val appOpenAction: AppOpenAction = AppOpenPolicy.DEFAULT,
    val bluetoothAction: BluetoothAction = BluetoothAction.WAIT,
    val queueEndAction: QueueEndAction = QueueEndAction.SIMILAR,
    val otherAppAudio: OtherAppAudio = OtherAppAudio.KEEP_PLAYING,
    val appClosedAction: AppClosedAction = AppClosedAction.KEEP_PLAYING,
    /**
     * New-release notifications for followed artists. Defaults ON:
     * following an artist is the opt-in, and no periodic work exists
     * until at least one artist is followed (ReleaseSchedulePolicy).
     * Turning it off cancels the periodic check entirely.
     */
    val releaseNotifications: Boolean = true,
    /** Icon launcher terpilih: "default" | "e01".."e08" (util/AppIcon). */
    val appIconId: String = "default",
    /** Tema musiman: "auto" mengikuti tanggal, "off" mati. */
    val seasonalMode: String = "auto",
    /** Pratinjau manual tema musiman: "" atau nama SeasonalTheme. */
    val seasonalPreview: String = "",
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

internal inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T =
    enumValues<T>().firstOrNull { it.name == name } ?: fallback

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
        val lyricsShowChords = booleanPreferencesKey("lyrics_show_chords")
        val lyricsTimingOffsetsCsv = stringPreferencesKey("lyrics_timing_offsets")
        val lyricsLineCorrectionsCsv = stringPreferencesKey("lyrics_line_corrections")
        val showStreak = booleanPreferencesKey("show_streak")
        val streakAnimation = booleanPreferencesKey("streak_animation")
        val dynamicIsland = booleanPreferencesKey("dynamic_island")
        // Set on the first settings write after the island-default-off
        // fix; before that a stored dynamic_island=true is the old
        // materialized default, not an explicit user choice.
        val dynamicIslandExplicit = booleanPreferencesKey("dynamic_island_explicit_v1")
        val videoEnabled = booleanPreferencesKey("video_enabled")
        val videoQuality = stringPreferencesKey("video_quality")
        val videoQualityHeight = intPreferencesKey("video_quality_height")
        val shareVolume = booleanPreferencesKey("share_volume")
        val uiParityV11 = booleanPreferencesKey("ui_parity_v11")
        val qualityPreset = stringPreferencesKey("quality_preset")
        val wifiQuality = stringPreferencesKey("wifi_quality")
        val cellularQuality = stringPreferencesKey("cellular_quality")
        val betweenSongs = stringPreferencesKey("between_songs")
        val queuedSongAction = stringPreferencesKey("queued_song_action")
        val shuffleOrderMode = stringPreferencesKey("shuffle_order_mode")
        val playbackPrecision = stringPreferencesKey("playback_precision")
        val loudnessMode = stringPreferencesKey("loudness_mode")
        val preferUsbDac = booleanPreferencesKey("prefer_usb_dac")
        val appOpenAction = stringPreferencesKey("app_open_action")
        // Set on the first settings write after the no-autoplay fix;
        // before that a stored app_open_action cannot be trusted as an
        // explicit choice (see AppOpenPolicy).
        val appOpenExplicit = booleanPreferencesKey("app_open_explicit_v1")
        val bluetoothAction = stringPreferencesKey("bluetooth_action")
        val queueEndAction = stringPreferencesKey("queue_end_action")
        val otherAppAudio = stringPreferencesKey("other_app_audio")
        val appClosedAction = stringPreferencesKey("app_closed_action")
        val releaseNotifications = booleanPreferencesKey("release_notifications")
        val appIconId = stringPreferencesKey("app_icon_id")
        val seasonalMode = stringPreferencesKey("seasonal_mode")
        val seasonalPreview = stringPreferencesKey("seasonal_preview")
    }

    val settings: Flow<EuristicSettings> = context.dataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { p -> p.toSettings() }
        .onEach {
            cachedSettings = it
            mirrorPlaybackFloat32(context, it.playbackPrecision)
        }

    companion object {
        /** Last settings any collector saw. PlaybackService reads this
         *  instead of runBlocking DataStore on the main thread at
         *  service start (Gemini audit 2027-01-01). */
        @Volatile
        var cachedSettings: EuristicSettings? = null

        // Synchronous mirror of the one setting PlaybackService must
        // know before building its renderers (float output is a
        // construction-time flag). Cold service start (Android Auto /
        // media resumption, no UI collector yet in this process) used
        // to runBlocking DataStore up to 150 ms on the main thread;
        // this tiny prefs file is the same pattern as the locale /
        // splash mirrors. Written on every settings emission and
        // update, deduped per process so collectors do not churn it.
        private const val MIRROR_PREFS = "euristic_settings_mirror"
        private const val KEY_PLAYBACK_FLOAT32 = "playback_float32"

        @Volatile
        private var lastMirroredFloat32: Boolean? = null

        internal fun mirrorPlaybackFloat32(
            context: Context,
            precision: PlaybackPrecision,
        ) {
            val float32 = precision == PlaybackPrecision.FLOAT32
            if (lastMirroredFloat32 == float32) return
            val _ = runCatching {
                context.applicationContext
                    .getSharedPreferences(MIRROR_PREFS, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_PLAYBACK_FLOAT32, float32).apply()
                // Only dedupe after a successful write, so a failed
                // mirror retries on the next emission.
                lastMirroredFloat32 = float32
            }
        }

        /** Float-output choice readable synchronously at cold service
         *  start: in-process cache wins, then the prefs mirror, then
         *  the BIT16 default (mirror absent = never picked / pre-mirror
         *  install whose settings have not been collected yet). */
        fun cachedPlaybackFloat32(context: Context): Boolean =
            cachedSettings?.let {
                it.playbackPrecision == PlaybackPrecision.FLOAT32
            } ?: runCatching {
                context.applicationContext
                    .getSharedPreferences(MIRROR_PREFS, Context.MODE_PRIVATE)
                    .getBoolean(KEY_PLAYBACK_FLOAT32, false)
            }.getOrDefault(false)
    }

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
        lyricsShowChords = this[Keys.lyricsShowChords] ?: false,
        lyricsTimingOffsetsCsv = this[Keys.lyricsTimingOffsetsCsv] ?: "",
        lyricsLineCorrectionsCsv = this[Keys.lyricsLineCorrectionsCsv] ?: "",
        showStreak = this[Keys.showStreak] ?: true,
        streakAnimation = this[Keys.streakAnimation] ?: true,
        dynamicIsland = if (this[Keys.dynamicIslandExplicit] == true) {
            this[Keys.dynamicIsland] ?: false
        } else {
            false
        },
        videoEnabled = this[Keys.videoEnabled] ?: false,
        videoQuality = enumOr(this[Keys.videoQuality], VideoQuality.OTOMATIS),
        videoQualityHeight = this[Keys.videoQualityHeight] ?: 0,
        shareVolume = this[Keys.shareVolume] ?: false,
        qualityPreset = enumOr(this[Keys.qualityPreset], QualityPreset.JERNIH),
        wifiQuality = enumOr(this[Keys.wifiQuality], NetworkQuality.TINGGI),
        cellularQuality = enumOr(this[Keys.cellularQuality], NetworkQuality.TINGGI),
        betweenSongs = enumOr(
            this[Keys.betweenSongs],
            if ((this[Keys.crossfadeSeconds] ?: 0) > 0) BetweenSongs.BLEND
            else BetweenSongs.INSTANT,
        ),
        queuedSongAction = enumOr(this[Keys.queuedSongAction], QueuedSongAction.MOVE),
        shuffleOrderMode = enumOr(this[Keys.shuffleOrderMode], ShuffleOrderMode.SMART),
        playbackPrecision = enumOr(this[Keys.playbackPrecision], PlaybackPrecision.BIT16),
        loudnessMode = enumOr(this[Keys.loudnessMode], LoudnessMode.ORIGINAL),
        preferUsbDac = this[Keys.preferUsbDac] ?: false,
        appOpenAction = AppOpenPolicy.resolve(
            stored = this[Keys.appOpenAction],
            explicitChoiceRecorded = this[Keys.appOpenExplicit] == true,
        ),
        bluetoothAction = enumOr(this[Keys.bluetoothAction], BluetoothAction.WAIT),
        queueEndAction = enumOr(
            this[Keys.queueEndAction],
            if (this[Keys.autoplayRecommendations] ?: true) QueueEndAction.SIMILAR
            else QueueEndAction.STOP,
        ),
        otherAppAudio = enumOr(this[Keys.otherAppAudio], OtherAppAudio.KEEP_PLAYING),
        appClosedAction = enumOr(this[Keys.appClosedAction], AppClosedAction.KEEP_PLAYING),
        releaseNotifications = this[Keys.releaseNotifications] ?: true,
        appIconId = this[Keys.appIconId] ?: "default",
        seasonalMode = this[Keys.seasonalMode]
            ?.takeIf { it == "auto" || it == "off" } ?: "auto",
        seasonalPreview = this[Keys.seasonalPreview] ?: "",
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
            val raw = transform(latest)
            // autoplayRecommendations (legacy) and queueEndAction are two
            // views of one choice: whichever the caller changed wins.
            val next = when {
                raw.autoplayRecommendations != latest.autoplayRecommendations &&
                    raw.queueEndAction == latest.queueEndAction -> raw.copy(
                    queueEndAction = if (raw.autoplayRecommendations) {
                        QueueEndAction.SIMILAR
                    } else {
                        QueueEndAction.STOP
                    },
                )
                raw.queueEndAction != latest.queueEndAction -> raw.copy(
                    autoplayRecommendations =
                        raw.queueEndAction == QueueEndAction.SIMILAR,
                )
                else -> raw
            }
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
                p[Keys.lyricsShowChords] = next.lyricsShowChords
                p[Keys.lyricsTimingOffsetsCsv] = next.lyricsTimingOffsetsCsv
                p[Keys.lyricsLineCorrectionsCsv] = next.lyricsLineCorrectionsCsv
                p[Keys.showStreak] = next.showStreak
                p[Keys.streakAnimation] = next.streakAnimation
                p[Keys.dynamicIsland] = next.dynamicIsland
                p[Keys.dynamicIslandExplicit] = true
                p[Keys.videoEnabled] = next.videoEnabled
                p[Keys.videoQuality] = next.videoQuality.name
                p[Keys.videoQualityHeight] = next.videoQualityHeight
                p[Keys.shareVolume] = next.shareVolume
                p[Keys.qualityPreset] = next.qualityPreset.name
                p[Keys.wifiQuality] = next.wifiQuality.name
                p[Keys.cellularQuality] = next.cellularQuality.name
                p[Keys.betweenSongs] = next.betweenSongs.name
                p[Keys.queuedSongAction] = next.queuedSongAction.name
                p[Keys.shuffleOrderMode] = next.shuffleOrderMode.name
                p[Keys.playbackPrecision] = next.playbackPrecision.name
                p[Keys.loudnessMode] = next.loudnessMode.name
                p[Keys.preferUsbDac] = next.preferUsbDac
                p[Keys.appOpenAction] = next.appOpenAction.name
                // From now on the stored value is a real choice: reads
                // before this write resolved to WAIT, so RESUME_QUEUE
                // here can only come from the Settings picker or a
                // backup restore (see AppOpenPolicy).
                p[Keys.appOpenExplicit] = true
                p[Keys.bluetoothAction] = next.bluetoothAction.name
                p[Keys.queueEndAction] = next.queueEndAction.name
                // Keep the legacy autoplay flag in sync with queue-end.
                p[Keys.autoplayRecommendations] =
                    next.queueEndAction == QueueEndAction.SIMILAR
                p[Keys.otherAppAudio] = next.otherAppAudio.name
                p[Keys.appClosedAction] = next.appClosedAction.name
                p[Keys.releaseNotifications] = next.releaseNotifications
                p[Keys.appIconId] = next.appIconId
                p[Keys.seasonalMode] = next.seasonalMode
                p[Keys.seasonalPreview] = next.seasonalPreview
            }
            context.settingsProtoStore.updateData { next.toProto() }
            // Keep the cold-start mirror in step even when no
            // collector is active to emit the new value.
            mirrorPlaybackFloat32(context, next.playbackPrecision)
        }
    }

    suspend fun update(transform: (EuristicSettings) -> EuristicSettings) {
        update(transform, EuristicSettings())
    }

    // Language application lives in util/AppLocale (no explicit choice
    // = Indonesian default; "system" = explicit follow-system; stale
    // stored/per-app English overwritten). Blank languageTag here only
    // means "never picked", it is not a language.
}
