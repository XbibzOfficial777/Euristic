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
 * Updates come from a single manifest on the trusted update host
 * ([MANIFEST_URL]); there is no other source. The manifest carries the
 * release versionName plus either baseVersionCode or, in the current
 * format, versionCode holding the arm64-v8a split code
 * (baseVersionCode * 10 + 2). Both are supported and must agree when both
 * are present.
 *
 * Version decision, recorded deliberately: split APKs carry
 * baseVersionCode * 10 + abiOffset (universal offset 0), so the candidate
 * versionCode for the selected ABI is known before downloading. A release
 * install is offered an update exactly when that candidate code is greater
 * than the installed longVersionCode — the same rule the platform enforces
 * at install time, checked early. That also offers a same-versionName
 * split upgrade (universal 1130 -> arm64-v8a 1132) or a hotfix rebuild.
 * The debug build (com.app.euristic.debug) can never be replaced by the
 * release APK, so it compares versionName semver instead and installs the
 * release app side by side.
 */
data class SemVer(val major: Int, val minor: Int, val patch: Int) : Comparable<SemVer> {
    override fun compareTo(other: SemVer): Int =
        compareValuesBy(this, other, SemVer::major, SemVer::minor, SemVer::patch)

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        // Strict semver core: no leading zeros, no suffixes, bounded parts.
        private val CORE = Regex("""(0|[1-9]\d{0,5})\.(0|[1-9]\d{0,5})\.(0|[1-9]\d{0,5})""")

        /** Strict "X.Y.Z" only; the manifest versionName must be exactly this. */
        fun parseCore(text: String): SemVer? {
            val match = CORE.matchEntire(text) ?: return null
            val (major, minor, patch) = match.destructured
            return SemVer(major.toInt(), minor.toInt(), patch.toInt())
        }

        /** Installed/APK versionName; the debug build appends "-debug". */
        fun parseVersionName(versionName: String?): SemVer? {
            if (versionName.isNullOrBlank()) return null
            return parseCore(versionName.trim().removeSuffix("-debug"))
        }
    }
}

object UpdateLogic {
    const val RELEASE_PACKAGE: String = "com.app.euristic"
    const val DEBUG_PACKAGE: String = "com.app.euristic.debug"
    const val UNIVERSAL_ABI: String = "universal"
    const val MANIFEST_APP: String = "euristic"
    const val TRUSTED_HOST: String = "euristic.xbibzsubdo.web.id"
    const val MANIFEST_URL: String = "https://euristic.xbibzsubdo.web.id/euristic/latest.json"

    /** ABIs the release publishes splits for, in build.gradle.kts order. */
    val SPLIT_ABIS: List<String> = listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")

    // The one trusted host for the manifest, the APK download, and every
    // redirect hop of either. Nothing else is ever fetched by the updater.
    private val TRUSTED_HOSTS = setOf(TRUSTED_HOST)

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
     * .apk/.part leftovers. Anything else is not ours; keep it. The caller
     * exempts the persisted offer's own files, whose versionName may equal
     * the installed one (universal -> split upgrade).
     */
    fun shouldDeleteCachedFile(fileName: String, installed: SemVer): Boolean {
        val parsed = parseAssetFileName(fileName)
        if (parsed != null) return parsed.version <= installed
        return fileName.endsWith(".apk") || fileName.endsWith(".part")
    }

    /**
     * One manifest asset entry, extracted with strict JSON types: a field
     * that is missing or of the wrong type is null here and rejected when
     * the asset is selected. Assets for other ABIs are not validated, so a
     * broken entry for an ABI this device cannot use never blocks an
     * update it can use; a present-but-broken entry for the selected ABI
     * is an error, never a silent fallback.
     */
    data class ManifestAsset(
        val fileName: String?,
        val downloadUrl: String?,
        val sizeBytes: Long?,
        val sha256: String?,
    )

    data class UpdateManifest(
        val version: SemVer,
        val baseVersionCode: Int,
        val changelog: String,
        /** Keyed by ABI ("arm64-v8a", ..., "universal"); unknown keys ignored. */
        val assets: Map<String, ManifestAsset>,
    )

    sealed interface ManifestResult {
        data class Ok(val manifest: UpdateManifest) : ManifestResult
        data class Err(val error: UpdateError) : ManifestResult
    }

    // baseVersionCode * 10 + max offset must stay a valid Int versionCode.
    private const val MAX_BASE_VERSION_CODE = 200_000_000L

    /**
     * Parses and strictly validates the update manifest's identity fields:
     * app, packageName, strict-semver versionName, and the version code
     * (baseVersionCode and/or the arm64-v8a split versionCode, which must
     * agree). Per-asset fields are validated in [buildUpdateInfo] for the
     * selected ABI. Unknown extra fields are ignored so the manifest can
     * grow without breaking older installs.
     */
    fun parseManifest(json: String): ManifestResult {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            return ManifestResult.Err(UpdateError.INVALID_METADATA)
        }
        if (root.opt("app") as? String != MANIFEST_APP) {
            return ManifestResult.Err(UpdateError.INVALID_METADATA)
        }
        val packageName = root.opt("packageName") as? String
            ?: return ManifestResult.Err(UpdateError.INVALID_METADATA)
        if (packageName != RELEASE_PACKAGE) {
            return ManifestResult.Err(UpdateError.PACKAGE_MISMATCH)
        }
        val versionName = root.opt("versionName") as? String
            ?: return ManifestResult.Err(UpdateError.INVALID_METADATA)
        val version = SemVer.parseCore(versionName)
            ?: return ManifestResult.Err(UpdateError.INVALID_METADATA)
        val baseVersionCode = resolveBaseVersionCode(root)
            ?: return ManifestResult.Err(UpdateError.INVALID_METADATA)
        val changelog = when (val raw = root.opt("changelog")) {
            null, JSONObject.NULL -> ""
            is String -> raw
            else -> return ManifestResult.Err(UpdateError.INVALID_METADATA)
        }
        val assetsJson = root.optJSONObject("assets")
            ?: return ManifestResult.Err(UpdateError.INVALID_METADATA)
        val assets = mutableMapOf<String, ManifestAsset>()
        for (abi in SPLIT_ABIS + UNIVERSAL_ABI) {
            if (!assetsJson.has(abi) || assetsJson.isNull(abi)) continue
            val item = assetsJson.optJSONObject(abi)
            assets[abi] = if (item == null) {
                // Present but not an object: keep the key so selection
                // finds it and validation rejects it, instead of falling
                // back as if the asset were simply absent.
                ManifestAsset(null, null, null, null)
            } else {
                ManifestAsset(
                    fileName = item.opt("fileName") as? String,
                    downloadUrl = item.opt("url") as? String,
                    sizeBytes = integralValue(item.opt("size")),
                    sha256 = item.opt("sha256") as? String,
                )
            }
        }
        return ManifestResult.Ok(UpdateManifest(version, baseVersionCode, changelog, assets))
    }

    /**
     * baseVersionCode from the manifest: taken from baseVersionCode when
     * present, else derived from versionCode, which in the current format
     * is the arm64-v8a split code (base * 10 + 2). When both are present
     * they must agree; a versionCode that is not an arm64-v8a split code
     * is rejected rather than guessed at. Null means invalid metadata.
     */
    private fun resolveBaseVersionCode(root: JSONObject): Int? {
        val hasBase = root.has("baseVersionCode") && !root.isNull("baseVersionCode")
        val hasCode = root.has("versionCode") && !root.isNull("versionCode")
        if (!hasBase && !hasCode) return null
        val base = if (hasBase) {
            integralValue(root.opt("baseVersionCode"))
                ?.takeIf { it in 1..MAX_BASE_VERSION_CODE } ?: return null
        } else {
            null
        }
        val derivedBase = if (hasCode) {
            val code = integralValue(root.opt("versionCode")) ?: return null
            if (code % 10L != abiOffset("arm64-v8a").toLong()) return null
            (code / 10L).takeIf { it in 1..MAX_BASE_VERSION_CODE } ?: return null
        } else {
            null
        }
        if (base != null && derivedBase != null && base != derivedBase) return null
        return (base ?: derivedBase)?.toInt()
    }

    /** JSON number with an integral value; strings/booleans never coerce. */
    private fun integralValue(value: Any?): Long? = when (value) {
        is Int -> value.toLong()
        is Long -> value
        is Double -> if (
            value.isFinite() && value % 1.0 == 0.0 &&
            value >= -9_007_199_254_740_992.0 && value <= 9_007_199_254_740_992.0
        ) {
            value.toLong()
        } else {
            null
        }
        else -> null
    }

    /** Candidate split versionCode of [abi]'s asset in this manifest. */
    fun candidateVersionCode(manifest: UpdateManifest, abi: String): Long =
        splitVersionCode(manifest.baseVersionCode, abi).toLong()

    /**
     * Picks the asset for this device: first device ABI (in the device's own
     * preference order) that the manifest actually published, else universal.
     * Presence only; the picked asset is validated by [buildUpdateInfo].
     */
    fun selectAsset(
        manifest: UpdateManifest,
        deviceAbis: List<String>,
    ): Pair<String, ManifestAsset>? {
        for (abi in deviceAbis) {
            if (abi !in SPLIT_ABIS) continue
            manifest.assets[abi]?.let { return abi to it }
        }
        return manifest.assets[UNIVERSAL_ABI]?.let { UNIVERSAL_ABI to it }
    }

    private val SHA256_HEX = Regex("""[0-9a-fA-F]{64}""")

    fun isSha256Hex(text: String): Boolean = SHA256_HEX.matches(text)

    /** What is installed now, gathered by Android code. */
    data class InstalledVersion(
        val version: SemVer,
        val versionCode: Long,
        val isDebug: Boolean,
    )

    sealed interface InfoResult {
        data class Ok(val info: UpdateInfo) : InfoResult
        data object UpToDate : InfoResult
        data class Err(val error: UpdateError) : InfoResult
    }

    /**
     * Full offer decision from a parsed manifest. Order is deliberate:
     * when the verdict cannot depend on the asset (debug semver not newer,
     * or even the highest candidate code this device could select not
     * above the installed code) the answer is UpToDate without touching
     * asset fields; otherwise the selected asset is validated strictly
     * before the newer decision, so a broken or hostile manifest surfaces
     * an honest error instead of a quiet "up to date".
     */
    fun buildUpdateInfo(
        manifest: UpdateManifest,
        deviceAbis: List<String>,
        installed: InstalledVersion,
    ): InfoResult {
        if (installed.isDebug && manifest.version <= installed.version) {
            return InfoResult.UpToDate
        }
        if (!installed.isDebug) {
            val highestSelectableOffset = deviceAbis
                .filter { it in SPLIT_ABIS }
                .maxOfOrNull { abiOffset(it) } ?: abiOffset(UNIVERSAL_ABI)
            val highestCandidate =
                manifest.baseVersionCode * 10L + highestSelectableOffset
            if (highestCandidate <= installed.versionCode) return InfoResult.UpToDate
        }
        val (abi, asset) = selectAsset(manifest, deviceAbis)
            ?: return InfoResult.Err(UpdateError.NO_ASSET_FOR_ABI)
        val versionName = manifest.version.toString()
        val expectedName = assetName(versionName, abi)
        if (asset.fileName != expectedName) {
            return InfoResult.Err(UpdateError.INVALID_METADATA)
        }
        val downloadUrl = asset.downloadUrl
            ?: return InfoResult.Err(UpdateError.INVALID_METADATA)
        if (!isTrustedHostUrl(downloadUrl)) {
            return InfoResult.Err(UpdateError.UNTRUSTED_HOST)
        }
        if (!isTrustedDownloadUrl(downloadUrl, versionName, expectedName)) {
            return InfoResult.Err(UpdateError.INVALID_METADATA)
        }
        val sizeBytes = asset.sizeBytes
            ?: return InfoResult.Err(UpdateError.INVALID_METADATA)
        if (sizeBytes <= 0L) return InfoResult.Err(UpdateError.INVALID_METADATA)
        val sha256 = asset.sha256
            ?: return InfoResult.Err(UpdateError.INVALID_METADATA)
        if (!isSha256Hex(sha256)) return InfoResult.Err(UpdateError.INVALID_METADATA)
        val candidate = candidateVersionCode(manifest, abi)
        val newer = if (installed.isDebug) {
            manifest.version > installed.version
        } else {
            candidate > installed.versionCode
        }
        if (!newer) return InfoResult.UpToDate
        return InfoResult.Ok(
            UpdateInfo(
                versionName = versionName,
                changelog = manifest.changelog,
                assetName = expectedName,
                abi = abi,
                sizeBytes = sizeBytes,
                sha256 = sha256.lowercase(Locale.ROOT),
                downloadUrl = downloadUrl,
                versionCode = candidate,
            ),
        )
    }

    /**
     * Whether a persisted offer is still an update over what is installed
     * now, by the same rule that offered it. An offer persisted before
     * versionCode existed has versionCode 0 and is never newer, so it is
     * dropped and re-offered by the next check if it still applies.
     */
    fun isOfferNewer(info: UpdateInfo, installed: InstalledVersion): Boolean {
        return if (installed.isDebug) {
            val offered = SemVer.parseVersionName(info.versionName) ?: return false
            offered > installed.version
        } else {
            info.versionCode > installed.versionCode
        }
    }

    fun trustedHosts(): Set<String> = TRUSTED_HOSTS

    /** https on the trusted update host, any path (manifest/redirect hops). */
    fun isTrustedHostUrl(url: String): Boolean = isTrustedUrl(url, TRUSTED_HOSTS)

    /**
     * A download URL is trusted only on the update host with exactly the
     * expected path for this version/asset and no query or fragment, so a
     * manifest (or a tampered state.json) cannot point the downloader at
     * some other file on the same host.
     */
    fun isTrustedDownloadUrl(url: String, versionName: String, assetName: String): Boolean {
        if (!isTrustedHostUrl(url)) return false
        val uri = try {
            URI(url)
        } catch (e: Exception) {
            return false
        }
        return uri.rawPath == "/euristic/$versionName/$assetName" &&
            uri.rawQuery == null && uri.rawFragment == null
    }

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
     * install may proceed. The APK's own versionCode must equal the
     * candidate code the manifest promised (when known), so the file on
     * disk is the exact split that was offered.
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
        if (info.versionCode > 0L && apkVersionCode != info.versionCode) {
            return UpdateError.VERSION_MISMATCH
        }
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
