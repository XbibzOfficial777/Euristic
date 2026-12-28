package com.app.euristic.ui

import com.app.euristic.shared.StreakLevel
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.max

/** Pure UI logic, unit-testable without Compose/Android. */

/** Magnification factor for a navbar tab under the liquid lens. */
fun lensMagnification(lensPosition: Float, tabIndex: Int): Float {
    val distance = abs(lensPosition - tabIndex)
    return 1f + 0.30f * max(0f, 1f - distance)
}

/** Vertical lift (dp) for a tab under the lens. */
fun lensLiftDp(lensPosition: Float, tabIndex: Int): Float {
    val distance = abs(lensPosition - tabIndex)
    return -7f * max(0f, 1f - distance)
}

/** Nearest tab index for a fractional lens position. */
fun nearestTab(position: Float, tabCount: Int): Int =
    position.toInt().let { base ->
        val frac = position - base
        (if (frac >= 0.5f) base + 1 else base).coerceIn(0, (tabCount - 1).coerceAtLeast(0))
    }

/** Fractional tab position for an x coordinate inside the navbar (RTL aware). */
fun tabPositionForX(xPx: Float, barWidthPx: Float, tabCount: Int, rtl: Boolean): Float {
    if (barWidthPx <= 0f || tabCount <= 0) return 0f
    val item = barWidthPx / tabCount
    val raw = xPx / item - 0.5f
    val pos = if (rtl) (tabCount - 1) - raw else raw
    return pos.coerceIn(0f, (tabCount - 1).toFloat())
}

data class StreakStats(
    val current: Int = 0,
    val longest: Int = 0,
    val musicDays: Int = 0,
    val recoveryLeft: Int = 4,
    val listenedToday: Boolean = false,
    /** Whole days since the last listen; null = never listened. */
    val daysSinceLastListen: Int? = null,
) {
    /** Flame level 0..9 (Cold, Lilin, Pelita, Obor, Api unggun, Suar,
     *  Api las, Komet, Matahari, Galaksi). */
    val level: Int get() = StreakLevel.forStreak(current).ordinal

    /** Lit today / grey not-yet-today / grey extinguished. */
    val flameState: StreakFlameState
        get() = streakFlameState(current, listenedToday, daysSinceLastListen)

    val nextLevelAt: Int
        get() = StreakLevel.entries
            .getOrNull(level + 1)?.minStreak ?: current
    val daysToNextLevel: Int get() = (nextLevelAt - current).coerceAtLeast(0)
    val levelProgress: Float
        get() {
            val floor = StreakLevel.entries[level].minStreak
            val ceil = nextLevelAt
            if (ceil <= floor) return 1f
            return ((current - floor).toFloat() / (ceil - floor)).coerceIn(0f, 1f)
        }
}

private fun dayKey(millis: Long): Long {
    val cal = Calendar.getInstance()
    cal.timeInMillis = millis
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis / 86_400_000L
}

/**
 * Streak from play timestamps. A missed day consumes one recovery token
 * (max 4, refilled by listening); the streak only breaks when a gap is
 * longer than the recovery tokens available.
 */
fun streakStats(playedAtMillis: List<Long>, nowMillis: Long = System.currentTimeMillis()): StreakStats {
    if (playedAtMillis.isEmpty()) return StreakStats()
    val days = playedAtMillis.map(::dayKey).distinct().sorted()
    val today = dayKey(nowMillis)
    var longest = 1
    var run = 1
    var recovery = 4
    var recoveryUsedInRun = 0
    for (i in 1 until days.size) {
        val gap = (days[i] - days[i - 1]).toInt()
        when {
            gap == 1 -> {
                run++
                if (recovery < 4) recovery++
            }
            gap - 1 <= recovery -> {
                recovery -= (gap - 1)
                recoveryUsedInRun += gap - 1
                run += gap
            }
            else -> {
                run = 1
                recovery = 4
                recoveryUsedInRun = 0
            }
        }
        if (run > longest) longest = run
    }
    val lastDay = days.last()
    val listenedToday = lastDay == today
    val gapToToday = (today - lastDay).toInt()
    val current = when {
        gapToToday <= 0 -> run
        gapToToday == 1 -> run // yesterday: still alive, listen today
        gapToToday - 1 <= recovery -> run + (gapToToday - 1)
        else -> 0
    }
    val recoveryLeft = if (current == 0) 4 else (recovery - max(0, gapToToday - 1)).coerceIn(0, 4)
    return StreakStats(
        current = current,
        longest = max(longest, current),
        musicDays = days.size,
        recoveryLeft = recoveryLeft,
        listenedToday = listenedToday,
        daysSinceLastListen = gapToToday.coerceAtLeast(0),
    )
}

/** Estimated start offsets (ms from now) for upcoming queue items. */
fun queueStartOffsetsMs(
    durationsMs: List<Long>,
    currentRemainingMs: Long,
): List<Long> {
    val out = ArrayList<Long>(durationsMs.size)
    var acc = currentRemainingMs.coerceAtLeast(0L)
    for (d in durationsMs) {
        out += acc
        acc += d.coerceAtLeast(0L)
    }
    return out
}

/** Chorus heuristic: seek target ~38% into the song when no marker exists. */
fun chorusSeekMs(durationMs: Long, positionMs: Long): Long {
    if (durationMs <= 0) return positionMs
    val target = (durationMs * 0.38f).toLong()
    return if (positionMs < target) target else (durationMs * 0.68f).toLong()
}

/** Same-message toast/snackbar anti-spam window (see AppViewModel). */
const val MESSAGE_DEDUPE_MS = 4_000L

fun messageAccepted(lastShownMs: Long, nowMs: Long, windowMs: Long = MESSAGE_DEDUPE_MS): Boolean =
    lastShownMs <= 0L || nowMs - lastShownMs >= windowMs

/**
 * Now Playing artwork swipe (verdict 2026-12-28): slide the banner
 * horizontally to change track. The artwork follows the finger 1:1
 * from the first move event -- there is no touch-slop dead zone to
 * jump over (the old axis-lock-then-follow read as kaku: frozen,
 * then a slop-sized jump). Axis arbitration only decides who
 * CONSUMES the gesture and whether release may commit; it never
 * gates the visual offset. These helpers own the visual mapping,
 * the release spring target and which neighbour may be previewed,
 * kept pure for unit tests.
 */

/** Crossfade/zoom progress 0..1 for a visual swipe offset. */
fun npSwipeProgress(visualPx: Float, thresholdPx: Float): Float =
    if (thresholdPx <= 0f) 0f else (abs(visualPx) / thresholdPx).coerceIn(0f, 1f)

/**
 * Eased blend for opacity/zoom/tint from linear [progress]: smoothstep
 * so the neighbour fades in gently at first touch and settles without
 * a kink at progress 1. Position stays linear (1:1 with the finger);
 * only the blend eases.
 */
fun npSwipeBlend(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    return p * p * (3f - 2f * p)
}

/**
 * Visual offset for finger travel [totalXPx]: exactly 1:1 from the
 * first pixel until [softLimitPx] (well past the commit threshold),
 * then resisting, hard-capped (artwork can never be dragged
 * off-screen). Dragging right with no previous track still starts
 * 1:1 for the first quarter of the soft limit, then rubber-bands --
 * the resistance itself is the "nothing there" signal, so it must
 * not swallow the first touch either.
 */
fun npSwipeVisualPx(
    totalXPx: Float,
    canPrevious: Boolean,
    softLimitPx: Float,
    hardLimitPx: Float,
): Float {
    if (totalXPx > 0f && !canPrevious) {
        val freePx = softLimitPx * 0.25f
        val resisted = if (totalXPx <= freePx) {
            totalXPx
        } else {
            freePx + (totalXPx - freePx) * 0.35f
        }
        return resisted.coerceAtMost(hardLimitPx)
    }
    return miniDragSoftClamp(totalXPx, softLimitPx, hardLimitPx)
}

/**
 * d(visual)/d(finger) at [totalXPx], so the release spring can start
 * with the artwork's actual visual velocity instead of the raw
 * finger velocity (past the soft limit the artwork moves slower
 * than the finger; seeding the spring with finger velocity there
 * would lurch). 1 in the 1:1 zone, the resistance factor beyond it,
 * 0 at the hard cap.
 */
fun npSwipeVisualDerivative(
    totalXPx: Float,
    canPrevious: Boolean,
    softLimitPx: Float,
    hardLimitPx: Float,
): Float {
    val visual = abs(npSwipeVisualPx(totalXPx, canPrevious, softLimitPx, hardLimitPx))
    if (visual >= hardLimitPx) return 0f
    return if (totalXPx > 0f && !canPrevious) {
        if (totalXPx <= softLimitPx * 0.25f) 1f else 0.35f
    } else {
        if (abs(totalXPx) <= softLimitPx) 1f else 0.3f
    }
}

/**
 * Where the release spring settles, in visual px: a commit with a
 * previewed neighbour springs TO the threshold (progress 1: neighbour
 * fully opaque, zoom 1, title/tint fully blended) and only then is
 * the preview layer swapped for the real current artwork at offset
 * 0 -- identical pose, no jump. A commit with no preview (shuffle /
 * queue-end autoplay) and every cancel spring back to 0 while the
 * ordinary track crossfade runs underneath.
 */
fun npSwipeReleaseTargetPx(
    committed: Boolean,
    hasPreview: Boolean,
    direction: Int,
    thresholdPx: Float,
): Float = if (committed && hasPreview && direction != 0) {
    direction * thresholdPx
} else {
    0f
}

/** Spring seed velocity: visual velocity, capped so a violent fling
 *  cannot overshoot the artwork off its track. */
fun npSwipeSpringVelocityPxPerSec(
    fingerVelocityPxPerSec: Float,
    derivative: Float,
): Float = (fingerVelocityPxPerSec * derivative).coerceIn(-9_000f, 9_000f)

/**
 * Queue index whose artwork/title may be previewed mid-swipe, or null
 * when the real neighbour is unknowable (shuffle order is not the
 * queue order) or there is none (queue end without repeat-all; a
 * next-swipe there still triggers autoplay, just with no preview).
 */
fun npSwipeNeighbourIndex(
    queueIndex: Int,
    queueSize: Int,
    repeatAll: Boolean,
    shuffle: Boolean,
    next: Boolean,
): Int? {
    if (shuffle || queueSize <= 1 || queueIndex !in 0 until queueSize) return null
    return if (next) {
        when {
            queueIndex + 1 < queueSize -> queueIndex + 1
            repeatAll -> 0
            else -> null
        }
    } else {
        when {
            queueIndex > 0 -> queueIndex - 1
            repeatAll -> queueSize - 1
            else -> null
        }
    }
}

/** Whether a rightward swipe may commit to the previous track. */
fun npSwipeCanPrevious(
    queueIndex: Int,
    queueSize: Int,
    repeatAll: Boolean,
): Boolean =
    queueIndex > 0 || (repeatAll && queueSize > 1)
