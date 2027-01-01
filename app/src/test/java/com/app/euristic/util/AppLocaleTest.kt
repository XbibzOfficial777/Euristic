package com.app.euristic.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Locale decision (verdicts 2026-12-27 18:22 + 2026-12-28: UI Inggris
 * total — Guest listener / Settings / Playback / Home / Library — on
 * the user's phone, whose system language list starts with English).
 * Euristic's default is Indonesian; follow-system is explicit only.
 * Pure JVM: decisions take language lists, exactly what
 * AppLocale.systemLanguages() reads from Resources.getSystem().
 */
class AppLocaleTest {

    @Test
    fun `explicit flag v2 resets pre-fix english once`() {
        // Verdict HP 2026-12-29: release UI still English. The v1
        // explicit flag must no longer be read, so a stored "en"/
        // "system" without a post-fix deliberate pick resolves to
        // Indonesian; only marking v2 (picker) makes English stick.
        assertEquals("language_explicit_v2", AppLocale.KEY_EXPLICIT)
        assertEquals("id", AppLocale.resolvedSettingTag("en", explicitChoice = false))
        assertEquals("id", AppLocale.resolvedSettingTag("system", explicitChoice = false))
        assertEquals("en", AppLocale.resolvedSettingTag("en", explicitChoice = true))
    }

    @Test
    fun `no choice defaults to indonesian even on english system`() {
        // The exact regression: system list starts with English, user
        // never picked a language -> UI must be Indonesian ("Pendengar
        // tamu", "Beranda", "Pustaka"), not follow-system English.
        assertEquals("id", AppLocale.resolvedSettingTag("", explicitChoice = false))
        assertEquals("id", AppLocale.resolvedSettingTag(null, explicitChoice = false))
        assertEquals("id", AppLocale.effectiveTag("", listOf("en", "id")))
        assertEquals("id", AppLocale.effectiveTag(null, listOf("en")))
        assertEquals("id", AppLocale.effectiveTag("  ", listOf("en-US")))
    }

    @Test
    fun `stale persisted tag without explicit choice migrates to indonesian`() {
        // Old builds persisted a default "en" the user never chose; it
        // must not survive just because the system list also says en
        // (the previous migration kept it in exactly that case).
        assertEquals("id", AppLocale.resolvedSettingTag("en", explicitChoice = false))
        assertEquals("id", AppLocale.resolvedSettingTag("zh-CN", explicitChoice = false))
        assertEquals("id", AppLocale.resolvedSettingTag("fr", explicitChoice = false))
        assertEquals(
            "id",
            AppLocale.effectiveTag(
                AppLocale.resolvedSettingTag("en", explicitChoice = false),
                listOf("en"),
            ),
        )
    }

    @Test
    fun `manual choice always wins over system and default`() {
        assertEquals("en", AppLocale.resolvedSettingTag("en", explicitChoice = true))
        assertEquals("en", AppLocale.effectiveTag("en", listOf("id")))
        assertEquals("id", AppLocale.effectiveTag("id", listOf("en")))
        assertEquals("zh-CN", AppLocale.effectiveTag("zh-CN", listOf("id", "en")))
        assertEquals("id", AppLocale.effectiveTag("in", listOf("en")))
        assertEquals("en", AppLocale.effectiveTag("en-US", listOf("id")))
    }

    @Test
    fun `explicit follow system follows first supported system language`() {
        assertEquals(
            AppLocale.SYSTEM_TAG,
            AppLocale.resolvedSettingTag("system", explicitChoice = true),
        )
        // Blank stored by the old picker meant follow-system; an
        // explicit blank keeps that meaning instead of becoming default.
        assertEquals(
            AppLocale.SYSTEM_TAG,
            AppLocale.resolvedSettingTag("", explicitChoice = true),
        )
        assertEquals("en", AppLocale.effectiveTag("system", listOf("en", "id")))
        assertEquals("id", AppLocale.effectiveTag("system", listOf("id", "en")))
        assertEquals("id", AppLocale.effectiveTag("system", listOf("in")))
        assertEquals("zh-CN", AppLocale.effectiveTag("system", listOf("zh")))
        // Unsupported system languages are skipped, not fatal.
        assertEquals("id", AppLocale.effectiveTag("system", listOf("fr", "id", "en")))
        assertEquals("zh-CN", AppLocale.effectiveTag("system", listOf("ja", "zh")))
        // No supported system language: English default resources.
        assertEquals("en", AppLocale.effectiveTag("system", listOf("fr", "de")))
        assertEquals("en", AppLocale.effectiveTag("system", emptyList()))
    }

    @Test
    fun `unknown tag is no choice and defaults to indonesian`() {
        assertEquals("id", AppLocale.effectiveTag("fr", listOf("en")))
        assertEquals("id", AppLocale.effectiveTag("xx", listOf("fr")))
    }

    @Test
    fun `isApplied compares normalized language without recreate loops`() {
        // Stale English per-app locale vs Indonesian default: not
        // applied, caller must overwrite + recreate (recovery path).
        assertFalse(AppLocale.isApplied(listOf("en"), "id"))
        assertTrue(AppLocale.isApplied(listOf("id"), "id"))
        // Legacy "in" (values-in) and BCP-47 "id" are the same language.
        assertTrue(AppLocale.isApplied(listOf("in"), "id"))
        assertTrue(AppLocale.isApplied(listOf("zh"), "zh-CN"))
        assertFalse(AppLocale.isApplied(emptyList(), "id"))
    }

    @Test
    fun `apply generation moves so stale startup apply can skip`() {
        // EuristicApp captures the generation before its async
        // DataStore read and only applies if it is unchanged; every
        // apply() bumps it via nextApplyGeneration, so a picker /
        // MainActivity apply landing in between invalidates the
        // stale startup value instead of being overwritten by it.
        val atStart = AppLocale.applyGeneration()
        assertEquals(atStart, AppLocale.applyGeneration())
        AppLocale.nextApplyGeneration()
        assertTrue(AppLocale.applyGeneration() != atStart)
    }
}
