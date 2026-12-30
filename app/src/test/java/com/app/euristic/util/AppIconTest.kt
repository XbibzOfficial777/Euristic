package com.app.euristic.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ganti-ganti icon (SVG user logo-e-01..08, 2026-12-29): rencana
 * alias harus selalu mengaktifkan tujuan dulu (tidak pernah nol
 * launcher entry) dan menonaktifkan tepat delapan alias lain.
 */
class AppIconTest {

    @Test
    fun `sembilan varian bawaan plus e01 sampai e08`() {
        assertEquals(9, AppIcon.VARIANTS.size)
        assertEquals(
            listOf("default", "e01", "e02", "e03", "e04", "e05", "e06", "e07", "e08"),
            AppIcon.VARIANTS.map { it.id },
        )
        assertEquals(9, AppIcon.VARIANTS.map { it.aliasClass }.toSet().size)
    }

    @Test
    fun `rencana switch mengaktifkan tujuan dulu lalu menonaktifkan sisanya`() {
        for (variant in AppIcon.VARIANTS) {
            val plan = AppIcon.switchPlan(variant.id)
            assertEquals(9, plan.size)
            assertEquals(variant.aliasClass to true, plan.first())
            assertTrue(plan.drop(1).all { !it.second })
            assertEquals(
                AppIcon.VARIANTS.map { it.aliasClass }.toSet(),
                plan.map { it.first }.toSet(),
            )
        }
    }

    @Test
    fun `id tidak dikenal jatuh ke bawaan`() {
        assertEquals("default", AppIcon.byId(null).id)
        assertEquals("default", AppIcon.byId("e99").id)
        assertEquals(
            "com.app.euristic.MainActivityDefault",
            AppIcon.switchPlan("ngawur").first().first,
        )
    }
}
