package com.app.euristic.ui

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.view.WindowManager
import kotlin.math.roundToInt

/**
 * Device-class adaptation for the expensive glass effects.
 *
 * The liquid-glass chrome (backdrop blur + lens refraction) is the
 * app's main GPU cost. On weak devices it is reduced automatically --
 * smaller blur radius, no vibrancy, no lens refraction shader, slower
 * ambient animation clocks. RAM + core count alone misclassify the
 * user's Redmi Note 13: 8 GB / 8 cores reads FULL, but its Helio G99
 * (Mali-G57 MC2) has to push a 1080x2400 120 Hz panel, and three
 * blur+vibrancy chrome surfaces re-sample the full-screen recorded
 * layer on every scroll/flame/EQ frame. So the SoC caps the tier:
 * known weak-GPU SoCs (Helio G85-G100, older Snapdragon 6xx, Exynos
 * 850/1280, Unisoc T6xx) top out at MEDIUM -- blur stays, vibrancy
 * and the inner-shadow pass go, ambient clocks slow a step, and the
 * navbar lens refraction (the visual identity) is kept. Tier is
 * detected once per process; the policy itself is pure/unit-tested.
 */
enum class DeviceTier { LOW, MEDIUM, FULL }

object DeviceTierPolicy {
    fun tierFor(
        totalMemMb: Long,
        lowRamDevice: Boolean,
        cores: Int,
        soc: String = "",
    ): DeviceTier {
        val base = when {
            lowRamDevice || totalMemMb in 1..3072L ||
                (totalMemMb in 1..4096L && cores <= 4) -> DeviceTier.LOW
            totalMemMb in 1..6144L || cores <= 6 -> DeviceTier.MEDIUM
            else -> DeviceTier.FULL
        }
        val cap = socTierCap(soc)
        return if (cap != null && cap.ordinal < base.ordinal) cap else base
    }

    /** Weak-GPU SoCs cap the tier however much RAM/cores they ship
     *  with. Matched on SOC_MODEL / HARDWARE / BOARD strings
     *  (e.g. Redmi Note 13 reports MT6789 / mt6789). Very weak GPUs
     *  (Mali-G52/T720, Adreno 5xx class) cap at LOW: no lens shader at
     *  all, smallest blur, slowest ambient clocks. */
    fun socTierCap(soc: String): DeviceTier? {
        val s = soc.lowercase()
        if (s.isBlank()) return null
        val veryWeak = listOf(
            // Helio A22/P22/P35/G25/G35, Snapdragon 425/450/625/632,
            // Exynos 7870/7884, Unisoc SC9863/UMS312 class
            "mt6761", "mt6762", "mt6765", "mt6739", "mt6750",
            "msm8917", "msm8937", "sdm450", "sdm625", "sdm632",
            "exynos7870", "exynos7884", "sc9863", "ums312",
        )
        if (veryWeak.any { it in s }) return DeviceTier.LOW
        val weak = listOf(
            // MediaTek Helio G85/G88/G91/G96/G99/G100 + Dimensity 700/810 class
            "mt6768", "mt6769", "mt6779", "mt6781", "mt6789", "mt6833", "mt6853",
            "helio g85", "helio g88", "helio g91", "helio g96", "helio g99",
            "helio g100", "helio g81", "helio g80", "helio g95",
            // Snapdragon 4xx/6xx (680/695/662/665/730 class and below)
            "sm6115", "sm6125", "sm6225", "sm6375", "sm4450", "sdm660", "sdm665",
            "sm4375", "sm4350", "sm4250",
            // Exynos 850 / 1280 / 1330 class
            "exynos850", "exynos 850", "s5e8825", "s5e8535", "exynos1280",
            "exynos 1280",
            // Unisoc T606/T612/T618/T700 class
            "ums9230", "ums512", "t606", "t612", "t618",
        )
        return if (weak.any { it in s }) DeviceTier.MEDIUM else null
    }

    /** Backdrop blur radius per glass surface. */
    // Underwater blur (user 2026-12-29) but Gemini audit 2027-01-01:
    // 20dp MEDIUM re-blurred the full-screen recorded layer on every
    // scroll/flame/EQ frame on G99. 12dp (10dp at 60Hz) still reads
    // submerged at pill size with the tint+specular carrying depth.
    // Kyant0 backdrop official-example pattern (user 2027-01-01:
    // liquid glass must be clear/vivid, don't invent blur): small
    // blur (their example 4dp) + vibrancy + low-alpha surface, so
    // colours behind stay alive instead of a flat dark wash. Small
    // radius is also cheaper than the old 12/32dp submerged blur.
    fun glassBlurDp(tier: DeviceTier): Float = when (tier) {
        DeviceTier.LOW -> 4f
        DeviceTier.MEDIUM -> 6f
        DeviceTier.FULL -> 8f
    }

    /**
     * 60Hz panels have a 16.7ms frame budget but half the motion
     * samples of 120Hz, so every dropped frame reads twice as
     * rough. Weak/mid GPUs on 60Hz therefore spend less per frame
     * on backdrop blur (still submerged-looking at pill size) so
     * scroll/animation frames actually land every vsync -- the
     * closest a 60Hz panel gets to the 120Hz feel. FULL keeps the
     * full blur at any refresh rate.
     */
    fun glassBlurDp(tier: DeviceTier, refreshHz: Float): Float =
        if (refreshHz in 1f..61f) {
            when (tier) {
                DeviceTier.LOW -> 4f
                DeviceTier.MEDIUM -> 5f
                DeviceTier.FULL -> 8f
            }
        } else {
            glassBlurDp(tier)
        }

    /** Vibrancy is a second colour pass over the blurred backdrop:
     *  FULL only. On MEDIUM (G99 class) it cost one extra full-surface
     *  pass on each of navbar bar / search / mini-player per frame the
     *  recorded layer changed, for a saturation lift the tint already
     *  approximates. */
    fun glassVibrancy(tier: DeviceTier): Boolean = tier != DeviceTier.LOW

    /** Inner shadow is another SDF pass per glass surface: FULL only.
     *  It was `tier != LOW`, so MEDIUM (G99) silently kept it on all
     *  four always-on chrome surfaces despite every call-site comment
     *  saying FULL-only -- one of the passes the user still felt as
     *  lag. The specular gradient + highlight rim carry the depth. */
    fun glassInnerShadow(tier: DeviceTier): Boolean = tier == DeviceTier.FULL

    /** Lens refraction (SDF shader) is the priciest glass pass. Kept
     *  on MEDIUM for the ONE moving surface that is the visual
     *  identity: the navbar lens indicator. */
    fun lensRefraction(tier: DeviceTier): Boolean = tier != DeviceTier.LOW

    /** Refraction on STATIC chrome (navbar bar, search circle,
     *  mini-player, glass icon buttons): FULL only, and every static
     *  caller now passes refract=false (liquidGlass defaults it off),
     *  so no tier pays the extra lens SDF passes (bar ~300x64dp,
     *  search 64x64dp, mini ~360x62dp) on frames the recorded layer
     *  changes (scroll/flame/EQ). This gate remains as the tier cap
     *  for any future caller that explicitly opts in. Blur radius,
     *  tint, specular, rim and the chromatic edge carry the
     *  submerged-glass look; only edge bending on surfaces that
     *  never move goes. The moving navbar lens keeps its own
     *  refraction via [lensRefraction]. */
    fun staticChromeRefraction(tier: DeviceTier): Boolean =
        tier == DeviceTier.FULL

    /** Ambient animation clocks (flame / EQ bars) per tier. */
    // Every flame/EQ tick redraws inside the recorded backdrop layer
    // and re-runs the chrome blur passes above it, so MEDIUM ticks
    // slower too (flame ~15fps, EQ ~20fps; periods are 0.9-2.6s, so
    // both read the same, and each tick re-runs every chrome pass).
    // 40fps verdict 2027-01-01: MEDIUM ambient clocks drop another
    // step (flame ~10fps, EQ ~12fps). Periods are 0.9-2.6s, so the
    // motion reads the same; each tick is one less full-tree
    // invalidation competing with scroll at 120Hz.
    fun flameFrameMs(tier: DeviceTier): Long = when (tier) {
        DeviceTier.LOW -> 100L
        DeviceTier.MEDIUM -> 100L
        DeviceTier.FULL -> 42L
    }

    fun eqTickMs(tier: DeviceTier): Long = when (tier) {
        DeviceTier.LOW -> 83L
        DeviceTier.MEDIUM -> 83L
        DeviceTier.FULL -> 33L
    }

    /**
     * Align an ambient clock to whole display frames: a 42ms tick on
     * a 120Hz panel (8.33ms frames) lands mid-frame and judders;
     * 5 frames = 41.7ms is the same rate, vsync-clean. FULL on
     * 120Hz ticks every 4 frames (33ms, ~30fps ambient), MEDIUM
     * every 5, LOW every 8 -- smooth motion, fewer backdrop
     * re-records than per-vsync updates.
     */
    fun ambientTickMs(tier: DeviceTier, refreshHz: Float, baseMs: Long): Long {
        if (refreshHz <= 0f) return baseMs
        val frameMs = 1000f / refreshHz
        val frames = (baseMs / frameMs).roundToInt().coerceAtLeast(1)
        return (frames * frameMs).toLong().coerceAtLeast(1L)
    }

    fun flameFrameMs(tier: DeviceTier, refreshHz: Float): Long =
        ambientTickMs(tier, refreshHz, flameFrameMs(tier))

    fun eqTickMs(tier: DeviceTier, refreshHz: Float): Long =
        ambientTickMs(tier, refreshHz, eqTickMs(tier))

    /** Chrome drop-shadow radius. Shadow is a blurred SDF pass per
     *  glass surface; MEDIUM/LOW shrink it (the tint + specular edge
     *  carry the separation, the shadow only grounds the pill). */
    fun chromeShadowDp(tier: DeviceTier): Float = when (tier) {
        DeviceTier.LOW -> 8f
        DeviceTier.MEDIUM -> 10f
        DeviceTier.FULL -> 14f
    }

    /** Navbar lens shadow: same reasoning, one step larger because
     *  the lens floats above the bar. */
    fun lensShadowDp(tier: DeviceTier): Float = when (tier) {
        DeviceTier.LOW -> 10f
        DeviceTier.MEDIUM -> 12f
        DeviceTier.FULL -> 16f
    }

    /** Lyric neighbour blur scale. Each blurred line is its own
     *  RenderEffect layer re-rendered on every karaoke frame and
     *  every follow-scroll frame; the dimming alpha (unchanged on
     *  every tier) carries most of the depth cue, so MEDIUM/LOW drop the effect entirely. FULL is untouched:
     *  the reference look is the FULL look. */
    fun lyricsBlurScale(tier: DeviceTier): Float = when (tier) {
        DeviceTier.LOW -> 0f
        DeviceTier.MEDIUM -> 0f
        DeviceTier.FULL -> 1f
    }

    /** Now Playing full-bleed artwork decode cap. The cover sits
     *  under a 0.45-0.88 black gradient, so 720px on MEDIUM is
     *  indistinguishable from 960px but decodes/uploads 44% fewer
     *  pixels -- paid twice per track change (crossfade pair) plus
     *  the swipe-neighbour preview. */
    fun npArtworkPx(tier: DeviceTier): Int = when (tier) {
        DeviceTier.LOW -> 640
        DeviceTier.MEDIUM -> 720
        DeviceTier.FULL -> 960
    }

    /** Mini-player artwork decode cap: 48dp at 2.75x density is
     *  132px, so 160px stays sharp on MEDIUM/LOW. */
    fun miniArtworkPx(tier: DeviceTier): Int = when (tier) {
        DeviceTier.LOW -> 144
        DeviceTier.MEDIUM -> 160
        DeviceTier.FULL -> 192
    }

    /** Interpolated-position update interval for the karaoke fill.
     *  0 = every display frame (FULL, 120Hz panels keep 120fps).
     *  MEDIUM caps at ~60fps: the fill clip moves sub-pixel per
     *  8ms step, but every update invalidates the active line's
     *  draw plus the blurred neighbours above the backdrop. */
    fun positionFrameMs(tier: DeviceTier): Long = when (tier) {
        DeviceTier.LOW -> 33L
        DeviceTier.MEDIUM -> 16L
        DeviceTier.FULL -> 0L
    }

    /** Never update karaoke position faster than the panel can
     *  show it: FULL on 60Hz caps at one update per frame. */
    fun positionFrameMs(tier: DeviceTier, refreshHz: Float): Long =
        if (refreshHz in 1f..61f && tier == DeviceTier.FULL) {
            16L
        } else {
            positionFrameMs(tier)
        }

    /** Window blur-behind radius for glass dialogs/sheets (iOS 26
     *  alert look, Auvalys reference 2026-12-31). This is ONE
     *  compositor pass over the static window behind, not a Compose
     *  backdrop re-record: the page underneath does not redraw while
     *  a dialog is up, so MEDIUM (G99) affords a strong radius.
     *  LOW gets 0 = no blur flag at all and the dialog surface
     *  falls back to a near-opaque tint (see GlassDialog). */
    fun dialogBlurDp(tier: DeviceTier): Float = when (tier) {
        DeviceTier.LOW -> 0f
        DeviceTier.MEDIUM -> 20f
        DeviceTier.FULL -> 28f
    }
}

object DeviceTierDetector {
    @Volatile
    private var cached: DeviceTier? = null

    @Volatile
    private var cachedRefreshHz: Float = 0f

    /** Panel refresh rate (60/90/120Hz), detected once. */
    fun refreshHz(context: Context): Float {
        if (cachedRefreshHz > 0f) return cachedRefreshHz
        val hz = runCatching {
            val wm = context.getSystemService(WindowManager::class.java)
            @Suppress("DEPRECATION")
            wm?.defaultDisplay?.refreshRate ?: 60f
        }.getOrDefault(60f)
        cachedRefreshHz = if (hz > 0f) hz else 60f
        return cachedRefreshHz
    }

    fun tier(context: Context): DeviceTier {
        cached?.let { return it }
        val detected = runCatching {
            val am = context.getSystemService(ActivityManager::class.java)
            val info = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(info)
            val soc = listOf(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Build.SOC_MODEL.orEmpty()
                } else {
                    ""
                },
                Build.HARDWARE.orEmpty(),
                Build.BOARD.orEmpty(),
            ).joinToString(" ")
            DeviceTierPolicy.tierFor(
                totalMemMb = info.totalMem / (1024L * 1024L),
                lowRamDevice = am?.isLowRamDevice == true,
                cores = Runtime.getRuntime().availableProcessors(),
                soc = soc,
            )
        }.getOrDefault(DeviceTier.FULL)
        cached = detected
        return detected
    }
}
