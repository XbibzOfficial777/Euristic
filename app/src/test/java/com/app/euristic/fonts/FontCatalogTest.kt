package com.app.euristic.fonts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FontCatalogTest {
    @Test
    fun `catalog has 31 OFL text fonts plus symbol icon font`() {
        val ofl = FontCatalog.all.filter { it.license == "OFL-1.1" }
        assertEquals(31, ofl.size)
        assertEquals(1, ofl.count { it.bundled })
        assertEquals("Plus Jakarta Sans", ofl.first { it.bundled }.name)
        assertTrue(FontCatalog.all.any { it.id.contains("symbol") })
    }

    @Test
    fun `on demand fonts use official google fonts raw urls`() {
        FontCatalog.all.filter { !it.bundled }.forEach { item ->
            assertTrue(item.name, (item.url.startsWith("https://raw.githubusercontent.com/google/fonts/") || item.url.startsWith("https://raw.githubusercontent.com/google/material-design-icons/")))
            assertTrue(item.sizeBytes > 0)
        }
    }

    @Test
    fun `byId accepts hyphen and underscore ids`() {
        assertEquals("Plus Jakarta Sans", FontCatalog.byId("plus-jakarta-sans")?.name)
        assertEquals("Plus Jakarta Sans", FontCatalog.byId("plus_jakarta_sans")?.name)
        assertEquals("Inter", FontCatalog.byId("inter")?.name)
    }

    @Test
    fun `ids are unique`() {
        assertEquals(FontCatalog.all.size, FontCatalog.all.map { it.id }.toSet().size)
    }
}
