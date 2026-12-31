package com.app.euristic.ui

import androidx.core.net.toUri

import androidx.core.graphics.withTranslation

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.Image
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.asImageBitmap
import android.net.Uri
import android.media.MediaMetadataRetriever
import android.widget.VideoView
import androidx.core.graphics.createBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.app.euristic.share.PosterLayouts
import com.app.euristic.share.PosterPreset
import com.app.euristic.share.PosterRatio
import com.app.euristic.share.ExportPolicy
import com.app.euristic.share.PosterState
import com.app.euristic.share.ShareRender
import com.app.euristic.util.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.sin
import java.io.File
import kotlin.random.Random

private enum class PosterTool { BACKGROUND, ARRANGE, GLASS, LIGHT, FILM, TEXT, STICKER, SONGS }

@Composable
fun PosterEditorScreen(
    vm: AppViewModel,
    initialSongs: List<Song>,
    onBack: () -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 176.dp),
    initialShareTab: PosterShareTab? = null,
) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    // Queue/current only: collecting whole PlayerState recomposed the
    // editor on every 2 Hz position tick while a song played.
    val playerQueue by remember(vm) {
        vm.playerState.map { it.current to it.queue }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null to emptyList())
    val (playerCurrent, playerQueueSongs) = playerQueue
    val history by vm.library.history.collectAsStateWithLifecycle()
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val lyrics by vm.lyrics.collectAsStateWithLifecycle()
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
    var exportProgress by remember { mutableFloatStateOf(0f) }
    var fontPickerOpen by remember { mutableStateOf(false) }
    var shareSheetOpen by remember(initialShareTab) {
        mutableStateOf(initialShareTab != null)
    }
    // API 26-28 gallery writes need WRITE_EXTERNAL_STORAGE at runtime;
    // without it MediaStore insert fails and the poster never appears.
    var pendingGalleryAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val galleryPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val action = pendingGalleryAction
        pendingGalleryAction = null
        if (granted) {
            action?.invoke()
        } else {
            vm.showMessageRes(R.string.share_error_gallery)
        }
    }
    // System photo picker (foto + video), never the generic Files
    // browser GetContent("*/*") opened. PickVisualMedia backports to
    // ACTION_OPEN_DOCUMENT with image/video types on old Android.
    val backgroundPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            } catch (_: SecurityException) {
                // Non-persistable grant: session read still works.
            }
            val type = context.contentResolver.getType(uri).orEmpty()
            val isVideo = type.startsWith("video/") || (type.isBlank() &&
                runCatching {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context, uri)
                        retriever.extractMetadata(
                            MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO,
                        ) == "yes"
                    } finally {
                        retriever.release()
                    }
                }.getOrDefault(false))
            state = state.copy(
                    backgroundPhotoUri = uri.toString(),
                    backgroundIsVideo = isVideo,
                    backgroundZoom = 1f, backgroundOffsetX = 0f,
                    backgroundOffsetY = 0f, backgroundFill = true,
                    backgroundRotationDeg = 0, backgroundMirror = false,
                )
        }
    }
    fun withGalleryPermission(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            action()
        } else {
            pendingGalleryAction = action
            galleryPermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    // Font picker push/pop animated; editor state above survives, the
    // float animation below leaves composition while the picker is open.
    AnimatedDetailNav(
        targetState = fontPickerOpen,
        depth = { if (it) 1 else 0 },
        forward = fontPickerOpen,
        modifier = Modifier.fillMaxSize(),
        predictiveBackEnabled = fontPickerOpen,
        onPredictiveBack = { fontPickerOpen = false },
        label = "posterFontNav",
    ) { shownFontPicker ->
    if (shownFontPicker) {
        FontPickerScreen(vm = vm, onBack = { fontPickerOpen = false }, bottomPadding = bottomPadding)
    } else {

    fun edit(next: PosterState) {
        historyStack.push(state)
        state = next
    }

    // Slider drags preview on the canvas live; the pre-drag snapshot is
    // pushed to undo once, when the drag finishes (not per tick).
    var dragSnapshot by remember { mutableStateOf<PosterState?>(null) }
    fun liveEdit(next: PosterState) {
        if (dragSnapshot == null) dragSnapshot = state
        state = next
    }
    fun finishLiveEdit() {
        dragSnapshot?.let { historyStack.push(it) }
        dragSnapshot = null
    }

    // LocalReduceMotion (not just the in-app setting): it also covers
    // system animations-off, which this infinite float would otherwise
    // ignore and redraw every vsync forever.
    val reduceMotion = LocalReduceMotion.current
    val floatPhase: androidx.compose.runtime.State<Float> =
        if (paused || reduceMotion) {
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


    // --- export: photo + animated video, gallery or share sheet ---------
    // Every path is guarded: busy always resets, failures surface a
    // localized reason (never a silent no-op or a stuck spinner), and the
    // gallery write goes through ShareRender.saveToGallery (pending-flag
    // verified) instead of a second hand-rolled MediaStore copy.
    fun shareExportedFile(file: File, mimeType: String) {
        val started = runCatching {
            context.startActivity(
                Intent.createChooser(
                    ShareRender.shareFileIntent(context, file, mimeType, "Euristic"),
                    "Euristic",
                ),
            )
        }
        if (started.isFailure) vm.showMessageRes(R.string.error_generic)
    }

    fun exportPosterPhoto(toGallery: Boolean) {
        if (busy) return
        val snapshot = state
        val run = {
            busy = true
            exportProgress = 0f
            scope.launch {
                try {
                    val exportStartMs = System.currentTimeMillis()
                    val bitmap = renderPosterBitmap(context, vm, snapshot)
                    android.util.Log.i(
                        "EuristicExport",
                        "poster photo ${bitmap.width}x${bitmap.height} " +
                            "renderMs=${System.currentTimeMillis() - exportStartMs}",
                    )
                    val file = ShareRender.saveBitmap(
                        context, bitmap,
                        "euristic_poster_${System.currentTimeMillis()}.png",
                    )
                    if (toGallery) {
                        ShareRender.saveToGallery(context, file, video = false)
                            .onSuccess { vm.showMessageRes(R.string.poster_saved) }
                            .onFailure { failure ->
                                vm.showMessageRes(shareExportErrorRes(failure))
                            }
                    } else {
                        shareExportedFile(file, "image/png")
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    vm.showMessageRes(shareExportErrorRes(failure))
                } finally {
                    busy = false
                }
            }
            Unit
        }
        if (toGallery) withGalleryPermission(run) else run()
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
            if (state.backgroundPhotoUri.isNotBlank()) {
                val bgModifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = state.backgroundZoom *
                        if (state.backgroundMirror) -1f else 1f
                    scaleY = state.backgroundZoom
                    translationX = state.backgroundOffsetX * size.width
                    translationY = state.backgroundOffsetY * size.height
                    rotationZ = state.backgroundRotationDeg.toFloat()
                }.testTag("poster_background_media")
                if (state.backgroundIsVideo) {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                setVideoURI(state.backgroundPhotoUri.toUri())
                                setOnPreparedListener { player ->
                                    player.isLooping = true
                                    player.setVolume(0f, 0f)
                                    start()
                                }
                            }
                        },
                        update = { view ->
                            if (!view.isPlaying) view.start()
                        },
                        modifier = bgModifier,
                    )
                } else {
                    val bgBitmap by produceState<Bitmap?>(
                        null, state.backgroundPhotoUri,
                    ) {
                        value = loadPosterBackground(context, state)
                    }
                    bgBitmap?.let { bitmap ->
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = null,
                            modifier = bgModifier,
                            contentScale = if (state.backgroundFill) {
                                ContentScale.Crop
                            } else {
                                ContentScale.Fit
                            },
                        )
                    }
                }
            }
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
                            translationY = sin(phase + index * 0.9f) *
                                card.floatHeightPx.dp.toPx() / 10f
                            rotationY = card.tiltXDeg + sin(phase + index) * 7f
                            rotationX = card.tiltYDeg + sin(phase * 0.8f + index) * 4f
                            cameraDistance = 18f * density
                        }
                        .pointerInput(index, canvasW, canvasH) {
                            detectTransformGestures { _, pan, zoom, rotation ->
                                val current = state.cards.getOrNull(index)
                                    ?: return@detectTransformGestures
                                state = state.copy(selectedIndex = index)
                                    .updateCard(index) { c ->
                                        c.copy(
                                            x = (c.x + pan.x / size.width *
                                                (cardSize.value / canvasW.value))
                                                .coerceIn(0.02f, 0.98f),
                                            y = (c.y + pan.y / size.height *
                                                (cardSize.value * 1.42f / canvasH.value))
                                                .coerceIn(0.02f, 0.98f),
                                            scale = (c.scale * zoom)
                                                .coerceIn(0.3f, 1.8f),
                                            rotationDeg = c.rotationDeg + rotation,
                                        )
                                    }
                            }
                        }
                        .drawBehind {
                            if (index == state.selectedIndex) {
                                drawRoundRect(
                                    color = Color.White,
                                    cornerRadius = CornerRadius(22.dp.toPx()),
                                    style = Stroke(
                                        width = 2.dp.toPx(),
                                        pathEffect = PathEffect.dashPathEffect(
                                            floatArrayOf(14f, 10f),
                                        ),
                                    ),
                                )
                            }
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
                        .clickable {
                            state = state.copy(selectedIndex = index)
                            tool = PosterTool.ARRANGE
                        }
                        .padding(8.dp)
                        .testTag("poster_card_$index"),
                ) {
                    Column {
                        if (card.artworkUrl.isNotBlank()) {
                            AsyncImage(
                                model = com.app.euristic.data.RendererParser.resizeArtwork(card.artworkUrl, 512),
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
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                        Text(
                            card.artist,
                            color = Color.White.copy(alpha = 0.75f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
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

        // Tool panel + bottom toolbar (reference 2026-12-27): the panel
        // sits above an 8-icon outline toolbar (Latar, Susun, Kaca,
        // Cahaya, Film, Teks, Stiker, Lagu); the active tool is white
        // and bold. Panel changes crossfade with a short rise (fade
        // only under reduce-motion). Every control edits the canvas.
        SectionCard {
            AnimatedContent(
                targetState = tool,
                transitionSpec = {
                    // Sequential, never crossfade: both tool panels
                    // are transparent over the opaque SectionCard,
                    // so simultaneous fade kept e.g. Susun sliders
                    // and Teks controls readable stacked
                    // (double-exposure). Old panel is gone in
                    // 110ms; only then the new one fades+rises.
                    if (reduceMotion) {
                        fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    } else {
                        (fadeIn(tween(180, delayMillis = 100)) +
                            slideInVertically(
                                tween(220, delayMillis = 100),
                            ) { it / 10 }) togetherWith
                            fadeOut(tween(110))
                    }
                },
                label = "posterToolPanel",
            ) { shownTool ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (shownTool) {
                        PosterTool.BACKGROUND -> {
                            Text(
                                stringResource(R.string.poster_ratio),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            ChoiceChips(
                                options = PosterRatio.entries.map { it.name to it.label },
                                selected = state.ratio.name,
                                testTagPrefix = "poster_ratio",
                            ) { value -> edit(state.copy(ratio = PosterRatio.valueOf(value))) }
                            Text(
                                stringResource(R.string.poster_background),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Row(
                                Modifier.fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                PosterState.PRESET_SEEDS.forEach { seed ->
                                    Box(
                                        Modifier.liquidStretch().size(42.dp)
                                            .clip(CircleShape)
                                            .background(Color(seed))
                                            .border(
                                                width = if (seed == state.backgroundSeed) {
                                                    3.dp
                                                } else {
                                                    1.dp
                                                },
                                                color = if (seed == state.backgroundSeed) {
                                                    MaterialTheme.colorScheme.onSurface
                                                } else {
                                                    Color.White.copy(alpha = 0.25f)
                                                },
                                                shape = CircleShape,
                                            )
                                            .glassTap {
                                                edit(state.copy(backgroundSeed = seed))
                                            }
                                            .testTag("poster_seed_$seed"),
                                    )
                                }
                            }
                            SecondaryAction(
                                stringResource(R.string.poster_bg_pick),
                                "poster_bg_pick",
                            ) {
                                backgroundPicker.launch(
                                    androidx.activity.result.PickVisualMediaRequest(
                                        ActivityResultContracts.PickVisualMedia
                                            .ImageAndVideo,
                                    ),
                                )
                            }
                            if (state.backgroundPhotoUri.isNotBlank()) {
                                Text(
                                    stringResource(R.string.poster_bg_position),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                LabeledSlider(
                                    stringResource(R.string.poster_bg_zoom),
                                    "%.2f×".format(state.backgroundZoom),
                                    state.backgroundZoom, 0.5f..3f, "poster_bg_zoom",
                                    onValueChange = { value ->
                                        liveEdit(state.copy(backgroundZoom = value))
                                    },
                                    onValueChangeFinished = { finishLiveEdit() },
                                )
                                LabeledSlider(
                                    stringResource(R.string.poster_bg_offset_x),
                                    "${(state.backgroundOffsetX * 1080).toInt()} px",
                                    state.backgroundOffsetX, -0.5f..0.5f,
                                    "poster_bg_offset_x",
                                    onValueChange = { value ->
                                        liveEdit(state.copy(backgroundOffsetX = value))
                                    },
                                    onValueChangeFinished = { finishLiveEdit() },
                                )
                                LabeledSlider(
                                    stringResource(R.string.poster_bg_offset_y),
                                    "${(state.backgroundOffsetY * 1920).toInt()} px",
                                    state.backgroundOffsetY, -0.5f..0.5f,
                                    "poster_bg_offset_y",
                                    onValueChange = { value ->
                                        liveEdit(state.copy(backgroundOffsetY = value))
                                    },
                                    onValueChangeFinished = { finishLiveEdit() },
                                )
                                ChoiceChips(
                                    options = listOf(
                                        "fill" to stringResource(R.string.poster_bg_fill),
                                        "whole" to stringResource(R.string.poster_bg_whole),
                                    ),
                                    selected = if (state.backgroundFill) "fill" else "whole",
                                    testTagPrefix = "poster_bg_fit",
                                ) { value ->
                                    edit(state.copy(backgroundFill = value == "fill"))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SecondaryAction(
                                        stringResource(R.string.poster_bg_rotate),
                                        "poster_bg_rotate",
                                    ) {
                                        edit(
                                            state.copy(
                                                backgroundRotationDeg =
                                                    (state.backgroundRotationDeg + 90) % 360,
                                            ),
                                        )
                                    }
                                    SecondaryAction(
                                        stringResource(R.string.poster_bg_mirror),
                                        "poster_bg_mirror",
                                    ) {
                                        edit(
                                            state.copy(
                                                backgroundMirror = !state.backgroundMirror,
                                            ),
                                        )
                                    }
                                    SecondaryAction(
                                        stringResource(R.string.poster_bg_remove),
                                        "poster_bg_remove",
                                    ) {
                                        edit(
                                            state.copy(
                                                backgroundPhotoUri = "",
                                                backgroundIsVideo = false,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                        PosterTool.ARRANGE -> {
                            // Gaya siap: colored squircle thumbnails with a
                            // white card silhouette; tapping one applies
                            // the preset (layout + glass/light/film +
                            // backdrop) to the canvas for real.
                            Text(
                                stringResource(R.string.poster_ready_styles),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Row(
                                Modifier.fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .testTag("poster_ready_styles"),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                PosterPreset.entries
                                    .filter { it != PosterPreset.EURISTIC }
                                    .forEach { preset ->
                                        PresetThumbnail(
                                            preset = preset,
                                            selected = state.preset == preset,
                                        ) {
                                            edit(
                                                state.applyPreset(
                                                    preset, Random(System.nanoTime()),
                                                ),
                                            )
                                        }
                                    }
                            }
                            BodyText(stringResource(R.string.poster_tap_card_hint))
                            // Susunan: layout silhouettes drawn from the
                            // same arrange() math the canvas uses.
                            Text(
                                stringResource(R.string.poster_arrangement),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Row(
                                Modifier.fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .testTag("poster_arrangements"),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                PosterLayout.entries.forEach { layout ->
                                    LayoutThumbnail(
                                        layout = layout,
                                        selected = state.layout == layout,
                                    ) { edit(state.applyLayout(layout)) }
                                }
                            }
                            val index = state.selectedIndex
                            val card = state.cards.getOrNull(index)
                            if (card == null) {
                                if (state.cards.isEmpty()) {
                                    BodyText(stringResource(R.string.poster_add_song))
                                }
                            } else {
                                Text(
                                    stringResource(R.string.poster_card_edit) +
                                        " · " + card.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                LabeledSlider(
                                    "X", "%.2f".format(card.x), card.x, 0.05f..0.95f,
                                    "poster_card_x",
                                    onValueChange = { value ->
                                        liveEdit(state.updateCard(index) { c ->
                                            c.copy(x = value)
                                        })
                                    },
                                    onValueChangeFinished = { finishLiveEdit() },
                                )
                                LabeledSlider(
                                    "Y", "%.2f".format(card.y), card.y, 0.05f..0.95f,
                                    "poster_card_y",
                                    onValueChange = { value ->
                                        liveEdit(state.updateCard(index) { c ->
                                            c.copy(y = value)
                                        })
                                    },
                                    onValueChangeFinished = { finishLiveEdit() },
                                )
                                LabeledSlider(
                                    stringResource(R.string.poster_card_width),
                                    "${(card.scale * 378).toInt()} px",
                                    card.scale, 0.3f..1.8f, "poster_card_scale",
                                    onValueChange = { value ->
                                        liveEdit(state.updateCard(index) { c ->
                                            c.copy(scale = value)
                                        })
                                    },
                                    onValueChangeFinished = { finishLiveEdit() },
                                )
                                LabeledSlider(
                                    stringResource(R.string.poster_rotation),
                                    card.rotationDeg.toInt().toString() + "°",
                                    card.rotationDeg, -45f..45f,
                                    "poster_card_rotation",
                                    onValueChange = { value ->
                                        liveEdit(state.updateCard(index) { c ->
                                            c.copy(rotationDeg = value)
                                        })
                                    },
                                    onValueChangeFinished = { finishLiveEdit() },
                                )
                                LabeledSlider(
                                    stringResource(R.string.poster_card_tilt_x),
                                    card.tiltXDeg.toInt().toString() + "°",
                                    card.tiltXDeg, -45f..45f, "poster_card_tilt_x",
                                    onValueChange = { value ->
                                        liveEdit(state.updateCard(index) { c ->
                                            c.copy(tiltXDeg = value)
                                        })
                                    },
                                    onValueChangeFinished = { finishLiveEdit() },
                                )
                                LabeledSlider(
                                    stringResource(R.string.poster_card_tilt_y),
                                    card.tiltYDeg.toInt().toString() + "°",
                                    card.tiltYDeg, -45f..45f, "poster_card_tilt_y",
                                    onValueChange = { value ->
                                        liveEdit(state.updateCard(index) { c ->
                                            c.copy(tiltYDeg = value)
                                        })
                                    },
                                    onValueChangeFinished = { finishLiveEdit() },
                                )
                                LabeledSlider(
                                    stringResource(R.string.poster_card_float),
                                    "${card.floatHeightPx.toInt()} px",
                                    card.floatHeightPx, 0f..160f, "poster_card_float",
                                    onValueChange = { value ->
                                        liveEdit(state.updateCard(index) { c ->
                                            c.copy(floatHeightPx = value)
                                        })
                                    },
                                    onValueChangeFinished = { finishLiveEdit() },
                                )
                                LabeledSlider(
                                    stringResource(R.string.poster_card_second),
                                    "%d:%02d".format(
                                        card.songSecond.toInt() / 60,
                                        card.songSecond.toInt() % 60,
                                    ),
                                    card.songSecond, 0f..240f, "poster_card_second",
                                    onValueChange = { value ->
                                        liveEdit(state.updateCard(index) { c ->
                                            c.copy(songSecond = value)
                                        })
                                    },
                                    onValueChangeFinished = { finishLiveEdit() },
                                )
                                Row(
                                    Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    SecondaryAction(
                                        stringResource(R.string.poster_card_change_song),
                                        "poster_card_change_song",
                                    ) { tool = PosterTool.SONGS }
                                    SecondaryAction(
                                        stringResource(R.string.poster_card_front),
                                        "poster_card_front",
                                    ) {
                                        val maxDepth = state.cards.maxOfOrNull {
                                            it.depth
                                        } ?: 0f
                                        edit(state.updateCard(index) { c ->
                                            c.copy(depth = maxDepth + 1f)
                                        })
                                    }
                                    SecondaryAction(
                                        stringResource(R.string.poster_card_straighten),
                                        "poster_card_straighten",
                                    ) {
                                        edit(state.updateCard(index) { c ->
                                            c.copy(
                                                rotationDeg = 0f,
                                                tiltXDeg = 0f, tiltYDeg = 0f,
                                            )
                                        })
                                    }
                                    SecondaryAction(
                                        stringResource(R.string.poster_card_reset),
                                        "poster_card_reset",
                                    ) {
                                        edit(state.updateCard(index) { c ->
                                            c.copy(
                                                scale = 1f, rotationDeg = 0f,
                                                tiltXDeg = 0f, tiltYDeg = 0f,
                                                floatHeightPx = 72f,
                                                songSecond = 0f,
                                            )
                                        })
                                    }
                                    SecondaryAction(
                                        stringResource(R.string.poster_card_delete),
                                        "poster_card_delete",
                                    ) {
                                        edit(
                                            state.copy(
                                                cards = state.cards.filterIndexed {
                                                    i, _ -> i != index
                                                },
                                                selectedIndex = -1,
                                            ),
                                        )
                                    }
                                    SecondaryAction(
                                        stringResource(R.string.poster_rearrange),
                                        "poster_rearrange",
                                    ) { edit(state.applyLayout(state.layout)) }
                                }
                            }
                        }
                        PosterTool.GLASS -> {
                            LabeledSlider(
                                stringResource(R.string.poster_glass),
                                "%.0f%%".format(state.glassIntensity * 100),
                                state.glassIntensity, 0f..1f, "poster_glass",
                                onValueChange = { value ->
                                    liveEdit(state.copy(glassIntensity = value))
                                },
                                onValueChangeFinished = { finishLiveEdit() },
                            )
                        }
                        PosterTool.LIGHT -> {
                            LabeledSlider(
                                stringResource(R.string.poster_tool_light),
                                "%.0f%%".format(state.lightIntensity * 100),
                                state.lightIntensity, 0f..1f, "poster_light",
                                onValueChange = { value ->
                                    liveEdit(state.copy(lightIntensity = value))
                                },
                                onValueChangeFinished = { finishLiveEdit() },
                            )
                        }
                        PosterTool.FILM -> {
                            LabeledSlider(
                                stringResource(R.string.poster_film),
                                "%.0f%%".format(state.filmGrain * 100),
                                state.filmGrain, 0f..1f, "poster_film",
                                onValueChange = { value ->
                                    liveEdit(state.copy(filmGrain = value))
                                },
                                onValueChangeFinished = { finishLiveEdit() },
                            )
                        }
                        PosterTool.TEXT -> {
                            OutlinedTextField(
                                value = state.headline,
                                onValueChange = { state = state.copy(headline = it) },
                                label = { Text(stringResource(R.string.poster_headline)) },
                                modifier = Modifier.fillMaxWidth()
                                    .testTag("poster_text_input"),
                            )
                            SecondaryAction(
                                text = "Aa · " + stringResource(R.string.poster_font),
                                testTag = "poster_font_picker",
                            ) { fontPickerOpen = true }
                            val lyricText = lyrics?.lines
                                ?.firstOrNull { it.text.isNotBlank() }?.text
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
                                            edit(
                                                state.copy(
                                                    stickers = state.stickers + sticker,
                                                ),
                                            )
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
                            // Cards already on the poster: each can be
                            // removed (user: bisa hapus lagu/kartu).
                            state.cards.forEachIndexed { cardIndex, card ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(card.title, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                        Text(
                                            card.artist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        )
                                    }
                                    SecondaryAction(
                                        text = stringResource(R.string.delete),
                                        testTag = "poster_remove_" + cardIndex,
                                    ) { edit(state.withoutCard(cardIndex)) }
                                }
                            }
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
                                            color = MaterialTheme.colorScheme
                                                .onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                    SecondaryAction(
                                        text = stringResource(R.string.poster_add_song),
                                        testTag = "poster_add_" +
                                            candidate.id.hashCode(),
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
            }
        }

        PosterToolbar(tool = tool, onSelect = { tool = it })

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) {
                PrimaryAction(
                    text = stringResource(R.string.poster_save),
                    testTag = "poster_save",
                    enabled = !busy,
                ) { exportPosterPhoto(toGallery = true) }
            }
            Box(Modifier.weight(1f)) {
                SecondaryAction(
                    text = stringResource(R.string.poster_share_title),
                    testTag = "poster_share",
                    enabled = !busy,
                ) { shareSheetOpen = true }
            }
        }
        if (busy) {
            Text(
                stringResource(
                    R.string.share_exporting, (exportProgress * 100).toInt(),
                ),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("poster_export_progress"),
            )
        }
        if (settings.artworkEnhanceEnabled) {
            SecondaryAction(
                text = "Real-ESRGAN x4",
                testTag = "poster_upscale",
                enabled = !busy,
            ) {
                // Upscale from a half-size render: x4 of the full poster
                // (4320x7680) OOMs the encoder/gallery write on device.
                withGalleryPermission {
                    if (!busy) {
                        busy = true
                        scope.launch {
                            try {
                                val bitmap = renderPosterBitmap(
                                    context, vm, state, scale = 0.5f,
                                )
                                val outcome = ArtworkEnhancer.enhance(
                                    context, bitmap, EnhanceMode.UPSCALE_X4,
                                )
                                val result = when (outcome) {
                                    is EnhanceResult.Success -> outcome.bitmap
                                    is EnhanceResult.Fallback -> outcome.bitmap
                                }
                                val file = ShareRender.saveBitmap(
                                    context, result,
                                    "euristic_poster_${System.currentTimeMillis()}.png",
                                )
                                ShareRender.saveToGallery(context, file, video = false)
                                    .onSuccess {
                                        vm.showMessageRes(R.string.poster_saved)
                                    }
                                    .onFailure { failure ->
                                        vm.showMessageRes(shareExportErrorRes(failure))
                                    }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                vm.showMessageRes(shareExportErrorRes(failure))
                            } finally {
                                busy = false
                            }
                        }
                    }
                }
            }
        }
    }
    if (shareSheetOpen) {
        PosterShareSheet(
            vm = vm,
            state = state,
            songs = (
                initialSongs + playerQueueSongs +
                    history.map { it.song } + favorites
                ).distinctBy { it.id }.take(30),
            initialTab = initialShareTab ?: PosterShareTab.VIDEO,
            onDismiss = { shareSheetOpen = false },
            withGalleryPermission = { action -> withGalleryPermission(action) },
        )
    }
    }
    }
}

private fun toolIcon(tool: PosterTool): ImageVector = when (tool) {
    PosterTool.BACKGROUND -> CupertinoPosterBackgroundIcon
    PosterTool.ARRANGE -> CupertinoPosterArrangeIcon
    PosterTool.GLASS -> CupertinoPosterGlassIcon
    PosterTool.LIGHT -> CupertinoPosterLightIcon
    PosterTool.FILM -> CupertinoPosterFilmIcon
    PosterTool.TEXT -> CupertinoPosterTextIcon
    PosterTool.STICKER -> CupertinoPosterStickerIcon
    PosterTool.SONGS -> CupertinoPosterSongsIcon
}

/**
 * Bottom toolbar (reference 2026-12-27): eight outline Cupertino icons
 * with labels; the active tool is white (onSurface) and bold, the rest
 * muted. It is the last chrome above save/share inside the scaffold
 * scroll, whose bottom padding keeps it clear of the floating navbar.
 */
@Composable
private fun PosterToolbar(tool: PosterTool, onSelect: (PosterTool) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 4.dp, vertical = 8.dp)
            .testTag("poster_toolbar"),
    ) {
        PosterTool.entries.forEach { entry ->
            val active = entry == tool
            val tint = if (active) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            Column(
                Modifier.weight(1f).liquidStretch()
                    .glassTap { onSelect(entry) }
                    .padding(vertical = 4.dp)
                    .testTag("poster_tool_" + entry.name),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(
                    toolIcon(entry),
                    contentDescription = toolLabel(entry),
                    tint = tint,
                    modifier = Modifier.size(24.dp),
                )
                Text(
                    toolLabel(entry),
                    fontSize = 11.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    color = tint,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Ready-style thumbnail: squircle in the preset's own backdrop color
 * (same seed applyPreset installs) with a white card silhouette; Acak
 * carries the shuffle mark instead. Selected = thick white outline.
 */
@Composable
private fun PresetThumbnail(
    preset: PosterPreset,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        Modifier.width(68.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(64.dp).liquidStretch()
                .border(
                    width = if (selected) 3.dp else 1.dp,
                    color = if (selected) {
                        Color.White
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    },
                    shape = RoundedCornerShape(20.dp),
                )
                .padding(if (selected) 3.dp else 1.dp)
                .clip(RoundedCornerShape(17.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(preset.seed), Color(0xFF120A06)),
                    ),
                )
                .glassTap { onClick() }
                .testTag("poster_preset_" + preset.name),
            contentAlignment = Alignment.Center,
        ) {
            if (preset == PosterPreset.RANDOM) {
                Icon(
                    CupertinoShuffleIcon,
                    contentDescription = presetLabel(preset),
                    tint = Color.White,
                    modifier = Modifier.size(28.dp),
                )
            } else {
                // White card silhouette floating on the style color.
                Box(
                    Modifier.size(width = 26.dp, height = 34.dp)
                        .rotate(-6f)
                        .shadow(4.dp, RoundedCornerShape(6.dp))
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.94f))
                        .border(
                            1.dp, Color.Black.copy(alpha = 0.18f),
                            RoundedCornerShape(6.dp),
                        )
                        .padding(4.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(
                            Modifier.fillMaxWidth().height(13.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(Color(preset.seed).copy(alpha = 0.65f)),
                        )
                        Box(
                            Modifier.fillMaxWidth(0.8f).height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color.Black.copy(alpha = 0.35f)),
                        )
                        Box(
                            Modifier.fillMaxWidth(0.55f).height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color.Black.copy(alpha = 0.22f)),
                        )
                    }
                }
            }
        }
        Text(
            presetLabel(preset),
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
        )
    }
}

/**
 * Arrangement thumbnail: white card silhouettes at the exact normalized
 * positions/scales/rotations PosterLayouts.arrange gives six cards, so
 * the preview is the layout, not a drawing of it. Selected = thick
 * white outline (reference: Lingkar).
 */
@Composable
private fun LayoutThumbnail(
    layout: PosterLayout,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val silhouettes = remember(layout) {
        PosterLayouts.arrange(
            layout,
            List(6) { PosterCard(songId = "", title = "", artist = "", artworkUrl = "") },
        )
    }
    Column(
        Modifier.width(68.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(64.dp).liquidStretch()
                .border(
                    width = if (selected) 3.dp else 1.dp,
                    color = if (selected) {
                        Color.White
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    },
                    shape = RoundedCornerShape(20.dp),
                )
                .padding(if (selected) 3.dp else 1.dp)
                .clip(RoundedCornerShape(17.dp))
                .background(Color(0xFF232326))
                .glassTap { onClick() }
                .testTag("poster_layout_" + layout.name),
        ) {
            Canvas(Modifier.fillMaxSize().padding(5.dp)) {
                silhouettes.sortedBy { it.depth }.forEach { card ->
                    val cardW = size.width * 0.34f * card.scale
                    val cardH = cardW * 1.25f
                    val center = Offset(size.width * card.x, size.height * card.y)
                    withTransform({ rotate(card.rotationDeg, center) }) {
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.92f),
                            topLeft = Offset(
                                center.x - cardW / 2f, center.y - cardH / 2f,
                            ),
                            size = Size(cardW, cardH),
                            cornerRadius = CornerRadius(cardW * 0.18f),
                        )
                    }
                }
            }
        }
        Text(
            layoutLabel(layout),
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
        )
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

/**
 * Artwork for export, decoded downsampled to at most 1600px (HD source variant requested). The old path
 * decoded every card's cover at full resolution (and kept the raw bytes),
 * which OOM-killed the export on device before anything was written.
 * A failed cover degrades to the gradient tile, never a failed export.
 */
internal suspend fun loadPosterArtwork(
    context: android.content.Context,
    vm: AppViewModel,
    state: PosterState,
): Map<String, Bitmap> = withContext(Dispatchers.IO) {
    kotlinx.coroutines.coroutineScope {
    state.cards.map { it.artworkUrl }.filter { it.isNotBlank() }.distinct()
        .map { url -> async {
            url to runCatching {
                val request = okhttp3.Request.Builder().url(com.app.euristic.data.RendererParser.resizeArtwork(url, 1600)).build()
                Http.cachedClient(context, vm.settings.value.imageCacheLimitMb)
                    .newCall(request).execute().use { response ->
                        if (!response.isSuccessful) return@use null
                        val bytes = response.body?.bytes() ?: return@use null
                        val bounds = BitmapFactory.Options().apply {
                            inJustDecodeBounds = true
                        }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        val options = BitmapFactory.Options().apply {
                            inSampleSize = ExportPolicy.sampleSize(
                                bounds.outWidth, bounds.outHeight, 1600,
                            )
                        }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                    }
            }.getOrNull()
        } }.awaitAll().mapNotNull { (url, bitmap) -> bitmap?.let { url to it } }.toMap()
    }
}

/** Custom photo/video background bitmap (video: frame at [atMs]). */
internal suspend fun loadPosterBackground(
    context: android.content.Context,
    state: PosterState,
    atMs: Long = 1000L,
): Bitmap? = withContext(Dispatchers.IO) {
    if (state.backgroundPhotoUri.isBlank()) return@withContext null
    runCatching {
        val uri = state.backgroundPhotoUri.toUri()
        if (state.backgroundIsVideo) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val durationMs = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION,
                )?.toLongOrNull() ?: atMs
                val positionUs = (atMs % durationMs.coerceAtLeast(1L)) * 1000L
                retriever.getFrameAtTime(
                    positionUs, MediaMetadataRetriever.OPTION_CLOSEST,
                )
            } finally {
                retriever.release()
            }
        } else {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val bytes = input.readBytes()
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                val options = BitmapFactory.Options().apply {
                    inSampleSize = ExportPolicy.sampleSize(
                        bounds.outWidth, bounds.outHeight, 2048,
                    )
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            }
        }
    }.getOrNull()
}

private fun drawPosterBackground(
    canvas: Canvas,
    width: Int,
    height: Int,
    state: PosterState,
    bitmap: Bitmap,
) {
    val rotated = state.backgroundRotationDeg % 180 != 0
    val sourceW = if (rotated) bitmap.height else bitmap.width
    val sourceH = if (rotated) bitmap.width else bitmap.height
    val baseScale = if (state.backgroundFill) {
        maxOf(width.toFloat() / sourceW, height.toFloat() / sourceH)
    } else {
        minOf(width.toFloat() / sourceW, height.toFloat() / sourceH)
    }
    val scale = baseScale * state.backgroundZoom
    canvas.withTranslation(
        width / 2f + state.backgroundOffsetX * width,
        height / 2f + state.backgroundOffsetY * height,
    ) {
        rotate(state.backgroundRotationDeg.toFloat())
        scale(if (state.backgroundMirror) -scale else scale, scale)
        drawBitmap(
            bitmap, -bitmap.width / 2f, -bitmap.height / 2f,
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
        )
    }
}

internal suspend fun renderPosterBitmap(
    context: android.content.Context,
    vm: AppViewModel,
    state: PosterState,
    scale: Float = 1f,
): Bitmap {
    val artworkByUrl = loadPosterArtwork(context, vm, state)
    val background = loadPosterBackground(context, state)
    return withContext(Dispatchers.Default) {
        val width = ExportPolicy.evenDimension((state.ratio.width * scale).toInt())
        val height = ExportPolicy.evenDimension((state.ratio.height * scale).toInt())
        val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        drawPosterFrame(
            Canvas(bitmap), width, height, state, artworkByUrl,
            phase = 0f, backgroundBitmap = background,
        )
        bitmap
    }
}

/**
 * One poster frame at float [phase] (0 = still photo; video advances the
 * same 5.2 s float cycle the editor preview animates, so the exported
 * video moves like the preview instead of being a static image).
 */
internal fun drawPosterFrame(
    canvas: Canvas,
    width: Int,
    height: Int,
    state: PosterState,
    artworkByUrl: Map<String, Bitmap>,
    phase: Float,
    backgroundBitmap: Bitmap? = null,
) {
    ShareRender.drawBackdrop(canvas, width, height, state.backgroundSeed)
    if (backgroundBitmap != null) {
        drawPosterBackground(canvas, width, height, state, backgroundBitmap)
    }
    // Dark vignette so the glass cards float over a deep backdrop
    // (reference export: dark brown, edges falling to black).
    val vignette = Paint().apply {
        shader = android.graphics.RadialGradient(
            width * 0.5f, height * 0.42f, width * 0.85f,
            intArrayOf(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.argb(165, 0, 0, 0),
            ),
            floatArrayOf(0.55f, 1f),
            android.graphics.Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), vignette)
    val lightPaint = Paint().apply {
        color = android.graphics.Color.WHITE
        alpha = (state.lightIntensity * 40).toInt()
    }
    canvas.drawCircle(width * 0.5f, height * 0.3f, width * 0.7f, lightPaint)
    // Preview float is 7dp on a ~360dp-wide canvas; scale to export width.
    val floatPx = width * 7f / 360f
    state.cards.sortedBy { it.depth }.forEachIndexed { index, card ->
        val size = width * 0.42f * card.scale
        val cardHeight = size * 1.42f
        val centerX = width * card.x
        val centerY = height * card.y + sin(phase + index * 0.9f) * floatPx
        val left = centerX - size / 2
        val top = centerY - cardHeight / 2
        val rotation = card.rotationDeg + sin(phase + index) * 1.5f
        // Cheap 3D tilt: foreshorten + skew oscillating with the float
        // phase (offline export render, no per-frame UI cost).
        val tilt = 0.55f + sin(phase + index * 1.3f) * 0.7f
        canvas.save()
        canvas.translate(centerX, centerY)
        canvas.rotate(rotation)
        canvas.skew(0f, tilt * 0.045f)
        canvas.scale(1f - kotlin.math.abs(tilt) * 0.055f, 1f)
        canvas.translate(-centerX, -centerY)
        val rect = RectF(left, top, left + size, top + cardHeight)
        val radius = size * 0.07f
        // Soft shadow under the floating card.
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(120, 0, 0, 0)
        }
        canvas.drawRoundRect(
            RectF(rect.left, rect.top + size * 0.035f, rect.right, rect.bottom + size * 0.035f),
            radius, radius, shadowPaint,
        )
        // Dark glass body + bright rim.
        // Liquid-glass body: translucent gradient (backdrop shows through,
        // darker at the base like submerged glass), not a flat dark panel.
        val bodyAlpha = (105 + state.glassIntensity * 80).toInt().coerceIn(0, 235)
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                intArrayOf(
                    android.graphics.Color.argb(bodyAlpha, 58, 64, 74),
                    android.graphics.Color.argb(bodyAlpha + 45, 16, 18, 22),
                ),
                null, android.graphics.Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(rect, radius, radius, bodyPaint)
        // Specular rim: bright top-left edge fading to a faint base.
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = size * 0.007f
            shader = android.graphics.LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                intArrayOf(
                    android.graphics.Color.argb(235, 255, 255, 255),
                    android.graphics.Color.argb(60, 255, 255, 255),
                    android.graphics.Color.argb(150, 255, 255, 255),
                ),
                floatArrayOf(0f, 0.55f, 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(rect, radius, radius, rimPaint)
        // Static diagonal sheen so even the still photo reads as glass.
        canvas.save()
        canvas.clipPath(android.graphics.Path().apply {
            addRoundRect(rect, radius, radius, android.graphics.Path.Direction.CW)
        })
        val sheenPaint = Paint().apply {
            shader = android.graphics.LinearGradient(
                rect.left, rect.top, rect.left + size * 0.85f, rect.top + cardHeight * 0.7f,
                intArrayOf(
                    android.graphics.Color.argb(72, 255, 255, 255),
                    android.graphics.Color.TRANSPARENT,
                ),
                null, android.graphics.Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(rect, sheenPaint)
        canvas.restore()
        val pad = size * 0.07f
        ShareRender.drawArtwork(
            canvas, artworkByUrl[card.artworkUrl],
            RectF(left + pad, top + pad, left + size - pad, top + pad + size * 0.86f),
            radius * 0.7f,
        )
        var textY = top + pad + size * 0.86f + size * 0.11f
        val titlePaint = ShareRender.textPaint(size * 0.062f, bold = true).apply {
            color = android.graphics.Color.WHITE
        }
        canvas.drawText(
            ShareRender.ellipsize(card.title, titlePaint, size - pad * 2),
            left + pad, textY, titlePaint,
        )
        textY += size * 0.085f
        val artistPaint = ShareRender.textPaint(size * 0.052f, alpha = 200)
        canvas.drawText(
            ShareRender.ellipsize(card.artist, artistPaint, size - pad * 2),
            left + pad, textY, artistPaint,
        )
        // Progress bar sweeping with the float cycle + transport glyphs,
        // like the reference mini-player cards.
        val progressY = top + cardHeight - size * 0.30f
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(90, 255, 255, 255)
            strokeWidth = size * 0.012f
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(left + pad, progressY, left + size - pad, progressY, trackPaint)
        val cycle = ((phase / (Math.PI * 2)).toFloat() + index * 0.17f) % 1f
        val fillPaint = Paint(trackPaint).apply {
            color = android.graphics.Color.WHITE
        }
        canvas.drawLine(
            left + pad, progressY,
            left + pad + (size - pad * 2) * cycle, progressY, fillPaint,
        )
        drawMiniTransport(canvas, centerX, top + cardHeight - size * 0.16f, size)
        // Shine sweep: a diagonal light band travelling across the glass.
        canvas.save()
        val clipPath = android.graphics.Path().apply {
            addRoundRect(rect, radius, radius, android.graphics.Path.Direction.CW)
        }
        canvas.clipPath(clipPath)
        val sweep = ((phase / (Math.PI * 2)).toFloat() + index * 0.23f) % 1f
        val sweepX = left - size * 0.6f + sweep * size * 2.2f
        val shinePaint = Paint().apply {
            shader = android.graphics.LinearGradient(
                sweepX, top, sweepX + size * 0.55f, top + cardHeight,
                intArrayOf(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.argb(64, 255, 255, 255),
                    android.graphics.Color.TRANSPARENT,
                ),
                floatArrayOf(0f, 0.5f, 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(rect, shinePaint)
        canvas.restore()
        // Sparkles twinkling at the card corners.
        val twinkle = 0.55f + 0.45f * sin(phase * 2f + index * 1.7f)
        drawSparkle(
            canvas, left + size * 0.04f, top + size * 0.02f,
            size * 0.055f * twinkle, (twinkle * 255).toInt(),
        )
        drawSparkle(
            canvas, left + size * 0.96f, top + cardHeight * 0.30f,
            size * 0.04f * (1.1f - twinkle * 0.5f), ((1.1f - twinkle * 0.5f) * 220).toInt(),
        )
        canvas.restore()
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
    // Vertical Euristic watermark along the right edge: logo + name.
    // Always burned into every export (image/video/motion), no toggle
    // anywhere to remove it (user 2026-12-29). Normal elegant spacing.
    val watermarkPaint = ShareRender.textPaint(width * 0.032f, bold = true, alpha = 225)
    watermarkPaint.letterSpacing = 0.04f
    canvas.withTranslation(width * 0.965f, height * 0.5f) {
        rotate(-90f)
        val label = "Euristic"
        val labelWidth = watermarkPaint.measureText(label)
        val logoSize = width * 0.055f
        val gap = width * 0.016f
        val total = logoSize + gap + labelWidth
        ShareRender.drawEuristicLogo(
            this,
            left = -total / 2f,
            top = -logoSize * 0.82f,
            size = logoSize,
            alpha = 235,
        )
        drawText(label, -total / 2f + logoSize + gap, 0f, watermarkPaint)
    }
}

/** Four-point sparkle star. */
private fun drawSparkle(canvas: Canvas, cx: Float, cy: Float, size: Float, alpha: Int) {
    if (size <= 0f) return
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        this.alpha = alpha.coerceIn(0, 255)
    }
    val path = android.graphics.Path().apply {
        moveTo(cx, cy - size)
        quadTo(cx, cy, cx + size, cy)
        quadTo(cx, cy, cx, cy + size)
        quadTo(cx, cy, cx - size, cy)
        quadTo(cx, cy, cx, cy - size)
        close()
    }
    canvas.drawPath(path, paint)
}

/** Previous / pause / next glyphs for the mini-player poster card. */
private fun drawMiniTransport(canvas: Canvas, centerX: Float, cy: Float, cardSize: Float) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
    }
    val glyph = cardSize * 0.045f
    fun triangle(cx: Float, pointingRight: Boolean) {
        val path = android.graphics.Path()
        if (pointingRight) {
            path.moveTo(cx - glyph * 0.7f, cy - glyph)
            path.lineTo(cx + glyph, cy)
            path.lineTo(cx - glyph * 0.7f, cy + glyph)
        } else {
            path.moveTo(cx + glyph * 0.7f, cy - glyph)
            path.lineTo(cx - glyph, cy)
            path.lineTo(cx + glyph * 0.7f, cy + glyph)
        }
        path.close()
        canvas.drawPath(path, paint)
    }
    // Previous
    triangle(centerX - cardSize * 0.20f, pointingRight = false)
    canvas.drawRect(
        centerX - cardSize * 0.20f - glyph * 1.5f, cy - glyph,
        centerX - cardSize * 0.20f - glyph * 1.15f, cy + glyph, paint,
    )
    // Pause
    canvas.drawRect(
        centerX - glyph * 0.75f, cy - glyph,
        centerX - glyph * 0.25f, cy + glyph, paint,
    )
    canvas.drawRect(
        centerX + glyph * 0.25f, cy - glyph,
        centerX + glyph * 0.75f, cy + glyph, paint,
    )
    // Next
    triangle(centerX + cardSize * 0.20f, pointingRight = true)
    canvas.drawRect(
        centerX + cardSize * 0.20f + glyph * 1.15f, cy - glyph,
        centerX + cardSize * 0.20f + glyph * 1.5f, cy + glyph, paint,
    )
}
