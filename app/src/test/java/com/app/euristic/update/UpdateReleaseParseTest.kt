package com.app.euristic.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fixtures shaped like the real GitHub releases/latest payload (asset names
 * as published for v1.1.1; sizes/hashes are fixture values). The 1.1.2
 * fixture mirrors the release the updater ships in, so the first update it
 * can offer is exercised end to end at the parse layer.
 */
class UpdateReleaseParseTest {

    private fun releaseJson(
        tag: String,
        version: String,
        prerelease: Boolean = false,
        draft: Boolean = false,
        body: String = "## What's new\\n- Auto-updater\\n- Fixes",
        includeSums: Boolean = true,
    ): String {
        val assets = listOf(
            "Euristic-$version-armeabi-v7a.apk",
            "Euristic-$version-arm64-v8a.apk",
            "Euristic-$version-x86.apk",
            "Euristic-$version-x86_64.apk",
            "Euristic-$version-universal.apk",
        ).joinToString(",") { name ->
            """{"name":"$name","size":91234567,"browser_download_url":""" +
                """"https://github.com/XbibzOfficial777/Euristic/releases/download/$tag/$name"}"""
        }
        val sums = if (includeSums) {
            """,{"name":"SHA256SUMS","size":512,"browser_download_url":""" +
                """"https://github.com/XbibzOfficial777/Euristic/releases/download/$tag/SHA256SUMS"}"""
        } else {
            ""
        }
        return """
            {
              "tag_name": "$tag",
              "name": "Euristic $version",
              "draft": $draft,
              "prerelease": $prerelease,
              "body": "$body",
              "assets": [$assets$sums]
            }
        """.trimIndent()
    }

    private fun sumsText(version: String): String =
        listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64", "universal")
            .joinToString("\n") { abi ->
                "${"ab".repeat(32)}  Euristic-$version-$abi.apk"
            }

    @Test
    fun `parses real shaped v1_1_1 release`() {
        val result = UpdateLogic.parseReleaseMetadata(releaseJson("v1.1.1", "1.1.1"))
        val metadata = (result as UpdateLogic.MetadataResult.Ok).metadata
        assertEquals("v1.1.1", metadata.tag)
        assertEquals(SemVer(1, 1, 1), metadata.version)
        assertEquals(6, metadata.assets.size)
        assertEquals("## What's new\n- Auto-updater\n- Fixes", metadata.changelog)
    }

    @Test
    fun `builds update info for 1_1_2 with changelog verbatim`() {
        val metadata = (UpdateLogic.parseReleaseMetadata(
            releaseJson("v1.1.2", "1.1.2"),
        ) as UpdateLogic.MetadataResult.Ok).metadata
        val result = UpdateLogic.buildUpdateInfo(
            metadata, sumsText("1.1.2"), listOf("arm64-v8a", "armeabi-v7a"), SemVer(1, 1, 1),
        )
        val info = (result as UpdateLogic.InfoResult.Ok).info
        assertEquals("1.1.2", info.versionName)
        assertEquals("v1.1.2", info.tag)
        assertEquals("Euristic-1.1.2-arm64-v8a.apk", info.assetName)
        assertEquals("arm64-v8a", info.abi)
        assertEquals(91_234_567L, info.sizeBytes)
        assertEquals("ab".repeat(32), info.sha256)
        assertEquals("## What's new\n- Auto-updater\n- Fixes", info.changelog)
        assertTrue(info.downloadUrl.startsWith("https://github.com/"))
    }

    @Test
    fun `not newer is up to date even with broken sums`() {
        val metadata = (UpdateLogic.parseReleaseMetadata(
            releaseJson("v1.1.2", "1.1.2"),
        ) as UpdateLogic.MetadataResult.Ok).metadata
        assertEquals(
            UpdateLogic.InfoResult.UpToDate,
            UpdateLogic.buildUpdateInfo(metadata, null, listOf("arm64-v8a"), SemVer(1, 1, 2)),
        )
        assertEquals(
            UpdateLogic.InfoResult.UpToDate,
            UpdateLogic.buildUpdateInfo(metadata, null, listOf("arm64-v8a"), SemVer(1, 2, 0)),
        )
    }

    @Test
    fun `prerelease and draft are rejected`() {
        assertEquals(
            UpdateLogic.MetadataResult.Err(UpdateError.PRERELEASE),
            UpdateLogic.parseReleaseMetadata(
                releaseJson("v1.1.2", "1.1.2", prerelease = true),
            ),
        )
        assertEquals(
            UpdateLogic.MetadataResult.Err(UpdateError.NO_RELEASE),
            UpdateLogic.parseReleaseMetadata(releaseJson("v1.1.2", "1.1.2", draft = true)),
        )
        assertEquals(
            UpdateLogic.MetadataResult.Err(UpdateError.PRERELEASE),
            UpdateLogic.parseReleaseMetadata(releaseJson("v1.2.0-beta.1", "1.2.0")),
        )
    }

    @Test
    fun `malformed payloads are invalid metadata`() {
        assertEquals(
            UpdateLogic.MetadataResult.Err(UpdateError.INVALID_METADATA),
            UpdateLogic.parseReleaseMetadata("not json"),
        )
        assertEquals(
            UpdateLogic.MetadataResult.Err(UpdateError.INVALID_METADATA),
            UpdateLogic.parseReleaseMetadata("""{"tag_name":"release-1"}"""),
        )
        assertEquals(
            UpdateLogic.MetadataResult.Err(UpdateError.INVALID_METADATA),
            UpdateLogic.parseReleaseMetadata("""{"tag_name":"v1.1.2","assets":[]}"""),
        )
    }

    @Test
    fun `missing sums asset or entry is rejected`() {
        val metadata = (UpdateLogic.parseReleaseMetadata(
            releaseJson("v1.1.2", "1.1.2", includeSums = false),
        ) as UpdateLogic.MetadataResult.Ok).metadata
        assertEquals(null, UpdateLogic.sumsAsset(metadata))
        assertEquals(
            UpdateLogic.InfoResult.Err(UpdateError.INVALID_METADATA),
            UpdateLogic.buildUpdateInfo(
                metadata, null, listOf("arm64-v8a"), SemVer(1, 1, 1),
            ),
        )
        // Sums present but no line for the chosen asset.
        assertEquals(
            UpdateLogic.InfoResult.Err(UpdateError.INVALID_METADATA),
            UpdateLogic.buildUpdateInfo(
                metadata,
                "${"ab".repeat(32)}  Euristic-1.1.2-x86.apk",
                listOf("arm64-v8a"),
                SemVer(1, 1, 1),
            ),
        )
    }

    @Test
    fun `no asset for abi and untrusted host are rejected`() {
        val metadata = UpdateLogic.ReleaseMetadata(
            tag = "v1.1.2",
            version = SemVer(1, 1, 2),
            changelog = "",
            assets = listOf(
                UpdateLogic.ReleaseAsset(
                    "Euristic-1.1.2-x86.apk", 100L, "https://github.com/x/a.apk",
                ),
            ),
        )
        assertEquals(
            UpdateLogic.InfoResult.Err(UpdateError.NO_ASSET_FOR_ABI),
            UpdateLogic.buildUpdateInfo(metadata, "", listOf("arm64-v8a"), SemVer(1, 1, 1)),
        )
        val untrusted = metadata.copy(
            assets = listOf(
                UpdateLogic.ReleaseAsset(
                    "Euristic-1.1.2-arm64-v8a.apk", 100L, "https://evil.example/a.apk",
                ),
            ),
        )
        assertEquals(
            UpdateLogic.InfoResult.Err(UpdateError.UNTRUSTED_HOST),
            UpdateLogic.buildUpdateInfo(
                untrusted, sumsText("1.1.2"), listOf("arm64-v8a"), SemVer(1, 1, 1),
            ),
        )
    }
}
