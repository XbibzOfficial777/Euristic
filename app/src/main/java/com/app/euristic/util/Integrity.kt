package com.app.euristic.util

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import com.app.euristic.BuildConfig
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Anti-modification / anti-repackage gate (2026-12-30).
 *
 * Honest limit: on Android nothing client-side is 100% impossible to
 * bypass — a determined modder can patch checks out. The target is
 * that a repackaged/modified build fails to run and is detected:
 * official signing certificate + package name + non-debuggable
 * release, checked before any app UI is composed, with sensitive
 * constants XOR-obfuscated so they are not plain strings to grep
 * and swap. Preview/debug builds are NOT blanket-allowlisted:
 * they must carry the one specific preview signing certificate
 * (stable CI preview keystore) and the .debug package, so a
 * modded + re-signed preview blocks exactly like a modded
 * release. Installer source is recorded but never blocks:
 * official distribution is sideload from the install website.
 */
object IntegrityPolicy {
    enum class Verdict { OK, BLOCKED }

    fun evaluate(
        isDebugBuild: Boolean,
        packageName: String,
        certSha256: Collection<String>,
        debuggableFlag: Boolean,
        officialPackage: String,
        officialCertSha256: String,
        previewCertSha256: String,
    ): Verdict {
        val normalized = certSha256.map { it.lowercase().replace(":", "") }
        if (isDebugBuild) {
            // Only OUR preview: .debug package + the one preview
            // cert. Any other cert (re-signed mod) blocks.
            if (packageName != officialPackage + ".debug") {
                return Verdict.BLOCKED
            }
            return if (previewCertSha256.lowercase() in normalized) {
                Verdict.OK
            } else {
                Verdict.BLOCKED
            }
        }
        if (packageName != officialPackage) return Verdict.BLOCKED
        if (debuggableFlag) return Verdict.BLOCKED
        if (officialCertSha256.lowercase() !in normalized) {
            return Verdict.BLOCKED
        }
        return Verdict.OK
    }

    /**
     * Server is the authority when reachable: [serverCertMatches]
     * true = our cert equals the official cert published on the
     * server (allow even if the embedded copy is stale after a key
     * rotation); false = mismatch, modified/unofficial, block.
     * Null = server unreachable, fall back to the embedded verdict
     * so official users are never blocked by being offline.
     */
    fun resolveServer(
        local: Verdict,
        serverCertMatches: Boolean?,
    ): Verdict = when (serverCertMatches) {
        true -> Verdict.OK
        false -> Verdict.BLOCKED
        null -> local
    }
}

object Integrity {
    // XOR-obfuscated constants (key 0x5A): official cert SHA-256,
    // official package, official install site. Not plain strings.
    private val certBytes = intArrayOf(
        111, 99, 98, 60, 108, 60, 98, 60, 57, 59, 98, 59, 107, 105, 56, 111,
        111, 62, 111, 108, 62, 59, 107, 56, 57, 63, 60, 105, 109, 108, 105,
        99, 105, 60, 98, 98, 104, 59, 104, 109, 60, 56, 60, 104, 60, 59,
        111, 98, 104, 63, 62, 99, 63, 60, 56, 110, 107, 60, 111, 99, 59, 56,
        111, 57,
    )
    private val previewCertBytes = intArrayOf(
        104, 99, 57, 60, 59, 110, 62, 110, 109, 98, 99, 62, 99, 108, 107, 63,
        105, 105, 105, 106, 98, 60, 63, 105, 98, 110, 98, 99, 98, 107, 104, 111,
        111, 56, 109, 104, 99, 59, 109, 60, 98, 107, 106, 106, 62, 111, 56, 111,
        98, 106, 56, 104, 63, 98, 106, 60, 111, 111, 106, 98, 56, 104, 104, 62,
    )
    private val packageBytes = intArrayOf(
        57, 53, 55, 116, 59, 42, 42, 116, 63, 47, 40, 51, 41, 46, 51, 57,
    )
    private val siteBytes = intArrayOf(
        50, 46, 46, 42, 41, 96, 117, 117, 63, 47, 40, 51, 41, 46, 51, 57,
        116, 34, 56, 51, 56, 32, 41, 47, 56, 62, 53, 116, 45, 63, 56, 116,
        51, 62,
    )

    private fun decode(bytes: IntArray): String =
        String(ByteArray(bytes.size) { (bytes[it] xor 0x5A).toByte() }, Charsets.UTF_8)

    val officialSite: String get() = decode(siteBytes)

    /** Installer package that installed us, if known (never blocks). */
    fun installer(context: Context): String? = runCatching {
        if (Build.VERSION.SDK_INT >= 30) {
            context.packageManager
                .getInstallSourceInfo(context.packageName)
                .installingPackageName
        } else {
            @Suppress("DEPRECATION")
            context.packageManager
                .getInstallerPackageName(context.packageName)
        }
    }.getOrNull()

    private fun signingCerts(context: Context): List<String> = runCatching {
        val pm = context.packageManager
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            val info = pm.getPackageInfo(
                context.packageName, PackageManager.GET_SIGNING_CERTIFICATES,
            )
            val signing = info.signingInfo ?: return@runCatching emptyList()
            if (signing.hasMultipleSigners()) {
                signing.apkContentsSigners.toList()
            } else {
                signing.signingCertificateHistory.toList()
            }
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(
                context.packageName, PackageManager.GET_SIGNATURES,
            ).signatures?.toList() ?: emptyList()
        }
        signatures.map { signature ->
            MessageDigest.getInstance("SHA-256")
                .digest(signature.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }
    }.getOrDefault(emptyList())

    /**
     * Match our signing cert against the official cert published
     * on the Euristic server. Null when unreachable/unparseable.
     */
    suspend fun serverCertMatches(context: Context): Boolean? {
        return withContext(Dispatchers.IO) {
            runCatching {
                val client = OkHttpClient.Builder()
                    .connectTimeout(6, TimeUnit.SECONDS)
                    .readTimeout(6, TimeUnit.SECONDS)
                    .build()
                val request = Request.Builder()
                    .url(officialSite + "/api/integrity").get().build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val json = JSONObject(response.body?.string().orEmpty())
                    if (!json.optBoolean("ok")) return@use null
                    val expectedPackage = if (BuildConfig.PREVIEW_BUILD) {
                        json.optString("previewPackageName")
                    } else {
                        json.optString("packageName")
                    }
                    if (expectedPackage != context.packageName) {
                        return@use false
                    }
                    val official = json.optString(
                        if (BuildConfig.PREVIEW_BUILD) {
                            "previewCertSha256"
                        } else {
                            "certSha256"
                        },
                    )
                        .lowercase().replace(":", "")
                    if (official.length != 64) return@use null
                    official in signingCerts(context)
                }
            }.getOrNull()
        }
    }

    fun verdict(context: Context): IntegrityPolicy.Verdict =
        IntegrityPolicy.evaluate(
            isDebugBuild = BuildConfig.PREVIEW_BUILD,
            packageName = context.packageName,
            certSha256 = signingCerts(context),
            debuggableFlag =
                context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
            officialPackage = decode(packageBytes),
            officialCertSha256 = decode(certBytes),
            previewCertSha256 = decode(previewCertBytes),
        )
}
