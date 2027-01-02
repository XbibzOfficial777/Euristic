package com.app.euristic.ui

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.app.euristic.data.EuristicSettings
import com.app.euristic.util.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.chrono.HijrahDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Tema musiman: dekorasi overlay ringan mengikuti tanggal.
 *
 * Jendela (inklusif):
 * - [CHRISTMAS] 18-26 Des
 * - [NEW_YEAR] 27 Des - 6 Jan (setelah 26 Des mengalahkan Natal)
 * - [IMLEK] H-3..H+7 dari Tahun Baru Imlek (lihat tabel di bawah)
 * - [RAMADAN] 1-29/30 Ramadan (Hijriah)
 * - [EID_FITRI] 1-3 Syawal (mengalahkan Ramadan)
 * - [VALENTINE] 12-14 Feb
 * - [INDEPENDENCE_ID] 10-17 Agu, hanya negara ID
 * - [HALLOWEEN] 28-31 Okt
 *
 * Prioritas saat jendela tumpang tindih (mis. Imlek di dalam Ramadan,
 * Ramadan yang bergeser ke Des/Okt/Agu): festival berjendela pendek
 * menyela yang panjang — EID_FITRI > NEW_YEAR > IMLEK > VALENTINE >
 * CHRISTMAS > HALLOWEEN > INDEPENDENCE_ID > RAMADAN. Ramadan sebulan
 * penuh jadi paling rendah: ia tampil lagi begitu festival pendek
 * selesai.
 */
enum class SeasonalTheme {
    NONE, CHRISTMAS, NEW_YEAR, IMLEK, RAMADAN, EID_FITRI,
    VALENTINE, INDEPENDENCE_ID, HALLOWEEN,
}

/**
 * Tanggal Tahun Baru Imlek (1 bulan 1 kalender Tionghoa).
 *
 * java.time tidak punya kalender Tionghoa, dan konversi lunar umum
 * yang benar butuh data astronomi (bulan baru + solar term) — bukan
 * sekadar siklus 19 tahun, yang meleset ±1 hari di tahun batas.
 * Tabel eksplisit 2025-2035 dipilih karena akurat persis; di luar
 * rentang itu Imlek tidak tampil (fallback [SeasonalTheme.NONE]
 * untuk jendela ini, tema lain tetap jalan) sampai tabel diperpanjang.
 */
private val IMLEK_DATES: Map<Int, LocalDate> = mapOf(
    2025 to LocalDate.of(2025, 1, 29),
    2026 to LocalDate.of(2026, 2, 17),
    2027 to LocalDate.of(2027, 2, 6),
    2028 to LocalDate.of(2028, 1, 26),
    2029 to LocalDate.of(2029, 2, 13),
    2030 to LocalDate.of(2030, 2, 3),
    2031 to LocalDate.of(2031, 1, 23),
    2032 to LocalDate.of(2032, 2, 11),
    2033 to LocalDate.of(2033, 1, 31),
    2034 to LocalDate.of(2034, 2, 19),
    2035 to LocalDate.of(2035, 2, 8),
)

/**
 * Bulan/hari Hijriah untuk [date], atau null bila di luar rentang
 * kalender Umalqura. minSdk 26, jadi java.time.chrono.HijrahDate
 * tersedia tanpa desugaring. Catatan: Umalqura adalah kalender
 * hitungan Arab Saudi; awal Ramadan/Idul Fitri versi rukyat lokal
 * (mis. ketetapan pemerintah Indonesia) bisa beda ±1 hari.
 */
private fun hijriMonthDay(date: LocalDate): Pair<Int, Int>? = runCatching {
    val hijri = HijrahDate.from(date)
    hijri.get(java.time.temporal.ChronoField.MONTH_OF_YEAR) to
        hijri.get(java.time.temporal.ChronoField.DAY_OF_MONTH)
}.getOrNull()

private fun isImlekWindow(date: LocalDate): Boolean {
    for (year in date.year - 1..date.year + 1) {
        val imlek = IMLEK_DATES[year] ?: continue
        if (!date.isBefore(imlek.minusDays(3)) && !date.isAfter(imlek.plusDays(7))) {
            return true
        }
    }
    return false
}

/**
 * Tema musiman untuk [date] di negara [countryCode] (ISO 3166-1
 * alpha-2, huruf besar/kecil bebas; kosong = tidak diketahui).
 * Murni: tanpa jam, locale, atau IO — aman di-unit-test.
 */
fun seasonalThemeFor(date: LocalDate, countryCode: String): SeasonalTheme {
    val hijri = hijriMonthDay(date)
    // Idul Fitri dulu: 1-3 Syawal, mengalahkan Ramadan dan sisanya.
    if (hijri != null && hijri.first == 10 && hijri.second in 1..3) {
        return SeasonalTheme.EID_FITRI
    }
    val month = date.month
    val day = date.dayOfMonth
    if ((month == Month.DECEMBER && day >= 27) ||
        (month == Month.JANUARY && day <= 6)
    ) {
        return SeasonalTheme.NEW_YEAR
    }
    if (isImlekWindow(date)) return SeasonalTheme.IMLEK
    if (month == Month.FEBRUARY && day in 12..14) return SeasonalTheme.VALENTINE
    if (month == Month.DECEMBER && day in 18..26) return SeasonalTheme.CHRISTMAS
    if (month == Month.OCTOBER && day in 28..31) return SeasonalTheme.HALLOWEEN
    if (month == Month.AUGUST && day in 10..17 &&
        countryCode.equals("ID", ignoreCase = true)
    ) {
        return SeasonalTheme.INDEPENDENCE_ID
    }
    if (hijri != null && hijri.first == 9) return SeasonalTheme.RAMADAN
    return SeasonalTheme.NONE
}

/** Warna aksen khas tema di atas espresso/copper NVC; null = tanpa aksen. */
fun seasonalAccent(theme: SeasonalTheme): Color? = when (theme) {
    SeasonalTheme.NONE -> null
    SeasonalTheme.CHRISTMAS -> Color(0xFF7FB069)
    SeasonalTheme.NEW_YEAR -> Color(0xFFE5A93C)
    SeasonalTheme.IMLEK -> Color(0xFFE4572E)
    SeasonalTheme.RAMADAN -> Color(0xFF4CAF7D)
    SeasonalTheme.EID_FITRI -> Color(0xFFD9B45B)
    SeasonalTheme.VALENTINE -> Color(0xFFE88CA0)
    SeasonalTheme.INDEPENDENCE_ID -> Color(0xFFD64545)
    SeasonalTheme.HALLOWEEN -> Color(0xFFE07B39)
}

/**
 * Negara untuk tema yang khas negara (kemerdekaan RI). Tanpa izin GPS:
 * zona waktu Indonesia (Jakarta/Makassar/Jayapura) adalah sinyal
 * lokasi fisik yang lebih kuat daripada locale — locale en-US sangat
 * umum di HP Indonesia — jadi zona itu menang; selain itu pakai
 * negara locale. Murni agar bisa diuji.
 */
fun seasonalCountryCode(localeCountry: String, zoneId: String): String =
    if (zoneId in INDONESIAN_ZONES) {
        "ID"
    } else {
        localeCountry.uppercase(Locale.ROOT)
    }

private val INDONESIAN_ZONES = setOf(
    "Asia/Jakarta", "Asia/Makassar", "Asia/Jayapura",
)

/**
 * Jam tersinkron server untuk penentuan tanggal musiman, supaya jam
 * device yang dimundurkan/dimajukan tidak menggeser tema.
 *
 * Sinkronisasi: HEAD ke manifest update Euristic, baca header `Date`
 * (jam server), lalu simpan basis jam server + [SystemClock
 * .elapsedRealtime] saat itu. [nowMillis] sesudahnya berjalan dari
 * elapsedRealtime (monotonik, tidak ikut perubahan jam dinding).
 * Gagal sinkron (offline dsb.) = fallback jam device, dicoba lagi
 * saat resume berikutnya setelah basi. Sekali sinkron cukup untuk
 * keputusan setingkat tanggal; basi setelah 6 jam.
 */
object SeasonalClock {
    private const val SYNC_URL =
        "https://euristic.xbibzsubdo.web.id/euristic/latest.json"
    private const val STALE_MS = 6L * 60 * 60 * 1000

    @Volatile private var serverBaseMillis: Long = 0L
    @Volatile private var elapsedAtSync: Long = 0L
    @Volatile private var syncing: Boolean = false

    /** Epoch millis "sekarang" versi server bila pernah sinkron. */
    fun nowMillis(): Long {
        val base = serverBaseMillis
        return if (base != 0L) {
            base + (SystemClock.elapsedRealtime() - elapsedAtSync)
        } else {
            System.currentTimeMillis()
        }
    }

    /** Tanggal hari ini di zona waktu user menurut jam tersinkron. */
    fun today(zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(nowMillis()).atZone(zone).toLocalDate()

    /**
     * Sinkronkan bila belum pernah / sudah basi. Mengembalikan true
     * bila basis jam berubah (pemanggil sebaiknya menghitung ulang
     * tema). Aman dipanggil bersamaan; yang kalah balapan langsung
     * kembali false.
     */
    suspend fun syncIfStale(): Boolean {
        val elapsed = SystemClock.elapsedRealtime()
        if (serverBaseMillis != 0L && elapsed - elapsedAtSync < STALE_MS) {
            return false
        }
        synchronized(this) {
            if (syncing) return false
            syncing = true
        }
        try {
            val serverMillis = withContext(Dispatchers.IO) { fetchServerMillis() }
                ?: return false
            // Basis = jam server saat respons diterima; sesudah ini
            // elapsedRealtime yang menggerakkan jam.
            serverBaseMillis = serverMillis
            elapsedAtSync = SystemClock.elapsedRealtime()
            return true
        } finally {
            synchronized(this) { syncing = false }
        }
    }

    private fun fetchServerMillis(): Long? = runCatching {
        val request = Request.Builder()
            .url(SYNC_URL)
            .header("User-Agent", Http.USER_AGENT)
            .head()
            .build()
        Http.fastClient.newCall(request).execute().use { response ->
            val dateHeader = response.header("Date") ?: return null
            val serverAtResponse = ZonedDateTime
                .parse(dateHeader, DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant().toEpochMilli()
            // Header Date dibuat server di tengah perjalanan request;
            // tambahkan setengah RTT (jam device) sebagai taksiran
            // waktu tempuh pulang. Ketelitian detik sudah berlebih
            // untuk keputusan tanggal.
            val rtt = (response.receivedResponseAtMillis -
                response.sentRequestAtMillis).coerceAtLeast(0L)
            val estimated = serverAtResponse + rtt / 2
            // Tolak hasil yang jelas rusak (header aneh/proxy): beda
            // lebih dari 5 tahun dari jam device tidak masuk akal.
            val deviceNow = System.currentTimeMillis()
            if (kotlin.math.abs(estimated - deviceNow) > FIVE_YEARS_MS) {
                null
            } else {
                estimated
            }
        }
    }.getOrNull()

    private const val FIVE_YEARS_MS = 5L * 365 * 24 * 60 * 60 * 1000
}

/**
 * Resolusi mode + pratinjau manual menjadi tema tampil.
 * Pratinjau ([previewOverride] = nama enum, mis. "IMLEK") menang atas
 * mode — itu gunanya pratinjau; UI Settings membersihkan pratinjau
 * saat user memilih mode mati, jadi "mati" tetap benar-benar mati
 * dalam alur normal. Mode "off" tanpa pratinjau = [SeasonalTheme
 * .NONE]; selain itu ("auto"/tidak dikenal) mengikuti tanggal.
 */
fun resolveSeasonalTheme(mode: String, previewOverride: String): SeasonalTheme {
    val preview = SeasonalTheme.entries.firstOrNull {
        it != SeasonalTheme.NONE && it.name.equals(previewOverride, ignoreCase = true)
    }
    if (preview != null) return preview
    if (mode.equals("off", ignoreCase = true)) return SeasonalTheme.NONE
    val zone = ZoneId.systemDefault()
    val country = seasonalCountryCode(Locale.getDefault().country, zone.id)
    return seasonalThemeFor(SeasonalClock.today(zone), country)
}

private fun millisUntilNextMidnight(): Long {
    val zone = ZoneId.systemDefault()
    val now = Instant.ofEpochMilli(SeasonalClock.nowMillis()).atZone(zone)
    val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(zone)
    return java.time.Duration.between(now, nextMidnight).toMillis()
        .coerceIn(1_000L, 25L * 60 * 60 * 1000)
}

/**
 * Tema musiman aktif untuk mode/pratinjau ini. Dihitung ulang saat
 * ON_RESUME dan tepat sesudah tengah malam berikutnya (satu delay,
 * bukan polling); state hanya berubah — dan recompose hanya terjadi
 * — bila temanya benar-benar berganti. Sinkronisasi jam server
 * dicoba di latar saat mulai/resume bila basi, lalu tema dihitung
 * ulang dengan jam yang sudah benar.
 *
 * [reduceMotion] tidak mengubah tema (dekorasi statis tetap tampil);
 * parameter ada supaya pemanggil menyerahkan satu bundel yang sama
 * ke sini dan ke [SeasonalOverlay].
 */
@Composable
fun rememberSeasonalTheme(
    mode: String,
    previewOverride: String,
    reduceMotion: Boolean,
): SeasonalTheme {
    var theme by remember(mode, previewOverride) {
        mutableStateOf(resolveSeasonalTheme(mode, previewOverride))
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    DisposableEffect(lifecycleOwner, mode, previewOverride) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                theme = resolveSeasonalTheme(mode, previewOverride)
                scope.launch {
                    if (SeasonalClock.syncIfStale()) {
                        theme = resolveSeasonalTheme(mode, previewOverride)
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(mode, previewOverride, reduceMotion) {
        if (SeasonalClock.syncIfStale()) {
            theme = resolveSeasonalTheme(mode, previewOverride)
        }
        // Pratinjau manual / mode mati tidak bergantung tanggal:
        // tidak perlu timer tengah malam.
        if (previewOverride.isNotBlank() ||
            mode.equals("off", ignoreCase = true)
        ) {
            return@LaunchedEffect
        }
        while (true) {
            delay(millisUntilNextMidnight() + 1_000L)
            theme = resolveSeasonalTheme(mode, previewOverride)
        }
    }
    return theme
}

/**
 * Titik pasang untuk RootScreen: dekorasi musiman sebagai lapisan
 * LATAR — di atas background root, DI BELAKANG konten/video (bukan
 * overlay di atasnya). Canvas tidak mengonsumsi sentuhan, jadi
 * urutan sentuh tidak berubah di mana pun ia ditaruh; yang berubah
 * hanya siapa yang menimpa siapa secara visual. Catatan integrasi:
 * layar yang mengecat background opak penuh di atas lapisan ini
 * akan menutup dekorasi sepenuhnya — background layar harus
 * transparan (atau lapisan ini ditaruh di atas background layar,
 * tetap di bawah kontennya) supaya dekorasi terlihat di area kosong.
 *
 *     Box(Modifier.fillMaxSize()) {
 *         // background root (espresso NVC)
 *         SeasonalThemeHost(
 *             settings, settings.reduceMotion,
 *             visible = !videoFullscreen && route !is Route.Poster &&
 *                 settingsEntry != SettingsEntry.QR,
 *             paused = npMorphActive,
 *         )
 *         // ... konten root / NP / video di atasnya ...
 *     }
 *
 * [visible] false = fade-out halus lalu loop berhenti total dan
 * canvas tidak digambar sama sekali (hemat resource saat video
 * fullscreen menutup layar, kamera QR, atau editor poster yang
 * butuh penilaian warna bersih); true lagi = loop jalan lagi dari
 * keadaan terakhir + fade-in. [paused] true = frame terakhir tetap
 * tampil membeku, loop berhenti (mis. selama morph NP supaya
 * anggaran frame morph tidak dibagi dekorasi). Keduanya opsional;
 * default tampil dan jalan.
 */
@Composable
fun SeasonalThemeHost(
    settings: EuristicSettings,
    reduceMotion: Boolean,
    visible: Boolean = true,
    paused: Boolean = false,
) {
    val theme = rememberSeasonalTheme(
        mode = settings.seasonalMode,
        previewOverride = settings.seasonalPreview,
        reduceMotion = reduceMotion,
    )
    if (theme != SeasonalTheme.NONE) {
        SeasonalOverlay(
            theme = theme,
            reduceMotion = reduceMotion,
            visible = visible,
            paused = paused,
        )
    }
}

// ---------------------------------------------------------------------
// Canvas dekorasi latar
// ---------------------------------------------------------------------

/** Batas keras pool; lihat KDoc [SeasonalSim] untuk estimasi biaya. */
internal const val SEASONAL_MAX_AMBIENT = 96
internal const val SEASONAL_MAX_SPARKS = 300
internal const val SEASONAL_MAX_ROCKETS = 6

/**
 * Simulasi dekorasi musiman: pool FloatArray tetap + swap-remove,
 * fisika berbasis dt (detik), koordinat dp. Nol alokasi heap di
 * steady state: step/draw hanya membaca-menulis array primitif,
 * Color/Offset adalah value class, dan objek Stroke di-remember
 * pemanggil. Murni Kotlin (tanpa Compose/Android) supaya bisa
 * di-unit-test: batas pool, roket meledak, dt di-clamp.
 *
 * Kembang api adalah port rasa visual HolidaySky web (roket naik,
 * burst, trail, gravitasi, drag, fade, kedip akhir umur) dengan
 * parameter disesuaikan layar HP + palet copper/emas/merah NVC;
 * perbandingan angka ada di komentar [explode]/[launch].
 *
 * Biaya: ambient maks [SEASONAL_MAX_AMBIENT] (Natal 96 salju
 * berlapis; tema lain 30-64), percikan maks [SEASONAL_MAX_SPARKS]
 * (tipikal ~105 hidup bersamaan saat Tahun Baru, puncak menyentuh
 * cap hanya saat burst ganda bertumpuk; satu burst 58-86), roket
 * maks [SEASONAL_MAX_ROCKETS] (tipikal 1-2). Draw call terburuk
 * ~2 garis pendek per percikan + ambient + ornamen tepi ≈ 660 op
 * kecil; tipikal Tahun Baru ~250. Loop hanya jalan
 * saat tema aktif, lifecycle STARTED, tidak paused/hidden, dan
 * bukan reduce-motion; tema lambat dibatasi 30fps, burst kecil
 * Imlek/Idul Fitri 60fps, Tahun Baru mengikuti vsync penuh
 * (60/90/120Hz sama kecepatannya karena dt-based).
 */
internal class SeasonalSim(
    val theme: SeasonalTheme,
    seed: Int = theme.ordinal * 7919 + 17,
) {
    var widthDp: Float = 360f
        private set
    var heightDp: Float = 800f
        private set
    var timeSec: Float = 0f
        private set

    // Ambient: [x, y, size, speed, phase, colorIdx, spin, layer]
    val ambientCount: Int = when (theme) {
        SeasonalTheme.NONE -> 0
        SeasonalTheme.CHRISTMAS -> 96
        SeasonalTheme.NEW_YEAR -> 36
        SeasonalTheme.IMLEK -> 44
        SeasonalTheme.RAMADAN -> 64
        SeasonalTheme.EID_FITRI -> 40
        SeasonalTheme.VALENTINE -> 30
        SeasonalTheme.INDEPENDENCE_ID -> 56
        SeasonalTheme.HALLOWEEN -> 44
    }
    val ambient = FloatArray(SEASONAL_MAX_AMBIENT * 8)

    // Percikan: [x, y, vx, vy, age, life, size, colorIdx, gravity, drag]
    val sparks = FloatArray(SEASONAL_MAX_SPARKS * 10)
    var sparkCount: Int = 0
        private set

    // Roket: [x, y, vx, vy, targetY, colorIdx, emitAcc, kind]
    // kind 0 = burst penuh Tahun Baru, 1 = burst kecil Imlek/Idul Fitri.
    val rockets = FloatArray(SEASONAL_MAX_ROCKETS * 8)
    var rocketCount: Int = 0
        private set

    // Meteor sesekali (Ramadan/Idul Fitri/Halloween).
    var meteorActive: Boolean = false
        private set
    var meteorX: Float = 0f
        private set
    var meteorY: Float = 0f
        private set
    var meteorVx: Float = 0f
        private set
    var meteorVy: Float = 0f
        private set
    var meteorAge: Float = 0f
        private set
    private var meteorTimer: Float = 3.2f

    private val random = Random(seed)
    private var launchTimer: Float = when (theme) {
        SeasonalTheme.NEW_YEAR -> 0.25f
        SeasonalTheme.IMLEK, SeasonalTheme.EID_FITRI -> 1.4f
        else -> Float.MAX_VALUE
    }

    /** Indeks palet warna utama burst; berbobot lewat pengulangan. */
    private val burstColors: IntArray = when (theme) {
        // copper, emas, emas terang, merah, merah lembut
        SeasonalTheme.NEW_YEAR -> intArrayOf(0, 0, 1, 1, 2, 3, 3, 4)
        // merah, emas, emas terang
        SeasonalTheme.IMLEK -> intArrayOf(0, 0, 1, 2)
        // emas dominan, krem, hijau sesekali
        SeasonalTheme.EID_FITRI -> intArrayOf(0, 0, 0, 3, 2, 1)
        else -> intArrayOf(0)
    }

    /** Indeks palet krem untuk percikan ekor roket. */
    val emitterColorIdx: Int = when (theme) {
        SeasonalTheme.NEW_YEAR -> 5
        SeasonalTheme.IMLEK -> 3
        SeasonalTheme.EID_FITRI -> 2
        else -> 0
    }

    init {
        for (i in 0 until ambientCount) {
            val o = i * 8
            // Lapisan kedalaman: salju 48 jauh / 32 tengah / 16 dekat;
            // hati & bara dibagi dua lapisan; sisanya satu lapisan.
            val layer = when (theme) {
                SeasonalTheme.CHRISTMAS -> when {
                    i < 48 -> 0
                    i < 80 -> 1
                    else -> 2
                }
                SeasonalTheme.VALENTINE, SeasonalTheme.NEW_YEAR ->
                    if (i % 3 == 0) 1 else 0
                else -> 0
            }
            ambient[o] = random.nextFloat() * widthDp
            ambient[o + 1] = random.nextFloat() * heightDp
            ambient[o + 2] = when (theme) {
                SeasonalTheme.CHRISTMAS -> when (layer) {
                    0 -> 0.8f + random.nextFloat() * 0.6f
                    1 -> 1.3f + random.nextFloat() * 0.8f
                    else -> 2.1f + random.nextFloat() * 1.1f
                }
                SeasonalTheme.VALENTINE ->
                    (if (layer == 1) 8f else 5f) +
                        random.nextFloat() * 4f
                SeasonalTheme.INDEPENDENCE_ID ->
                    4.5f + random.nextFloat() * 3f
                else -> 0.7f + random.nextFloat() * 1.1f
            }
            // Kecepatan vertikal dp/detik (tanda diatur perilaku tema).
            ambient[o + 3] = when (theme) {
                SeasonalTheme.CHRISTMAS -> when (layer) {
                    0 -> 13f + random.nextFloat() * 9f
                    1 -> 23f + random.nextFloat() * 13f
                    else -> 38f + random.nextFloat() * 20f
                }
                SeasonalTheme.INDEPENDENCE_ID ->
                    26f + random.nextFloat() * 22f
                SeasonalTheme.VALENTINE ->
                    12f + random.nextFloat() * 14f
                SeasonalTheme.NEW_YEAR ->
                    9f + random.nextFloat() * 13f
                SeasonalTheme.IMLEK ->
                    8f + random.nextFloat() * 11f
                else -> 0f // bintang statis, berkelip di draw
            }
            ambient[o + 4] = random.nextFloat() * (2f * PI.toFloat())
            ambient[o + 5] = random.nextInt(8).toFloat()
            ambient[o + 6] = (random.nextFloat() - 0.5f) * 2f
            ambient[o + 7] = layer.toFloat()
        }
    }

    /** Skala posisi proporsional saat ukuran canvas berubah. */
    fun resize(newWidthDp: Float, newHeightDp: Float) {
        if (newWidthDp <= 0f || newHeightDp <= 0f) return
        if (abs(newWidthDp - widthDp) < 1f &&
            abs(newHeightDp - heightDp) < 1f
        ) {
            return
        }
        val sx = newWidthDp / widthDp
        val sy = newHeightDp / heightDp
        for (i in 0 until ambientCount) {
            ambient[i * 8] *= sx
            ambient[i * 8 + 1] *= sy
        }
        for (i in 0 until sparkCount) {
            sparks[i * 10] *= sx
            sparks[i * 10 + 1] *= sy
        }
        for (i in 0 until rocketCount) {
            rockets[i * 8] *= sx
            rockets[i * 8 + 1] *= sy
            rockets[i * 8 + 4] *= sy
        }
        widthDp = newWidthDp
        heightDp = newHeightDp
    }

    /**
     * Maju satu langkah. dt di-clamp 50ms (sama dengan web) supaya
     * jeda resume/frame drop tidak melompatkan fisika.
     */
    fun step(rawDtSec: Float) {
        val dt = rawDtSec.coerceIn(0f, 0.05f)
        if (dt <= 0f || theme == SeasonalTheme.NONE) return
        timeSec += dt
        stepAmbient(dt)
        stepLaunch(dt)
        stepRockets(dt)
        stepSparks(dt)
        stepMeteor(dt)
    }

    /**
     * Keadaan beku yang tetap terlihat utuh untuk reduce-motion:
     * jalankan simulasi sampai burst pertama mekar (atau 1 detik
     * untuk tema tanpa burst), lalu berhenti. Deterministik per
     * seed tema, jadi frame statisnya selalu bagus, bukan kosong.
     */
    fun prerollStatic() {
        val hasBurst = theme == SeasonalTheme.NEW_YEAR ||
            theme == SeasonalTheme.IMLEK ||
            theme == SeasonalTheme.EID_FITRI
        var steps = 0
        while (steps < 300) {
            step(1f / 60f)
            steps++
            if (hasBurst && sparkCount >= 36) break
            if (!hasBurst && steps >= 60) break
        }
        // Biarkan burst mengembang sedikit dari titik ledak.
        if (hasBurst) repeat(16) { step(1f / 60f) }
    }

    private fun stepAmbient(dt: Float) {
        val falling = theme == SeasonalTheme.CHRISTMAS ||
            theme == SeasonalTheme.INDEPENDENCE_ID
        val rising = theme == SeasonalTheme.NEW_YEAR ||
            theme == SeasonalTheme.IMLEK ||
            theme == SeasonalTheme.VALENTINE
        if (!falling && !rising) return
        // Angin salju berubah sangat pelan; lapisan dekat lebih terasa.
        val wind = if (theme == SeasonalTheme.CHRISTMAS) {
            sin(timeSec * 0.25f) * 7f
        } else {
            0f
        }
        val margin = 26f
        for (i in 0 until ambientCount) {
            val o = i * 8
            if (falling) {
                ambient[o + 1] += ambient[o + 3] * dt
                ambient[o] += wind * (0.35f + ambient[o + 7] * 0.4f) * dt
                if (ambient[o + 1] > heightDp + margin) {
                    ambient[o + 1] = -margin
                    ambient[o] = random.nextFloat() * widthDp
                }
            } else {
                ambient[o + 1] -= ambient[o + 3] * dt
                if (ambient[o + 1] < -margin) {
                    ambient[o + 1] = heightDp + margin
                    ambient[o] = random.nextFloat() * widthDp
                }
            }
            if (ambient[o] < -margin) ambient[o] += widthDp + margin * 2f
            if (ambient[o] > widthDp + margin) {
                ambient[o] -= widthDp + margin * 2f
            }
        }
    }

    private fun stepLaunch(dt: Float) {
        if (launchTimer == Float.MAX_VALUE) return
        launchTimer -= dt
        if (launchTimer > 0f) return
        // Backpressure: pool hampir penuh = tunda, jangan menumpuk.
        if (sparkCount > SEASONAL_MAX_SPARKS - 115) {
            launchTimer = 0.3f
            return
        }
        when (theme) {
            SeasonalTheme.NEW_YEAR -> {
                // Web: tiap 0,95-2,05 dtk, 35% roket kedua.
                // App: 1,30-2,40 dtk, 30% kedua, 6% ketiga —
                // rata-rata percikan hidup setara web layar kecil
                // (~105) tanpa sering menabrak cap pool.
                launch(kind = 0)
                if (random.nextFloat() < 0.30f) launch(kind = 0)
                if (random.nextFloat() < 0.06f) launch(kind = 0)
                launchTimer = 1.30f + random.nextFloat() * 1.1f
            }
            SeasonalTheme.IMLEK -> {
                launch(kind = 1)
                launchTimer = 2.6f + random.nextFloat() * 2.0f
            }
            SeasonalTheme.EID_FITRI -> {
                launch(kind = 1)
                launchTimer = 3.4f + random.nextFloat() * 2.2f
            }
            else -> launchTimer = Float.MAX_VALUE
        }
    }

    private fun launch(kind: Int) {
        if (rocketCount >= SEASONAL_MAX_ROCKETS) return
        val o = rocketCount * 8
        // Web: x 12-88% lebar, vx ±20, vy -(0,85-1,20)*tinggi,
        // targetY 12-46% tinggi. App: x 10-90%, vx ±18dp/dtk,
        // vy -(0,92-1,20)*tinggi, target 14-42% (burst kecil
        // 18-38%) supaya ledakan tidak tertutup header terus.
        rockets[o] = widthDp * (0.10f + random.nextFloat() * 0.80f)
        rockets[o + 1] = heightDp + 8f
        rockets[o + 2] = (random.nextFloat() - 0.5f) * 36f
        rockets[o + 3] = -(heightDp * (0.92f + random.nextFloat() * 0.28f))
        rockets[o + 4] = if (kind == 0) {
            heightDp * (0.14f + random.nextFloat() * 0.28f)
        } else {
            heightDp * (0.18f + random.nextFloat() * 0.20f)
        }
        rockets[o + 5] =
            burstColors[random.nextInt(burstColors.size)].toFloat()
        rockets[o + 6] = 0f
        rockets[o + 7] = kind.toFloat()
        rocketCount++
    }

    private fun stepRockets(dt: Float) {
        var i = rocketCount - 1
        while (i >= 0) {
            val o = i * 8
            rockets[o] += rockets[o + 2] * dt
            rockets[o + 1] += rockets[o + 3] * dt
            // Gravitasi roket web 0,55*tinggi/dtk², sama di app.
            rockets[o + 3] += heightDp * 0.55f * dt
            emitTrail(o, dt)
            if (rockets[o + 1] <= rockets[o + 4] || rockets[o + 3] >= -30f) {
                explode(
                    rockets[o], rockets[o + 1],
                    rockets[o + 5].toInt(), rockets[o + 7].toInt(),
                )
                rocketCount--
                copyRocket(rocketCount, i)
            }
            i--
        }
    }

    /** Ekor percikan roket: web mengandalkan trail fade canvas;
     *  di Compose canvas digambar ulang tiap frame, jadi ekor
     *  dibuat dari percikan berumur pendek di pool yang sama. */
    private fun emitTrail(rocketOffset: Int, dt: Float) {
        rockets[rocketOffset + 6] += dt * 85f
        while (rockets[rocketOffset + 6] >= 1f) {
            rockets[rocketOffset + 6] -= 1f
            if (sparkCount >= SEASONAL_MAX_SPARKS) return
            val o = sparkCount * 10
            sparks[o] = rockets[rocketOffset] +
                (random.nextFloat() - 0.5f) * 2.4f
            sparks[o + 1] = rockets[rocketOffset + 1] +
                random.nextFloat() * 3f
            sparks[o + 2] = (random.nextFloat() - 0.5f) * 22f
            sparks[o + 3] = 26f + random.nextFloat() * 40f
            sparks[o + 4] = 0f
            sparks[o + 5] = 0.28f + random.nextFloat() * 0.3f
            sparks[o + 6] = 0.8f + random.nextFloat() * 0.7f
            sparks[o + 7] = emitterColorIdx.toFloat()
            sparks[o + 8] = 0.12f
            sparks[o + 9] = 1f
            sparkCount++
        }
    }

    private fun explode(x: Float, y: Float, mainColor: Int, kind: Int) {
        // Web (layar kecil, scale 0,75): 54-87 percikan/burst.
        // App: 58-86 burst penuh, 26-40 burst kecil.
        var n = if (kind == 0) {
            58 + random.nextInt(29)
        } else {
            26 + random.nextInt(15)
        }
        n = minOf(n, SEASONAL_MAX_SPARKS - sparkCount)
        if (n <= 0) return
        // Tipe burst: ring 28% (web 30%), willow emas 25% (baru:
        // jatuh menjuntai, umur panjang), sisanya bola acak web.
        val roll = random.nextFloat()
        val ring = kind == 0 && roll < 0.28f
        val willow = kind == 0 && !ring && roll < 0.53f
        val baseAngle = random.nextFloat() * (2f * PI.toFloat())
        val scale = burstScale() * if (kind == 0) 1f else 0.62f
        for (k in 0 until n) {
            val o = sparkCount * 10
            val angle = if (ring) {
                baseAngle + (k.toFloat() / n) * (2f * PI.toFloat()) +
                    (random.nextFloat() - 0.5f) * 0.05f
            } else {
                random.nextFloat() * (2f * PI.toFloat())
            }
            // Web: ring 150-176, bola 36+pow(rand,0,6)*210 px/dtk.
            // App (dp/dtk, ~0,82x web): ring 122-144, bola
            // 28+pow(rand,0,6)*172, willow lebih lambat.
            val speed = (when {
                ring -> 122f + random.nextFloat() * 22f
                willow -> 30f + random.nextFloat()
                    .pow(0.7f) * 104f
                else -> 28f + random.nextFloat().pow(0.6f) * 172f
            }) * scale
            sparks[o] = x
            sparks[o + 1] = y
            sparks[o + 2] = cos(angle) * speed
            sparks[o + 3] = sin(angle) * speed
            sparks[o + 4] = 0f
            // Web umur 0,9-2,0 dtk; willow 1,4-2,0 dtk.
            sparks[o + 5] = if (willow) {
                1.4f + random.nextFloat() * 0.6f
            } else {
                0.9f + random.nextFloat() * 1.1f
            }
            // Web ukuran 1-2,5px; app 1,1-2,4dp.
            sparks[o + 6] = 1.1f + random.nextFloat() * 1.3f
            // Web 78% warna utama; willow dipaksa emas/krem.
            sparks[o + 7] = when {
                willow -> if (random.nextFloat() < 0.7f) {
                    if (theme == SeasonalTheme.NEW_YEAR) 1f else mainColor.toFloat()
                } else {
                    emitterColorIdx.toFloat()
                }
                random.nextFloat() < 0.78f -> mainColor.toFloat()
                else -> burstColors[random.nextInt(burstColors.size)]
                    .toFloat()
            }
            sparks[o + 8] = if (willow) 1.65f else 1f
            sparks[o + 9] = if (willow) 0.72f else 1f
            sparkCount++
        }
    }

    private fun burstScale(): Float =
        (minOf(widthDp, 430f) / 360f).coerceIn(0.8f, 1.18f)

    private fun stepSparks(dt: Float) {
        var i = sparkCount - 1
        while (i >= 0) {
            val o = i * 10
            sparks[o + 4] += dt
            if (sparks[o + 4] >= sparks[o + 5]) {
                sparkCount--
                copySpark(sparkCount, i)
                i--
                continue
            }
            // Web: drag exp(-1,35*dt), gravitasi 118px/dtk².
            // App: drag sama, gravitasi 96dp/dtk² (x skala burst).
            val drag = exp(-1.35f * sparks[o + 9] * dt)
            sparks[o + 2] *= drag
            sparks[o + 3] = sparks[o + 3] * drag +
                96f * sparks[o + 8] * dt
            sparks[o] += sparks[o + 2] * dt
            sparks[o + 1] += sparks[o + 3] * dt
            i--
        }
    }

    private fun stepMeteor(dt: Float) {
        if (theme != SeasonalTheme.RAMADAN &&
            theme != SeasonalTheme.EID_FITRI &&
            theme != SeasonalTheme.HALLOWEEN
        ) {
            return
        }
        if (!meteorActive) {
            meteorTimer -= dt
            if (meteorTimer <= 0f) {
                meteorActive = true
                meteorAge = 0f
                meteorX = widthDp * (0.55f + random.nextFloat() * 0.4f)
                meteorY = heightDp * (0.05f + random.nextFloat() * 0.14f)
                meteorVx = -(135f + random.nextFloat() * 70f)
                meteorVy = 65f + random.nextFloat() * 45f
            }
            return
        }
        meteorAge += dt
        meteorX += meteorVx * dt
        meteorY += meteorVy * dt
        if (meteorAge > 0.95f || meteorX < -30f) {
            meteorActive = false
            meteorTimer = 5.5f + random.nextFloat() * 4.5f
        }
    }

    private fun copySpark(from: Int, to: Int) {
        if (from == to) return
        val src = from * 10
        val dst = to * 10
        for (k in 0 until 10) sparks[dst + k] = sparks[src + k]
    }

    private fun copyRocket(from: Int, to: Int) {
        if (from == to) return
        val src = from * 8
        val dst = to * 8
        for (k in 0 until 8) rockets[dst + k] = rockets[src + k]
    }
}

/** Palet aksen per tema (indeks dipakai pool simulasi). */
private fun seasonalPalette(theme: SeasonalTheme): Array<Color> =
    when (theme) {
        SeasonalTheme.NONE -> emptyArray()
        SeasonalTheme.CHRISTMAS -> arrayOf(
            Color(0xFFF4EFEA), Color(0xFFE5A93C),
            Color(0xFF7FB069), Color(0xFFD64545),
        )
        // copper, emas, emas terang, merah, merah lembut, krem
        SeasonalTheme.NEW_YEAR -> arrayOf(
            Color(0xFFE67E45), Color(0xFFE5A93C), Color(0xFFF2C14E),
            Color(0xFFD64545), Color(0xFFFF6B5E), Color(0xFFFFF3D6),
        )
        SeasonalTheme.IMLEK -> arrayOf(
            Color(0xFFD64545), Color(0xFFE5A93C),
            Color(0xFFF2C14E), Color(0xFFFFF3D6),
        )
        SeasonalTheme.RAMADAN -> arrayOf(
            Color(0xFFF2C14E), Color(0xFF4CAF7D), Color(0xFFF4EFEA),
        )
        SeasonalTheme.EID_FITRI -> arrayOf(
            Color(0xFFD9B45B), Color(0xFF4CAF7D),
            Color(0xFFF4EFEA), Color(0xFFF2C14E),
        )
        SeasonalTheme.VALENTINE -> arrayOf(
            Color(0xFFE88CA0), Color(0xFFD6456B), Color(0xFFF2B8C6),
        )
        SeasonalTheme.INDEPENDENCE_ID -> arrayOf(
            Color(0xFFD64545), Color(0xFFF4EFEA),
        )
        SeasonalTheme.HALLOWEEN -> arrayOf(
            Color(0xFFE07B39), Color(0xFF8E7CC3), Color(0xFFF2C14E),
        )
    }

/** Bulan sabit satuan (pusat 0,0 radius 1, membuka ke kanan). */
private fun crescentPath(): Path = Path().apply {
    arcTo(Rect(-1f, -1f, 1f, 1f), -55f, -250f, false)
    arcTo(Rect(-0.55f, -0.92f, 1.25f, 0.92f), 65f, 230f, false)
    close()
}

/** Hati satuan (pusat 0,0, ujung di bawah). */
private fun heartPath(): Path = Path().apply {
    moveTo(0f, 0.45f)
    cubicTo(-0.55f, 0.05f, -0.45f, -0.45f, 0f, -0.18f)
    cubicTo(0.45f, -0.45f, 0.55f, 0.05f, 0f, 0.45f)
    close()
}

/** Bintang kilau 4 ujung satuan. */
private fun sparklePath(): Path = Path().apply {
    moveTo(0f, -1f)
    quadraticTo(0.12f, -0.12f, 1f, 0f)
    quadraticTo(0.12f, 0.12f, 0f, 1f)
    quadraticTo(-0.12f, 0.12f, -1f, 0f)
    quadraticTo(-0.12f, -0.12f, 0f, -1f)
    close()
}

/** Belah ketupat satuan (lebar 0,72 dari tinggi). */
private fun diamondPath(): Path = Path().apply {
    moveTo(0f, -1f)
    lineTo(0.72f, 0f)
    lineTo(0f, 1f)
    lineTo(-0.72f, 0f)
    close()
}

/** Segitiga umbul-umbul satuan: alas di atas, ujung di bawah. */
private fun flagPath(): Path = Path().apply {
    moveTo(-0.5f, 0f)
    lineTo(0.5f, 0f)
    lineTo(0f, 1f)
    close()
}

/** Kelelawar satuan; kepakan sayap = skala Y saat menggambar. */
private fun batPath(): Path = Path().apply {
    moveTo(-1f, -0.2f)
    quadraticTo(-0.45f, -0.35f, 0f, 0f)
    quadraticTo(0.45f, -0.35f, 1f, -0.2f)
    quadraticTo(0.45f, 0.15f, 0f, 0.3f)
    quadraticTo(-0.45f, 0.15f, -1f, -0.2f)
    close()
}

/** Segitiga mata labu satuan. */
private fun eyePath(): Path = Path().apply {
    moveTo(0f, -1f)
    lineTo(1f, 0.75f)
    lineTo(-1f, 0.75f)
    close()
}

/** Path + Stroke yang di-remember sekali; draw tanpa alokasi. */
private class SeasonalArt(densityPx: Float) {
    val crescent: Path = crescentPath()
    val heart: Path = heartPath()
    val sparkle: Path = sparklePath()
    val diamond: Path = diamondPath()
    val flag: Path = flagPath()
    val bat: Path = batPath()
    val eye: Path = eyePath()
    val strokeThin = Stroke(width = 1f * densityPx)
    val strokeRib = Stroke(width = 1.2f * densityPx)
    // Stroke dalam ruang satuan path berskala (lebar ikut skala).
    val strokeDiamondUnit = Stroke(width = 0.06f)
    val strokeHeartUnit = Stroke(width = 0.1f)
}

/**
 * Dekorasi musiman satu Canvas memenuhi layar, sebagai lapisan
 * latar di belakang konten (lihat [SeasonalThemeHost]). Tanpa
 * pointerInput: sentuhan tembus. Animasi dt-based via
 * [withFrameNanos]: Tahun Baru tiap vsync, burst kecil 60fps,
 * tema lambat 30fps — kecepatan gerak sama di refresh rate berapa
 * pun. Loop berhenti total saat lifecycle di bawah STARTED,
 * [paused], sesudah fade-out [visible]=false, atau reduce-motion
 * (satu frame statis hasil preroll). Jam frame dan alpha fade
 * hanya dibaca di fase draw: tidak ada recompose per frame.
 */
@Composable
fun SeasonalOverlay(
    theme: SeasonalTheme,
    reduceMotion: Boolean,
    visible: Boolean = true,
    paused: Boolean = false,
) {
    val sim = remember(theme) { SeasonalSim(theme) }
    val palette = remember(theme) { seasonalPalette(theme) }
    val densityPx = LocalDensity.current.density
    val art = remember(densityPx) { SeasonalArt(densityPx) }
    val tick = remember { mutableLongStateOf(0L) }

    // Fade visible: alpha digerakkan Animatable dan dibaca di fase
    // draw saja (tanpa graphicsLayer/offscreen full-screen; alpha
    // dikalikan ke tiap warna gambar). present=false sesudah
    // fade-out selesai: canvas lepas dari komposisi, loop mati.
    val fade = remember { Animatable(if (visible) 1f else 0f) }
    var present by remember { mutableStateOf(visible) }
    LaunchedEffect(visible, reduceMotion) {
        if (visible) {
            present = true
            if (reduceMotion) {
                fade.snapTo(1f)
            } else {
                fade.animateTo(1f, tween(durationMillis = 240))
            }
        } else {
            if (reduceMotion) {
                fade.snapTo(0f)
            } else {
                fade.animateTo(0f, tween(durationMillis = 180))
            }
            present = false
        }
    }

    var sizePx by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(sizePx, densityPx) {
        if (sizePx.width > 0 && sizePx.height > 0) {
            sim.resize(sizePx.width / densityPx, sizePx.height / densityPx)
            tick.longValue++
        }
    }

    // Gerbang lifecycle: animasi hanya saat STARTED ke atas.
    val lifecycleOwner = LocalLifecycleOwner.current
    var started by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            started = lifecycleOwner.lifecycle.currentState
                .isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        started = lifecycleOwner.lifecycle.currentState
            .isAtLeast(Lifecycle.State.STARTED)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(theme, reduceMotion) {
        if (reduceMotion && theme != SeasonalTheme.NONE) {
            sim.prerollStatic()
            tick.longValue++
        }
    }

    LaunchedEffect(theme, reduceMotion, started, paused, present) {
        if (theme == SeasonalTheme.NONE || reduceMotion || !started ||
            paused || !present
        ) {
            return@LaunchedEffect
        }
        val intervalSec = when (theme) {
            SeasonalTheme.NEW_YEAR -> 0f
            SeasonalTheme.IMLEK, SeasonalTheme.EID_FITRI -> 1f / 60f
            else -> 1f / 30f
        }
        var lastNanos = -1L
        var accumulated = 0f
        while (true) {
            val frameNanos = withFrameNanos { it }
            if (lastNanos < 0L) {
                lastNanos = frameNanos
                continue
            }
            accumulated += (frameNanos - lastNanos) / 1_000_000_000f
            lastNanos = frameNanos
            if (accumulated >= intervalSec) {
                // dt nyata terakumulasi (di-clamp di sim): gerak
                // sama di 60/90/120Hz, bukan asumsi 33ms.
                sim.step(accumulated)
                accumulated = 0f
                tick.longValue++
            } else {
                // Tidur sampai tick berikutnya alih-alih bangun
                // tiap vsync hanya untuk membandingkan timestamp.
                val waitMs = ((intervalSec - accumulated) * 1000f)
                    .toLong() - 2L
                if (waitMs > 1L) delay(waitMs)
            }
        }
    }

    if (!present || theme == SeasonalTheme.NONE) return
    Canvas(
        Modifier.fillMaxSize().onSizeChanged { sizePx = it },
    ) {
        // Baca tick + alpha di fase draw: invalidasi draw saja.
        if (tick.longValue < 0L) return@Canvas
        val alpha = fade.value
        if (alpha <= 0.001f) return@Canvas
        when (theme) {
            SeasonalTheme.NONE -> Unit
            SeasonalTheme.CHRISTMAS ->
                drawChristmas(sim, palette, alpha)
            SeasonalTheme.NEW_YEAR ->
                drawNewYear(sim, palette, alpha)
            SeasonalTheme.IMLEK ->
                drawImlek(sim, palette, art, alpha)
            SeasonalTheme.RAMADAN ->
                drawRamadan(sim, palette, art, alpha)
            SeasonalTheme.EID_FITRI ->
                drawEid(sim, palette, art, alpha)
            SeasonalTheme.VALENTINE ->
                drawValentine(sim, palette, art, alpha)
            SeasonalTheme.INDEPENDENCE_ID ->
                drawIndependence(sim, palette, art, alpha)
            SeasonalTheme.HALLOWEEN ->
                drawHalloween(sim, palette, art, alpha)
        }
    }
}

/** Roket + percikan burst/trail; blending aditif di atas espresso. */
private fun DrawScope.drawFireworks(
    sim: SeasonalSim,
    palette: Array<Color>,
    alpha: Float,
) {
    val d = density
    val t = sim.timeSec
    // Percikan: garis streak searah kecepatan menggantikan trail
    // fade canvas web — segmen utama 50ms gerak + bayangan 110ms.
    for (i in 0 until sim.sparkCount) {
        val o = i * 10
        val age = sim.sparks[o + 4]
        val life = sim.sparks[o + 5]
        val lifeRatio = 1f - age / life
        var a = minOf(1f, lifeRatio * 1.7f) * 0.92f * alpha
        // Kedip di akhir umur, seperti web.
        if (lifeRatio < 0.35f && sin(t * 28f + i * 1.7f) > 0.35f) {
            a *= 0.3f
        }
        if (a <= 0.01f) continue
        val color = palette[sim.sparks[o + 7].toInt() % palette.size]
        val headX = sim.sparks[o] * d
        val headY = sim.sparks[o + 1] * d
        val vx = sim.sparks[o + 2] * d
        val vy = sim.sparks[o + 3] * d
        val width = sim.sparks[o + 6] * d * (0.55f + 0.45f * lifeRatio)
        drawLine(
            color = color.copy(alpha = a * 0.32f),
            start = Offset(headX - vx * 0.11f, headY - vy * 0.11f),
            end = Offset(headX - vx * 0.05f, headY - vy * 0.05f),
            strokeWidth = width * 0.7f,
            cap = StrokeCap.Round,
            blendMode = BlendMode.Plus,
        )
        drawLine(
            color = color.copy(alpha = a),
            start = Offset(headX - vx * 0.05f, headY - vy * 0.05f),
            end = Offset(headX, headY),
            strokeWidth = width,
            cap = StrokeCap.Round,
            blendMode = BlendMode.Plus,
        )
    }
    // Roket: kepala krem terang + streak copper di belakangnya.
    for (i in 0 until sim.rocketCount) {
        val o = i * 8
        val x = sim.rockets[o] * d
        val y = sim.rockets[o + 1] * d
        val vx = sim.rockets[o + 2] * d
        val vy = sim.rockets[o + 3] * d
        drawLine(
            color = palette[sim.rockets[o + 5].toInt() % palette.size]
                .copy(alpha = 0.55f * alpha),
            start = Offset(x - vx * 0.045f, y - vy * 0.045f),
            end = Offset(x, y),
            strokeWidth = 2.2f * d,
            cap = StrokeCap.Round,
            blendMode = BlendMode.Plus,
        )
        drawCircle(
            color = palette[sim.emitterColorIdx].copy(alpha = 0.95f * alpha),
            radius = 1.9f * d,
            center = Offset(x, y),
            blendMode = BlendMode.Plus,
        )
    }
}

/** Bintang ambient berkelip (Ramadan/Idul Fitri/Halloween). */
private fun DrawScope.drawStars(
    sim: SeasonalSim,
    palette: Array<Color>,
    art: SeasonalArt,
    alpha: Float,
    heightFraction: Float,
    sparkleEvery: Int,
) {
    val d = density
    val t = sim.timeSec
    for (i in 0 until sim.ambientCount) {
        val o = i * 8
        val twinkle = 0.3f + 0.7f *
            (0.5f + 0.5f * sin(t * 1.7f + sim.ambient[o + 4] * 3f))
        val color = palette[sim.ambient[o + 5].toInt() % palette.size]
        val x = sim.ambient[o] * d
        val y = sim.ambient[o + 1] * heightFraction * d
        if (i % sparkleEvery == 0) {
            val r = (3.2f + sim.ambient[o + 2] * 1.6f) * d
            withTransform({
                translate(x, y)
                scale(r, r, pivot = Offset.Zero)
            }) {
                drawPath(
                    art.sparkle,
                    color.copy(alpha = 0.75f * twinkle * alpha),
                )
            }
        } else {
            drawCircle(
                color = color.copy(alpha = 0.8f * twinkle * alpha),
                radius = sim.ambient[o + 2] * 0.85f * d,
                center = Offset(x, y),
            )
        }
    }
}

/** Meteor sesekali: kepala terang + ekor tiga segmen memudar. */
private fun DrawScope.drawMeteor(
    sim: SeasonalSim,
    color: Color,
    alpha: Float,
) {
    if (!sim.meteorActive) return
    val d = density
    val fadeInOut = sin(
        (sim.meteorAge / 0.95f).coerceIn(0f, 1f) * PI.toFloat(),
    )
    val headX = sim.meteorX * d
    val headY = sim.meteorY * d
    val vx = sim.meteorVx * d
    val vy = sim.meteorVy * d
    for (seg in 0 until 3) {
        val from = 0.10f + seg * 0.09f
        val to = from + 0.09f
        drawLine(
            color = color.copy(
                alpha = 0.5f * fadeInOut * alpha / (seg + 1),
            ),
            start = Offset(headX - vx * to, headY - vy * to),
            end = Offset(headX - vx * from, headY - vy * from),
            strokeWidth = (1.8f - seg * 0.45f) * d,
            cap = StrokeCap.Round,
            blendMode = BlendMode.Plus,
        )
    }
    drawCircle(
        color = color.copy(alpha = 0.9f * fadeInOut * alpha),
        radius = 1.7f * d,
        center = Offset(headX, headY),
        blendMode = BlendMode.Plus,
    )
}

private fun DrawScope.drawChristmas(
    sim: SeasonalSim,
    palette: Array<Color>,
    alpha: Float,
) {
    val d = density
    val t = sim.timeSec
    // Salju tiga lapisan kedalaman: jauh kecil/redup/lambat, dekat
    // besar/terang/cepat dengan halo lembut; goyangan per lapisan.
    for (i in 0 until sim.ambientCount) {
        val o = i * 8
        val layer = sim.ambient[o + 7].toInt()
        val swayAmp = when (layer) {
            0 -> 3.5f
            1 -> 6f
            else -> 9f
        }
        val x = (sim.ambient[o] +
            sin(t * (0.55f + layer * 0.18f) + sim.ambient[o + 4]) *
            swayAmp) * d
        val y = sim.ambient[o + 1] * d
        val r = sim.ambient[o + 2] * d
        if (layer == 2) {
            drawCircle(
                color = palette[0].copy(alpha = 0.10f * alpha),
                radius = r * 2.3f,
                center = Offset(x, y),
            )
        }
        val a = when (layer) {
            0 -> 0.34f
            1 -> 0.52f
            else -> 0.72f
        }
        drawCircle(
            color = palette[0].copy(alpha = a * alpha),
            radius = r,
            center = Offset(x, y),
        )
    }
    // Lampu gantung tiga lengkung kabel (seperti web), tiap bohlam
    // halo + inti + tangkai, berkedip bergeser fase.
    val spans = 3
    val perSpan = 8
    var prevX = 0f
    var prevY = 6f * d
    var bulbIndex = 0
    for (span in 0 until spans) {
        for (k in 1..perSpan) {
            val frac = k.toFloat() / perSpan
            val x = (span + frac) / spans * size.width
            val y = (6f + 27f * sin(PI.toFloat() * frac)) * d
            drawLine(
                color = palette[2].copy(alpha = 0.45f * alpha),
                start = Offset(prevX, prevY),
                end = Offset(x, y),
                strokeWidth = 1f * d,
            )
            if (k < perSpan) {
                val twinkle = 0.55f + 0.45f *
                    sin(t * 2.4f + bulbIndex * 1.35f)
                val color = palette[1 + (bulbIndex % 3)]
                val cy = y + 7f * d
                drawLine(
                    color = palette[2].copy(alpha = 0.5f * alpha),
                    start = Offset(x, y),
                    end = Offset(x, cy - 2.5f * d),
                    strokeWidth = 1f * d,
                )
                drawCircle(
                    color = color.copy(alpha = 0.20f * twinkle * alpha),
                    radius = 7.5f * d,
                    center = Offset(x, cy),
                    blendMode = BlendMode.Plus,
                )
                drawCircle(
                    color = color.copy(
                        alpha = (0.55f + 0.4f * twinkle) * alpha,
                    ),
                    radius = 2.7f * d,
                    center = Offset(x, cy),
                )
                bulbIndex++
            }
            prevX = x
            prevY = y
        }
    }
}

private fun DrawScope.drawNewYear(
    sim: SeasonalSim,
    palette: Array<Color>,
    alpha: Float,
) {
    val d = density
    val t = sim.timeSec
    // Bara emas/copper naik pelan di latar, berkelip — pengganti
    // confetti datar; kembang api adalah bintangnya.
    for (i in 0 until sim.ambientCount) {
        val o = i * 8
        val x = (sim.ambient[o] +
            sin(t * 0.7f + sim.ambient[o + 4]) * 6f) * d
        val y = sim.ambient[o + 1] * d
        val flicker = 0.35f + 0.65f *
            (0.5f + 0.5f * sin(t * 2.6f + sim.ambient[o + 4] * 4f))
        val color = palette[sim.ambient[o + 5].toInt() % 3]
        if (sim.ambient[o + 7] > 0.5f) {
            drawCircle(
                color = color.copy(alpha = 0.12f * flicker * alpha),
                radius = 5f * d,
                center = Offset(x, y),
                blendMode = BlendMode.Plus,
            )
        }
        drawCircle(
            color = color.copy(alpha = 0.65f * flicker * alpha),
            radius = sim.ambient[o + 2] * d,
            center = Offset(x, y),
        )
    }
    drawFireworks(sim, palette, alpha)
}

private fun DrawScope.drawImlek(
    sim: SeasonalSim,
    palette: Array<Color>,
    art: SeasonalArt,
    alpha: Float,
) {
    val d = density
    val t = sim.timeSec
    // Serbuk emas naik + burst kecil merah/emas sesekali.
    for (i in 0 until sim.ambientCount) {
        val o = i * 8
        val x = (sim.ambient[o] +
            sin(t * 0.6f + sim.ambient[o + 4]) * 5f) * d
        val y = sim.ambient[o + 1] * d
        val flicker = 0.4f + 0.6f *
            (0.5f + 0.5f * sin(t * 2.2f + sim.ambient[o + 4] * 4f))
        drawCircle(
            color = palette[1 + (sim.ambient[o + 5].toInt() % 2)]
                .copy(alpha = 0.6f * flicker * alpha),
            radius = sim.ambient[o + 2] * d,
            center = Offset(x, y),
        )
    }
    drawFireworks(sim, palette, alpha)
    // Empat lampion: halo cahaya, badan merah bercahaya dari
    // dalam, rusuk emas, rumbai bergoyang mengikuti ayunan.
    for (index in 0 until 4) {
        val fracX = 0.14f + index * 0.24f
        val sway = sin(t * 0.9f + index * 1.9f) * 4.5f * d
        val cx = fracX * size.width + sway
        val top = (index % 2) * 20f * d
        val bodyW = 32f * d
        val bodyH = 26f * d
        val bodyTop = top + 17f * d
        val bodyCy = bodyTop + bodyH / 2f
        drawOval(
            color = palette[1].copy(alpha = 0.13f * alpha),
            topLeft = Offset(cx - bodyW * 0.95f, bodyCy - bodyH * 0.95f),
            size = Size(bodyW * 1.9f, bodyH * 1.9f),
            blendMode = BlendMode.Plus,
        )
        drawLine(
            color = palette[1].copy(alpha = 0.65f * alpha),
            start = Offset(cx - sway, 0f),
            end = Offset(cx, bodyTop - 3f * d),
            strokeWidth = 1f * d,
        )
        drawRect(
            color = palette[1].copy(alpha = 0.9f * alpha),
            topLeft = Offset(cx - bodyW * 0.22f, bodyTop - 3.5f * d),
            size = Size(bodyW * 0.44f, 3.5f * d),
        )
        drawRect(
            color = palette[1].copy(alpha = 0.9f * alpha),
            topLeft = Offset(cx - bodyW * 0.22f, bodyTop + bodyH),
            size = Size(bodyW * 0.44f, 3.5f * d),
        )
        drawOval(
            color = palette[0].copy(alpha = 0.92f * alpha),
            topLeft = Offset(cx - bodyW / 2f, bodyTop),
            size = Size(bodyW, bodyH),
        )
        // Cahaya dari dalam lampion.
        drawOval(
            color = palette[2].copy(alpha = 0.38f * alpha),
            topLeft = Offset(cx - bodyW * 0.26f, bodyTop + bodyH * 0.18f),
            size = Size(bodyW * 0.52f, bodyH * 0.64f),
            blendMode = BlendMode.Plus,
        )
        for (rib in -1..1) {
            val ribW = bodyW * (0.38f + 0.3f * (1 - abs(rib)))
            drawOval(
                color = palette[1].copy(alpha = 0.55f * alpha),
                topLeft = Offset(cx - ribW / 2f, bodyTop),
                size = Size(ribW, bodyH),
                style = art.strokeThin,
            )
        }
        val tasselSway = sin(t * 0.9f + index * 1.9f - 0.6f) * 3f * d
        for (strand in -2..2) {
            drawLine(
                color = palette[1].copy(alpha = 0.8f * alpha),
                start = Offset(
                    cx + strand * 2f * d,
                    bodyTop + bodyH + 3.5f * d,
                ),
                end = Offset(
                    cx + strand * 2.6f * d + tasselSway,
                    bodyTop + bodyH + 14f * d,
                ),
                strokeWidth = 1f * d,
            )
        }
    }
}

private fun DrawScope.drawRamadan(
    sim: SeasonalSim,
    palette: Array<Color>,
    art: SeasonalArt,
    alpha: Float,
) {
    val d = density
    val t = sim.timeSec
    drawStars(sim, palette, art, alpha, heightFraction = 0.85f, sparkleEvery = 3)
    drawMeteor(sim, palette[2], alpha)
    // Sabit emas berhalo di pojok kanan atas, berayun sangat halus,
    // ditemani satu bintang kilau kecil.
    val r = 18f * d
    val sway = sin(t * 0.5f) * 2f * d
    val cx = size.width - 42f * d + sway
    val cy = 60f * d
    drawCircle(
        color = palette[0].copy(alpha = 0.12f * alpha),
        radius = r * 2f,
        center = Offset(cx, cy),
        blendMode = BlendMode.Plus,
    )
    withTransform({
        translate(cx, cy)
        scale(r, r, pivot = Offset.Zero)
    }) {
        drawPath(art.crescent, palette[0].copy(alpha = 0.92f * alpha))
    }
    val starR = 6f * d *
        (0.85f + 0.15f * sin(t * 1.8f))
    withTransform({
        translate(cx + r * 0.95f, cy - r * 0.75f)
        scale(starR, starR, pivot = Offset.Zero)
    }) {
        drawPath(art.sparkle, palette[2].copy(alpha = 0.85f * alpha))
    }
}

private fun DrawScope.drawEid(
    sim: SeasonalSim,
    palette: Array<Color>,
    art: SeasonalArt,
    alpha: Float,
) {
    val d = density
    val t = sim.timeSec
    drawStars(sim, palette, art, alpha, heightFraction = 0.8f, sparkleEvery = 4)
    drawMeteor(sim, palette[3], alpha)
    drawFireworks(sim, palette, alpha)
    // Tiga ketupat menggantung berhalo, anyaman bersarang.
    for (index in 0 until 3) {
        val fracX = 0.18f + index * 0.32f
        val sway = sin(t * 0.8f + index * 2.1f) * 3.5f * d
        val cx = fracX * size.width + sway
        val cy = (46f + (index % 2) * 17f) * d
        val half = 16f * d
        drawCircle(
            color = palette[0].copy(alpha = 0.10f * alpha),
            radius = half * 1.9f,
            center = Offset(cx, cy),
            blendMode = BlendMode.Plus,
        )
        drawLine(
            color = palette[0].copy(alpha = 0.65f * alpha),
            start = Offset(cx - sway, 0f),
            end = Offset(cx, cy - half),
            strokeWidth = 1f * d,
        )
        for (layer in 0..2) {
            val s = half * (1f - layer * 0.32f)
            withTransform({
                translate(cx, cy)
                scale(s, s, pivot = Offset.Zero)
            }) {
                if (layer == 0) {
                    drawPath(
                        art.diamond,
                        palette[1].copy(alpha = 0.6f * alpha),
                    )
                }
                drawPath(
                    art.diamond,
                    palette[0].copy(alpha = 0.85f * alpha),
                    style = art.strokeDiamondUnit,
                )
            }
        }
        drawLine(
            color = palette[0].copy(alpha = 0.85f * alpha),
            start = Offset(cx - 6f * d, cy - half - 5f * d),
            end = Offset(cx, cy - half),
            strokeWidth = 1.6f * d,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = palette[0].copy(alpha = 0.85f * alpha),
            start = Offset(cx + 6f * d, cy - half - 5f * d),
            end = Offset(cx, cy - half),
            strokeWidth = 1.6f * d,
            cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.drawValentine(
    sim: SeasonalSim,
    palette: Array<Color>,
    art: SeasonalArt,
    alpha: Float,
) {
    val d = density
    val t = sim.timeSec
    // Hati dua lapisan: jauh kecil/redup, dekat besar/terang;
    // sebagian outline saja, berdenyut dan bergoyang halus.
    for (i in 0 until sim.ambientCount) {
        val o = i * 8
        val near = sim.ambient[o + 7] > 0.5f
        val x = (sim.ambient[o] +
            sin(t * 0.8f + sim.ambient[o + 4]) *
            (if (near) 8f else 5f)) * d
        val y = sim.ambient[o + 1] * d
        val pulse = 1f + 0.07f * sin(t * 2f + sim.ambient[o + 4])
        val r = sim.ambient[o + 2] * pulse * d
        val color = palette[sim.ambient[o + 5].toInt() % palette.size]
        val a = (if (near) 0.62f else 0.38f) * alpha
        withTransform({
            translate(x, y)
            rotate(
                sin(t * 0.9f + sim.ambient[o + 4]) * 9f,
                pivot = Offset.Zero,
            )
            scale(r, r, pivot = Offset.Zero)
        }) {
            if (i % 4 == 3) {
                drawPath(
                    art.heart,
                    color.copy(alpha = a),
                    style = art.strokeHeartUnit,
                )
            } else {
                drawPath(art.heart, color.copy(alpha = a))
            }
        }
    }
}

private fun DrawScope.drawIndependence(
    sim: SeasonalSim,
    palette: Array<Color>,
    art: SeasonalArt,
    alpha: Float,
) {
    val d = density
    val t = sim.timeSec
    // Confetti merah-putih jatuh dengan flip 3D (skala X cosinus)
    // dan goyangan — bukan persegi datar berputar saja.
    for (i in 0 until sim.ambientCount) {
        val o = i * 8
        val x = (sim.ambient[o] +
            sin(t * 0.9f + sim.ambient[o + 4]) * 7f) * d
        val y = sim.ambient[o + 1] * d
        val w = sim.ambient[o + 2] * d
        val flip = abs(
            cos(t * (2.2f + abs(sim.ambient[o + 6]) * 2f) +
                sim.ambient[o + 4]),
        ).coerceAtLeast(0.12f)
        withTransform({
            translate(x, y)
            rotate(
                (t * 55f * sim.ambient[o + 6] +
                    sim.ambient[o + 4] * 57f) % 360f,
                pivot = Offset.Zero,
            )
            scale(flip, 1f, pivot = Offset.Zero)
        }) {
            drawRect(
                color = palette[sim.ambient[o + 5].toInt() % palette.size]
                    .copy(alpha = 0.78f * alpha),
                topLeft = Offset(-w / 2f, -w / 3.2f),
                size = Size(w, w / 1.6f),
            )
        }
    }
    // Umbul-umbul merah-putih dua lengkungan, berkibar per bendera.
    val flags = 16
    var prevX = 0f
    var prevY = 4f * d
    for (i in 0 until flags) {
        val frac0 = i.toFloat() / flags
        val frac1 = (i + 1).toFloat() / flags
        val ax = frac0 * size.width
        val ay = (4f + 19f *
            sin(PI.toFloat() * ((frac0 * 2f) % 1f))) * d
        val bx = frac1 * size.width
        val by = (4f + 19f *
            sin(PI.toFloat() * ((frac1 * 2f) % 1f))) * d
        drawLine(
            color = palette[1].copy(alpha = 0.45f * alpha),
            start = Offset(prevX, prevY),
            end = Offset(ax, ay),
            strokeWidth = 1f * d,
        )
        val flutter = 0.82f + 0.18f * sin(t * 3.2f + i * 0.9f)
        withTransform({
            translate((ax + bx) / 2f, (ay + by) / 2f)
            scale(bx - ax, 16f * d * flutter, pivot = Offset.Zero)
        }) {
            drawPath(
                art.flag,
                palette[i % palette.size].copy(alpha = 0.85f * alpha),
            )
        }
        prevX = bx
        prevY = by
    }
}

private fun DrawScope.drawHalloween(
    sim: SeasonalSim,
    palette: Array<Color>,
    art: SeasonalArt,
    alpha: Float,
) {
    val d = density
    val t = sim.timeSec
    drawStars(sim, palette, art, alpha, heightFraction = 0.7f, sparkleEvery = 5)
    drawMeteor(sim, palette[2], alpha)
    // Bulan sabit pucat berhalo pojok kanan atas.
    val moonR = 16f * d
    val moonX = size.width - 40f * d
    val moonY = 56f * d
    drawCircle(
        color = palette[2].copy(alpha = 0.10f * alpha),
        radius = moonR * 2f,
        center = Offset(moonX, moonY),
        blendMode = BlendMode.Plus,
    )
    withTransform({
        translate(moonX, moonY)
        scale(moonR, moonR, pivot = Offset.Zero)
    }) {
        drawPath(art.crescent, palette[2].copy(alpha = 0.7f * alpha))
    }
    // Tiga kelelawar melintas perlahan, sayap mengepak, jalur
    // naik-turun; membungkus dari kanan kembali ke kiri.
    for (batIndex in 0 until 3) {
        val travel = ((t * 0.016f * (batIndex + 1)) +
            batIndex * 0.37f) % 1.2f - 0.1f
        val cx = travel * size.width
        val cy = size.height * (0.1f + batIndex * 0.07f) +
            sin(t * 1.1f + batIndex * 2f) * 7f * d
        val flap = 1f + sin(t * 7f + batIndex * 1.7f) * 0.45f
        val s = 14f * d
        withTransform({
            translate(cx, cy)
            scale(s, s * flap, pivot = Offset.Zero)
        }) {
            drawPath(art.bat, palette[1].copy(alpha = 0.65f * alpha))
        }
    }
    // Kabut tipis melayang di dasar layar.
    for (i in 0 until 5) {
        val drift = (i * 0.23f + t * 0.008f * (1 + i % 2)) % 1.25f - 0.12f
        val cx = drift * size.width
        val cy = size.height - (24f + (i % 3) * 15f) * d
        drawOval(
            color = palette[1].copy(alpha = 0.07f * alpha),
            topLeft = Offset(cx - 95f * d, cy - 22f * d),
            size = Size(190f * d, 44f * d),
        )
    }
    // Labu di dua pojok bawah, mata menyala berkedip seperti lilin.
    for (side in 0..1) {
        val cx = if (side == 0) 27f * d else size.width - 27f * d
        val cy = size.height - 21f * d
        val w = 46f * d
        val h = 36f * d
        drawOval(
            color = palette[0].copy(alpha = 0.85f * alpha),
            topLeft = Offset(cx - w / 2f, cy - h / 2f),
            size = Size(w, h),
        )
        for (rib in -1..1) {
            val ribW = w * (0.4f + 0.28f * (1 - abs(rib)))
            drawOval(
                color = Color(0xFF8A4B1F).copy(alpha = 0.55f * alpha),
                topLeft = Offset(cx - ribW / 2f, cy - h / 2f),
                size = Size(ribW, h),
                style = art.strokeRib,
            )
        }
        drawRect(
            color = Color(0xFF4A6741).copy(alpha = 0.9f * alpha),
            topLeft = Offset(cx - 2.5f * d, cy - h / 2f - 6f * d),
            size = Size(5f * d, 7f * d),
        )
        val flicker = 0.68f + 0.32f *
            sin(t * 9f + side * 2.3f) * sin(t * 5.7f + side)
        for (eyeSide in -1..1 step 2) {
            val ex = cx + eyeSide * 8.5f * d
            val ey = cy - 3f * d
            val eyeS = 4.2f * d
            withTransform({
                translate(ex, ey)
                scale(eyeS, eyeS, pivot = Offset.Zero)
            }) {
                drawPath(
                    art.eye,
                    palette[2].copy(alpha = 0.9f * flicker * alpha),
                )
            }
        }
    }
}
