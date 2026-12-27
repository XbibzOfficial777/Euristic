package com.app.euristic.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Locale decision (verdict 18:22: UI Inggris semua di HP locale
 * Indonesia). Pure JVM: the decision takes language lists, so the
 * contaminated-Locale.getDefault() failure mode is covered by feeding
 * the true system list, exactly what AppLocale.systemLanguages() reads
 * from Resources.getSystem().
 */
class AppLocaleTest {

    @Test
    fun `blank setting follows indonesian system`() {
        assertEquals("id", AppLocale.effectiveTag("", listOf("id", "en")))
        assertEquals("id", AppLocale.effectiveTag(null, listOf("in")))
        assertEquals("id", AppLocale.effectiveTag("  ", listOf("id")))
    }

    @Test
    fun `blank setting follows english and chinese systems`() {
        assertEquals("en", AppLocale.effectiveTag("", listOf("en")))
        assertEquals("zh-CN", AppLocale.effectiveTag("", listOf("zh")))
    }

    @Test
    fun `first supported system language wins`() {
        // Device preference list [French, Indonesian]: Indonesian resources
        // exist, so follow-system must not fall through to English.
        assertEquals("id", AppLocale.effectiveTag("", listOf("fr", "id", "en")))
        assertEquals("zh-CN", AppLocale.effectiveTag("", listOf("ja", "zh")))
    }

    @Test
    fun `unsupported system falls back to english default resources`() {
        assertEquals("en", AppLocale.effectiveTag("", listOf("fr", "de")))
        assertEquals("en", AppLocale.effectiveTag("", emptyList()))
    }

    @Test
    fun `manual choice always wins over system`() {
        assertEquals("en", AppLocale.effectiveTag("en", listOf("id")))
        assertEquals("id", AppLocale.effectiveTag("id", listOf("en")))
        assertEquals("zh-CN", AppLocale.effectiveTag("zh-CN", listOf("id")))
        assertEquals("id", AppLocale.effectiveTag("in", listOf("en")))
        assertEquals("en", AppLocale.effectiveTag("en-US", listOf("id")))
    }

    @Test
    fun `unknown manual tag is treated as follow system`() {
        assertEquals("id", AppLocale.effectiveTag("fr", listOf("id")))
        assertEquals("en", AppLocale.effectiveTag("xx", listOf("fr")))
    }

    @Test
    fun `isApplied compares normalized language without recreate loops`() {
        // Stale English per-app locale vs resolved Indonesian: not applied,
        // caller must overwrite + recreate (the 18:22 recovery path).
        assertFalse(AppLocale.isApplied(listOf("en"), "id"))
        assertTrue(AppLocale.isApplied(listOf("id"), "id"))
        // Legacy "in" and BCP-47 "id" are the same language.
        assertTrue(AppLocale.isApplied(listOf("in"), "id"))
        assertTrue(AppLocale.isApplied(listOf("zh"), "zh-CN"))
        assertFalse(AppLocale.isApplied(emptyList(), "id"))
    }

    @Test
    fun `stale persisted en without explicit choice follows system`() {
        // Verdict HP 2026-12-28: old build persisted default "en",
        // Indonesian phone still showed English everywhere.
        assertEquals("", AppLocale.resolvedSettingTag("en", false, listOf("id")))
        assertEquals("id", AppLocale.effectiveTag(
            AppLocale.resolvedSettingTag("en", false, listOf("id")), listOf("id"),
        ))
        // Deliberate English pick on Indonesian phone stays English.
        assertEquals("en", AppLocale.resolvedSettingTag("en", true, listOf("id")))
        // Stored tag agreeing with system is kept either way.
        assertEquals("id", AppLocale.resolvedSettingTag("id", false, listOf("id")))
        assertEquals("", AppLocale.resolvedSettingTag("", false, listOf("id")))
    }
}
