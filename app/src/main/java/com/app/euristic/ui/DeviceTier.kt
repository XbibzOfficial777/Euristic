package com.app.euristic.ui

import android.app.ActivityManager
import android.content.Context

/**
 * Device-class adaptation for the expensive glass effects.
 *
 * The liquid-glass chrome (backdrop blur + lens refraction) is the
 * app's main GPU cost. On weak devices it is reduced automatically --
 * smaller blur radius, no vibrancy, no lens refraction shader, slower
 * ambient animation clocks -- while capable devices (the user's
 * Redmi Note 13: 8 GB / 8 cores) keep the full effect. Tier is
 * detected once per process from RAM + core count; the policy itself
 * is pure and unit-tested.
 */
enum class DeviceTier { LOW, MEDIUM, FULL }

object DeviceTierPolicy {
    fun tierFor(totalMemMb: Long, lowRamDevice: Boolean, cores: Int): DeviceTier = when {
        lowRamDevice || totalMemMb in 1..3072L ||
            (totalMemMb in 1..4096L && cores <= 4) -> DeviceTier.LOW
        totalMemMb in 1..6144L || cores <= 6 -> DeviceTier.MEDIUM
        else -> DeviceTier.FULL
    }

    /** Backdrop blur radius per glass surface. */
    fun glassBlurDp(tier: DeviceTier): Float = when (tier) {
        DeviceTier.LOW -> 4f
        DeviceTier.MEDIUM -> 6f
        DeviceTier.FULL -> 8f
    }

    /** Vibrancy is a second colour pass over the blurred backdrop. */
    fun glassVibrancy(tier: DeviceTier): Boolean = tier != DeviceTier.LOW

    /** Lens refraction (SDF shader) is the priciest glass pass. */
    fun lensRefraction(tier: DeviceTier): Boolean = tier != DeviceTier.LOW

    /** Ambient animation clocks (flame / EQ bars) per tier. */
    fun flameFrameMs(tier: DeviceTier): Long =
        if (tier == DeviceTier.LOW) 66L else 42L

    fun eqTickMs(tier: DeviceTier): Long =
        if (tier == DeviceTier.LOW) 50L else 33L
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
            DeviceTierPolicy.tierFor(
                totalMemMb = info.totalMem / (1024L * 1024L),
                lowRamDevice = am?.isLowRamDevice == true,
                cores = Runtime.getRuntime().availableProcessors(),
            )
        }.getOrDefault(DeviceTier.FULL)
        cached = detected
        return detected
    }
}
