package com.app.euristic.share

import com.app.euristic.data.Song
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

enum class PosterRatio(val label: String, val width: Int, val height: Int) {
    STORY_9_16("9:16", 1080, 1920),
    SQUARE_1_1("1:1", 1440, 1440),
    PORTRAIT_4_5("4:5", 1080, 1350),
    WIDE_16_9("16:9", 1920, 1080),
}

enum class PosterLayout {
    GRID, SHELF, TOWER, HERO, CIRCLE, CAROUSEL, STACK, STAIRS, RIBBON,
}

/**
 * Ready styles ("Gaya siap", reference 2026-12-27). [seed] is both the
 * canvas backdrop color applyPreset installs and the thumbnail color the
 * editor paints, so the swatch can never promise a different canvas:
 * Kamar cokelat, Hujan biru, Kota marun, Senja cokelat.
 */
enum class PosterPreset(val seed: Int) {
    RANDOM(0xFF6A1B9A.toInt()),
    CONCERT(0xFFB71C1C.toInt()),
    ROOM(0xFF6D4C41.toInt()),
    RAIN(0xFF1565C0.toInt()),
    CITY(0xFF6A1B2A.toInt()),
    SUNSET(0xFF5D4037.toInt()),
    GALLERY(0xFFECEFF1.toInt()),
    EURISTIC(0xFFFF6D00.toInt()),
}

data class PosterCard(
    val songId: String,
    val title: String,
    val artist: String,
    val artworkUrl: String,
    /** Normalized center position 0..1 on the canvas. */
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val scale: Float = 1f,
    val rotationDeg: Float = 0f,
    val depth: Float = 0f,
    val tiltXDeg: Float = 0f,
    val tiltYDeg: Float = 0f,
    val floatHeightPx: Float = 72f,
    val songSecond: Float = 0f,
)

data class PosterState(
    val ratio: PosterRatio = PosterRatio.STORY_9_16,
    val layout: PosterLayout = PosterLayout.HERO,
    val preset: PosterPreset = PosterPreset.EURISTIC,
    val cards: List<PosterCard> = emptyList(),
    val tonalIntensity: Float = 0.6f,
    val lightIntensity: Float = 0.5f,
    val filmGrain: Float = 0.25f,
    val backgroundSeed: Int = 0xFFFF6D00.toInt(),
    val headline: String = "",
    val lyricLines: List<String> = emptyList(),
    val fontId: String = "plus-jakarta-sans",
    val stickers: List<String> = emptyList(),
    val selectedIndex: Int = -1,
    /** Custom gallery photo background (reference 2026-12-29); empty = seed backdrop. */
    val backgroundPhotoUri: String = "",
    val backgroundZoom: Float = 1f,
    /** Offset as fraction of canvas size, -0.5..0.5. */
    val backgroundOffsetX: Float = 0f,
    val backgroundOffsetY: Float = 0f,
    /** true = Isi layar (crop fill), false = Tampilkan utuh (fit whole). */
    val backgroundFill: Boolean = true,
    val backgroundRotationDeg: Int = 0,
    val backgroundMirror: Boolean = false,
    val backgroundIsVideo: Boolean = false,
) {
    fun withCards(newCards: List<PosterCard>): PosterState =
        copy(cards = PosterLayouts.arrange(layout, newCards))

    fun applyLayout(newLayout: PosterLayout): PosterState =
        copy(layout = newLayout, cards = PosterLayouts.arrange(newLayout, cards))

    /** Remove one card/song from the poster; layout reflows, selection clears. */
    fun withoutCard(index: Int): PosterState {
        if (index !in cards.indices) return this
        val remaining = cards.filterIndexed { i, _ -> i != index }
        return copy(
            cards = PosterLayouts.arrange(layout, remaining),
            selectedIndex = -1,
        )
    }

    fun updateCard(index: Int, transform: (PosterCard) -> PosterCard): PosterState {
        if (index !in cards.indices) return this
        return copy(cards = cards.mapIndexed { i, card -> if (i == index) transform(card) else card })
    }

    fun applyPreset(newPreset: PosterPreset, random: Random = Random.Default): PosterState {
        val base = when (newPreset) {
            PosterPreset.RANDOM -> copy(
                layout = PosterLayout.entries[random.nextInt(PosterLayout.entries.size)],
                tonalIntensity = random.nextFloat(),
                lightIntensity = random.nextFloat(),
                filmGrain = random.nextFloat() * 0.6f,
                backgroundSeed = PRESET_SEEDS[random.nextInt(PRESET_SEEDS.size)],
            )
            PosterPreset.CONCERT -> copy(
                layout = PosterLayout.TOWER, tonalIntensity = 0.35f,
                lightIntensity = 0.9f, filmGrain = 0.45f, backgroundSeed = newPreset.seed,
            )
            PosterPreset.ROOM -> copy(
                layout = PosterLayout.SHELF, tonalIntensity = 0.5f,
                lightIntensity = 0.35f, filmGrain = 0.2f, backgroundSeed = newPreset.seed,
            )
            PosterPreset.RAIN -> copy(
                layout = PosterLayout.RIBBON, tonalIntensity = 0.85f,
                lightIntensity = 0.25f, filmGrain = 0.3f, backgroundSeed = newPreset.seed,
            )
            PosterPreset.CITY -> copy(
                layout = PosterLayout.GRID, tonalIntensity = 0.55f,
                lightIntensity = 0.6f, filmGrain = 0.35f, backgroundSeed = newPreset.seed,
            )
            PosterPreset.SUNSET -> copy(
                layout = PosterLayout.CIRCLE, tonalIntensity = 0.65f,
                lightIntensity = 0.8f, filmGrain = 0.15f, backgroundSeed = newPreset.seed,
            )
            PosterPreset.GALLERY -> copy(
                layout = PosterLayout.GRID, tonalIntensity = 0.25f,
                lightIntensity = 0.45f, filmGrain = 0.05f, backgroundSeed = newPreset.seed,
            )
            PosterPreset.EURISTIC -> copy(
                layout = PosterLayout.HERO, tonalIntensity = 0.6f,
                lightIntensity = 0.5f, filmGrain = 0.25f, backgroundSeed = newPreset.seed,
            )
        }
        return base.copy(
            preset = newPreset,
            cards = PosterLayouts.arrange(base.layout, base.cards),
        )
    }

    companion object {
        // Backdrop palette: the ready-style seeds (Latar swatches +
        // the Acak roll pool), one source for both.
        val PRESET_SEEDS: List<Int> = listOf(
            PosterPreset.CONCERT.seed, PosterPreset.ROOM.seed,
            PosterPreset.RAIN.seed, PosterPreset.CITY.seed,
            PosterPreset.SUNSET.seed, PosterPreset.EURISTIC.seed,
            PosterPreset.RANDOM.seed, 0xFF00695C.toInt(),
        )

        fun fromSongs(songs: List<Song>): PosterState = PosterState(
            cards = PosterLayouts.arrange(
                PosterLayout.HERO,
                songs.take(12).map {
                    PosterCard(it.id, it.title, it.artist, it.artworkUrl)
                },
            ),
        )
    }
}

/** Pure layout math: normalized positions/scales/rotations per card. */
object PosterLayouts {
    fun arrange(layout: PosterLayout, cards: List<PosterCard>): List<PosterCard> {
        if (cards.isEmpty()) return cards
        val n = cards.size
        return cards.mapIndexed { index, card ->
            val t = if (n == 1) 0.5f else index.toFloat() / (n - 1)
            when (layout) {
                PosterLayout.HERO -> card.copy(
                    x = 0.5f, y = 0.42f + index * 0.035f,
                    scale = (1.25f - index * 0.13f).coerceAtLeast(0.45f),
                    rotationDeg = (index - n / 2f) * 4f, depth = index.toFloat(),
                )
                PosterLayout.GRID -> {
                    val cols = when {
                        n <= 4 -> 2
                        n <= 9 -> 3
                        else -> 4
                    }
                    val rows = (n + cols - 1) / cols
                    val col = index % cols
                    val row = index / cols
                    card.copy(
                        x = (col + 0.5f) / cols,
                        y = 0.18f + (row + 0.5f) / rows.coerceAtLeast(1) * 0.64f,
                        scale = 1.7f / cols, rotationDeg = 0f, depth = index.toFloat(),
                    )
                }
                PosterLayout.SHELF -> card.copy(
                    x = 0.14f + t * 0.72f, y = 0.46f,
                    scale = 0.62f, rotationDeg = (t - 0.5f) * 10f, depth = index.toFloat(),
                )
                PosterLayout.TOWER -> card.copy(
                    x = 0.5f + (if (index % 2 == 0) -0.05f else 0.05f),
                    y = 0.16f + t * 0.62f, scale = 0.78f,
                    rotationDeg = (if (index % 2 == 0) -3f else 3f), depth = index.toFloat(),
                )
                PosterLayout.CIRCLE -> {
                    val angle = (index.toFloat() / n) * Math.PI * 2 - Math.PI / 2
                    card.copy(
                        x = 0.5f + (cos(angle) * 0.30).toFloat(),
                        y = 0.46f + (sin(angle) * 0.26).toFloat(),
                        scale = 0.55f, rotationDeg = (angle * 180 / Math.PI).toFloat() + 90f,
                        depth = index.toFloat(),
                    )
                }
                PosterLayout.CAROUSEL -> card.copy(
                    x = 0.16f + t * 0.68f,
                    y = 0.46f - kotlin.math.abs(t - 0.5f) * 0.10f,
                    scale = 1.05f - kotlin.math.abs(t - 0.5f) * 0.7f,
                    rotationDeg = (t - 0.5f) * -24f, depth = -kotlin.math.abs(index - n / 2f),
                )
                PosterLayout.STACK -> card.copy(
                    x = 0.5f + index * 0.018f, y = 0.44f - index * 0.014f,
                    scale = 1.05f, rotationDeg = (index - n / 2f) * 5f, depth = index.toFloat(),
                )
                PosterLayout.STAIRS -> card.copy(
                    x = 0.18f + t * 0.64f, y = 0.72f - t * 0.48f,
                    scale = 0.6f, rotationDeg = -6f, depth = index.toFloat(),
                )
                PosterLayout.RIBBON -> card.copy(
                    x = 0.12f + t * 0.76f,
                    y = 0.46f + sin(t * Math.PI * 2).toFloat() * 0.12f,
                    scale = 0.58f, rotationDeg = cos(t * Math.PI * 2).toFloat() * 12f,
                    depth = index.toFloat(),
                )
            }
        }
    }
}

/** Undo stack for poster edits (bounded, pure). */
class PosterHistory(private val capacity: Int = 40) {
    private val undoStack = ArrayDeque<PosterState>()
    private val redoStack = ArrayDeque<PosterState>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun push(previous: PosterState) {
        undoStack.addLast(previous)
        while (undoStack.size > capacity) undoStack.removeFirst()
        redoStack.clear()
    }

    fun undo(current: PosterState): PosterState? {
        val previous = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(current)
        return previous
    }

    fun redo(current: PosterState): PosterState? {
        val next = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(current)
        return next
    }
}
