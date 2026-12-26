package com.app.euristic.data

import android.content.Context
import android.os.Build
import com.app.euristic.util.AssetDownloader
import com.app.euristic.util.DataSaverPolicy
import com.app.euristic.util.isMeteredNetwork
import com.app.euristic.util.isWifi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Opt-in heavy assets kept out of the APK: ONNX models, the Kuromoji IPADIC
 * dictionary jar and the Material Symbols Rounded variable font. Everything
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
        sizeBytes = 6_630_000L,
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
        url = "https://huggingface.co/ailm32442/ai-cut-models/resolve/main/" +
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
        url = "https://huggingface.co/othytenk/realesrgan-x4plus/resolve/main/realesrgan_x4plus_fp16.onnx",
        fileName = "realesrgan_x4plus_fp16.onnx",
        sizeBytes = 34_000_000L,
        sha256 = "9c2b0750c659982c3f98ee32900def52556f945b15dd1f3b81f26baf7390e94f",
        license = "BSD-3-Clause",
        licenseUrl = "https://github.com/xinntao/Real-ESRGAN",
        requires64Bit = true,
    )
    /**
     * Kuromoji IPADIC dictionary: the Maven jar (~31.9 MB, mostly .bin data).
     * Downloaded on demand and extracted; the app must not bundle it.
     * IPADIC dictionary data is under its own license (see Licenses screen).
     */
    val kuromojiIpadic = OnDemandAsset(
        id = "kuromoji_ipadic",
        name = "Kuromoji IPADIC",
        kind = AssetKind.DICTIONARY,
        url = "https://repo1.maven.org/maven2/com/atilika/kuromoji/kuromoji-ipadic/0.9.0/kuromoji-ipadic-0.9.0.jar",
        fileName = "kuromoji-ipadic-0.9.0.jar",
        sizeBytes = 31_900_000L,
        sha256 = null,
        license = "Apache-2.0 / IPADIC",
        licenseUrl = "https://github.com/atilika/kuromoji",
    )
    /** Material Symbols Rounded variable font (~15.2 MB); subset/on-demand only. */
    val materialSymbolsRounded = OnDemandAsset(
        id = "material_symbols_rounded",
        name = "Material Symbols Rounded",
        kind = AssetKind.FONT,
        url = "https://raw.githubusercontent.com/google/fonts/main/ofl/materialsymbolsrounded/" +
            "MaterialSymbolsRounded%5BFILL%2CGRAD%2Copsz%2Cwght%5D.ttf",
        fileName = "MaterialSymbolsRounded.ttf",
        sizeBytes = 15_200_000L,
        sha256 = null,
        license = "Apache-2.0",
        licenseUrl = "https://github.com/google/material-design-icons",
    )

    val all: List<OnDemandAsset> = listOf(
        modNetQ8, modNetFp32, realEsrganGeneral, realEsrganX4PlusFp16,
        kuromojiIpadic, materialSymbolsRounded,
    )

    fun dir(context: Context): File = File(context.filesDir, "ondemand").apply { mkdirs() }
    fun file(context: Context, asset: OnDemandAsset): File = File(dir(context), asset.fileName)
    fun isDownloaded(context: Context, asset: OnDemandAsset): Boolean =
        file(context, asset).let { it.exists() && it.length() > 0 }

    fun sizeBytes(context: Context): Long =
        dir(context).walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun modelsSizeBytes(context: Context): Long = all
        .filter { it.kind == AssetKind.MODEL }
        .sumOf { file(context, it).takeIf { f -> f.exists() }?.length() ?: 0L }

    /** True when this device may run ONNX inference (arm64 / x86_64 only). */
    fun inferenceSupported(): Boolean =
        Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "x86_64" }

    suspend fun download(
        context: Context,
        asset: OnDemandAsset,
        wifiOnly: Boolean,
        dataSaver: DataSaverMode,
        onProgress: (Float) -> Unit = {},
    ): Result<File> {
        val saverActive = DataSaverPolicy.isActive(dataSaver, context.isMeteredNetwork())
        if (!DataSaverPolicy.canFetchAsset(wifiOnly, context.isWifi(), saverActive, context.isMeteredNetwork())) {
            return Result.failure(IllegalStateException("wifi_only"))
        }
        if (asset.requires64Bit && !inferenceSupported()) {
            return Result.failure(IllegalStateException("unsupported_abi"))
        }
        val result = AssetDownloader.download(
            url = asset.url,
            target = file(context, asset),
            expectedSha256 = asset.sha256,
            maxBytes = 96L * 1024 * 1024,
        ) { downloaded, total -> if (total > 0) onProgress(downloaded.toFloat() / total) }
        if (result.isSuccess && asset.id == kuromojiIpadic.id) {
            extractDictionary(context)
        }
        return result
    }

    fun delete(context: Context, asset: OnDemandAsset) {
        file(context, asset).delete()
        if (asset.id == kuromojiIpadic.id) dictionaryDir(context).deleteRecursively()
    }

    fun clearAll(context: Context) {
        dir(context).listFiles()?.forEach { it.deleteRecursively() }
    }

    /** Extracted IPADIC .bin files (external dictionary for Kuromoji). */
    fun dictionaryDir(context: Context): File =
        File(dir(context), "ipadic/com/atilika/kuromoji/ipadic")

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
            ZipInputStream(jar.inputStream().buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    // Zip-slip guard + dictionary payload only.
                    if (!entry.isDirectory && name.endsWith(".bin") &&
                        name.startsWith("com/atilika/kuromoji/ipadic/") && !name.contains("..")
                    ) {
                        val out = File(outRoot, name)
                        out.parentFile?.mkdirs()
                        out.outputStream().buffered().use { zip.copyTo(it) }
                        extracted++
                    }
                    zip.closeEntry()
                }
            }
            check(extracted > 0) { "no dictionary entries in jar" }
            dictionaryDir(context)
        }
    }
}
