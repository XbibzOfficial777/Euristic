package com.app.euristic.ui

import android.app.ActivityManager
import android.content.Context
import android.os.Build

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

    /** Weak-GPU SoCs cap at MEDIUM however much RAM/cores they ship
     *  with. Matched on SOC_MODEL / HARDWARE / BOARD strings
     *  (e.g. Redmi Note 13 reports MT6789 / mt6789). */
    fun socTierCap(soc: String): DeviceTier? {
        val s = soc.lowercase()
        if (s.isBlank()) return null
        val weak = listOf(
            // MediaTek Helio G85/G88/G91/G96/G99/G100 + Dimensity 700/810 class
            "mt6768", "mt6769", "mt6779", "mt6781", "mt6789", "mt6833", "mt6853",
            "helio g85", "helio g88", "helio g91", "helio g96", "helio g99",
            "helio g100",
            // Snapdragon 4xx/6xx (680/695/662/665/730 class and below)
            "sm6115", "sm6125", "sm6225", "sm6375", "sm4450", "sdm660", "sdm665",
            // Exynos 850 / 1280 / 1330 class
            "exynos850", "exynos 850", "s5e8825", "s5e8535", "exynos1280",
            "exynos 1280",
            // Unisoc T606/T612/T618/T700 class
            "ums9230", "ums512", "ums312", "t606", "t612", "t618",
        )
        return if (weak.any { it in s }) DeviceTier.MEDIUM else null
    }

    /** Backdrop blur radius per glass surface. */
    fun glassBlurDp(tier: DeviceTier): Float = when (tier) {
        DeviceTier.LOW -> 4f
        DeviceTier.MEDIUM -> 5f
        DeviceTier.FULL -> 8f
    }

    /** Vibrancy is a second colour pass over the blurred backdrop:
     *  FULL only. On MEDIUM (G99 class) it cost one extra full-surface
     *  pass on each of navbar bar / search / mini-player per frame the
     *  recorded layer changed, for a saturation lift the tint already
     *  approximates. */
    fun glassVibrancy(tier: DeviceTier): Boolean = tier == DeviceTier.FULL

    /** Inner shadow is another SDF pass per glass surface. */
    fun glassInnerShadow(tier: DeviceTier): Boolean = tier == DeviceTier.FULL

    /** Lens refraction (SDF shader) is the priciest glass pass. */
    fun lensRefraction(tier: DeviceTier): Boolean = tier != DeviceTier.LOW

    /** Ambient animation clocks (flame / EQ bars) per tier. */
    // Every flame/EQ tick redraws inside the recorded backdrop layer
    // and re-runs the chrome blur passes above it, so MEDIUM ticks
    // slower too (flame ~20fps, EQ ~24fps; both read the same).
    fun flameFrameMs(tier: DeviceTier): Long = when (tier) {
        DeviceTier.LOW -> 66L
        DeviceTier.MEDIUM -> 50L
        DeviceTier.FULL -> 42L
    }

    fun eqTickMs(tier: DeviceTier): Long = when (tier) {
        DeviceTier.LOW -> 50L
        DeviceTier.MEDIUM -> 42L
        DeviceTier.FULL -> 33L
    }
}

object DeviceTierDetector {
    @Volatile
    private var cached: DeviceTier? = null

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
