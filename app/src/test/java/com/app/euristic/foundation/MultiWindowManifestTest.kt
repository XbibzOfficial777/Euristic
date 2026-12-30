package com.app.euristic.foundation

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression guard (user verdict 2026-12-29, HyperOS): split screen
 * and floating window were refused with "does not support split
 * screen" even though resizeableActivity="true", because
 * <layout> minWidth=280dp/minHeight=320dp exceeded the platform
 * multi-window eligibility rule on small screens
 * (config_minPercentageMultiWindowSupportWidth = 0.3 of the longest
 * display side; ~262dp on a Redmi Note 13). Keep min sizes tiny and
 * resizability declared at both application and activity level (the
 * launcher entry is an activity-alias, which cannot declare it).
 */
class MultiWindowManifestTest {

    private fun manifest(): String {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("AndroidManifest.xml not found from ${File(".").absolutePath}")
        return file.readText()
    }

    @Test
    fun `multi-window eligibility survives small screens`() {
        val xml = manifest()
        assertTrue(
            "application must declare resizeableActivity=true (alias launcher path)",
            xml.contains("android:resizeableActivity=\"true\""),
        )
        assertTrue(
            "MainActivity must support picture-in-picture",
            xml.contains("android:supportsPictureInPicture=\"true\""),
        )
        val minWidth = Regex("""android:minWidth="(\d+)dp"""")
            .find(xml)?.groupValues?.get(1)?.toInt()
        val minHeight = Regex("""android:minHeight="(\d+)dp"""")
            .find(xml)?.groupValues?.get(1)?.toInt()
        assertTrue("layout minWidth must exist", minWidth != null)
        assertTrue("layout minHeight must exist", minHeight != null)
        // 0.3 * longest side of a small phone (~640dp) is ~192dp;
        // stay safely below it on every phone.
        assertTrue("minWidth $minWidth dp blocks multi-window", minWidth!! <= 180)
        assertTrue("minHeight $minHeight dp blocks multi-window", minHeight!! <= 180)
        assertTrue(
            "no fixed orientation may lock multi-window",
            !xml.contains("android:screenOrientation"),
        )
        assertTrue(
            "configChanges must cover resize without recreation",
            listOf("orientation", "screenSize", "smallestScreenSize", "screenLayout")
                .all { xml.contains(it) },
        )
    }
}
