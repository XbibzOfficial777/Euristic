package com.app.euristic.fonts

import android.content.Context
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.app.euristic.R
import com.app.euristic.util.AssetDownloader
import java.io.File

/**
 * Auvalys OFL-1.1 families. Only Plus Jakarta Sans is bundled; the rest are
 * opt-in downloads from the official google/fonts repository, cached under
 * filesDir/fonts and counted by Cache management. Variable fonts are exposed
 * with weight variation settings so one file covers the whole weight range.
 */
object FontCatalog {
    data class FontItem(
        val id: String,
        val name: String,
        val bundled: Boolean,
        val license: String,
        val url: String,
        val sizeBytes: Long,
    )

    private const val BASE = "https://raw.githubusercontent.com/google/fonts/main/ofl"
    private const val OFL = "OFL-1.1"

    private fun item(id: String, name: String, slug: String, file: String, sizeBytes: Long): FontItem {
        val encoded = file.replace("[", "%5B").replace("]", "%5D").replace(",", "%2C")
        return FontItem(id, name, false, OFL, "$BASE/$slug/$encoded", sizeBytes)
    }

    val all: List<FontItem> = listOf(
        FontItem("plus_jakarta_sans", "Plus Jakarta Sans", true, OFL, "", 176_288L),
        item("manrope", "Manrope", "manrope", "Manrope[wght].ttf", 164_700L),
        item("onest", "Onest", "onest", "Onest[wght].ttf", 193_056L),
        item("hanken_grotesk", "Hanken Grotesk", "hankengrotesk", "HankenGrotesk[wght].ttf", 132_892L),
        item("atkinson_hyperlegible_next", "Atkinson Hyperlegible Next", "atkinsonhyperlegiblenext", "AtkinsonHyperlegibleNext[wght].ttf", 114_552L),
        item("lexend", "Lexend", "lexend", "Lexend[wght].ttf", 175_756L),
        item("outfit", "Outfit", "outfit", "Outfit[wght].ttf", 110_884L),
        item("sora", "Sora", "sora", "Sora[wght].ttf", 111_400L),
        item("urbanist", "Urbanist", "urbanist", "Urbanist[wght].ttf", 84_840L),
        item("quicksand", "Quicksand", "quicksand", "Quicksand[wght].ttf", 124_824L),
        item("comfortaa", "Comfortaa", "comfortaa", "Comfortaa[wght].ttf", 201_756L),
        item("lora", "Lora", "lora", "Lora[wght].ttf", 212_196L),
        item("fraunces", "Fraunces", "fraunces", "Fraunces[SOFT,WONK,opsz,wght].ttf", 360_440L),
        item("crimson_pro", "Crimson Pro", "crimsonpro", "CrimsonPro[wght].ttf", 246_324L),
        item("red_hat_mono", "Red Hat Mono", "redhatmono", "RedHatMono[wght].ttf", 68_356L),
        item("dancing_script", "Dancing Script", "dancingscript", "DancingScript[wght].ttf", 133_636L),
        item("inter", "Inter", "inter", "Inter[opsz,wght].ttf", 876_576L),
        item("nunito", "Nunito", "nunito", "Nunito[wght].ttf", 276_932L),
        item("bricolage_grotesque", "Bricolage Grotesque", "bricolagegrotesque", "BricolageGrotesque[opsz,wdth,wght].ttf", 408_496L),
        item("caveat", "Caveat", "caveat", "Caveat[wght].ttf", 403_648L),
        item("rubik", "Rubik", "rubik", "Rubik[wght].ttf", 359_804L),
        item("poppins", "Poppins", "poppins", "Poppins-Regular.ttf", 160_316L),
        item("montserrat", "Montserrat", "montserrat", "Montserrat[wght].ttf", 744_936L),
        item("dm_sans", "DM Sans", "dmsans", "DMSans[opsz,wght].ttf", 240_164L),
        item("figtree", "Figtree", "figtree", "Figtree[wght].ttf", 62_712L),
        item("space_grotesk", "Space Grotesk", "spacegrotesk", "SpaceGrotesk[wght].ttf", 136_676L),
        item("work_sans", "Work Sans", "worksans", "WorkSans[wght].ttf", 361_072L),
        item("josefin_sans", "Josefin Sans", "josefinsans", "JosefinSans[wght].ttf", 118_588L),
        item("playfair_display", "Playfair Display", "playfairdisplay", "PlayfairDisplay[wght].ttf", 300_724L),
        item("bebas_neue", "Bebas Neue", "bebasneue", "BebasNeue-Regular.ttf", 61_400L),
        item("pacifico", "Pacifico", "pacifico", "Pacifico-Regular.ttf", 329_380L),
        // Icon font (Apache-2.0, on-demand): not one of the OFL text
        // fonts, listed here so the UI glyph fallback can find it.
        FontItem(
            "material_symbols_rounded", "Material Symbols Rounded", false, "Apache-2.0",
            "https://raw.githubusercontent.com/google/material-design-icons/10ecc14790612ca8fd164e3f4ffe9c16fc50d5b7/variablefont/" +
                "MaterialSymbolsRounded%5BFILL%2CGRAD%2Copsz%2Cwght%5D.ttf",
            15_235_612L,
        ),
    )

    fun byId(id: String): FontItem? {
        val normalized = id.replace('-', '_')
        return all.firstOrNull { it.id.replace('-', '_') == normalized }
    }

    fun dir(context: Context): File = File(context.filesDir, "fonts").apply { mkdirs() }

    fun downloadedFile(context: Context, id: String): File? {
        val item = byId(id) ?: return null
        if (item.bundled) return null
        return File(dir(context), "${item.id}.ttf").takeIf { it.exists() && it.length() > 0 }
    }

    fun isAvailable(context: Context, id: String): Boolean =
        byId(id)?.bundled == true || downloadedFile(context, id) != null

    suspend fun download(
        context: Context,
        item: FontItem,
        onProgress: (Float) -> Unit = {},
    ): Result<File> {
        if (item.bundled) return Result.failure(IllegalStateException("bundled"))
        val target = File(dir(context), "${item.id}.ttf")
        val result = AssetDownloader.download(
            url = item.url,
            target = target,
            maxBytes = maxOf(8L * 1024 * 1024, item.sizeBytes * 2),
        ) { downloaded, total -> if (total > 0) onProgress(downloaded.toFloat() / total) }
        // Reject HTML error pages masquerading as fonts (sfnt magic check).
        if (result.isSuccess && !looksLikeFont(target)) {
            target.delete()
            return Result.failure(IllegalStateException("not_a_font"))
        }
        return result
    }

    private fun looksLikeFont(file: File): Boolean = runCatching {
        val head = ByteArray(4)
        file.inputStream().use { it.read(head) }
        val magic = String(head, Charsets.US_ASCII)
        magic == "true" || magic == "OTTO" || magic == "ttcf" ||
            head.contentEquals(byteArrayOf(0, 1, 0, 0))
    }.getOrDefault(false)

    /**
     * Compose family for [id], or null when the font is not downloaded yet
     * (callers fall back to the bundled family instead of crashing).
     */
    fun fontFamily(context: Context, id: String): FontFamily? {
        val item = byId(id) ?: return null
        if (item.bundled) {
            return FontFamily(
                Font(R.font.plus_jakarta_sans, FontWeight.Normal,
                    variationSettings = FontVariation.Settings(FontVariation.weight(400))),
                Font(R.font.plus_jakarta_sans, FontWeight.Medium,
                    variationSettings = FontVariation.Settings(FontVariation.weight(500))),
                Font(R.font.plus_jakarta_sans, FontWeight.SemiBold,
                    variationSettings = FontVariation.Settings(FontVariation.weight(600))),
                Font(R.font.plus_jakarta_sans, FontWeight.Bold,
                    variationSettings = FontVariation.Settings(FontVariation.weight(700))),
                Font(R.font.plus_jakarta_sans, FontWeight.ExtraBold,
                    variationSettings = FontVariation.Settings(FontVariation.weight(800))),
            )
        }
        val file = downloadedFile(context, id) ?: return null
        return runCatching {
            FontFamily(
                Font(file, FontWeight.Normal,
                    variationSettings = FontVariation.Settings(FontVariation.weight(400))),
                Font(file, FontWeight.Medium,
                    variationSettings = FontVariation.Settings(FontVariation.weight(500))),
                Font(file, FontWeight.SemiBold,
                    variationSettings = FontVariation.Settings(FontVariation.weight(600))),
                Font(file, FontWeight.Bold,
                    variationSettings = FontVariation.Settings(FontVariation.weight(700))),
                Font(file, FontWeight.ExtraBold,
                    variationSettings = FontVariation.Settings(FontVariation.weight(800))),
            )
        }.getOrNull()
    }

    fun sizeBytes(context: Context): Long =
        dir(context).walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun delete(context: Context, id: String) {
        val item = byId(id) ?: return
        File(dir(context), "${item.id}.ttf").delete()
    }

    fun clear(context: Context) {
        dir(context).listFiles()?.forEach { it.deleteRecursively() }
    }
}
