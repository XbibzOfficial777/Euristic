package com.app.euristic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.chrono.HijrahDate

class SeasonalThemeTest {

    private fun theme(
        year: Int, month: Int, day: Int, country: String = "ID",
    ): SeasonalTheme =
        seasonalThemeFor(LocalDate.of(year, month, day), country)

    @Test fun christmasWindowAndNewYearPriority() {
        assertEquals(SeasonalTheme.NONE, theme(2026, 12, 17))
        assertEquals(SeasonalTheme.CHRISTMAS, theme(2026, 12, 18))
        assertEquals(SeasonalTheme.CHRISTMAS, theme(2026, 12, 25))
        assertEquals(SeasonalTheme.CHRISTMAS, theme(2026, 12, 26))
        // Setelah 26 Des Tahun Baru mengambil alih, lintas tahun.
        assertEquals(SeasonalTheme.NEW_YEAR, theme(2026, 12, 27))
        assertEquals(SeasonalTheme.NEW_YEAR, theme(2026, 12, 31))
        assertEquals(SeasonalTheme.NEW_YEAR, theme(2027, 1, 1))
        assertEquals(SeasonalTheme.NEW_YEAR, theme(2027, 1, 6))
        assertEquals(SeasonalTheme.NONE, theme(2027, 1, 7))
    }

    @Test fun imlekWindowEdges() {
        // Imlek 2027-02-06, jendela H-3..H+7 = 3..13 Feb. Ramadan
        // 1448 mulai di tengah jendela ini dan Valentine 12-14 Feb
        // tumpang tindih di ujungnya: Imlek menang atas keduanya.
        assertEquals(SeasonalTheme.NONE, theme(2027, 2, 2))
        assertEquals(SeasonalTheme.IMLEK, theme(2027, 2, 3))
        assertEquals(SeasonalTheme.IMLEK, theme(2027, 2, 6))
        assertEquals(SeasonalTheme.IMLEK, theme(2027, 2, 13))
        assertEquals(SeasonalTheme.VALENTINE, theme(2027, 2, 14))
        assertEquals(SeasonalTheme.RAMADAN, theme(2027, 2, 15))
    }

    @Test fun imlekKnownDatesAcrossTable() {
        // Tanggal Imlek yang dikenal umum; hari-H selalu IMLEK
        // (prioritas di atas Ramadan bila tumpang tindih).
        val known = listOf(
            LocalDate.of(2025, 1, 29),
            LocalDate.of(2026, 2, 17),
            LocalDate.of(2028, 1, 26),
            LocalDate.of(2029, 2, 13),
            LocalDate.of(2030, 2, 3),
            LocalDate.of(2031, 1, 23),
            LocalDate.of(2032, 2, 11),
            LocalDate.of(2033, 1, 31),
            LocalDate.of(2034, 2, 19),
            LocalDate.of(2035, 2, 8),
        )
        for (date in known) {
            assertEquals("$date", SeasonalTheme.IMLEK,
                seasonalThemeFor(date, "ID"))
        }
        // Ujung tabel 2035: jendela 5..15 Feb, sesudahnya kosong.
        assertEquals(SeasonalTheme.NONE, theme(2035, 2, 4))
        assertEquals(SeasonalTheme.IMLEK, theme(2035, 2, 5))
        assertEquals(SeasonalTheme.IMLEK, theme(2035, 2, 15))
        assertEquals(SeasonalTheme.NONE, theme(2035, 2, 16))
        // Di luar tabel (Imlek 2036 jatuh 28 Jan): fallback tidak
        // menampilkan Imlek sampai tabel diperpanjang.
        assertEquals(SeasonalTheme.NONE, theme(2036, 1, 28))
    }

    @Test fun ramadanAndEidFromHijriCalendar() {
        // Tanggal diturunkan dari HijrahDate sendiri supaya test
        // menguji pemetaan bulan, bukan menghafal kalender Umalqura.
        val ramadanStart = LocalDate.from(HijrahDate.of(1450, 9, 1))
        assertEquals(SeasonalTheme.RAMADAN,
            seasonalThemeFor(ramadanStart, "ID"))
        val ramadanMid = LocalDate.from(HijrahDate.of(1450, 9, 15))
        assertEquals(SeasonalTheme.RAMADAN,
            seasonalThemeFor(ramadanMid, "ID"))

        val eid = LocalDate.from(HijrahDate.of(1447, 10, 1))
        // Sehari sebelum Idul Fitri masih Ramadan; 1-3 Syawal Idul
        // Fitri (mengalahkan Ramadan), 4 Syawal selesai.
        assertEquals(SeasonalTheme.RAMADAN,
            seasonalThemeFor(eid.minusDays(1), "ID"))
        assertEquals(SeasonalTheme.EID_FITRI,
            seasonalThemeFor(eid, "ID"))
        assertEquals(SeasonalTheme.EID_FITRI,
            seasonalThemeFor(eid.plusDays(2), "ID"))
        assertEquals(SeasonalTheme.NONE,
            seasonalThemeFor(eid.plusDays(3), "ID"))
    }

    @Test fun valentineWindow() {
        // 2026: sebelum jendela Imlek (mulai 14 Feb) dan Ramadan.
        assertEquals(SeasonalTheme.NONE, theme(2026, 2, 11))
        assertEquals(SeasonalTheme.VALENTINE, theme(2026, 2, 12))
        assertEquals(SeasonalTheme.VALENTINE, theme(2026, 2, 13))
        assertEquals(SeasonalTheme.IMLEK, theme(2026, 2, 14))
        // 2028 Valentine jatuh di dalam Ramadan: jendela pendek
        // menyela, Ramadan tampil lagi sesudahnya.
        assertEquals(SeasonalTheme.RAMADAN, theme(2028, 2, 11))
        assertEquals(SeasonalTheme.VALENTINE, theme(2028, 2, 12))
        assertEquals(SeasonalTheme.VALENTINE, theme(2028, 2, 14))
        assertEquals(SeasonalTheme.RAMADAN, theme(2028, 2, 15))
    }

    @Test fun independenceOnlyForIndonesia() {
        assertEquals(SeasonalTheme.NONE, theme(2026, 8, 9))
        assertEquals(SeasonalTheme.INDEPENDENCE_ID, theme(2026, 8, 10))
        assertEquals(SeasonalTheme.INDEPENDENCE_ID, theme(2026, 8, 17))
        assertEquals(SeasonalTheme.NONE, theme(2026, 8, 18))
        assertEquals(SeasonalTheme.NONE, theme(2026, 8, 17, "US"))
        assertEquals(SeasonalTheme.NONE, theme(2026, 8, 17, ""))
        // Huruf kecil dari locale tetap dikenali.
        assertEquals(SeasonalTheme.INDEPENDENCE_ID,
            theme(2026, 8, 17, "id"))
    }

    @Test fun halloweenWindow() {
        assertEquals(SeasonalTheme.NONE, theme(2026, 10, 27))
        assertEquals(SeasonalTheme.HALLOWEEN, theme(2026, 10, 28))
        assertEquals(SeasonalTheme.HALLOWEEN, theme(2026, 10, 31))
        assertEquals(SeasonalTheme.NONE, theme(2026, 11, 1))
    }

    @Test fun countryResolutionPrefersIndonesianTimezone() {
        // Locale en-US di zona Indonesia tetap ID (locale bukan
        // lokasi); di luar zona itu negara locale yang dipakai.
        assertEquals("ID", seasonalCountryCode("US", "Asia/Jakarta"))
        assertEquals("ID", seasonalCountryCode("", "Asia/Makassar"))
        assertEquals("ID", seasonalCountryCode("SG", "Asia/Jayapura"))
        assertEquals("US", seasonalCountryCode("US", "America/New_York"))
        assertEquals("ID", seasonalCountryCode("id", "Europe/London"))
        assertEquals("", seasonalCountryCode("", "Europe/London"))
    }

    @Test fun previewAndOffResolution() {
        // Pratinjau menang atas mode; mode mati tanpa pratinjau
        // selalu NONE; nama tidak dikenal jatuh ke mode.
        assertEquals(SeasonalTheme.IMLEK,
            resolveSeasonalTheme("off", "IMLEK"))
        assertEquals(SeasonalTheme.HALLOWEEN,
            resolveSeasonalTheme("auto", "halloween"))
        assertEquals(SeasonalTheme.NONE,
            resolveSeasonalTheme("off", ""))
        assertEquals(SeasonalTheme.NONE,
            resolveSeasonalTheme("off", "NONE"))
        assertEquals(SeasonalTheme.NONE,
            resolveSeasonalTheme("off", "bukan-tema"))
    }

    @Test fun accentExistsForEveryActiveTheme() {
        assertNull(seasonalAccent(SeasonalTheme.NONE))
        for (theme in SeasonalTheme.entries) {
            if (theme != SeasonalTheme.NONE) {
                assertNotNull("$theme", seasonalAccent(theme))
            }
        }
    }

    @Test fun simPoolsStayBoundedAndFireworksExplode() {
        val sim = SeasonalSim(SeasonalTheme.NEW_YEAR)
        sim.resize(360f, 800f)
        var peakSparks = 0
        var sawRocket = false
        // 40 detik simulasi 60fps: roket harus meluncur, meledak
        // jadi burst besar, dan pool tidak pernah melewati cap.
        repeat(60 * 40) {
            sim.step(1f / 60f)
            assertTrue(sim.sparkCount <= SEASONAL_MAX_SPARKS)
            assertTrue(sim.rocketCount <= SEASONAL_MAX_ROCKETS)
            if (sim.rocketCount > 0) sawRocket = true
            if (sim.sparkCount > peakSparks) peakSparks = sim.sparkCount
        }
        assertTrue(sawRocket)
        assertTrue("peak=$peakSparks", peakSparks >= 58)
    }

    @Test fun simDtIsClampedAndStaticPrerollShowsBurst() {
        val sim = SeasonalSim(SeasonalTheme.NEW_YEAR)
        sim.step(10f)
        assertTrue(sim.timeSec <= 0.05f + 0.001f)
        // Frame statis reduce-motion tidak boleh kosong: preroll
        // berhenti sesudah burst pertama mekar.
        val frozen = SeasonalSim(SeasonalTheme.NEW_YEAR)
        frozen.prerollStatic()
        assertTrue(frozen.sparkCount >= 30)
    }

    @Test fun simAmbientCountsBoundedPerTheme() {
        for (theme in SeasonalTheme.entries) {
            val sim = SeasonalSim(theme)
            assertTrue(
                "$theme ambient=${sim.ambientCount}",
                sim.ambientCount in 0..SEASONAL_MAX_AMBIENT,
            )
            // Step semua tema tidak meledak / NaN.
            repeat(120) { sim.step(1f / 60f) }
            assertTrue(sim.timeSec.isFinite())
            for (i in 0 until sim.ambientCount) {
                assertTrue(sim.ambient[i * 8].isFinite())
                assertTrue(sim.ambient[i * 8 + 1].isFinite())
            }
        }
        assertEquals(0, SeasonalSim(SeasonalTheme.NONE).ambientCount)
    }

    @Test fun simResizeKeepsAmbientInside() {
        val sim = SeasonalSim(SeasonalTheme.CHRISTMAS)
        sim.resize(360f, 800f)
        repeat(60) { sim.step(1f / 60f) }
        sim.resize(800f, 360f)
        repeat(60) { sim.step(1f / 60f) }
        for (i in 0 until sim.ambientCount) {
            val x = sim.ambient[i * 8]
            val y = sim.ambient[i * 8 + 1]
            assertTrue("x=$x", x in -30f..830f)
            assertTrue("y=$y", y in -30f..390f)
        }
    }
}
