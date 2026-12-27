package com.app.euristic.ui

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.provider.MediaStore
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withRotation
import coil3.compose.AsyncImage
import com.app.euristic.R
import com.app.euristic.artwork.ArtworkEnhancer
import com.app.euristic.artwork.EnhanceMode
import com.app.euristic.artwork.EnhanceResult
import com.app.euristic.data.Song
import com.app.euristic.fonts.FontCatalog
import com.app.euristic.share.PosterCard
import com.app.euristic.share.PosterHistory
import com.app.euristic.share.PosterLayout
import com.app.euristic.share.PosterPreset
import com.app.euristic.share.PosterRatio
import com.app.euristic.share.PosterState
import com.app.euristic.share.ShareRender
import com.app.euristic.util.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.sin
import kotlin.random.Random

private enum class PosterTool { BACKGROUND, ARRANGE, GLASS, LIGHT, FILM, TEXT, STICKER, SONGS }

@Composable
fun PosterEditorScreen(
    vm: AppViewModel,
    initialSongs: List<Song>,
    onBack: () -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 176.dp),
) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsState()
    // Queue/current only: collecting whole PlayerState recomposed the
    // editor on every 2 Hz position tick while a song played.
    val playerQueue by remember(vm) {
        vm.playerState.map { it.current to it.queue }.distinctUntilChanged()
    }.collectAsState(initial = null to emptyList())
    val (playerCurrent, playerQueueSongs) = playerQueue
    val history by vm.library.history.collectAsState()
    val favorites by vm.library.favorites.collectAsState()
    val lyrics by vm.lyrics.collectAsState()
    val scope = rememberCoroutineScope()
    var state by remember(initialSongs) {
        // Reference poster is a floating multi-card collage, never one card
        // on an empty canvas: pad with queue/history/favorites (real songs,
        // replaceable in the Songs tool, exported exactly as previewed).
        val seedSongs = (
            initialSongs.ifEmpty { listOfNotNull(playerCurrent) } +
                playerQueueSongs +
                history.map { it.song } +
                favorites
            ).distinctBy { it.id }.take(6)
        mutableStateOf(PosterState.fromSongs(seedSongs))
    }
    val historyStack = remember { PosterHistory() }
    var tool by remember { mutableStateOf(PosterTool.ARRANGE) }
    var paused by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var fontPickerOpen by remember { mutableStateOf(false) }

    // Font picker push/pop animated; editor state above survives, the
    // float animation below leaves composition while the picker is open.
    val predictiveBack = predictiveBackModifier(enabled = fontPickerOpen) {
        fontPickerOpen = false
    }
    AnimatedDetailNav(
        targetState = fontPickerOpen,
        depth = { if (it) 1 else 0 },
        forward = fontPickerOpen,
        modifier = Modifier.fillMaxSize().then(predictiveBack),
        label = "posterFontNav",
    ) { shownFontPicker ->
    if (shownFontPicker) {
        FontPickerScreen(vm = vm, onBack = { fontPickerOpen = false }, bottomPadding = bottomPadding)
    } else {

    fun edit(next: PosterState) {
        historyStack.push(state)
        state = next
    }

    val floatPhase: androidx.compose.runtime.State<Float> =
        if (paused || settings.reduceMotion) {
            remember { mutableFloatStateOf(0f) }
        } else {
            val transition = rememberInfiniteTransition(label = "poster_float")
            transition.animateFloat(
                initialValue = 0f,
                targetValue = (Math.PI * 2).toFloat(),
                animationSpec = infiniteRepeatable(
                    tween(5200, easing = LinearEasing),
                    RepeatMode.Restart,
                ),
                label = "poster_phase",
            )
        }

    FeatureScaffold(
        title = stringResource(R.string.poster_title),
        testTag = "poster_screen",
        onBack = onBack,
        bottomPadding = bottomPadding,
    ) {
        // Canvas
        BoxWithConstraints(
            Modifier.fillMaxWidth()
                .aspectRatio(state.ratio.width.toFloat() / state.ratio.height)
                .clip(RoundedCornerShape(28.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color(state.backgroundSeed),
                            Color(0xFF120A06),
                        ),
                    ),
                )
                .testTag("poster_canvas"),
        ) {
            val canvasW = maxWidth
            val canvasH = maxHeight
            state.cards.sortedBy { it.depth }.forEach { card ->
                val index = state.cards.indexOf(card)
                val cardSize = (canvasW.value * 0.42f * card.scale).dp
                Box(
                    Modifier
                        .offset(
                            x = (canvasW.value * card.x - cardSize.value / 2).dp,
                            y = (canvasH.value * card.y - cardSize.value / 2).dp,
                        )
                        .size(cardSize)
                        .rotate(card.rotationDeg)
                        .graphicsLayer {
                            val phase = floatPhase.value
                            translationY = sin(phase + index * 0.9f) * 7.dp.toPx()
                            rotationY = sin(phase + index) * 7f
                            rotationX = sin(phase * 0.8f + index) * 4f
                            cameraDistance = 18f * density
                        }
                        .shadow(18.dp, RoundedCornerShape(22.dp))
                        .clip(RoundedCornerShape(22.dp))
                        .background(
                            Color.White.copy(alpha = 0.10f + state.glassIntensity * 0.22f),
                        )
                        .border(
                            width = if (index == state.selectedIndex) 2.dp else 1.dp,
                            color = Color.White.copy(
                                alpha = if (index == state.selectedIndex) 0.9f else 0.35f,
                            ),
                            shape = RoundedCornerShape(22.dp),
                        )
                        .clickable { state = state.copy(selectedIndex = index) }
                        .padding(8.dp)
                        .testTag("poster_card_$index"),
                ) {
                    Column {
                        if (card.artworkUrl.isNotBlank()) {
                            AsyncImage(
                                model = card.artworkUrl,
                                contentDescription = card.title,
                                modifier = Modifier.fillMaxWidth()
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(16.dp)),
                                contentScale = ContentScale.Crop,
                            )
                        } else {
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(1f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(EmberBrush),
                            )
                        }
                        Text(
                            card.title,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        Text(
                            card.artist,
                            color = Color.White.copy(alpha = 0.75f),
                            fontSize = 11.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
            if (state.headline.isNotBlank()) {
                Text(
                    state.headline,
                    color = Color.White,
                    fontFamily = FontCatalog.fontFamily(context, state.fontId),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.align(Alignment.TopCenter)
                        .padding(top = 18.dp)
                        .testTag("poster_headline"),
                )
            }
            state.stickers.forEachIndexed { index, sticker ->
                Text(
                    sticker,
                    fontSize = 30.sp,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset(x = (18 + index * 42).dp, y = 52.dp)
                        .rotate(index * 14f)
                        .testTag("poster_sticker_$index"),
                )
            }
            if (state.lightIntensity > 0.02f) {
                Box(
                    Modifier.matchParentSize().background(
                        Brush.radialGradient(
                            listOf(
                                Color.White.copy(alpha = state.lightIntensity * 0.20f),
                                Color.Transparent,
                            ),
                        ),
                    ),
                )
            }
            if (state.filmGrain > 0.02f) {
                Box(
                    Modifier.matchParentSize()
                        .background(Color.White.copy(alpha = state.filmGrain * 0.06f)),
                )
            }
            Text(
                "Euristic",
                color = Color.White.copy(alpha = 0.9f),
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp),
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryAction(
                text = if (paused) stringResource(R.string.play) else stringResource(R.string.pause),
                testTag = "poster_pause",
            ) { paused = !paused }
            SecondaryAction(
                text = "↩",
                testTag = "poster_undo",
            ) { historyStack.undo(state)?.let { state = it } }
            SecondaryAction(
                text = "↪",
                testTag = "poster_redo",
            ) { historyStack.redo(state)?.let { state = it } }
            SecondaryAction(
                text = stringResource(R.string.home_shuffle),
                testTag = "poster_random",
            ) { edit(state.applyPreset(PosterPreset.RANDOM, Random(System.nanoTime()))) }
        }

        SectionCard {
            Text(stringResource(R.string.poster_ratio), style = MaterialTheme.typography.titleMedium)
            ChoiceChips(
                options = PosterRatio.entries.map { it.name to it.label },
                selected = state.ratio.name,
                testTagPrefix = "poster_ratio",
            ) { value -> edit(state.copy(ratio = PosterRatio.valueOf(value))) }
            Text(stringResource(R.string.poster_preset), style = MaterialTheme.typography.titleMedium)
            ChoiceChips(
                options = PosterPreset.entries.map { it.name to presetLabel(it) },
                selected = state.preset.name,
                testTagPrefix = "poster_preset",
            ) { value -> edit(state.applyPreset(PosterPreset.valueOf(value))) }
            Text(stringResource(R.string.poster_layout), style = MaterialTheme.typography.titleMedium)
            ChoiceChips(
                options = PosterLayout.entries.map { it.name to layoutLabel(it) },
                selected = state.layout.name,
                testTagPrefix = "poster_layout",
            ) { value -> edit(state.applyLayout(PosterLayout.valueOf(value))) }
        }

        SectionCard {
            Text(stringResource(R.string.poster_toolbar), style = MaterialTheme.typography.titleMedium)
            ChoiceChips(
                options = PosterTool.entries.map { it.name to toolLabel(it) },
                selected = tool.name,
                testTagPrefix = "poster_tool",
            ) { value -> tool = PosterTool.valueOf(value) }

            when (tool) {
                PosterTool.BACKGROUND -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PosterState.PRESET_SEEDS.forEach { seed ->
                            Box(
                                Modifier.liquidStretch().size(42.dp).clip(CircleShape)
                                    .background(Color(seed))
                                    .glassTap { edit(state.copy(backgroundSeed = seed)) }
                                    .testTag("poster_seed_$seed"),
                            )
                        }
                    }
                }
                PosterTool.ARRANGE -> {
                    val index = state.selectedIndex
                    val card = state.cards.getOrNull(index)
                    if (card == null) {
                        BodyText(stringResource(R.string.poster_add_song))
                    } else {
                        var scale by remember(index, card.scale) { mutableFloatStateOf(card.scale) }
                        var rotation by remember(index, card.rotationDeg) {
                            mutableFloatStateOf(card.rotationDeg)
                        }
                        var posX by remember(index, card.x) { mutableFloatStateOf(card.x) }
                        var posY by remember(index, card.y) { mutableFloatStateOf(card.y) }
                        LabeledSlider("X", "%.2f".format(posX), posX, 0.05f..0.95f, "poster_card_x",
                            onValueChange = { posX = it },
                            onValueChangeFinished = {
                                edit(state.updateCard(index) { c -> c.copy(x = posX) })
                            })
                        LabeledSlider("Y", "%.2f".format(posY), posY, 0.05f..0.95f, "poster_card_y",
                            onValueChange = { posY = it },
                            onValueChangeFinished = {
                                edit(state.updateCard(index) { c -> c.copy(y = posY) })
                            })
                        LabeledSlider(
                            stringResource(R.string.poster_scale), "%.2f".format(scale),
                            scale, 0.3f..1.8f, "poster_card_scale",
                            onValueChange = { scale = it },
                            onValueChangeFinished = {
                                edit(state.updateCard(index) { c -> c.copy(scale = scale) })
                            })
                        LabeledSlider(
                            stringResource(R.string.poster_rotation),
                            rotation.toInt().toString() + "°", rotation, -45f..45f,
                            "poster_card_rotation",
                            onValueChange = { rotation = it },
                            onValueChangeFinished = {
                                edit(state.updateCard(index) { c -> c.copy(rotationDeg = rotation) })
                            })
                    }
                }
                PosterTool.GLASS -> {
                    var glass by remember(state.glassIntensity) {
                        mutableFloatStateOf(state.glassIntensity)
                    }
                    LabeledSlider(
                        stringResource(R.string.poster_glass), "%.0f%%".format(glass * 100), glass, 0f..1f, "poster_glass",
                        onValueChange = { glass = it },
                        onValueChangeFinished = { edit(state.copy(glassIntensity = glass)) },
                    )
                }
                PosterTool.LIGHT -> {
                    var light by remember(state.lightIntensity) {
                        mutableFloatStateOf(state.lightIntensity)
                    }
                    LabeledSlider(
                        stringResource(R.string.poster_background),
                        "%.0f%%".format(light * 100), light, 0f..1f, "poster_light",
                        onValueChange = { light = it },
                        onValueChangeFinished = { edit(state.copy(lightIntensity = light)) },
                    )
                }
                PosterTool.FILM -> {
                    var grain by remember(state.filmGrain) { mutableFloatStateOf(state.filmGrain) }
                    LabeledSlider(
                        stringResource(R.string.poster_film), "%.0f%%".format(grain * 100), grain, 0f..1f, "poster_film",
                        onValueChange = { grain = it },
                        onValueChangeFinished = { edit(state.copy(filmGrain = grain)) },
                    )
                }
                PosterTool.TEXT -> {
                    OutlinedTextField(
                        value = state.headline,
                        onValueChange = { state = state.copy(headline = it) },
                        label = { Text(stringResource(R.string.poster_headline)) },
                        modifier = Modifier.fillMaxWidth().testTag("poster_text_input"),
                    )
                    SecondaryAction(
                        text = "Aa · " + stringResource(R.string.poster_font),
                        testTag = "poster_font_picker",
                    ) { fontPickerOpen = true }
                    val lyricText = lyrics?.lines?.firstOrNull { it.text.isNotBlank() }?.text
                    if (!lyricText.isNullOrBlank()) {
                        SecondaryAction(
                            text = lyricText,
                            testTag = "poster_use_lyric",
                        ) { edit(state.copy(headline = lyricText)) }
                    }
                }
                PosterTool.STICKER -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf("★", "♥", "●", "♪", "✦").forEach { sticker ->
                            Text(
                                sticker,
                                fontSize = 30.sp,
                                modifier = Modifier.liquidStretch().glassTap {
                                    edit(state.copy(stickers = state.stickers + sticker))
                                }.testTag("poster_add_sticker_$sticker"),
                            )
                        }
                    }
                    if (state.stickers.isNotEmpty()) {
                        SecondaryAction(
                            text = stringResource(R.string.delete),
                            testTag = "poster_clear_stickers",
                        ) { edit(state.copy(stickers = emptyList())) }
                    }
                }
                PosterTool.SONGS -> {
                    val candidates = (
                        playerQueueSongs +
                            history.map { it.song } +
                            favorites
                        ).distinctBy { it.id }.take(20)
                    candidates.forEach { candidate ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(candidate.title, maxLines = 1)
                                Text(
                                    candidate.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                            SecondaryAction(
                                text = stringResource(R.string.poster_add_song),
                                testTag = "poster_add_" + candidate.id.hashCode(),
                            ) {
                                val newCard = PosterCard(
                                    candidate.id, candidate.title,
                                    candidate.artist, candidate.artworkUrl,
                                )
                                val index = state.selectedIndex
                                edit(
                                    if (index in state.cards.indices) {
                                        state.updateCard(index) { old ->
                                            newCard.copy(
                                                x = old.x, y = old.y,
                                                scale = old.scale,
                                                rotationDeg = old.rotationDeg,
                                                depth = old.depth,
                                            )
                                        }
                                    } else {
                                        state.withCards(state.cards + newCard)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryAction(
                text = stringResource(R.string.poster_save),
                testTag = "poster_save",
                enabled = !busy,
            ) {
                busy = true
                scope.launch {
                    val bitmap = renderPosterBitmap(context, vm, state)
                    val saved = saveToGallery(context, bitmap)
                    busy = false
                    vm.showMessageRes(
                        if (saved) R.string.poster_saved else R.string.error_generic,
                    )
                }
            }
            SecondaryAction(
                text = stringResource(R.string.poster_share),
                testTag = "poster_share",
                enabled = !busy,
            ) {
                busy = true
                scope.launch {
                    val shared = runCatching {
                        val bitmap = renderPosterBitmap(context, vm, state)
                        val file = ShareRender.saveBitmap(
                            context, bitmap,
                            "euristic_poster_${System.currentTimeMillis()}.png",
                        )
                        context.startActivity(
                            Intent.createChooser(
                                ShareRender.shareFileIntent(context, file, "image/png", "Euristic"),
                                "Euristic",
                            ),
                        )
                    }
                    busy = false
                    if (shared.isFailure) vm.showMessageRes(R.string.error_generic)
                }
            }
        }
        if (settings.artworkEnhanceEnabled) {
            SecondaryAction(
                text = "Real-ESRGAN x4",
                testTag = "poster_upscale",
                enabled = !busy,
            ) {
                busy = true
                scope.launch {
                    val bitmap = renderPosterBitmap(context, vm, state)
                    val outcome = ArtworkEnhancer.enhance(
                        context, bitmap, EnhanceMode.UPSCALE_X4,
                    )
                    val result = when (outcome) {
                        is EnhanceResult.Success -> outcome.bitmap
                        is EnhanceResult.Fallback -> outcome.bitmap
                    }
                    val saved = saveToGallery(context, result)
                    busy = false
                    vm.showMessageRes(
                        if (saved) R.string.poster_saved else R.string.error_generic,
                    )
                }
            }
        }
    }
    }
    }
}

@Composable
private fun presetLabel(preset: PosterPreset): String = stringResource(
    when (preset) {
        PosterPreset.RANDOM -> R.string.poster_preset_random
        PosterPreset.CONCERT -> R.string.poster_preset_concert
        PosterPreset.ROOM -> R.string.poster_preset_room
        PosterPreset.RAIN -> R.string.poster_preset_rain
        PosterPreset.CITY -> R.string.poster_preset_city
        PosterPreset.SUNSET -> R.string.poster_preset_sunset
        PosterPreset.GALLERY -> R.string.poster_preset_gallery
        PosterPreset.EURISTIC -> R.string.poster_preset_euristic
    },
)

@Composable
private fun layoutLabel(layout: PosterLayout): String = stringResource(
    when (layout) {
        PosterLayout.GRID -> R.string.poster_layout_grid
        PosterLayout.SHELF -> R.string.poster_layout_shelf
        PosterLayout.TOWER -> R.string.poster_layout_tower
        PosterLayout.HERO -> R.string.poster_layout_hero
        PosterLayout.CIRCLE -> R.string.poster_layout_circle
        PosterLayout.CAROUSEL -> R.string.poster_layout_carousel
        PosterLayout.STACK -> R.string.poster_layout_stack
        PosterLayout.STAIRS -> R.string.poster_layout_stairs
        PosterLayout.RIBBON -> R.string.poster_layout_ribbon
    },
)

@Composable
private fun toolLabel(tool: PosterTool): String = stringResource(
    when (tool) {
        PosterTool.BACKGROUND -> R.string.poster_tool_background
        PosterTool.ARRANGE -> R.string.poster_tool_arrange
        PosterTool.GLASS -> R.string.poster_tool_glass
        PosterTool.LIGHT -> R.string.poster_tool_light
        PosterTool.FILM -> R.string.poster_tool_film
        PosterTool.TEXT -> R.string.poster_tool_text
        PosterTool.STICKER -> R.string.poster_tool_sticker
        PosterTool.SONGS -> R.string.poster_tool_songs
    },
)

private suspend fun renderPosterBitmap(
    context: android.content.Context,
    vm: AppViewModel,
    state: PosterState,
): Bitmap {
    // Load the same artwork the preview shows (cached HTTP), so the export
    // is the multi-card collage on screen, not blank gradient tiles.
    val artworkByUrl: Map<String, Bitmap> = withContext(Dispatchers.IO) {
        state.cards.map { it.artworkUrl }.filter { it.isNotBlank() }.distinct()
            .mapNotNull { url ->
                runCatching {
                    val request = okhttp3.Request.Builder().url(url).build()
                    Http.cachedClient(context, vm.settings.value.imageCacheLimitMb)
                        .newCall(request).execute().use { response ->
                            val bytes = response.body?.bytes() ?: return@use null
                            android.graphics.BitmapFactory
                                .decodeByteArray(bytes, 0, bytes.size)
                        }
                }.getOrNull()?.let { url to it }
            }.toMap()
    }
    return withContext(Dispatchers.Default) {
        val width = state.ratio.width
        val height = state.ratio.height
        val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        ShareRender.drawBackdrop(canvas, width, height, state.backgroundSeed)
        // Light wash
        val lightPaint = Paint().apply {
            color = android.graphics.Color.WHITE
            alpha = (state.lightIntensity * 46).toInt()
        }
        canvas.drawCircle(width * 0.5f, height * 0.3f, width * 0.7f, lightPaint)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            alpha = (36 + state.glassIntensity * 76).toInt().coerceIn(0, 255)
        }
        state.cards.sortedBy { it.depth }.forEach { card ->
            val size = width * 0.42f * card.scale
            val left = width * card.x - size / 2
            val top = height * card.y - size / 2
            canvas.withRotation(card.rotationDeg, width * card.x, height * card.y) {
                canvas.drawRoundRect(
                    RectF(left, top, left + size, top + size * 1.18f),
                    36f, 36f, cardPaint,
                )
                ShareRender.drawArtwork(
                    canvas, artworkByUrl[card.artworkUrl],
                    RectF(left + 14, top + 14, left + size - 14, top + size - 14),
                    28f,
                )
                val titlePaint = ShareRender.textPaint(size * 0.075f, bold = true).apply {
                    color = android.graphics.Color.WHITE
                }
                ShareRender.drawWrapped(
                    canvas, card.title, left + 18, top + size + size * 0.09f,
                    size - 36, titlePaint, 1,
                )
            }
        }
        if (state.headline.isNotBlank()) {
            val paint = ShareRender.textPaint(width * 0.055f, bold = true)
            ShareRender.drawWrapped(
                canvas, state.headline, width * 0.08f, height * 0.09f,
                width * 0.84f, paint, 2,
            )
        }
        state.stickers.forEachIndexed { index, sticker ->
            val paint = ShareRender.textPaint(width * 0.06f, bold = true)
            canvas.drawText(sticker, width * 0.06f + index * width * 0.09f, height * 0.16f, paint)
        }
        if (state.filmGrain > 0.02f) {
            val grainPaint = Paint().apply {
                color = android.graphics.Color.WHITE
                alpha = (state.filmGrain * 26).toInt()
            }
            val random = Random(42)
            repeat(2400) {
                canvas.drawPoint(
                    random.nextFloat() * width,
                    random.nextFloat() * height,
                    grainPaint,
                )
            }
        }
        ShareRender.drawWatermark(canvas, width, height)
        bitmap
    }
}

private suspend fun saveToGallery(
    context: android.content.Context,
    bitmap: Bitmap,
): Boolean = withContext(Dispatchers.IO) {
    var uri: android.net.Uri? = null
    try {
        val name = "euristic_poster_${System.currentTimeMillis()}.png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Euristic")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        uri = context.contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values,
        ) ?: return@withContext false
        val written = context.contentResolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        } ?: false
        if (!written) {
            // Never leave a pending/empty MediaStore row behind.
            val _ = runCatching { context.contentResolver.delete(uri, null, null) }
            return@withContext false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
        }
        true
    } catch (e: Exception) {
        uri?.let { pending ->
            val _ = runCatching { context.contentResolver.delete(pending, null, null) }
        }
        false
    }
}
