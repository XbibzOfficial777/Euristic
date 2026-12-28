package com.app.euristic.update

import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

/**
 * Pure decision logic for the updater: no Android types, so every rule here
 * is unit-tested on the JVM. Android code only gathers inputs (installed
 * version, SUPPORTED_ABIS, PackageInfo fields) and acts on the verdicts.
 *
 * Version decision, recorded deliberately: GitHub release metadata carries
 * no versionCode, and deriving one from semver would be guessing (the base
 * versionCode is a build input, not a function of X.Y.Z). So an update is
 * *offered* when the release semver is strictly newer than the installed
 * versionName, and the candidate's real versionCode is validated from the
 * downloaded APK (getPackageArchiveInfo) before install: it must be greater
 * than the installed longVersionCode. Split APKs carry
 * base*10+abiOffset (universal base*10), so any base increment keeps a
 * split candidate above a split install of the previous release.
 */
data class SemVer(val major: Int, val minor: Int, val patch: Int) : Comparable<SemVer> {
    override fun compareTo(other: SemVer): Int =
        compareValuesBy(this, other, SemVer::major, SemVer::minor, SemVer::patch)

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        // Strict semver core: no leading zeros, no suffixes, bounded parts.
        private val CORE = Regex("""(0|[1-9]\d{0,5})\.(0|[1-9]\d{0,5})\.(0|[1-9]\d{0,5})""")

        /** Release tags must be exactly "vX.Y.Z". */
        fun parseTag(tag: String): SemVer? {
            if (!tag.startsWith("v")) return null
            return parseCore(tag.substring(1))
        }

        /** Installed/APK versionName; the debug build appends "-debug". */
        fun parseVersionName(versionName: String?): SemVer? {
            if (versionName.isNullOrBlank()) return null
            return parseCore(versionName.trim().removeSuffix("-debug"))
        }

        private fun parseCore(text: String): SemVer? {
            val match = CORE.matchEntire(text) ?: return null
            val (major, minor, patch) = match.destructured
            return SemVer(major.toInt(), minor.toInt(), patch.toInt())
        }
    }
}

object UpdateLogic {
    // vX.Y.Z with a prerelease suffix, e.g. v1.2.0-beta.1.
    private val PRERELEASE_TAG =
        Regex("""v(0|[1-9]\d{0,5})\.(0|[1-9]\d{0,5})\.(0|[1-9]\d{0,5})-.+""")

    const val RELEASE_PACKAGE: String = "com.app.euristic"
    const val UNIVERSAL_ABI: String = "universal"
    const val SUMS_ASSET_NAME: String = "SHA256SUMS"
    const val LATEST_RELEASE_URL: String =
        "https://api.github.com/repos/XbibzOfficial777/Euristic/releases/latest"

    /** ABIs the release publishes splits for, in build.gradle.kts order. */
    val SPLIT_ABIS: List<String> = listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")

    private val DOWNLOAD_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
    )
    private val API_HOSTS = setOf("api.github.com")

    /** Split versionCode offset; must match androidComponents in build.gradle.kts. */
    fun abiOffset(abi: String): Int = when (abi) {
        "armeabi-v7a" -> 1
        "arm64-v8a" -> 2
        "x86" -> 3
        "x86_64" -> 4
        else -> 0 // universal
    }

    fun splitVersionCode(baseVersionCode: Int, abi: String): Int =
        baseVersionCode * 10 + abiOffset(abi)

    fun assetName(versionName: String, abi: String): String =
        "Euristic-$versionName-$abi.apk"

    data class ParsedAssetName(val version: SemVer, val abi: String, val isPart: Boolean)

    // ABI group allows '-': split ABIs are "armeabi-v7a"/"arm64-v8a".
    private val ASSET_NAME =
        Regex("""Euristic-(\d+\.\d+\.\d+)-([A-Za-z0-9_-]+)\.apk(\.part)?""")

    fun parseAssetFileName(fileName: String): ParsedAssetName? {
        val match = ASSET_NAME.matchEntire(fileName) ?: return null
        val version = SemVer.parseVersionName(match.groupValues[1]) ?: return null
        val abi = match.groupValues[2]
        if (abi != UNIVERSAL_ABI && abi !in SPLIT_ABIS) return null
        return ParsedAssetName(version, abi, match.groupValues[3].isNotEmpty())
    }

    /**
     * Cleanup rule for filesDir/updates (a directory only the updater
     * writes): delete APK/partial files at or below the installed version,
     * keep a newer not-yet-installed download, and delete unparseable
     * .apk/.part leftovers. Anything else is not ours; keep it.
     */
    fun shouldDeleteCachedFile(fileName: String, installed: SemVer): Boolean {
        val parsed = parseAssetFileName(fileName)
        if (parsed != null) return parsed.version <= installed
        return fileName.endsWith(".apk") || fileName.endsWith(".part")
    }

    data class ReleaseAsset(val name: String, val sizeBytes: Long, val downloadUrl: String)

    data class ReleaseMetadata(
        val tag: String,
        val version: SemVer,
        val changelog: String,
        val assets: List<ReleaseAsset>,
    )

    sealed interface MetadataResult {
        data class Ok(val metadata: ReleaseMetadata) : MetadataResult
        data class Err(val error: UpdateError) : MetadataResult
    }

    /**
     * Parses a GitHub "latest release" payload. Drafts are invisible to the
     * unauthenticated latest endpoint, but reject anyway; prereleases are
     * rejected even though /latest normally excludes them, because the
     * endpoint semantics are GitHub's to change, not ours to trust.
     */
    fun parseReleaseMetadata(json: String): MetadataResult {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            return MetadataResult.Err(UpdateError.INVALID_METADATA)
        }
        if (root.optBoolean("draft", false)) {
            return MetadataResult.Err(UpdateError.NO_RELEASE)
        }
        if (root.optBoolean("prerelease", false)) {
            return MetadataResult.Err(UpdateError.PRERELEASE)
        }
        val tag = root.optString("tag_name").trim()
        if (tag.isEmpty()) return MetadataResult.Err(UpdateError.INVALID_METADATA)
        val version = SemVer.parseTag(tag)
            ?: return MetadataResult.Err(
                // A suffix like v1.2.0-beta is a prerelease in all but
                // flag; a non-semver tag that merely contains a dash
                // ("release-1") is malformed metadata, not a prerelease.
                if (PRERELEASE_TAG.matches(tag)) UpdateError.PRERELEASE
                else UpdateError.INVALID_METADATA,
            )
        val assetsJson = root.optJSONArray("assets")
            ?: return MetadataResult.Err(UpdateError.INVALID_METADATA)
        val assets = mutableListOf<ReleaseAsset>()
        for (i in 0 until assetsJson.length()) {
            val item = assetsJson.optJSONObject(i) ?: continue
            val name = item.optString("name").trim()
            val url = item.optString("browser_download_url").trim()
            val size = item.optLong("size", -1L)
            if (name.isEmpty() || url.isEmpty()) continue
            assets += ReleaseAsset(name, size, url)
        }
        if (assets.isEmpty()) return MetadataResult.Err(UpdateError.INVALID_METADATA)
        // Changelog is the release body verbatim, shown in-app as-is.
        val changelog = if (root.isNull("body")) "" else root.optString("body")
        return MetadataResult.Ok(ReleaseMetadata(tag, version, changelog, assets))
    }

    /**
     * Picks the asset for this device: first device ABI (in the device's own
     * preference order) that the release actually published, else universal.
     */
    fun selectAsset(
        metadata: ReleaseMetadata,
        deviceAbis: List<String>,
    ): Pair<ReleaseAsset, String>? {
        val versionName = metadata.version.toString()
        for (abi in deviceAbis) {
            if (abi !in SPLIT_ABIS) continue
            val wanted = assetName(versionName, abi)
            metadata.assets.firstOrNull { it.name == wanted }?.let { return it to abi }
        }
        val universal = assetName(versionName, UNIVERSAL_ABI)
        return metadata.assets.firstOrNull { it.name == universal }
            ?.let { it to UNIVERSAL_ABI }
    }

    fun sumsAsset(metadata: ReleaseMetadata): ReleaseAsset? =
        metadata.assets.firstOrNull { it.name == SUMS_ASSET_NAME }

    private val SHA256_HEX = Regex("""[0-9a-fA-F]{64}""")

    fun isSha256Hex(text: String): Boolean = SHA256_HEX.matches(text)

    /**
     * Parses SHA256SUMS ("<sha256>  <name>" per line, coreutils format;
     * tolerates tabs, CRLF, a leading "*" binary marker, and "./" prefixes).
     * Lines that do not parse are ignored; a missing entry is the caller's
     * rejection, never a silent pass.
     */
    fun parseSha256Sums(text: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val splitAt = line.indexOfFirst { it == ' ' || it == '\t' }
            if (splitAt <= 0) continue
            val hash = line.substring(0, splitAt)
            if (!isSha256Hex(hash)) continue
            val name = line.substring(splitAt).trim()
                .removePrefix("*").removePrefix("./").trim()
            if (name.isEmpty() || name.contains('/') || name.contains('\\')) continue
            result[name] = hash.lowercase(Locale.ROOT)
        }
        return result
    }

    sealed interface InfoResult {
        data class Ok(val info: UpdateInfo) : InfoResult
        data object UpToDate : InfoResult
        data class Err(val error: UpdateError) : InfoResult
    }

    /**
     * Full offer decision from parsed metadata + SHA256SUMS text. Order is
     * deliberate: not-newer short-circuits before asset/hash checks so an
     * up-to-date install never errors on a malformed old release.
     */
    fun buildUpdateInfo(
        metadata: ReleaseMetadata,
        sumsText: String?,
        deviceAbis: List<String>,
        installed: SemVer,
    ): InfoResult {
        if (metadata.version <= installed) return InfoResult.UpToDate
        val (asset, abi) = selectAsset(metadata, deviceAbis)
            ?: return InfoResult.Err(UpdateError.NO_ASSET_FOR_ABI)
        if (asset.sizeBytes <= 0L) return InfoResult.Err(UpdateError.INVALID_METADATA)
        if (!isTrustedDownloadUrl(asset.downloadUrl)) {
            return InfoResult.Err(UpdateError.UNTRUSTED_HOST)
        }
        if (sumsText == null) return InfoResult.Err(UpdateError.INVALID_METADATA)
        val sha256 = parseSha256Sums(sumsText)[asset.name]
            ?: return InfoResult.Err(UpdateError.INVALID_METADATA)
        return InfoResult.Ok(
            UpdateInfo(
                versionName = metadata.version.toString(),
                tag = metadata.tag,
                changelog = metadata.changelog,
                assetName = asset.name,
                abi = abi,
                sizeBytes = asset.sizeBytes,
                sha256 = sha256,
                downloadUrl = asset.downloadUrl,
            ),
        )
    }

    fun isTrustedDownloadUrl(url: String): Boolean = isTrustedUrl(url, DOWNLOAD_HOSTS)

    fun isTrustedApiUrl(url: String): Boolean = isTrustedUrl(url, API_HOSTS)

    /**
     * https only, exact host allowlist, no userinfo, default port only.
     * Applied to the initial URL and to every redirect hop.
     */
    fun isTrustedUrl(url: String, allowedHosts: Set<String>): Boolean {
        val uri = try {
            URI(url)
        } catch (e: Exception) {
            return false
        }
        if (!"https".equals(uri.scheme, ignoreCase = true)) return false
        if (uri.userInfo != null) return false
        if (uri.port != -1 && uri.port != 443) return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        return host in allowedHosts
    }

    fun downloadHosts(): Set<String> = DOWNLOAD_HOSTS

    fun apiHosts(): Set<String> = API_HOSTS

    data class ContentRange(val start: Long, val endInclusive: Long, val total: Long?)

    private val CONTENT_RANGE = Regex("""bytes (\d+)-(\d+)/(\d+|\*)""")

    fun parseContentRange(header: String?): ContentRange? {
        if (header == null) return null
        val match = CONTENT_RANGE.matchEntire(header.trim()) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        if (end < start) return null
        val total = if (match.groupValues[3] == "*") null
        else match.groupValues[3].toLongOrNull() ?: return null
        return ContentRange(start, end, total)
    }

    /** Exponential backoff per retry attempt (1-based), capped at 60 s. */
    fun backoffDelayMs(attempt: Int): Long = when {
        attempt <= 1 -> 2_000L
        attempt == 2 -> 4_000L
        attempt == 3 -> 8_000L
        attempt == 4 -> 16_000L
        attempt == 5 -> 32_000L
        else -> 60_000L
    }

    fun percent(downloadedBytes: Long, totalBytes: Long): Int {
        if (totalBytes <= 0L) return 0
        return ((downloadedBytes.coerceIn(0L, totalBytes) * 100L) / totalBytes).toInt()
    }

    /** Decimal MB with one fraction digit, in the caller's locale. */
    fun formatMb(bytes: Long, locale: Locale): String =
        String.format(locale, "%.1f MB", bytes.coerceAtLeast(0L) / 1_000_000.0)

    fun sha256Hex(file: File): String = file.inputStream().use { sha256Hex(it) }

    fun sha256Hex(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read > 0) digest.update(buffer, 0, read)
        }
        return digest.digest().joinToString("") { String.format(Locale.ROOT, "%02x", it) }
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { String.format(Locale.ROOT, "%02x", it) }

    /**
     * Signer continuity: every signer of the candidate must appear in the
     * installed app's signing history (which includes current signers and
     * rotation lineage). Empty signer data fails closed.
     */
    fun signerMatches(candidateSigners: Set<String>, installedHistory: Set<String>): Boolean =
        candidateSigners.isNotEmpty() && installedHistory.isNotEmpty() &&
            candidateSigners.all { it in installedHistory }

    /**
     * Native-library ABI check from the APK's lib/<abi>/ entries. An APK
     * with no native libs runs anywhere; otherwise the chosen ABI (or, for
     * universal, one of the device's ABIs) must be present.
     */
    fun nativeAbiOk(entryAbis: Set<String>, infoAbi: String, deviceAbis: List<String>): Boolean {
        if (entryAbis.isEmpty()) return true
        return if (infoAbi == UNIVERSAL_ABI) {
            deviceAbis.any { it in entryAbis }
        } else {
            infoAbi in entryAbis
        }
    }

    /**
     * Final pre-install verdict from extracted PackageInfo fields; null means
     * install may proceed.
     *
     * Release build (installed package == candidate package): versionCode
     * must increase and signers must match, exactly what the platform would
     * enforce, checked early so the user gets a specific error instead of a
     * generic installer failure.
     *
     * Debug build (installed com.app.euristic.debug): the release APK can
     * never install over it (different package), so versionCode/signer
     * comparison against the debug app is meaningless; the candidate still
     * must be the release package, match the offered version, and be newer
     * by semver. Installing it places the release app side by side.
     */
    fun validateApkMetadata(
        info: UpdateInfo,
        apkPackage: String?,
        apkVersionName: String?,
        apkVersionCode: Long,
        apkSigners: Set<String>,
        installedPackage: String,
        installedVersionName: String?,
        installedVersionCode: Long,
        installedSignerHistory: Set<String>,
    ): UpdateError? {
        if (apkPackage != RELEASE_PACKAGE) return UpdateError.PACKAGE_MISMATCH
        val apkVersion = SemVer.parseVersionName(apkVersionName)
            ?: return UpdateError.VERSION_MISMATCH
        if (apkVersion.toString() != info.versionName) return UpdateError.VERSION_MISMATCH
        if (installedPackage == RELEASE_PACKAGE) {
            if (apkVersionCode <= installedVersionCode) return UpdateError.VERSION_MISMATCH
            if (!signerMatches(apkSigners, installedSignerHistory)) {
                return UpdateError.SIGNER_MISMATCH
            }
        } else {
            val installed = SemVer.parseVersionName(installedVersionName)
                ?: return UpdateError.VERSION_MISMATCH
            if (apkVersion <= installed) return UpdateError.VERSION_MISMATCH
        }
        return null
    }
}
