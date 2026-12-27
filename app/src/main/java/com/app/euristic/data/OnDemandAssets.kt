package com.app.euristic.data

import android.content.Context
import android.os.Build
import com.app.euristic.ask.AskIntentModel
import com.app.euristic.util.DataSaverPolicy
import com.app.euristic.util.Http
import com.app.euristic.util.isMeteredNetwork
import com.app.euristic.util.isWifi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * Opt-in assets kept out of the APK: the tiny Tanya Euristic intent model,
 * ONNX models, the Kuromoji IPADIC dictionary jar and the Material Symbols
 * Rounded variable font. Everything
 * lives under filesDir/ondemand so Cache management can measure/delete it,
 * downloads are SHA-256 verified when a checksum is known, and Wi-Fi-only /
 * data-saver gates from settings are honoured before any byte is fetched.
 */
enum class AssetKind { MODEL, DICTIONARY, FONT }

data class OnDemandAsset(
    val id: String,
    val name: String,
    val kind: AssetKind,
    val url: String,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String?,
    val license: String,
    val licenseUrl: String,
    /** Only arm64/x86_64 get ONNX inference; other ABIs use the fallback path. */
    val requires64Bit: Boolean = false,
)

object OnDemandAssets {
    // Xenova/modnet pinned revision (community ONNX export of ZHKKKe/MODNet).
    private const val MODNET_REV = "fa2fa546052fba4c08921230a26cc69a333fca12"

    val modNetQ8 = OnDemandAsset(
        id = "modnet_q8",
        name = "MODNet (q8)",
        kind = AssetKind.MODEL,
        url = "https://huggingface.co/Xenova/modnet/resolve/$MODNET_REV/onnx/model_quantized.onnx",
        fileName = "modnet_q8.onnx",
        sizeBytes = 6_632_188L,
        sha256 = "92e49898c3e05a6d7a944fc67a8cb87c4aad754ffb6ebd949528c7d1105fee3a",
        license = "Apache-2.0",
        licenseUrl = "https://github.com/ZHKKKe/MODNet",
        requires64Bit = true,
    )
    val modNetFp32 = OnDemandAsset(
        id = "modnet_fp32",
        name = "MODNet (fp32)",
        kind = AssetKind.MODEL,
        url = "https://huggingface.co/Xenova/modnet/resolve/$MODNET_REV/onnx/model.onnx",
        fileName = "modnet_fp32.onnx",
        sizeBytes = 25_888_640L,
        sha256 = "07c308cf0fc7e6e8b2065a12ed7fc07e1de8febb7dc7839d7b7f15dd66584df9",
        license = "Apache-2.0",
        licenseUrl = "https://github.com/ZHKKKe/MODNet",
        requires64Bit = true,
    )
    /** Small general x4 model: the sensible default on phones (tiling required). */
    val realEsrganGeneral = OnDemandAsset(
        id = "realesrgan_general_x4v3",
        name = "Real-ESRGAN general-x4v3",
        kind = AssetKind.MODEL,
        url = "https://huggingface.co/ailm32442/ai-cut-models/resolve/" +
            "2cc84d68790b421378dac0e3a0b102f1d75b8ad0/" +
            "real-esrgan-general-x4v3/realesr-general-x4v3.onnx",
        fileName = "realesr-general-x4v3.onnx",
        sizeBytes = 4_866_574L,
        sha256 = "7964f4acc824de94b71240c6b81de424216a87b4bad8651d098c2e49ff57c2a0",
        license = "BSD-3-Clause",
        licenseUrl = "https://github.com/xinntao/Real-ESRGAN",
        requires64Bit = true,
    )
    val realEsrganX4PlusFp16 = OnDemandAsset(
        id = "realesrgan_x4plus_fp16",
        name = "Real-ESRGAN x4plus (fp16)",
        kind = AssetKind.MODEL,
        url = "https://huggingface.co/othytenk/realesrgan-x4plus/resolve/" +
            "b20f3321199c8f4fd0a681642adcd3af86609c05/realesrgan_x4plus_fp16.onnx",
        fileName = "realesrgan_x4plus_fp16.onnx",
        sizeBytes = 33_754_434L,
        sha256 = "9c2b0750c659982c3f98ee32900def52556f945b15dd1f3b81f26baf7390e94f",
        license = "BSD-3-Clause",
        licenseUrl = "https://github.com/xinntao/Real-ESRGAN",
        requires64Bit = true,
    )
    /**
     * Kuromoji IPADIC dictionary: the Maven jar (13.3 MB, mostly .bin data).
     * Downloaded on demand and extracted; the app must not bundle it.
     * IPADIC dictionary data is under its own license (see Licenses screen).
     */
    val kuromojiIpadic = OnDemandAsset(
        id = "kuromoji_ipadic",
        name = "Kuromoji IPADIC",
        kind = AssetKind.DICTIONARY,
        url = "https://repo1.maven.org/maven2/com/atilika/kuromoji/kuromoji-ipadic/0.9.0/kuromoji-ipadic-0.9.0.jar",
        fileName = "kuromoji-ipadic-0.9.0.jar",
        sizeBytes = 13_343_016L,
        sha256 = "24909fd751c0b439f7af5131b080eb65bc85062f0c4977ca4a71c76abe74e0b6",
        license = "Apache-2.0 / IPADIC",
        licenseUrl = "https://github.com/atilika/kuromoji",
    )
    /**
     * Material Symbols Rounded variable font (15.2 MB), pinned to a
     * google/material-design-icons commit (the old google/fonts path no
     * longer exists); subset/on-demand only.
     */
    val materialSymbolsRounded = OnDemandAsset(
        id = "material_symbols_rounded",
        name = "Material Symbols Rounded",
        kind = AssetKind.FONT,
        url = "https://raw.githubusercontent.com/google/material-design-icons/" +
            "10ecc14790612ca8fd164e3f4ffe9c16fc50d5b7/variablefont/" +
            "MaterialSymbolsRounded%5BFILL%2CGRAD%2Copsz%2Cwght%5D.ttf",
        fileName = "MaterialSymbolsRounded.ttf",
        sizeBytes = 15_235_612L,
        sha256 = "7e74e36533ccee12c2b81e75bfcf3ccf123d3bb7e7e46d65d94445f23db0c97c",
        license = "Apache-2.0",
        licenseUrl = "https://github.com/google/material-design-icons",
    )

    /**
     * Tanya Euristic intent model: original statistical model (hashed
     * n-gram embedding centroids, int8 + gzip) trained from a hand-written
     * id/en/zh phrase dataset. ~9.4 KB — far under the 2 MB budget — hosted
     * from this repo's assets-host/ folder, SHA-256 pinned below. Works on
     * every ABI (pure Kotlin inference, no ONNX), offline after download,
     * and is deletable from cache management like every other asset here.
     */
    val askIntentModel = OnDemandAsset(
        id = "euristic_intent_v1",
        name = "Euristic Intent v1",
        kind = AssetKind.MODEL,
        url = "https://raw.githubusercontent.com/XbibzOfficial777/Euristic/main/" +
            "assets-host/euristic-intent-v1.eim",
        fileName = "euristic-intent-v1.eim",
        sizeBytes = 9_414L,
        sha256 = "ec8fe3bc591ae8fa2633fb10e0a0492b93995414e3894384a9aef9f28bb5df0c",
        license = "Original (Euristic)",
        licenseUrl = "https://github.com/XbibzOfficial777/Euristic",
    )

    val all: List<OnDemandAsset> = listOf(
        askIntentModel,
        modNetQ8, modNetFp32, realEsrganGeneral, realEsrganX4PlusFp16,
        kuromojiIpadic, materialSymbolsRounded,
    )

    fun dir(context: Context): File = File(context.filesDir, "ondemand").apply { mkdirs() }
    fun file(context: Context, asset: OnDemandAsset): File = File(dir(context), asset.fileName)
    /**
     * Cheap presence check: exact pinned size, not merely > 0 bytes, so a
     * truncated/corrupt file is reported as absent. Full checksum
     * validation is [verify] (hashing tens of MB must stay off the UI
     * thread); downloads are always SHA-256 verified before promotion.
     */
    fun isDownloaded(context: Context, asset: OnDemandAsset): Boolean =
        file(context, asset).let { it.exists() && it.length() == asset.sizeBytes }

    /** Full SHA-256 validation. Call from a background dispatcher. */
    fun verify(context: Context, asset: OnDemandAsset): Boolean {
        val file = file(context, asset)
        if (!file.exists() || file.length() != asset.sizeBytes) return false
        val expected = asset.sha256 ?: return true
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        return actual.equals(expected, ignoreCase = true)
    }

    fun sizeBytes(context: Context): Long =
        dir(context).walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun modelsSizeBytes(context: Context): Long = all
        .filter { it.kind == AssetKind.MODEL }
        .sumOf { file(context, it).takeIf { f -> f.exists() }?.length() ?: 0L }

    /** True when this device may run ONNX inference (arm64 / x86_64 only). */
    fun inferenceSupported(): Boolean =
        Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "x86_64" }

    /**
     * Download [asset] with byte progress. Cancelling the calling coroutine
     * aborts the transfer and removes the `.part` file, so a cancelled
     * download never leaves a partial asset behind; retrying simply calls
     * this again. SHA-256 is verified before the file is promoted.
     */
    suspend fun download(
        context: Context,
        asset: OnDemandAsset,
        wifiOnly: Boolean,
        dataSaver: DataSaverMode,
        onProgress: (Float) -> Unit = {},
        onBytes: (downloaded: Long, total: Long, bytesPerSecond: Long) -> Unit =
            { _, _, _ -> },
    ): Result<File> {
        val saverActive = DataSaverPolicy.isActive(dataSaver, context.isMeteredNetwork())
        if (!DataSaverPolicy.canFetchAsset(
                wifiOnly, context.isWifi(), saverActive, context.isMeteredNetwork(),
            )
        ) {
            return Result.failure(IllegalStateException("wifi_only"))
        }
        if (asset.requires64Bit && !inferenceSupported()) {
            return Result.failure(IllegalStateException("unsupported_abi"))
        }
        val result = try {
            Result.success(downloadVerified(context, asset, onProgress, onBytes))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
        if (result.isSuccess && asset.id == kuromojiIpadic.id) {
            extractDictionary(context)
        }
        if (result.isSuccess && asset.id == askIntentModel.id) {
            cachedAskModel = null // force re-parse of the fresh file
        }
        return result
    }

    private suspend fun downloadVerified(
        context: Context,
        asset: OnDemandAsset,
        onProgress: (Float) -> Unit,
        onBytes: (Long, Long, Long) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val target = file(context, asset)
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, target.name + ".part")
        // Every asset is revision- and size-pinned: anything larger than
        // the pinned size is not the asset we asked for.
        val maxBytes = asset.sizeBytes
        try {
            val request = Request.Builder().url(asset.url)
                .header("User-Agent", Http.USER_AGENT)
                .cacheControl(CacheControl.Builder().noStore().build())
                .build()
            val client = Http.client.newBuilder()
                .readTimeout(120, TimeUnit.SECONDS).build()
            val call = client.newCall(request)
            call.execute().use { response ->
                check(response.isSuccessful) { "HTTP ${response.code}" }
                val body = response.body ?: error("empty body")
                val total = body.contentLength().takeIf { it > 0 } ?: asset.sizeBytes
                check(total <= maxBytes) { "asset too large: $total" }
                val digest = MessageDigest.getInstance("SHA-256")
                var copied = 0L
                val startedMs = System.currentTimeMillis()
                var lastEmitMs = 0L
                body.byteStream().use { input ->
                    part.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            copied += read
                            check(copied <= maxBytes) { "asset too large" }
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 150 || copied == total) {
                                lastEmitMs = now
                                val elapsed = (now - startedMs).coerceAtLeast(1)
                                onBytes(copied, total, copied * 1000 / elapsed)
                                if (total > 0) onProgress(copied.toFloat() / total)
                            }
                        }
                    }
                }
                check(copied == asset.sizeBytes) {
                    "size mismatch: $copied != ${asset.sizeBytes}"
                }
                if (asset.sha256 != null) {
                    val actual = digest.digest()
                        .joinToString("") { "%02x".format(it) }
                    check(actual.equals(asset.sha256, ignoreCase = true)) {
                        "SHA-256 mismatch"
                    }
                }
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            onBytes(target.length(), target.length(), 0L)
            onProgress(1f)
            target
        } catch (e: Exception) {
            // Cancelled / failed: no partial asset survives.
            part.delete()
            throw e
        }
    }

    fun delete(context: Context, asset: OnDemandAsset) {
        val target = file(context, asset)
        target.delete()
        File(target.parentFile, target.name + ".part").delete()
        if (asset.id == kuromojiIpadic.id) dictionaryDir(context).deleteRecursively()
        if (asset.id == askIntentModel.id) cachedAskModel = null
    }

    @Volatile
    private var cachedAskModel: AskIntentModel? = null

    /**
     * Parsed Tanya intent model when downloaded (SHA-256 re-verified on
     * load; a corrupt file is deleted and reported as absent so the rule
     * fallback keeps working). Call from a background dispatcher.
     */
    fun loadAskModel(context: Context): AskIntentModel? {
        cachedAskModel?.let { return it }
        val file = file(context, askIntentModel)
        if (!file.exists() || file.length() == 0L) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        val expected = askIntentModel.sha256
        if (expected != null) {
            val actual = MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }
            if (!actual.equals(expected, ignoreCase = true)) {
                delete(context, askIntentModel)
                return null
            }
        }
        return AskIntentModel.parse(bytes).also { cachedAskModel = it }
    }

    fun clearAll(context: Context) {
        dir(context).listFiles()?.forEach { it.deleteRecursively() }
    }

    /** Extracted IPADIC .bin files (external dictionary for Kuromoji). */
    fun dictionaryDir(context: Context): File =
        File(dir(context), "ipadic/com/atilika/kuromoji/ipadic")

    private const val MAX_DICTIONARY_ENTRIES = 64
    private const val MAX_DICTIONARY_ENTRY_BYTES = 16L * 1024 * 1024
    private const val MAX_DICTIONARY_TOTAL_BYTES = 48L * 1024 * 1024

    fun dictionaryReady(context: Context): Boolean =
        dictionaryDir(context).listFiles()?.any { it.name.endsWith(".bin") } == true

    /**
     * Extract only the dictionary .bin resources from the downloaded jar.
     * Proves the external-dictionary path: Kuromoji is then built with a
     * ResourceResolver rooted at [dictionaryDir] instead of the classpath.
     */
    suspend fun extractDictionary(context: Context): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val jar = file(context, kuromojiIpadic)
            check(jar.exists()) { "dictionary jar missing" }
            val outRoot = File(dir(context), "ipadic").apply { mkdirs() }
            var extracted = 0
            var extractedBytes = 0L
            try {
                ZipInputStream(jar.inputStream().buffered()).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val name = entry.name
                        // Zip-slip guard + dictionary payload only. Caps
                        // (real jar: 8 entries, 33.4 MB total, 9.4 MB max)
                        // stop a zip bomb even if the jar were swapped.
                        if (!entry.isDirectory && name.endsWith(".bin") &&
                            name.startsWith("com/atilika/kuromoji/ipadic/") &&
                            !name.contains("..")
                        ) {
                            check(extracted < MAX_DICTIONARY_ENTRIES) {
                                "too many dictionary entries"
                            }
                            val out = File(outRoot, name)
                            check(
                                out.canonicalPath.startsWith(outRoot.canonicalPath),
                            ) { "zip entry escapes target dir" }
                            out.parentFile?.mkdirs()
                            var entryBytes = 0L
                            out.outputStream().buffered().use { output ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    val read = zip.read(buffer)
                                    if (read <= 0) break
                                    entryBytes += read
                                    extractedBytes += read
                                    check(entryBytes <= MAX_DICTIONARY_ENTRY_BYTES) {
                                        "dictionary entry too large"
                                    }
                                    check(extractedBytes <= MAX_DICTIONARY_TOTAL_BYTES) {
                                        "dictionary extraction too large"
                                    }
                                    output.write(buffer, 0, read)
                                }
                            }
                            extracted++
                        }
                        zip.closeEntry()
                    }
                }
            } catch (e: Exception) {
                outRoot.deleteRecursively() // never leave a partial dictionary
                throw e
            }
            check(extracted > 0) { "no dictionary entries in jar" }
            dictionaryDir(context)
        }
    }
}
