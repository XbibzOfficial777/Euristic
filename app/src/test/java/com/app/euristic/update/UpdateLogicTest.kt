package com.app.euristic.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class UpdateLogicTest {

    @Test
    fun `tag parsing is strict semver with v prefix`() {
        assertEquals(SemVer(1, 1, 2), SemVer.parseTag("v1.1.2"))
        assertEquals(SemVer(0, 0, 1), SemVer.parseTag("v0.0.1"))
        assertNull(SemVer.parseTag("1.1.2"))
        assertNull(SemVer.parseTag("v1.1"))
        assertNull(SemVer.parseTag("v1.1.2.3"))
        assertNull(SemVer.parseTag("v01.1.2"))
        assertNull(SemVer.parseTag("v1.1.2-beta"))
        assertNull(SemVer.parseTag("v1.1.x"))
        assertNull(SemVer.parseTag(""))
    }

    @Test
    fun `versionName parsing strips debug suffix only`() {
        assertEquals(SemVer(1, 1, 2), SemVer.parseVersionName("1.1.2"))
        assertEquals(SemVer(1, 1, 2), SemVer.parseVersionName("1.1.2-debug"))
        assertNull(SemVer.parseVersionName("1.1.2-beta"))
        assertNull(SemVer.parseVersionName(null))
        assertNull(SemVer.parseVersionName(""))
    }

    @Test
    fun `semver comparison orders numerically`() {
        assertTrue(SemVer(1, 1, 2) > SemVer(1, 1, 1))
        assertTrue(SemVer(1, 2, 0) > SemVer(1, 1, 9))
        assertTrue(SemVer(2, 0, 0) > SemVer(1, 9, 9))
        assertTrue(SemVer(1, 10, 0) > SemVer(1, 9, 0))
        assertEquals(0, SemVer(1, 1, 2).compareTo(SemVer(1, 1, 2)))
    }

    @Test
    fun `split versionCode matches build offsets`() {
        assertEquals(1120, UpdateLogic.splitVersionCode(112, "universal"))
        assertEquals(1121, UpdateLogic.splitVersionCode(112, "armeabi-v7a"))
        assertEquals(1122, UpdateLogic.splitVersionCode(112, "arm64-v8a"))
        assertEquals(1123, UpdateLogic.splitVersionCode(112, "x86"))
        assertEquals(1124, UpdateLogic.splitVersionCode(112, "x86_64"))
        // Any base increment keeps every split above the previous release.
        for (abi in UpdateLogic.SPLIT_ABIS + "universal") {
            assertTrue(
                UpdateLogic.splitVersionCode(113, abi) >
                    UpdateLogic.splitVersionCode(112, "x86_64"),
            )
        }
    }

    private fun metadataWithAssets(vararg names: String): UpdateLogic.ReleaseMetadata =
        UpdateLogic.ReleaseMetadata(
            tag = "v1.1.2",
            version = SemVer(1, 1, 2),
            changelog = "notes",
            assets = names.map {
                UpdateLogic.ReleaseAsset(it, 1000L, "https://github.com/x/$it")
            },
        )

    @Test
    fun `abi selection follows device order then universal`() {
        val all = metadataWithAssets(
            "Euristic-1.1.2-armeabi-v7a.apk",
            "Euristic-1.1.2-arm64-v8a.apk",
            "Euristic-1.1.2-x86.apk",
            "Euristic-1.1.2-x86_64.apk",
            "Euristic-1.1.2-universal.apk",
            "SHA256SUMS",
        )
        assertEquals(
            "arm64-v8a",
            UpdateLogic.selectAsset(all, listOf("arm64-v8a", "armeabi-v7a"))?.second,
        )
        assertEquals(
            "armeabi-v7a",
            UpdateLogic.selectAsset(all, listOf("armeabi-v7a"))?.second,
        )
        assertEquals(
            "x86_64",
            UpdateLogic.selectAsset(all, listOf("x86_64", "x86"))?.second,
        )
        assertEquals("x86", UpdateLogic.selectAsset(all, listOf("x86"))?.second)
        // Unknown device ABI entries are skipped, not matched.
        assertEquals(
            "arm64-v8a",
            UpdateLogic.selectAsset(all, listOf("riscv64", "arm64-v8a"))?.second,
        )
    }

    @Test
    fun `abi selection falls back to next device abi then universal then null`() {
        val noArm64 = metadataWithAssets(
            "Euristic-1.1.2-armeabi-v7a.apk",
            "Euristic-1.1.2-universal.apk",
        )
        assertEquals(
            "armeabi-v7a",
            UpdateLogic.selectAsset(noArm64, listOf("arm64-v8a", "armeabi-v7a"))?.second,
        )
        val universalOnly = metadataWithAssets("Euristic-1.1.2-universal.apk")
        assertEquals(
            "universal",
            UpdateLogic.selectAsset(universalOnly, listOf("arm64-v8a"))?.second,
        )
        val wrongVersion = metadataWithAssets("Euristic-1.1.1-arm64-v8a.apk")
        assertNull(UpdateLogic.selectAsset(wrongVersion, listOf("arm64-v8a")))
        assertNull(UpdateLogic.selectAsset(metadataWithAssets(), listOf("arm64-v8a")))
    }

    @Test
    fun `sha256sums parsing handles coreutils variants`() {
        val hashA = "a".repeat(64)
        val hashB = "0123456789abcdef".repeat(4)
        val text = buildString {
            appendLine("$hashA  Euristic-1.1.2-arm64-v8a.apk")
            appendLine("$hashB *Euristic-1.1.2-universal.apk")
            appendLine("${"c".repeat(64)}\t./Euristic-1.1.2-x86.apk")
            appendLine("not-a-hash  Euristic-1.1.2-x86_64.apk")
            appendLine("garbage line")
            appendLine("")
            append("${"D".repeat(64)}  Euristic-1.1.2-armeabi-v7a.apk\r\n")
        }
        val parsed = UpdateLogic.parseSha256Sums(text)
        assertEquals(hashA, parsed["Euristic-1.1.2-arm64-v8a.apk"])
        assertEquals(hashB, parsed["Euristic-1.1.2-universal.apk"])
        assertEquals("c".repeat(64), parsed["Euristic-1.1.2-x86.apk"])
        assertEquals("d".repeat(64), parsed["Euristic-1.1.2-armeabi-v7a.apk"])
        assertNull(parsed["Euristic-1.1.2-x86_64.apk"])
        assertEquals(4, parsed.size)
    }

    @Test
    fun `download host allowlist is exact https only`() {
        assertTrue(
            UpdateLogic.isTrustedDownloadUrl(
                "https://github.com/XbibzOfficial777/Euristic/releases/download/v1.1.2/x.apk",
            ),
        )
        assertTrue(
            UpdateLogic.isTrustedDownloadUrl(
                "https://objects.githubusercontent.com/github-production-release-asset/x",
            ),
        )
        assertTrue(
            UpdateLogic.isTrustedDownloadUrl(
                "https://release-assets.githubusercontent.com/github-production-release-asset/x",
            ),
        )
        assertFalse(UpdateLogic.isTrustedDownloadUrl("http://github.com/x.apk"))
        assertFalse(UpdateLogic.isTrustedDownloadUrl("https://evil-github.com/x.apk"))
        assertFalse(UpdateLogic.isTrustedDownloadUrl("https://github.com.evil.com/x.apk"))
        assertFalse(UpdateLogic.isTrustedDownloadUrl("https://user@github.com/x.apk"))
        assertFalse(UpdateLogic.isTrustedDownloadUrl("https://github.com:8443/x.apk"))
        assertFalse(UpdateLogic.isTrustedDownloadUrl("https://api.github.com/x.apk"))
        assertFalse(UpdateLogic.isTrustedDownloadUrl("not a url"))
        assertTrue(UpdateLogic.isTrustedApiUrl(UpdateLogic.LATEST_RELEASE_URL))
    }

    @Test
    fun `asset file name parsing and cleanup rule`() {
        val parsed = UpdateLogic.parseAssetFileName("Euristic-1.1.2-arm64-v8a.apk.part")
        assertEquals(SemVer(1, 1, 2), parsed?.version)
        assertEquals("arm64-v8a", parsed?.abi)
        assertEquals(true, parsed?.isPart)
        assertNull(UpdateLogic.parseAssetFileName("Euristic-1.1.2-riscv.apk"))
        assertNull(UpdateLogic.parseAssetFileName("../evil.apk"))
        assertNull(UpdateLogic.parseAssetFileName("other.apk"))
        assertNull(UpdateLogic.parseAssetFileName("state.json"))

        val installed = SemVer(1, 1, 2)
        assertTrue(UpdateLogic.shouldDeleteCachedFile("Euristic-1.1.1-arm64-v8a.apk", installed))
        assertTrue(UpdateLogic.shouldDeleteCachedFile("Euristic-1.1.2-arm64-v8a.apk", installed))
        assertTrue(
            UpdateLogic.shouldDeleteCachedFile("Euristic-1.1.2-universal.apk.part", installed),
        )
        assertFalse(UpdateLogic.shouldDeleteCachedFile("Euristic-1.1.3-arm64-v8a.apk", installed))
        assertFalse(
            UpdateLogic.shouldDeleteCachedFile("Euristic-1.2.0-arm64-v8a.apk.part", installed),
        )
        assertTrue(UpdateLogic.shouldDeleteCachedFile("stale.apk", installed))
        assertFalse(UpdateLogic.shouldDeleteCachedFile("state.json", installed))
    }

    @Test
    fun `content range parsing`() {
        val range = UpdateLogic.parseContentRange("bytes 100-199/1000")
        assertEquals(100L, range?.start)
        assertEquals(199L, range?.endInclusive)
        assertEquals(1000L, range?.total)
        assertNull(UpdateLogic.parseContentRange("bytes 100-199/*")?.total)
        assertNull(UpdateLogic.parseContentRange("bytes 199-100/1000"))
        assertNull(UpdateLogic.parseContentRange("items 0-1/2"))
        assertNull(UpdateLogic.parseContentRange(null))
    }

    @Test
    fun `backoff doubles then caps at sixty seconds`() {
        assertEquals(2_000L, UpdateLogic.backoffDelayMs(1))
        assertEquals(4_000L, UpdateLogic.backoffDelayMs(2))
        assertEquals(8_000L, UpdateLogic.backoffDelayMs(3))
        assertEquals(16_000L, UpdateLogic.backoffDelayMs(4))
        assertEquals(32_000L, UpdateLogic.backoffDelayMs(5))
        assertEquals(60_000L, UpdateLogic.backoffDelayMs(6))
        assertEquals(60_000L, UpdateLogic.backoffDelayMs(20))
    }

    @Test
    fun `percent and mb formatting`() {
        assertEquals(0, UpdateLogic.percent(0L, 100L))
        assertEquals(42, UpdateLogic.percent(42L, 100L))
        assertEquals(100, UpdateLogic.percent(150L, 100L))
        assertEquals(0, UpdateLogic.percent(10L, 0L))
        assertEquals("38.5 MB", UpdateLogic.formatMb(38_500_000L, Locale.US))
        assertEquals("0.0 MB", UpdateLogic.formatMb(0L, Locale.US))
    }

    @Test
    fun `signer matching fails closed`() {
        assertTrue(UpdateLogic.signerMatches(setOf("a"), setOf("a", "old")))
        assertFalse(UpdateLogic.signerMatches(setOf("b"), setOf("a")))
        assertFalse(UpdateLogic.signerMatches(emptySet(), setOf("a")))
        assertFalse(UpdateLogic.signerMatches(setOf("a"), emptySet()))
        assertFalse(UpdateLogic.signerMatches(setOf("a", "b"), setOf("a")))
    }

    @Test
    fun `native abi validation`() {
        assertTrue(UpdateLogic.nativeAbiOk(emptySet(), "arm64-v8a", listOf("arm64-v8a")))
        assertTrue(
            UpdateLogic.nativeAbiOk(setOf("arm64-v8a"), "arm64-v8a", listOf("arm64-v8a")),
        )
        assertFalse(
            UpdateLogic.nativeAbiOk(setOf("armeabi-v7a"), "arm64-v8a", listOf("arm64-v8a")),
        )
        assertTrue(
            UpdateLogic.nativeAbiOk(
                setOf("armeabi-v7a", "arm64-v8a"), "universal", listOf("arm64-v8a"),
            ),
        )
        assertFalse(
            UpdateLogic.nativeAbiOk(setOf("x86"), "universal", listOf("arm64-v8a")),
        )
    }

    private fun info() = UpdateInfo(
        versionName = "1.1.2",
        tag = "v1.1.2",
        changelog = "",
        assetName = "Euristic-1.1.2-arm64-v8a.apk",
        abi = "arm64-v8a",
        sizeBytes = 1000L,
        sha256 = "a".repeat(64),
        downloadUrl = "https://github.com/x/Euristic-1.1.2-arm64-v8a.apk",
    )

    @Test
    fun `apk metadata validation release build`() {
        val ok = UpdateLogic.validateApkMetadata(
            info(), "com.app.euristic", "1.1.2", 1122L, setOf("sig"),
            "com.app.euristic", "1.1.1", 1112L, setOf("sig"),
        )
        assertNull(ok)
        assertEquals(
            UpdateError.PACKAGE_MISMATCH,
            UpdateLogic.validateApkMetadata(
                info(), "com.evil", "1.1.2", 1122L, setOf("sig"),
                "com.app.euristic", "1.1.1", 1112L, setOf("sig"),
            ),
        )
        assertEquals(
            UpdateError.VERSION_MISMATCH,
            UpdateLogic.validateApkMetadata(
                info(), "com.app.euristic", "1.1.3", 1132L, setOf("sig"),
                "com.app.euristic", "1.1.1", 1112L, setOf("sig"),
            ),
        )
        // Same versionCode (reinstall/downgrade) is not an update.
        assertEquals(
            UpdateError.VERSION_MISMATCH,
            UpdateLogic.validateApkMetadata(
                info(), "com.app.euristic", "1.1.2", 1112L, setOf("sig"),
                "com.app.euristic", "1.1.1", 1112L, setOf("sig"),
            ),
        )
        assertEquals(
            UpdateError.SIGNER_MISMATCH,
            UpdateLogic.validateApkMetadata(
                info(), "com.app.euristic", "1.1.2", 1122L, setOf("other"),
                "com.app.euristic", "1.1.1", 1112L, setOf("sig"),
            ),
        )
    }

    @Test
    fun `apk metadata validation debug build is semver only`() {
        // Debug package differs and signer differs: still valid, installs
        // the release app side by side; versionCode comparison is skipped.
        val ok = UpdateLogic.validateApkMetadata(
            info(), "com.app.euristic", "1.1.2", 1122L, setOf("release-sig"),
            "com.app.euristic.debug", "1.1.1-debug", 9999L, setOf("debug-sig"),
        )
        assertNull(ok)
        assertEquals(
            UpdateError.VERSION_MISMATCH,
            UpdateLogic.validateApkMetadata(
                info(), "com.app.euristic", "1.1.2", 1122L, setOf("release-sig"),
                "com.app.euristic.debug", "1.1.2-debug", 1122L, setOf("debug-sig"),
            ),
        )
    }
}
