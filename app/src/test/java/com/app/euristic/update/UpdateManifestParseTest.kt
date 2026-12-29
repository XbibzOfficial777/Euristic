package com.app.euristic.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Manifest fixtures: [LIVE_MANIFEST] is the payload served for 1.1.3
 * (versionCode 1132 = base 113, arm64-v8a split), with asset URLs on the
 * current euristic.xbibzsubdo.web.id host. The builder produces the same
 * shape for newer/invalid variants.
 */
class UpdateManifestParseTest {

    private fun assetEntry(
        version: String,
        abi: String,
        fileName: String = "Euristic-$version-$abi.apk",
        url: String = "https://euristic.xbibzsubdo.web.id/euristic/$version/" +
            "Euristic-$version-$abi.apk",
        size: String = "20000000",
        sha256: String = "ab".repeat(32),
    ): String =
        """"$abi": {"fileName": "$fileName", "url": "$url", "size": $size, """ +
            """"sha256": "$sha256"}"""

    private fun manifestJson(
        version: String = "1.1.4",
        app: String = "euristic",
        packageName: String = "com.app.euristic",
        versionFields: String = "\"versionCode\": 1142",
        assets: List<String> = listOf(
            assetEntry(version, "arm64-v8a"),
            assetEntry(version, "universal"),
        ),
    ): String = """
        {
          "app": "$app",
          "packageName": "$packageName",
          "versionName": "$version",
          ${if (versionFields.isEmpty()) "" else "$versionFields,"}
          "publishedAt": "2026-12-30T00:00:00Z",
          "changelog": "Catatan rilis",
          "assets": { ${assets.joinToString(",")} }
        }
    """.trimIndent()

    private fun parseOk(json: String): UpdateLogic.UpdateManifest =
        (UpdateLogic.parseManifest(json) as UpdateLogic.ManifestResult.Ok).manifest

    private fun releaseInstalled(version: String, code: Long) =
        UpdateLogic.InstalledVersion(SemVer.parseCore(version)!!, code, isDebug = false)

    private fun debugInstalled(version: String, code: Long) =
        UpdateLogic.InstalledVersion(SemVer.parseCore(version)!!, code, isDebug = true)

    private fun build(
        json: String,
        installed: UpdateLogic.InstalledVersion,
        deviceAbis: List<String> = listOf("arm64-v8a", "armeabi-v7a"),
    ): UpdateLogic.InfoResult =
        UpdateLogic.buildUpdateInfo(parseOk(json), deviceAbis, installed)

    @Test
    fun `live 1_1_3 manifest parses and offers to older install`() {
        val manifest = parseOk(LIVE_MANIFEST)
        assertEquals(SemVer(1, 1, 3), manifest.version)
        // versionCode 1132 is the arm64-v8a split code: base 113.
        assertEquals(113, manifest.baseVersionCode)
        assertEquals(5, manifest.assets.size)
        assertTrue(manifest.changelog.startsWith("Notifikasi rilis baru"))

        val info = (build(LIVE_MANIFEST, releaseInstalled("1.1.2", 1122L))
            as UpdateLogic.InfoResult.Ok).info
        assertEquals("1.1.3", info.versionName)
        assertEquals(1132L, info.versionCode)
        assertEquals("Euristic-1.1.3-arm64-v8a.apk", info.assetName)
        assertEquals("arm64-v8a", info.abi)
        assertEquals(19_246_932L, info.sizeBytes)
        assertEquals(
            "11bdbe7ecbae149e0c9d380a1bda1e66176f2d0e12668daa7d3b2fe02563975a",
            info.sha256,
        )
        assertEquals(
            "https://euristic.xbibzsubdo.web.id/euristic/1.1.3/" +
                "Euristic-1.1.3-arm64-v8a.apk",
            info.downloadUrl,
        )
        assertEquals(manifest.changelog, info.changelog)
    }

    @Test
    fun `same version is up to date, universal install gets split upgrade`() {
        assertEquals(
            UpdateLogic.InfoResult.UpToDate,
            build(LIVE_MANIFEST, releaseInstalled("1.1.3", 1132L)),
        )
        assertEquals(
            UpdateLogic.InfoResult.UpToDate,
            build(
                LIVE_MANIFEST,
                releaseInstalled("1.1.3", 1134L),
                deviceAbis = listOf("x86_64", "x86"),
            ),
        )
        // Same versionName, but the arm64-v8a split code (1132) is above
        // the universal install (1130): offered, as the platform allows.
        val info = (build(LIVE_MANIFEST, releaseInstalled("1.1.3", 1130L))
            as UpdateLogic.InfoResult.Ok).info
        assertEquals("1.1.3", info.versionName)
        assertEquals(1132L, info.versionCode)
        // Newer versionName whose base was not bumped cannot install over
        // the same split code, so it is not offered either.
        assertEquals(
            UpdateLogic.InfoResult.UpToDate,
            build(
                manifestJson(versionFields = "\"versionCode\": 1132"),
                releaseInstalled("1.1.3", 1132L),
            ),
        )
        // A current split install is up to date even if the same-version
        // manifest has no usable asset for it: the verdict cannot depend
        // on the asset, so it is not validated.
        assertEquals(
            UpdateLogic.InfoResult.UpToDate,
            build(
                manifestJson(
                    version = "1.1.3",
                    versionFields = "\"versionCode\": 1132",
                    assets = listOf(assetEntry("1.1.3", "x86")),
                ),
                releaseInstalled("1.1.3", 1132L),
            ),
        )
    }

    @Test
    fun `newer manifest with baseVersionCode, both fields, or neither`() {
        val installed = releaseInstalled("1.1.3", 1132L)
        // Future format: baseVersionCode only.
        val byBase = (build(
            manifestJson(versionFields = "\"baseVersionCode\": 114"),
            installed,
        ) as UpdateLogic.InfoResult.Ok).info
        assertEquals("1.1.4", byBase.versionName)
        assertEquals(1142L, byBase.versionCode)
        // Both present and agreeing (114 * 10 + 2 == 1142).
        assertTrue(
            build(
                manifestJson(
                    versionFields = "\"baseVersionCode\": 114, \"versionCode\": 1142",
                ),
                installed,
            ) is UpdateLogic.InfoResult.Ok,
        )
        // Both present but disagreeing, a versionCode that is not the
        // arm64-v8a split code, neither field, and non-numeric values are
        // all invalid metadata, never guessed at.
        for (fields in listOf(
            "\"baseVersionCode\": 114, \"versionCode\": 1132",
            "\"versionCode\": 1140",
            "\"versionCode\": 1141",
            "\"versionCode\": 1144",
            "\"baseVersionCode\": 0",
            "\"baseVersionCode\": \"114\"",
            "\"versionCode\": 1142.5",
            "",
        )) {
            assertEquals(
                fields,
                UpdateLogic.ManifestResult.Err(UpdateError.INVALID_METADATA),
                UpdateLogic.parseManifest(manifestJson(versionFields = fields)),
            )
        }
    }

    @Test
    fun `abi fallback to next device abi then universal`() {
        val installed = releaseInstalled("1.1.3", 1132L)
        // No arm64-v8a asset: the device's next ABI wins over universal.
        val nextAbi = (build(
            manifestJson(
                assets = listOf(
                    assetEntry("1.1.4", "armeabi-v7a"),
                    assetEntry("1.1.4", "universal"),
                ),
            ),
            installed,
        ) as UpdateLogic.InfoResult.Ok).info
        assertEquals("armeabi-v7a", nextAbi.abi)
        assertEquals(1141L, nextAbi.versionCode)
        // Only universal published: universal, offset 0.
        val universal = (build(
            manifestJson(assets = listOf(assetEntry("1.1.4", "universal"))),
            installed,
        ) as UpdateLogic.InfoResult.Ok).info
        assertEquals("universal", universal.abi)
        assertEquals(1140L, universal.versionCode)
        assertEquals("Euristic-1.1.4-universal.apk", universal.assetName)
        // Nothing this device can use.
        assertEquals(
            UpdateLogic.InfoResult.Err(UpdateError.NO_ASSET_FOR_ABI),
            build(
                manifestJson(assets = listOf(assetEntry("1.1.4", "x86"))),
                installed,
            ),
        )
        assertEquals(
            UpdateLogic.InfoResult.Err(UpdateError.NO_ASSET_FOR_ABI),
            build(manifestJson(assets = emptyList()), installed),
        )
    }

    @Test
    fun `evil download host is untrusted, wrong path is invalid`() {
        val installed = releaseInstalled("1.1.3", 1132L)
        for (url in listOf(
            "https://evil.example/euristic/1.1.4/Euristic-1.1.4-arm64-v8a.apk",
            "https://euristic.xbibzsubdo.web.id.evil.com/euristic/1.1.4/" +
                "Euristic-1.1.4-arm64-v8a.apk",
            "https://github.com/XbibzOfficial777/Euristic/releases/download/" +
                "v1.1.4/Euristic-1.1.4-arm64-v8a.apk",
            // The previous shared update host is rejected too.
            "https://update.xbibzsubdo.web.id/euristic/1.1.4/" +
                "Euristic-1.1.4-arm64-v8a.apk",
            "http://euristic.xbibzsubdo.web.id/euristic/1.1.4/" +
                "Euristic-1.1.4-arm64-v8a.apk",
        )) {
            assertEquals(
                url,
                UpdateLogic.InfoResult.Err(UpdateError.UNTRUSTED_HOST),
                build(
                    manifestJson(
                        assets = listOf(assetEntry("1.1.4", "arm64-v8a", url = url)),
                    ),
                    installed,
                ),
            )
        }
        // Trusted host but not the exact path for this version/asset.
        for (url in listOf(
            "https://euristic.xbibzsubdo.web.id/euristic/1.1.3/" +
                "Euristic-1.1.4-arm64-v8a.apk",
            "https://euristic.xbibzsubdo.web.id/euristic/1.1.4/other.apk",
            "https://euristic.xbibzsubdo.web.id/euristic/1.1.4/" +
                "Euristic-1.1.4-arm64-v8a.apk?download=1",
        )) {
            assertEquals(
                url,
                UpdateLogic.InfoResult.Err(UpdateError.INVALID_METADATA),
                build(
                    manifestJson(
                        assets = listOf(assetEntry("1.1.4", "arm64-v8a", url = url)),
                    ),
                    installed,
                ),
            )
        }
    }

    @Test
    fun `invalid hash size and fileName are rejected`() {
        val installed = releaseInstalled("1.1.3", 1132L)
        val invalidAssets = listOf(
            assetEntry("1.1.4", "arm64-v8a", sha256 = "abcd"),
            assetEntry("1.1.4", "arm64-v8a", sha256 = "g".repeat(64)),
            assetEntry("1.1.4", "arm64-v8a", sha256 = ""),
            assetEntry("1.1.4", "arm64-v8a", size = "0"),
            assetEntry("1.1.4", "arm64-v8a", size = "-5"),
            assetEntry("1.1.4", "arm64-v8a", size = "\"20000000\""),
            assetEntry("1.1.4", "arm64-v8a", size = "1.5"),
            // fileName must match pattern + version + ABI exactly.
            assetEntry("1.1.4", "arm64-v8a", fileName = "Euristic-1.1.3-arm64-v8a.apk"),
            assetEntry("1.1.4", "arm64-v8a", fileName = "Euristic-1.1.4-x86_64.apk"),
            assetEntry("1.1.4", "arm64-v8a", fileName = "../Euristic-1.1.4-arm64-v8a.apk"),
            assetEntry("1.1.4", "arm64-v8a", fileName = "euristic-1.1.4-arm64-v8a.apk"),
            // Present but not an object: rejected, not a silent fallback
            // to the universal asset that is also published here.
            "\"arm64-v8a\": \"oops\"",
        )
        for (asset in invalidAssets) {
            assertEquals(
                asset,
                UpdateLogic.InfoResult.Err(UpdateError.INVALID_METADATA),
                build(
                    manifestJson(
                        assets = listOf(asset, assetEntry("1.1.4", "universal")),
                    ),
                    installed,
                ),
            )
        }
        // Uppercase hex is valid and normalized to lowercase.
        val info = (build(
            manifestJson(
                assets = listOf(assetEntry("1.1.4", "arm64-v8a", sha256 = "AB".repeat(32))),
            ),
            installed,
        ) as UpdateLogic.InfoResult.Ok).info
        assertEquals("ab".repeat(32), info.sha256)
    }

    @Test
    fun `package app and versionName identity is strict`() {
        assertEquals(
            UpdateLogic.ManifestResult.Err(UpdateError.PACKAGE_MISMATCH),
            UpdateLogic.parseManifest(manifestJson(packageName = "com.evil.euristic")),
        )
        assertEquals(
            UpdateLogic.ManifestResult.Err(UpdateError.INVALID_METADATA),
            UpdateLogic.parseManifest(manifestJson(app = "other-app")),
        )
        for (version in listOf("v1.1.4", "1.1.4-debug", "1.1.4-beta.1", "1.1", "01.1.4")) {
            assertEquals(
                version,
                UpdateLogic.ManifestResult.Err(UpdateError.INVALID_METADATA),
                UpdateLogic.parseManifest(manifestJson(version = version)),
            )
        }
        assertEquals(
            UpdateLogic.ManifestResult.Err(UpdateError.INVALID_METADATA),
            UpdateLogic.parseManifest("not json"),
        )
        assertEquals(
            UpdateLogic.ManifestResult.Err(UpdateError.INVALID_METADATA),
            UpdateLogic.parseManifest("""{"app": "euristic"}"""),
        )
    }

    @Test
    fun `debug build compares semver, release compares versionCode`() {
        // Debug install with a far higher versionCode still gets the
        // semver-newer release offered (side-by-side install).
        assertTrue(
            build(manifestJson(), debugInstalled("1.1.3", 9999L))
                is UpdateLogic.InfoResult.Ok,
        )
        // Same semver is not an update for debug even when the candidate
        // split code is above the debug install's code.
        assertEquals(
            UpdateLogic.InfoResult.UpToDate,
            build(LIVE_MANIFEST, debugInstalled("1.1.3", 1130L)),
        )
        assertEquals(
            UpdateLogic.InfoResult.UpToDate,
            build(manifestJson(), debugInstalled("1.1.4", 1142L)),
        )
    }

    @Test
    fun `persisted offer newer check follows the same rule`() {
        val info = (build(LIVE_MANIFEST, releaseInstalled("1.1.2", 1122L))
            as UpdateLogic.InfoResult.Ok).info
        assertTrue(UpdateLogic.isOfferNewer(info, releaseInstalled("1.1.2", 1122L)))
        assertTrue(UpdateLogic.isOfferNewer(info, releaseInstalled("1.1.3", 1130L)))
        assertFalse(UpdateLogic.isOfferNewer(info, releaseInstalled("1.1.3", 1132L)))
        assertTrue(UpdateLogic.isOfferNewer(info, debugInstalled("1.1.2", 9999L)))
        assertFalse(UpdateLogic.isOfferNewer(info, debugInstalled("1.1.3", 1130L)))
        // An offer persisted before versionCode existed is never newer.
        assertFalse(
            UpdateLogic.isOfferNewer(
                info.copy(versionCode = 0L),
                releaseInstalled("1.1.2", 1122L),
            ),
        )
    }

    private companion object {
        // Exact live payload for 1.1.3, fetched 2026-12-29.
        val LIVE_MANIFEST: String = """
            {
              "app": "euristic",
              "packageName": "com.app.euristic",
              "versionName": "1.1.3",
              "versionCode": 1132,
              "publishedAt": "2026-12-29T06:07:19Z",
              "changelog": "Notifikasi rilis baru artis yang diikuti; perbaikan detail playlist, bahasa Indonesia default, navbar slider, toggle liquid glass iOS 26, lirik di tengah; build rilis terkompresi penuh (R8/minify/shrink); auto-update dengan verifikasi SHA-256 dan sertifikat.",
              "assets": {
                "arm64-v8a": {
                  "fileName": "Euristic-1.1.3-arm64-v8a.apk",
                  "url": "https://euristic.xbibzsubdo.web.id/euristic/1.1.3/Euristic-1.1.3-arm64-v8a.apk",
                  "size": 19246932,
                  "sha256": "11bdbe7ecbae149e0c9d380a1bda1e66176f2d0e12668daa7d3b2fe02563975a"
                },
                "armeabi-v7a": {
                  "fileName": "Euristic-1.1.3-armeabi-v7a.apk",
                  "url": "https://euristic.xbibzsubdo.web.id/euristic/1.1.3/Euristic-1.1.3-armeabi-v7a.apk",
                  "size": 17949834,
                  "sha256": "721e3d5ac19289b05308215c3d6510a185e9071b3b6f03b61808a75907ae4b01"
                },
                "universal": {
                  "fileName": "Euristic-1.1.3-universal.apk",
                  "url": "https://euristic.xbibzsubdo.web.id/euristic/1.1.3/Euristic-1.1.3-universal.apk",
                  "size": 65031864,
                  "sha256": "91771b114f513007a0b2592cd06194af6a159ec95ab11b96a7ab155df2c40cbb"
                },
                "x86": {
                  "fileName": "Euristic-1.1.3-x86.apk",
                  "url": "https://euristic.xbibzsubdo.web.id/euristic/1.1.3/Euristic-1.1.3-x86.apk",
                  "size": 21400495,
                  "sha256": "afad92cd89e0f5e58939f48d87203a3d9d3b35903676910686a9f5e5b0d05365"
                },
                "x86_64": {
                  "fileName": "Euristic-1.1.3-x86_64.apk",
                  "url": "https://euristic.xbibzsubdo.web.id/euristic/1.1.3/Euristic-1.1.3-x86_64.apk",
                  "size": 22050739,
                  "sha256": "2f85f5676df07253cb33bfde66ebdc69fdb9c7d0ad723e53d9f2b72e6e17e589"
                }
              }
            }
        """.trimIndent()
    }
}
