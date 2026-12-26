package com.app.euristic.eq

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoEqMappingTest {

    private fun makePreset(
        preampDb: Double = 0.0,
        filters: List<AutoEqFilter> = emptyList(),
    ) = AutoEqPreset(name = "Test", source = "fixture", preampDb = preampDb, filters = filters)

    private fun filter(type: String, fc: Double, gainDb: Double, q: Double = 1.0) =
        AutoEqFilter(type = type, fc = fc, gainDb = gainDb, q = q)

    // ---- parsePresets ----

    @Test
    fun `parsePresets reads a bundled style fixture`() {
        val json = """
            [
              {
                "name": "Headphone A",
                "source": "oratory1990",
                "preampDb": -6.5,
                "filters": [
                  {"type": "LSC", "fc": 105, "gain": 5.5, "q": 0.7},
                  {"type": "PK", "fc": 1000, "gain": -2.0, "q": 1.41},
                  {"type": "HSC", "fc": 10000, "gain": 3.0, "q": 0.7}
                ]
              },
              {
                "name": "Headphone B",
                "source": "crinacle",
                "preampDb": -3.0,
                "filters": [
                  {"type": "PK", "fc": 250, "gain": 1.5, "q": 1.0}
                ]
              }
            ]
        """.trimIndent()

        val presets = AutoEqMapping.parsePresets(json)

        assertEquals(2, presets.size)
        val first = presets[0]
        assertEquals("Headphone A", first.name)
        assertEquals("oratory1990", first.source)
        assertEquals(-6.5, first.preampDb, 0.0)
        assertEquals(3, first.filters.size)
        assertEquals(AutoEqFilter("LSC", 105.0, 5.5, 0.7), first.filters[0])
        assertEquals(AutoEqFilter("PK", 1000.0, -2.0, 1.41), first.filters[1])
        assertEquals(AutoEqFilter("HSC", 10000.0, 3.0, 0.7), first.filters[2])
        assertEquals("Headphone B", presets[1].name)
        assertEquals(1, presets[1].filters.size)
    }

    @Test
    fun `parsePresets drops blank names and non object entries`() {
        val json = """
            [
              {"name": "", "source": "x", "preampDb": -1.0, "filters": []},
              42,
              {"name": "Kept", "source": "x", "preampDb": -1.0, "filters": []}
            ]
        """.trimIndent()

        val presets = AutoEqMapping.parsePresets(json)

        assertEquals(listOf("Kept"), presets.map { it.name })
    }

    @Test
    fun `parsePresets defaults missing filter type and q`() {
        val json = """[{"name": "Defaults", "source": "x", "preampDb": -2.0,
            "filters": [{"fc": 500, "gain": 2.0}]}]"""

        val parsed = AutoEqMapping.parsePresets(json).single()

        assertEquals(AutoEqFilter("PK", 500.0, 2.0, 1.0), parsed.filters.single())
    }

    @Test
    fun `parsePresets yields NaN for missing numeric fields without defaults`() {
        // org.json optDouble() without a fallback returns NaN; preampDb, fc and
        // gain have no fallback in parsePresets, unlike type/q above.
        val json = """[{"name": "Sparse", "filters": [{"type": "PK"}]}]"""

        val parsed = AutoEqMapping.parsePresets(json).single()

        assertTrue(parsed.preampDb.isNaN())
        assertTrue(parsed.filters.single().fc.isNaN())
        assertTrue(parsed.filters.single().gainDb.isNaN())
    }

    @Test
    fun `parsePresets returns empty for invalid or non array json`() {
        assertTrue(AutoEqMapping.parsePresets("").isEmpty())
        assertTrue(AutoEqMapping.parsePresets("not json").isEmpty())
        assertTrue(AutoEqMapping.parsePresets("""{"name": "Not An Array"}""").isEmpty())
        assertTrue(AutoEqMapping.parsePresets("[]").isEmpty())
    }

    @Test
    fun `parsePresets tolerates a preset without a filters array`() {
        val presets = AutoEqMapping.parsePresets(
            """[{"name": "No Filters", "source": "x", "preampDb": -4.0}]""",
        )

        assertEquals(1, presets.size)
        assertTrue(presets.single().filters.isEmpty())
        assertEquals(-4.0, presets.single().preampDb, 0.0)
    }

    // ---- gainAtFrequency: preamp and clamping ----

    @Test
    fun `gain without filters is just the preamp`() {
        val preset = makePreset(preampDb = -6.5)
        assertEquals(-6.5, AutoEqMapping.gainAtFrequency(preset, 100.0), 0.0)
        assertEquals(-6.5, AutoEqMapping.gainAtFrequency(preset, 10_000.0), 0.0)
    }

    @Test
    fun `gain is clamped to plus minus 15 dB`() {
        assertEquals(15.0, AutoEqMapping.gainAtFrequency(makePreset(preampDb = 20.0), 1000.0), 0.0)
        assertEquals(-15.0, AutoEqMapping.gainAtFrequency(makePreset(preampDb = -20.0), 1000.0), 0.0)

        val boosted = makePreset(
            preampDb = 10.0,
            filters = listOf(filter("PK", 1000.0, 10.0), filter("PK", 1000.0, 10.0)),
        )
        assertEquals(15.0, AutoEqMapping.gainAtFrequency(boosted, 1000.0), 0.0)

        val cut = makePreset(
            preampDb = -10.0,
            filters = listOf(filter("PK", 1000.0, -10.0)),
        )
        assertEquals(-15.0, AutoEqMapping.gainAtFrequency(cut, 1000.0), 0.0)
    }

    // ---- gainAtFrequency: peaking filters ----

    @Test
    fun `peaking filter applies full gain at its centre frequency`() {
        val preset = makePreset(preampDb = -2.0, filters = listOf(filter("PK", 1000.0, 6.0, q = 1.0)))
        assertEquals(4.0, AutoEqMapping.gainAtFrequency(preset, 1000.0), 0.001)
    }

    @Test
    fun `peaking filter fades away far from its centre`() {
        val preset = makePreset(preampDb = -2.0, filters = listOf(filter("PK", 1000.0, 6.0, q = 1.0)))
        assertEquals(-2.0, AutoEqMapping.gainAtFrequency(preset, 100.0), 0.01)
        assertEquals(-2.0, AutoEqMapping.gainAtFrequency(preset, 10_000.0), 0.01)
    }

    @Test
    fun `higher q makes a narrower peaking filter`() {
        val wide = makePreset(filters = listOf(filter("PK", 1000.0, 6.0, q = 0.5)))
        val narrow = makePreset(filters = listOf(filter("PK", 1000.0, 6.0, q = 4.0)))

        // One octave above centre: wide keeps 6 * exp(-0.25), narrow keeps ~0.
        assertEquals(4.6728, AutoEqMapping.gainAtFrequency(wide, 2000.0), 0.001)
        assertEquals(0.0, AutoEqMapping.gainAtFrequency(narrow, 2000.0), 0.001)
        assertTrue(
            AutoEqMapping.gainAtFrequency(wide, 2000.0) >
                AutoEqMapping.gainAtFrequency(narrow, 2000.0),
        )
    }

    @Test
    fun `unknown and lowercase filter types behave as peaking or shelf by name`() {
        val unknown = makePreset(filters = listOf(filter("XYZ", 1000.0, 6.0)))
        assertEquals(6.0, AutoEqMapping.gainAtFrequency(unknown, 1000.0), 0.001)

        val lowercaseShelf = makePreset(filters = listOf(filter("lsc", 100.0, 8.0)))
        assertEquals(4.0, AutoEqMapping.gainAtFrequency(lowercaseShelf, 100.0), 0.001)
    }

    // ---- gainAtFrequency: shelf filters ----

    @Test
    fun `low shelf is half gain at fc, near full below and near zero above`() {
        val preset = makePreset(filters = listOf(filter("LSC", 100.0, 8.0)))
        assertEquals(4.0, AutoEqMapping.gainAtFrequency(preset, 100.0), 0.001)
        assertEquals(7.9208, AutoEqMapping.gainAtFrequency(preset, 10.0), 0.001)
        assertEquals(0.0792, AutoEqMapping.gainAtFrequency(preset, 1000.0), 0.001)

        val alias = makePreset(filters = listOf(filter("LS", 100.0, 8.0)))
        assertEquals(4.0, AutoEqMapping.gainAtFrequency(alias, 100.0), 0.001)
    }

    @Test
    fun `high shelf is half gain at fc, near zero below and near full above`() {
        val preset = makePreset(filters = listOf(filter("HSC", 10_000.0, 8.0)))
        assertEquals(4.0, AutoEqMapping.gainAtFrequency(preset, 10_000.0), 0.001)
        assertEquals(0.0792, AutoEqMapping.gainAtFrequency(preset, 1000.0), 0.001)
        assertEquals(7.9208, AutoEqMapping.gainAtFrequency(preset, 100_000.0), 0.001)

        val alias = makePreset(filters = listOf(filter("HS", 10_000.0, 8.0)))
        assertEquals(4.0, AutoEqMapping.gainAtFrequency(alias, 10_000.0), 0.001)
    }

    @Test
    fun `filters sum together with the preamp`() {
        val preset = makePreset(
            preampDb = -6.0,
            filters = listOf(
                filter("LSC", 100.0, 8.0),
                filter("PK", 100.0, 2.0),
            ),
        )
        // -6 preamp + 4 (shelf at fc) + 2 (peaking at fc) = 0.
        assertEquals(0.0, AutoEqMapping.gainAtFrequency(preset, 100.0), 0.001)
    }

    @Test
    fun `invalid frequencies contribute no filter gain`() {
        val preset = makePreset(preampDb = -3.0, filters = listOf(filter("PK", 1000.0, 6.0)))
        assertEquals(-3.0, AutoEqMapping.gainAtFrequency(preset, 0.0), 0.0)
        assertEquals(-3.0, AutoEqMapping.gainAtFrequency(preset, -100.0), 0.0)

        val brokenFilter = makePreset(preampDb = -3.0, filters = listOf(filter("PK", 0.0, 6.0)))
        assertEquals(-3.0, AutoEqMapping.gainAtFrequency(brokenFilter, 1000.0), 0.0)
    }
}
