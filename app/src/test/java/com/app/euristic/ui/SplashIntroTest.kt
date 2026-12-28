package com.app.euristic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplashIntroTest {

    @Test fun firstFrameContinuesSystemSplash() {
        // Emblem/play at the system-splash centre; the scene starts at a
        // dim floor (not zero) so the crossfade reveals aura/satin
        // already present instead of a bare black frame with only the
        // emblem (KVM 52111707487), while still morphing in place.
        val frame = splashFrameAt(0f)
        assertEquals(1f, frame.overlayAlpha, 0.001f)
        assertEquals(1f, frame.emblemAlpha, 0.001f)
        assertTrue("scene floor visible", frame.sceneAlpha in 0.5f..0.7f)
        assertTrue("aura floor visible", frame.auraAlpha > 0.3f)
        assertTrue("halo floor visible", frame.haloAlpha in 0.05f..0.35f)
        assertEquals(0f, frame.particleAlpha, 0.001f)
        // Loader is already present on frame 0 (verdict 2026-12-28:
        // equalizer/progress never seen on device).
        assertTrue("loader floor visible", frame.loadingAlpha in 0.25f..0.45f)
        assertEquals(0f, frame.progressFill, 0.001f)
        assertEquals(1f, frame.logoScale, 0.001f)
        // Centre starts exactly where the system splash icon sits.
        assertEquals(0.50f, frame.centreYFrac, 0.001f)
        // Sweep starts rotated/scaled down, play tilted past its rest -2.
        assertEquals(-55f, frame.emblemRotationDeg, 0.001f)
        assertEquals(0.80f, frame.emblemScale, 0.001f)
        assertEquals(-8f, frame.playRotationDeg, 0.001f)
    }

    @Test fun lastFrameIsFullyTransparentAndSettled() {
        val frame = splashFrameAt(1f)
        assertEquals(0f, frame.overlayAlpha, 0.001f)
        assertEquals(1f, frame.progressFill, 0.001f)
        assertEquals(0f, frame.loadingAlpha, 0.001f)
        assertEquals(0f, frame.particleAlpha, 0.001f)
        assertEquals(0f, frame.haloAlpha, 0.001f)
        // Play rests at the reference -2 degrees, scale settled, sheen done:
        // nothing is mid-bounce when Beranda is revealed.
        assertEquals(-2f, frame.playRotationDeg, 0.001f)
        assertEquals(1f, frame.playScale, 0.01f)
        assertEquals(1f, frame.noteScale, 0.01f)
        assertEquals(1f, frame.sheenProgress, 0.001f)
        // Sweep (-55 -> 0) plus the slow orbit ends at +14 degrees.
        assertEquals(14f, frame.emblemRotationDeg, 0.001f)
        assertEquals(0.44f, frame.centreYFrac, 0.001f)
    }

    @Test fun emblemSweepsInThenOrbitsSlowly() {
        var previous = splashFrameAt(0f).emblemRotationDeg
        var maxScale = 0f
        for (i in 1..100) {
            val frame = splashFrameAt(i / 100f)
            assertTrue(
                "rotation only ever sweeps forward",
                frame.emblemRotationDeg >= previous - 0.001f,
            )
            previous = frame.emblemRotationDeg
            maxScale = maxOf(maxScale, frame.emblemScale)
        }
        // Scale-in overshoots slightly (spring), then settles near 1.
        assertTrue("emblem scale overshoots", maxScale > 1.01f)
        assertEquals(1f, splashFrameAt(0.55f).emblemScale, 0.02f)
        // Orbit after the sweep is slow: no step over 1 degree per percent
        // of progress in the second half (the sweep itself is far faster).
        for (i in 51..100) {
            val step = splashFrameAt(i / 100f).emblemRotationDeg -
                splashFrameAt((i - 1) / 100f).emblemRotationDeg
            assertTrue("orbit step $step", step in 0f..1f)
        }
    }

    @Test fun playPopsWithOvershootThenHeartbeats() {
        var maxPlay = 0f
        for (i in 0..100) {
            maxPlay = maxOf(maxPlay, splashFrameAt(i / 100f).playScale)
        }
        assertTrue("play overshoots on the pop", maxPlay > 1.03f)
        // Two heartbeat thumps after landing, both above the settled scale,
        // with a dip back toward 1 between them.
        assertTrue(splashFrameAt(0.60f).playScale > 1.015f)
        assertTrue(splashFrameAt(0.72f).playScale > 1.01f)
        assertTrue(splashFrameAt(0.66f).playScale < splashFrameAt(0.60f).playScale)
        assertEquals(1f, splashFrameAt(0.85f).playScale, 0.01f)
    }

    @Test fun notePopsAndGroovesThenSettles() {
        assertTrue(splashFrameAt(0f).noteScale < 0.7f)
        var maxNote = 0f
        var sawPositiveGroove = false
        var sawNegativeGroove = false
        for (i in 0..100) {
            val frame = splashFrameAt(i / 100f)
            maxNote = maxOf(maxNote, frame.noteScale)
            if (frame.noteRotationDeg > 1f) sawPositiveGroove = true
            if (frame.noteRotationDeg < -1f) sawNegativeGroove = true
        }
        assertTrue("note overshoots on the pop", maxNote > 1.02f)
        assertTrue("groove swings both ways", sawPositiveGroove && sawNegativeGroove)
        assertEquals(0f, splashFrameAt(1f).noteRotationDeg, 0.5f)
    }

    @Test fun sheenSweepsOnceAcrossThePlay() {
        assertEquals(0f, splashFrameAt(0.48f).sheenProgress, 0.001f)
        assertEquals(1f, splashFrameAt(0.78f).sheenProgress, 0.001f)
        var previous = 0f
        for (i in 0..100) {
            val sheen = splashFrameAt(i / 100f).sheenProgress
            assertTrue(sheen >= previous - 0.001f)
            previous = sheen
        }
    }

    @Test fun sceneAuraAndLoadingFadeInAndOutInOrder() {
        // Aura/satin arrive first, loading later, both gone by the end.
        assertTrue(splashFrameAt(0.28f).sceneAlpha > 0.99f)
        assertTrue(splashFrameAt(0.28f).auraAlpha > 0.5f)
        assertTrue(splashFrameAt(0.46f).loadingAlpha > 0.99f)
        // Aura breathes: brighter mid-intro than just after fading in.
        assertTrue(splashFrameAt(0.45f).auraAlpha > splashFrameAt(0.28f).auraAlpha)
        // Progress pill fills monotonically and completes before the fade.
        var previous = 0f
        for (i in 0..100) {
            val fill = splashFrameAt(i / 100f).progressFill
            assertTrue(fill >= previous - 0.001f)
            previous = fill
        }
        assertEquals(1f, splashFrameAt(0.88f).progressFill, 0.001f)
    }

    @Test fun midIntroSceneAndLoaderFullyVisible() {
        // The KVM splash-hold frames (0.35 / 0.65) must show the whole
        // scene — aura, satin, halo, equalizer/progress — at full
        // strength, and 0.9 must still show it while crossfading out.
        for (hold in listOf(0.35f, 0.65f)) {
            val frame = splashFrameAt(hold)
            assertEquals("scene @$hold", 1f, frame.sceneAlpha, 0.001f)
            assertTrue("aura @$hold", frame.auraAlpha > 0.65f)
            assertEquals("loader @$hold", 1f, frame.loadingAlpha, 0.001f)
            assertTrue("halo @$hold", frame.haloAlpha > 0.2f)
            assertTrue("particles @$hold", frame.particleAlpha > 0.9f)
            assertEquals("overlay @$hold", 1f, frame.overlayAlpha, 0.001f)
        }
        val late = splashFrameAt(0.9f)
        assertEquals(1f, late.sceneAlpha, 0.001f)
        assertTrue("loader still visible @0.9", late.loadingAlpha > 0.5f)
        assertTrue("overlay mid-fade @0.9", late.overlayAlpha in 0.3f..0.7f)
        // Loader is already up early: no emblem-only stretch.
        assertTrue(splashFrameAt(0.24f).loadingAlpha > 0.99f)
        assertTrue(splashFrameAt(0.18f).sceneAlpha > 0.99f)
    }

    @Test fun fadeIsMonotonicAndOnlyAtTheEnd() {
        var previous = 1f
        for (i in 0..100) {
            val p = i / 100f
            val alpha = splashFrameAt(p).overlayAlpha
            assertTrue(alpha <= previous + 0.001f)
            if (p <= 0.80f) assertEquals(1f, alpha, 0.001f)
            previous = alpha
        }
    }

    @Test fun equalizerBarsStayInRangeAndVary() {
        for (bar in 0 until 5) {
            var minLevel = 1f
            var maxLevel = 0f
            for (i in 0..100) {
                val level = equalizerLevelAt(bar, i / 100f)
                assertTrue(level in 0.15f..1f)
                minLevel = minOf(minLevel, level)
                maxLevel = maxOf(maxLevel, level)
            }
            assertTrue("bar $bar animates", maxLevel - minLevel > 0.4f)
        }
        // Bars are phase-shifted, not identical copies.
        val levels = (0 until 5).map { equalizerLevelAt(it, 0.5f) }
        assertTrue(levels.distinct().size > 2)
    }

    @Test fun progressIsClampedAndIntroStaysBounded() {
        assertEquals(splashFrameAt(0f), splashFrameAt(-1f))
        assertEquals(splashFrameAt(1f), splashFrameAt(2f))
        // Spec bound: long enough for the full scene (1900 ms since the
        // 2026-12-28 verdict: sweep/pop was burned before first frame),
        // never holding up startup (Beranda composes underneath).
        assertTrue(SPLASH_INTRO_MS in 1200..2000)
        assertTrue(SPLASH_PARTICLE_COUNT in 1..40)
    }

    @Test fun splashHoldFixtureParsing() {
        assertNull(splashHoldProgress(null as Float?))
        assertNull(splashHoldProgress(null as String?))
        assertNull(splashHoldProgress(-1f))
        assertNull(splashHoldProgress("bukan-angka"))
        assertEquals(0f, splashHoldProgress(0f)!!, 0.001f)
        assertEquals(0.35f, splashHoldProgress(0.35f)!!, 0.001f)
        assertEquals(0.5f, splashHoldProgress(" 0.5 ")!!, 0.001f)
        // Values > 1 are milliseconds into the intro, clamped at the end.
        assertEquals(
            725f / SPLASH_INTRO_MS,
            splashHoldProgress(725f)!!,
            0.001f,
        )
        assertEquals(1f, splashHoldProgress(60_000f)!!, 0.001f)
    }
}
