package com.app.euristic.ui

import android.os.SystemClock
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
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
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
import kotlin.math.cos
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
 * Titik pasang untuk RootScreen: render overlay musiman memenuhi
 * layar. Taruh sebagai lapisan teratas di Box root (di atas konten,
 * di bawah dialog bila ada) — overlay tidak mengonsumsi sentuhan.
 *
 *     Box(Modifier.fillMaxSize()) {
 *         // ... konten root ...
 *         SeasonalThemeHost(settings, settings.reduceMotion)
 *     }
 */
@Composable
fun SeasonalThemeHost(settings: EuristicSettings, reduceMotion: Boolean) {
    val theme = rememberSeasonalTheme(
        mode = settings.seasonalMode,
        previewOverride = settings.seasonalPreview,
        reduceMotion = reduceMotion,
    )
    if (theme != SeasonalTheme.NONE) {
        SeasonalOverlay(theme = theme, reduceMotion = reduceMotion)
    }
}

// ---------------------------------------------------------------------
// Overlay canvas
// ---------------------------------------------------------------------

/** Satu partikel dekorasi; semua acak ditentukan sekali di remember. */
private class SeasonalParticle(
    val x: Float,
    val y: Float,
    val size: Float,
    val speed: Float,
    val phase: Float,
    val colorIndex: Int,
    val spin: Float,
)

private const val PARTICLE_COUNT = 36

/** Palet aksen per tema; alpha rendah diterapkan saat menggambar. */
private fun seasonalPalette(theme: SeasonalTheme): List<Color> = when (theme) {
    SeasonalTheme.NONE -> emptyList()
    SeasonalTheme.CHRISTMAS -> listOf(
        Color(0xFFF4EFEA), Color(0xFFE5A93C), Color(0xFF7FB069),
        Color(0xFFD64545),
    )
    SeasonalTheme.NEW_YEAR -> listOf(
        Color(0xFFE5A93C), Color(0xFFE67E45), Color(0xFFF4EFEA),
        Color(0xFF7FB069), Color(0xFFE88CA0),
    )
    SeasonalTheme.IMLEK -> listOf(
        Color(0xFFD64545), Color(0xFFE5A93C), Color(0xFFF2C14E),
    )
    SeasonalTheme.RAMADAN -> listOf(
        Color(0xFFF2C14E), Color(0xFF4CAF7D), Color(0xFFF4EFEA),
    )
    SeasonalTheme.EID_FITRI -> listOf(
        Color(0xFFD9B45B), Color(0xFF4CAF7D), Color(0xFFF4EFEA),
    )
    SeasonalTheme.VALENTINE -> listOf(
        Color(0xFFE88CA0), Color(0xFFD6456B), Color(0xFFF2B8C6),
    )
    SeasonalTheme.INDEPENDENCE_ID -> listOf(
        Color(0xFFD64545), Color(0xFFF4EFEA),
    )
    SeasonalTheme.HALLOWEEN -> listOf(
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

/**
 * Dekorasi musiman satu Canvas memenuhi layar. Tanpa pointerInput:
 * sentuhan tembus ke konten di bawahnya. Animasi hanya berjalan
 * bila tema aktif dan reduce-motion mati, berhenti saat lifecycle
 * di bawah STARTED, dibatasi ±30fps (gerakan dekorasi lambat; pola
 * yang sama dengan StreakFlame) dan jam frame dibaca di fase draw
 * saja sehingga tidak ada recompose per frame. Reduce-motion =
 * satu gambar statis. Partikel ±36, dialokasikan di remember.
 */
@Composable
fun SeasonalOverlay(theme: SeasonalTheme, reduceMotion: Boolean) {
    if (theme == SeasonalTheme.NONE) return
    val particles = remember(theme) {
        val random = Random(theme.ordinal * 7919 + 17)
        List(PARTICLE_COUNT) {
            SeasonalParticle(
                x = random.nextFloat(),
                y = random.nextFloat(),
                size = 0.6f + random.nextFloat() * 0.9f,
                speed = 0.5f + random.nextFloat(),
                phase = random.nextFloat() * (2f * PI.toFloat()),
                colorIndex = random.nextInt(8),
                spin = (random.nextFloat() - 0.5f) * 2f,
            )
        }
    }
    val palette = remember(theme) { seasonalPalette(theme) }
    val crescent = remember { crescentPath() }
    val heart = remember { heartPath() }
    val sparkle = remember { sparklePath() }
    val diamond = remember { diamondPath() }
    val flag = remember { flagPath() }
    val bat = remember { batPath() }
    val eye = remember { eyePath() }

    val clock = remember { mutableLongStateOf(0L) }
    // Gerbang lifecycle pola StreakFlame: animasi hanya saat STARTED
    // ke atas, berhenti total saat aplikasi ke latar.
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
    LaunchedEffect(theme, reduceMotion, started) {
        if (reduceMotion || !started) return@LaunchedEffect
        var lastMs = -1L
        while (true) {
            val frame = withFrameMillis { it }
            if (lastMs < 0L || frame - lastMs >= 33L) {
                lastMs = frame
                clock.longValue = frame
            }
            // Tidur sampai tick berikutnya alih-alih bangun tiap
            // vsync hanya untuk membandingkan timestamp.
            val remaining = 33L - (frame - lastMs)
            if (remaining > 17L) delay(remaining - 16L)
        }
    }

    Canvas(Modifier.fillMaxSize()) {
        // Reduce-motion: fase tetap yang dekorasinya terlihat utuh.
        val t = if (reduceMotion) {
            8f
        } else {
            (clock.longValue % 3_600_000L) / 1000f
        }
        when (theme) {
            SeasonalTheme.NONE -> Unit
            SeasonalTheme.CHRISTMAS ->
                drawChristmas(t, particles, palette)
            SeasonalTheme.NEW_YEAR ->
                drawNewYear(t, particles, palette)
            SeasonalTheme.IMLEK ->
                drawImlek(t, particles, palette)
            SeasonalTheme.RAMADAN ->
                drawRamadan(t, particles, palette, crescent, sparkle)
            SeasonalTheme.EID_FITRI ->
                drawEid(t, particles, palette, sparkle, diamond)
            SeasonalTheme.VALENTINE ->
                drawValentine(t, particles, palette, heart)
            SeasonalTheme.INDEPENDENCE_ID ->
                drawIndependence(t, particles, palette, flag)
            SeasonalTheme.HALLOWEEN ->
                drawHalloween(t, particles, palette, crescent, bat, eye)
        }
    }
}

/** Posisi jatuh berulang 0..1 dari fase awal + kecepatan. */
private fun fallingY(p: SeasonalParticle, t: Float, rate: Float): Float {
    val v = p.y + t * rate * p.speed
    return v - kotlin.math.floor(v)
}

private fun risingY(p: SeasonalParticle, t: Float, rate: Float): Float =
    1f - fallingY(p, t, rate)

private fun DrawScope.drawChristmas(
    t: Float,
    particles: List<SeasonalParticle>,
    palette: List<Color>,
) {
    // Salju jatuh pelan dengan goyangan.
    for (p in particles) {
        val x = (p.x + sin(t * 0.7f + p.phase) * 0.012f) * size.width
        val y = fallingY(p, t, 0.018f) * size.height
        drawCircle(
            color = palette[0].copy(alpha = 0.35f),
            radius = 1.6.dp.toPx() * p.size,
            center = Offset(x, y),
        )
    }
    // Lampu gantung dua lengkungan di tepi atas, berkedip lembut.
    val bulbs = 18
    var prev: Offset? = null
    for (i in 0..bulbs) {
        val frac = i.toFloat() / bulbs
        val sag = sin(PI.toFloat() * ((frac * 2f) % 1f))
        val point = Offset(
            frac * size.width,
            (6f + 20f * sag).dp.toPx(),
        )
        prev?.let {
            drawLine(
                color = palette[2].copy(alpha = 0.35f),
                start = it, end = point, strokeWidth = 1.dp.toPx(),
            )
        }
        if (i in 1 until bulbs) {
            val twinkle = 0.45f + 0.3f * sin(t * 2.2f + i * 1.7f)
            drawCircle(
                color = palette[1 + (i % 3)].copy(alpha = twinkle),
                radius = 2.6.dp.toPx(),
                center = point + Offset(0f, 3.dp.toPx()),
            )
        }
        prev = point
    }
}

private fun DrawScope.drawNewYear(
    t: Float,
    particles: List<SeasonalParticle>,
    palette: List<Color>,
) {
    // Confetti berputar jatuh.
    for (p in particles) {
        val x = (p.x + sin(t * 0.9f + p.phase) * 0.015f) * size.width
        val y = fallingY(p, t, 0.03f) * size.height
        val w = 5.dp.toPx() * p.size
        withTransform({
            translate(x, y)
            rotate((t * 90f * p.spin + p.phase * 57f) % 360f, pivot = Offset.Zero)
        }) {
            drawRect(
                color = palette[p.colorIndex % palette.size]
                    .copy(alpha = 0.5f),
                topLeft = Offset(-w / 2f, -w / 4f),
                size = Size(w, w / 2f),
            )
        }
    }
    // Tiga kembang api bergantian mekar di sepertiga atas.
    val centers = listOf(
        Offset(size.width * 0.22f, size.height * 0.16f),
        Offset(size.width * 0.78f, size.height * 0.12f),
        Offset(size.width * 0.52f, size.height * 0.24f),
    )
    centers.forEachIndexed { index, center ->
        val cycle = ((t * 0.22f) + index * 0.37f) % 1f
        val radius = cycle * 54.dp.toPx()
        val alpha = (1f - cycle) * 0.65f
        val color = palette[index % palette.size]
        for (ray in 0 until 10) {
            val angle = ray * (2f * PI.toFloat() / 10f) + index
            val dir = Offset(cos(angle), sin(angle))
            drawLine(
                color = color.copy(alpha = alpha),
                start = center + dir * (radius * 0.55f),
                end = center + dir * radius,
                strokeWidth = 1.6.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = color.copy(alpha = alpha),
                radius = 1.8.dp.toPx(),
                center = center + dir * radius,
            )
        }
    }
}

private fun DrawScope.drawImlek(
    t: Float,
    particles: List<SeasonalParticle>,
    palette: List<Color>,
) {
    // Serbuk emas naik pelan.
    for (p in particles) {
        val x = (p.x + sin(t * 0.6f + p.phase) * 0.01f) * size.width
        val y = risingY(p, t, 0.014f) * size.height
        drawCircle(
            color = palette[1 + (p.colorIndex % 2)].copy(alpha = 0.4f),
            radius = 1.7.dp.toPx() * p.size,
            center = Offset(x, y),
        )
    }
    // Empat lampion menggantung di tepi atas, bergoyang halus.
    val lanternXs = listOf(0.14f, 0.38f, 0.62f, 0.86f)
    lanternXs.forEachIndexed { index, fracX ->
        val sway = sin(t * 0.9f + index * 1.9f) * 4.dp.toPx()
        val cx = fracX * size.width + sway
        val top = (index % 2) * 18.dp.toPx()
        val bodyW = 30.dp.toPx()
        val bodyH = 24.dp.toPx()
        val bodyTop = top + 16.dp.toPx()
        drawLine(
            color = palette[1].copy(alpha = 0.6f),
            start = Offset(cx - sway, 0f),
            end = Offset(cx, bodyTop),
            strokeWidth = 1.dp.toPx(),
        )
        // Tutup emas atas/bawah.
        drawRect(
            color = palette[1].copy(alpha = 0.85f),
            topLeft = Offset(cx - bodyW * 0.22f, bodyTop - 3.dp.toPx()),
            size = Size(bodyW * 0.44f, 3.5.dp.toPx()),
        )
        drawRect(
            color = palette[1].copy(alpha = 0.85f),
            topLeft = Offset(cx - bodyW * 0.22f, bodyTop + bodyH),
            size = Size(bodyW * 0.44f, 3.5.dp.toPx()),
        )
        // Badan merah + rusuk vertikal.
        drawOval(
            color = palette[0].copy(alpha = 0.8f),
            topLeft = Offset(cx - bodyW / 2f, bodyTop),
            size = Size(bodyW, bodyH),
        )
        for (rib in -1..1) {
            val ribW = bodyW * (0.36f + 0.3f * (1 - kotlin.math.abs(rib)))
            drawOval(
                color = palette[1].copy(alpha = 0.45f),
                topLeft = Offset(cx - ribW / 2f, bodyTop),
                size = Size(ribW, bodyH),
                style = Stroke(width = 1.dp.toPx()),
            )
        }
        // Rumbai bawah.
        for (strand in -2..2) {
            drawLine(
                color = palette[1].copy(alpha = 0.7f),
                start = Offset(cx + strand * 2.dp.toPx(), bodyTop + bodyH + 3.dp.toPx()),
                end = Offset(
                    cx + strand * 2.6.dp.toPx(),
                    bodyTop + bodyH + 13.dp.toPx(),
                ),
                strokeWidth = 1.dp.toPx(),
            )
        }
    }
}

private fun DrawScope.drawRamadan(
    t: Float,
    particles: List<SeasonalParticle>,
    palette: List<Color>,
    crescent: Path,
    sparkle: Path,
) {
    // Bintang berkelip.
    for (p in particles) {
        val twinkle = 0.25f + 0.35f *
            (0.5f + 0.5f * sin(t * 1.6f + p.phase * 3f))
        val r = 4.5.dp.toPx() * p.size
        withTransform({
            translate(p.x * size.width, p.y * size.height * 0.85f)
            scale(r, r, pivot = Offset.Zero)
        }) {
            drawPath(
                sparkle,
                palette[p.colorIndex % palette.size].copy(alpha = twinkle),
            )
        }
    }
    // Sabit emas di pojok kanan atas, berayun sangat halus.
    val r = 17.dp.toPx()
    val sway = sin(t * 0.5f) * 2.dp.toPx()
    val crescentX = size.width - 40.dp.toPx() + sway
    val crescentY = 58.dp.toPx()
    withTransform({
        translate(crescentX, crescentY)
        scale(r, r, pivot = Offset.Zero)
    }) {
        drawPath(crescent, palette[0].copy(alpha = 0.75f))
    }
}

private fun DrawScope.drawEid(
    t: Float,
    particles: List<SeasonalParticle>,
    palette: List<Color>,
    sparkle: Path,
    diamond: Path,
) {
    // Bintang emas/hijau berkelip (lebih jarang dari Ramadan).
    for (p in particles) {
        if (p.colorIndex % 2 != 0) continue
        val twinkle = 0.25f + 0.35f *
            (0.5f + 0.5f * sin(t * 1.4f + p.phase * 3f))
        val r = 4.dp.toPx() * p.size
        withTransform({
            translate(p.x * size.width, p.y * size.height * 0.8f)
            scale(r, r, pivot = Offset.Zero)
        }) {
            drawPath(
                sparkle,
                palette[p.colorIndex % palette.size].copy(alpha = twinkle),
            )
        }
    }
    // Tiga ketupat menggantung di tepi atas.
    val ketupatXs = listOf(0.18f, 0.5f, 0.82f)
    ketupatXs.forEachIndexed { index, fracX ->
        val sway = sin(t * 0.8f + index * 2.1f) * 3.dp.toPx()
        val cx = fracX * size.width + sway
        val cy = (44f + (index % 2) * 16f).dp.toPx()
        val half = 15.dp.toPx()
        drawLine(
            color = palette[0].copy(alpha = 0.6f),
            start = Offset(cx - sway, 0f),
            end = Offset(cx, cy - half),
            strokeWidth = 1.dp.toPx(),
        )
        // Badan belah ketupat + anyaman belah ketupat bersarang.
        for (layer in 0..2) {
            val s = half * (1f - layer * 0.32f)
            withTransform({
                translate(cx, cy)
                scale(s, s, pivot = Offset.Zero)
            }) {
                if (layer == 0) {
                    drawPath(diamond, palette[1].copy(alpha = 0.55f))
                }
                drawPath(
                    diamond,
                    palette[0].copy(alpha = 0.75f),
                    // Stroke ikut terskala; bagi supaya tetap ~1,2dp.
                    style = Stroke(width = 1.2.dp.toPx() / s),
                )
            }
        }
        // Pita kecil di atas.
        drawLine(
            color = palette[0].copy(alpha = 0.8f),
            start = Offset(cx - 6.dp.toPx(), cy - half - 5.dp.toPx()),
            end = Offset(cx, cy - half),
            strokeWidth = 1.6.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawLine(
            color = palette[0].copy(alpha = 0.8f),
            start = Offset(cx + 6.dp.toPx(), cy - half - 5.dp.toPx()),
            end = Offset(cx, cy - half),
            strokeWidth = 1.6.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.drawValentine(
    t: Float,
    particles: List<SeasonalParticle>,
    palette: List<Color>,
    heart: Path,
) {
    // Hati lembut melayang naik, berdenyut sangat halus.
    for (p in particles) {
        if (p.colorIndex % 3 == 0) continue
        val x = (p.x + sin(t * 0.8f + p.phase) * 0.014f) * size.width
        val y = risingY(p, t, 0.02f) * size.height
        val pulse = 1f + 0.08f * sin(t * 2f + p.phase)
        val r = 7.dp.toPx() * p.size * pulse
        withTransform({
            translate(x, y)
            scale(r, r, pivot = Offset.Zero)
        }) {
            drawPath(
                heart,
                palette[p.colorIndex % palette.size].copy(alpha = 0.4f),
            )
        }
    }
}

private fun DrawScope.drawIndependence(
    t: Float,
    particles: List<SeasonalParticle>,
    palette: List<Color>,
    flag: Path,
) {
    // Confetti merah-putih jatuh.
    for (p in particles) {
        val x = (p.x + sin(t * 0.9f + p.phase) * 0.015f) * size.width
        val y = fallingY(p, t, 0.028f) * size.height
        val w = 5.dp.toPx() * p.size
        withTransform({
            translate(x, y)
            rotate((t * 80f * p.spin + p.phase * 57f) % 360f, pivot = Offset.Zero)
        }) {
            drawRect(
                color = palette[p.colorIndex % palette.size]
                    .copy(alpha = 0.5f),
                topLeft = Offset(-w / 2f, -w / 4f),
                size = Size(w, w / 2f),
            )
        }
    }
    // Umbul-umbul segitiga merah-putih dua lengkungan di tepi atas.
    val flags = 16
    var prev: Offset? = null
    for (i in 0 until flags) {
        val frac0 = i.toFloat() / flags
        val frac1 = (i + 1).toFloat() / flags
        fun pointAt(frac: Float): Offset {
            val sag = sin(PI.toFloat() * ((frac * 2f) % 1f))
            return Offset(frac * size.width, (4f + 18f * sag).dp.toPx())
        }
        val a = pointAt(frac0)
        val b = pointAt(frac1)
        prev?.let {
            drawLine(
                color = palette[1].copy(alpha = 0.4f),
                start = it, end = a, strokeWidth = 1.dp.toPx(),
            )
        }
        val mid = Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)
        val flagH = 15.dp.toPx()
        withTransform({
            translate(mid.x, mid.y)
            scale(b.x - a.x, flagH, pivot = Offset.Zero)
        }) {
            drawPath(
                flag,
                palette[i % palette.size].copy(alpha = 0.75f),
            )
        }
        prev = b
    }
}

private fun DrawScope.drawHalloween(
    t: Float,
    particles: List<SeasonalParticle>,
    palette: List<Color>,
    crescent: Path,
    bat: Path,
    eye: Path,
) {
    // Bintang ungu/emas redup.
    for (p in particles) {
        if (p.colorIndex % 2 != 0) continue
        val twinkle = 0.18f + 0.25f *
            (0.5f + 0.5f * sin(t * 1.3f + p.phase * 3f))
        drawCircle(
            color = palette[1 + (p.colorIndex % 2)].copy(alpha = twinkle),
            radius = 1.6.dp.toPx() * p.size,
            center = Offset(p.x * size.width, p.y * size.height * 0.7f),
        )
    }
    // Bulan sabit pucat pojok kanan atas.
    val moonR = 15.dp.toPx()
    val moonX = size.width - 38.dp.toPx()
    val moonY = 54.dp.toPx()
    withTransform({
        translate(moonX, moonY)
        scale(moonR, moonR, pivot = Offset.Zero)
    }) {
        drawPath(crescent, palette[2].copy(alpha = 0.55f))
    }
    // Tiga kelelawar halus melintas perlahan, sayap mengepak.
    for (batIndex in 0 until 3) {
        val travel = ((t * 0.016f * (batIndex + 1)) + batIndex * 0.37f) % 1.2f - 0.1f
        val cx = travel * size.width
        val cy = size.height * (0.1f + batIndex * 0.07f) +
            sin(t * 1.1f + batIndex * 2f) * 6.dp.toPx()
        val flap = 1f + sin(t * 7f + batIndex * 1.7f) * 0.45f
        val s = 13.dp.toPx()
        withTransform({
            translate(cx, cy)
            scale(s, s * flap, pivot = Offset.Zero)
        }) {
            drawPath(bat, palette[1].copy(alpha = 0.55f))
        }
    }
    // Labu di dua pojok bawah, sebagian keluar layar.
    for (side in 0..1) {
        val cx = if (side == 0) 26.dp.toPx() else size.width - 26.dp.toPx()
        val cy = size.height - 20.dp.toPx()
        val w = 44.dp.toPx()
        val h = 34.dp.toPx()
        drawOval(
            color = palette[0].copy(alpha = 0.75f),
            topLeft = Offset(cx - w / 2f, cy - h / 2f),
            size = Size(w, h),
        )
        for (rib in -1..1) {
            val ribW = w * (0.4f + 0.28f * (1 - kotlin.math.abs(rib)))
            drawOval(
                color = Color(0xFF8A4B1F).copy(alpha = 0.5f),
                topLeft = Offset(cx - ribW / 2f, cy - h / 2f),
                size = Size(ribW, h),
                style = Stroke(width = 1.2.dp.toPx()),
            )
        }
        drawRect(
            color = Color(0xFF4A6741).copy(alpha = 0.85f),
            topLeft = Offset(cx - 2.5.dp.toPx(), cy - h / 2f - 6.dp.toPx()),
            size = Size(5.dp.toPx(), 7.dp.toPx()),
        )
        // Mata segitiga menyala lembut.
        for (eyeSide in -1..1 step 2) {
            val ex = cx + eyeSide * 8.dp.toPx()
            val ey = cy - 3.dp.toPx()
            val eyeS = 4.dp.toPx()
            withTransform({
                translate(ex, ey)
                scale(eyeS, eyeS, pivot = Offset.Zero)
            }) {
                drawPath(eye, palette[2].copy(alpha = 0.8f))
            }
        }
    }
}
