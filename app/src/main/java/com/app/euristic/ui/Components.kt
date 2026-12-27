package com.app.euristic.ui

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.app.euristic.R
import com.app.euristic.data.Song
import com.app.euristic.data.SongSource
import com.app.euristic.data.formatDuration
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sin

/** Backdrop AGSL effects need API 31+ (lens refraction API 33+); below that
 *  every glass surface falls back to a translucent tint + chromatic edge. */
val glassEffectsSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
val lensEffectsSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/** Thin rainbow chromatic-aberration edge, as in the reference lens. */
fun Modifier.chromaticEdge(shape: Shape, alpha: Float = 0.55f): Modifier = this.drawWithContent {
    drawContent()
    val radius = size.minDimension / 2f
    drawRoundRect(
        brush = Brush.sweepGradient(
            listOf(
                Color(0xFFFF3B30).copy(alpha = alpha),
                Color(0xFFFFCC00).copy(alpha = alpha),
                Color(0xFF34C759).copy(alpha = alpha),
                Color(0xFF0A84FF).copy(alpha = alpha),
                Color(0xFFBF5AF2).copy(alpha = alpha),
                Color(0xFFFF3B30).copy(alpha = alpha),
            ),
            center = Offset(size.width / 2f, size.height / 2f),
        ),
        cornerRadius = CornerRadius(radius, radius),
        style = Stroke(width = 1.6.dp.toPx()),
    )
    // Specular highlight along the top edge.
    drawRoundRect(
        brush = Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.55f), Color.Transparent),
            startY = 0f, endY = size.height * 0.45f,
        ),
        cornerRadius = CornerRadius(radius, radius),
        style = Stroke(width = 1.2.dp.toPx()),
    )
}

/**
 * Liquid-glass surface. With a [backdrop] on API 31+ this is real Kyant0
 * blur/vibrancy/lens refraction of the content behind; otherwise a dark
 * translucent capsule with chromatic edge (readable in light and dark).
 *
 * The glass surface must be a sibling ABOVE the `layerBackdrop` content,
 * never inside it: drawing a backdrop from within its own recorded layer
 * makes that GraphicsLayer contain a draw of itself, and the cyclic
 * RenderNode tree stack-overflows RenderThread in libhwui prepareTreeImpl.
 * Surfaces inside the recorded layer must pass `backdrop = null`.
 */
@Composable
fun Modifier.liquidGlass(
    backdrop: Backdrop?,
    shape: Shape = LensShape,
    tint: Color = Color.Unspecified,
    lensAmountDp: Float = 18f,
    chromatic: Boolean = true,
): Modifier {
    val dark = MaterialTheme.colorScheme.surface.luminanceIsDark()
    val fallbackTint = if (tint != Color.Unspecified) tint
        else Color(0xFF101214).copy(alpha = 0.72f)
    val density = LocalDensity.current
    val blurPx = with(density) { 8.dp.toPx() }
    val lensHeightPx = with(density) { (lensAmountDp * 0.75f).dp.toPx() }
    val lensAmountPx = with(density) { lensAmountDp.dp.toPx() }
    var result = this
    result = if (backdrop != null && glassEffectsSupported) {
        result.drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                vibrancy()
                blur(blurPx)
                if (lensEffectsSupported) {
                    lens(lensHeightPx, lensAmountPx, depthEffect = false, chromaticAberration = chromatic)
                }
            },
            highlight = { Highlight.Default.copy(alpha = 0.55f) },
            shadow = { Shadow(radius = 14.dp, color = Color.Black.copy(alpha = 0.35f)) },
            innerShadow = { InnerShadow(radius = 5.dp) },
            onDrawSurface = { drawRect(fallbackTint.copy(alpha = fallbackTint.alpha * 0.55f)) },
        )
    } else {
        result
            .shadow(16.dp, shape)
            .clip(shape)
            .background(fallbackTint)
            .background(
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = if (dark) 0.14f else 0.35f), Color.Transparent),
                ),
            )
    }
    if (chromatic && !(backdrop != null && lensEffectsSupported)) result = result.chromaticEdge(shape, alpha = 0.22f)
    return result
}

fun Color.luminanceIsDark(): Boolean =
    (0.299f * red + 0.587f * green + 0.114f * blue) < 0.5f

@Composable
fun Artwork(song: Song, modifier: Modifier = Modifier, corner: Int = 14) {
    Box(
        modifier = modifier
            .clip(RoundedRectangle(corner.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (song.artworkUrl.isNotBlank()) {
            AsyncImage(
                model = song.artworkUrl,
                contentDescription = song.title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Icon(
                Icons.Rounded.MusicNote, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

@Composable
fun SongRow(
    song: Song,
    modifier: Modifier = Modifier,
    isCurrent: Boolean = false,
    isFavorite: Boolean = false,
    isDownloaded: Boolean = false,
    onClick: () -> Unit,
    onMore: (() -> Unit)? = null,
) {
    val rowInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val rowPressed by rowInteraction.collectIsPressedAsState()
    val rowScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (rowPressed) 0.98f else 1f,
        animationSpec = androidx.compose.animation.core.spring(0.7f, 420f),
        label = "songRowPress",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = rowScale; scaleY = rowScale }
            .clip(RoundedRectangle(16.dp))
            .clickable(interactionSource = rowInteraction, indication = null) { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("song_row_${song.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(song, Modifier.size(52.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                buildString {
                    append(song.artist.ifBlank { "" })
                    if (song.album.isNotBlank()) append(" • ${song.album}")
                    if (song.durationMs > 0) append(" • ${formatDuration(song.durationMs)}")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (song.source == SongSource.LOCAL) {
            Badge(stringResource(R.string.local_badge)); Spacer(Modifier.width(6.dp))
        }
        if (isDownloaded) {
            Icon(Icons.Rounded.DownloadDone, stringResource(R.string.downloaded),
                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        if (isFavorite) {
            Icon(Icons.Rounded.Favorite, stringResource(R.string.favorite),
                tint = EmberRed, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        if (onMore != null) {
            IconButton(onClick = onMore, modifier = Modifier.testTag("song_more_${song.id}")) {
                Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.more_options))
            }
        }
    }
}

@Composable
fun Badge(text: String, modifier: Modifier = Modifier) {
    Surface(shape = Capsule(), color = MaterialTheme.colorScheme.secondaryContainer, modifier = modifier) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            maxLines = 1,
        )
    }
}

enum class Tab(val labelRes: Int, val icon: ImageVector, val testTag: String, val symbolGlyph: String) {
    HOME(R.string.tab_home, Icons.Rounded.Home, "tab_home", ""),
    LIBRARY(R.string.tab_library, Icons.Rounded.LibraryMusic, "tab_library", ""),
    YOU(R.string.tab_you, Icons.Rounded.Person, "tab_you", ""),
}

/**
 * Liquid-glass navbar per the user reference: floating dark translucent
 * capsule, an oversized oval lens (taller than the bar, protruding above and
 * below) with chromatic edge + specular highlight that magnifies the icon and
 * label beneath it, plus a separate circular glass search button.
 *
 * [pagerPosition] reads currentPage + pageOffsetFraction from the
 * HorizontalPager so swiping the content moves the lens in sync. It is a
 * lambda read via snapshotFlow (not during composition) because the offset
 * fraction changes every frame. Dragging the lens springs with
 * squash/stretch and snaps with haptics. No animation runs while idle.
 */
@Composable
fun LiquidGlassNavbar(
    backdrop: Backdrop?,
    pagerPosition: () -> Float,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onSearch: () -> Unit,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
    fixturePosition: Float? = null,
) {
    val tabs = Tab.entries
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentPager by rememberUpdatedState(pagerPosition)
    val lens = remember { Animatable(fixturePosition ?: 0f) }
    val press = remember { Animatable(if (fixturePosition != null) 1f else 0f) }
    var dragging by remember { mutableStateOf(false) }
    var dragNearest by remember { mutableIntStateOf(selectedIndex) }
    var squash by remember { mutableFloatStateOf(0f) }
    val fontScale = density.fontScale
    val barHeight = if (fontScale > 1.3f) 72.dp else 64.dp
    val glass = backdrop != null && glassEffectsSupported
    val tabsBackdrop = rememberLayerBackdrop { drawContent() }
    val combinedBackdrop = if (backdrop != null) {
        rememberCombinedBackdrop(backdrop, tabsBackdrop)
    } else {
        null
    }

    LaunchedEffect(dragging, reduceMotion, fixturePosition) {
        if (dragging || fixturePosition != null) return@LaunchedEffect
        snapshotFlow { currentPager() }.collect { position ->
            lens.snapTo(position)
        }
    }
    LaunchedEffect(fixturePosition) {
        if (fixturePosition != null) {
            lens.snapTo(fixturePosition)
            press.snapTo(1f)
        }
    }

    @Composable
    fun TabRow(accent: Boolean, interactive: Boolean, itemWidth: androidx.compose.ui.unit.Dp) {
        Row(Modifier.fillMaxSize()) {
            tabs.forEachIndexed { index, tab ->
                val label = stringResource(tab.labelRes)
                val active = index == selectedIndex || (dragging && index == dragNearest)
                val tint = when {
                    accent -> Color.White
                    glass -> Color(0xFF9A9AA2)
                    active -> Color.White
                    else -> Color(0xFF9A9AA2)
                }
                var column = Modifier
                    .width(itemWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        // Read in the layer phase: no recomposition per frame.
                        val distance = abs(lens.value - index)
                        val near = (1f - distance).coerceIn(0f, 1f)
                        val scale = 1f + 0.16f * near * press.value
                        scaleX = scale
                        scaleY = scale
                        translationY = -3.dp.toPx() * near * press.value
                    }
                if (interactive) {
                    column = column
                        .clip(Capsule())
                        .clickable(role = Role.Tab) { currentOnSelect(index) }
                        .semantics {
                            role = Role.Tab
                            selected = index == selectedIndex
                            contentDescription = label
                        }
                        .testTag(tab.testTag)
                }
                Column(
                    modifier = column,
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    NavIcon(tab, tint)
                    Text(
                        label,
                        color = tint,
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        fontWeight = if (active || accent) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BoxWithConstraints(Modifier.weight(1f)) {
            val barWidth = maxWidth
            val itemWidth = barWidth / tabs.size
            val lensWidth = itemWidth * 0.94f
            val lensHeight = barHeight - 8.dp
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(barHeight)
                    .testTag("navbar")
                    .pointerInput(tabs.size, rtl) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                dragging = true
                                val pos = tabPositionForX(offset.x, size.width.toFloat(), tabs.size, rtl)
                                dragNearest = nearestTab(pos, tabs.size)
                                scope.launch { lens.snapTo(pos) }
                                scope.launch {
                                    if (reduceMotion) press.snapTo(1f)
                                    else press.animateTo(1f, spring(0.55f, 320f))
                                }
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                val pos = tabPositionForX(change.position.x, size.width.toFloat(), tabs.size, rtl)
                                squash = (dragAmount / 140f).coerceIn(-0.14f, 0.14f)
                                val nearest = nearestTab(pos, tabs.size)
                                if (nearest != dragNearest) {
                                    dragNearest = nearest
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                }
                                scope.launch { lens.snapTo(pos) }
                            },
                            onDragEnd = {
                                dragging = false
                                squash = 0f
                                val target = dragNearest.coerceIn(0, tabs.lastIndex)
                                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                currentOnSelect(target)
                                scope.launch {
                                    if (reduceMotion) lens.snapTo(target.toFloat())
                                    else lens.animateTo(
                                        target.toFloat(),
                                        spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow),
                                    )
                                }
                                scope.launch {
                                    if (reduceMotion) press.snapTo(0f)
                                    else press.animateTo(0f, spring(0.6f, 260f))
                                }
                            },
                            onDragCancel = {
                                dragging = false
                                squash = 0f
                                scope.launch { lens.animateTo(currentPager()) }
                                scope.launch { press.animateTo(0f, spring(0.6f, 260f)) }
                            },
                        )
                    },
            ) {
                // 1) Glass bar with the neutral tab row.
                Box(
                    Modifier.fillMaxSize()
                        .liquidGlass(backdrop, shape = LensShape, lensAmountDp = 24f, chromatic = false),
                ) {
                    TabRow(accent = false, interactive = true, itemWidth = itemWidth)
                }
                if (glass && combinedBackdrop != null) {
                    // 2) Hidden accent copy recorded into its own backdrop, so
                    //    the lens above can refract the white icon + label.
                    Box(
                        Modifier.fillMaxSize()
                            .alpha(0f)
                            .clearAndSetSemantics { }
                            .layerBackdrop(tabsBackdrop)
                            .liquidGlass(backdrop, shape = LensShape, lensAmountDp = 24f, chromatic = false),
                    ) {
                        TabRow(accent = true, interactive = false, itemWidth = itemWidth)
                    }
                    // 3) Lens indicator on top, refracting page + accent tabs.
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(lensWidth)
                            .height(lensHeight)
                            .drawBackdrop(
                                backdrop = combinedBackdrop,
                                shape = { LensShape },
                                effects = {
                                    val p = press.value
                                    if (p > 0.01f && lensEffectsSupported) {
                                        lens(
                                            12.dp.toPx() * p,
                                            18.dp.toPx() * p,
                                            depthEffect = false,
                                            chromaticAberration = true,
                                        )
                                    }
                                },
                                highlight = { Highlight.Default.copy(alpha = press.value) },
                                shadow = {
                                    Shadow(
                                        radius = 16.dp,
                                        color = Color.Black.copy(alpha = 0.35f * press.value),
                                    )
                                },
                                innerShadow = { InnerShadow(radius = 8.dp) },
                                layerBlock = {
                                    val p = press.value
                                    val visual = if (rtl) (tabs.size - 1) - lens.value else lens.value
                                    val centerX = itemWidth.toPx() * (visual + 0.5f)
                                    translationX = centerX - size.width / 2f
                                    scaleX = (1f + 0.42f * p) * (1f + squash)
                                    scaleY = (1f + 0.56f * p) * (1f - squash * 0.55f)
                                },
                                onDrawSurface = {
                                    val p = press.value
                                    drawRect(Color.White.copy(alpha = 0.10f * (1f - p) + 0.03f * p))
                                },
                            )
                            .testTag("navbar_lens"),
                    )
                } else {
                    // Fallback (no backdrop / API < 31): soft pill, still
                    // protruding slightly, no fake rainbow outline.
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(lensWidth)
                            .height(lensHeight)
                            .graphicsLayer {
                                val visual = if (rtl) (tabs.size - 1) - lens.value else lens.value
                                val centerX = itemWidth.toPx() * (visual + 0.5f)
                                translationX = centerX - size.width / 2f
                                val grow = 1f + 0.30f * press.value
                                scaleX = grow * (1f + squash)
                                scaleY = grow * (1f - squash * 0.55f)
                            }
                            .clip(LensShape)
                            .background(Color.White.copy(alpha = 0.13f))
                            .border(1.dp, Color.White.copy(alpha = 0.28f), LensShape)
                            .testTag("navbar_lens"),
                    )
                }
            }
        }
        // Separate circular glass search button, diameter = bar height.
        Box(
            modifier = Modifier
                .size(barHeight)
                .liquidGlass(backdrop, shape = CircleShape, lensAmountDp = 18f, chromatic = false)
                .clip(CircleShape)
                .clickable(role = Role.Button) { onSearch() }
                .semantics { contentDescription = "" }
                .testTag("navbar_search"),
            contentAlignment = Alignment.Center,
        ) {
            NavSearchIcon(Color.White)
        }
    }
}

/** Cupertino-style tab glyphs drawn as strokes (home filled, as reference). */
@Composable
private fun NavIcon(tab: Tab, tint: Color) {
    Canvas(
        Modifier.size(22.dp)
            .semantics { contentDescription = "" },
    ) {
        val w = size.width
        val h = size.height
        val stroke = DrawStroke(width = 2.1.dp.toPx(), cap = StrokeCap.Round)
        when (tab) {
            Tab.HOME -> {
                val path = Path().apply {
                    moveTo(w * 0.50f, h * 0.10f)
                    lineTo(w * 0.88f, h * 0.42f)
                    lineTo(w * 0.82f, h * 0.42f)
                    lineTo(w * 0.82f, h * 0.86f)
                    quadraticTo(w * 0.82f, h * 0.90f, w * 0.78f, h * 0.90f)
                    lineTo(w * 0.62f, h * 0.90f)
                    lineTo(w * 0.62f, h * 0.66f)
                    quadraticTo(w * 0.62f, h * 0.60f, w * 0.50f, h * 0.60f)
                    quadraticTo(w * 0.38f, h * 0.60f, w * 0.38f, h * 0.66f)
                    lineTo(w * 0.38f, h * 0.90f)
                    lineTo(w * 0.22f, h * 0.90f)
                    quadraticTo(w * 0.18f, h * 0.90f, w * 0.18f, h * 0.86f)
                    lineTo(w * 0.18f, h * 0.42f)
                    lineTo(w * 0.12f, h * 0.42f)
                    close()
                }
                drawPath(path, tint)
            }
            Tab.LIBRARY -> {
                // Eighth note: stem, flag curve, elliptical head outline.
                drawLine(tint, Offset(w * 0.66f, h * 0.14f), Offset(w * 0.66f, h * 0.74f), stroke.width, StrokeCap.Round)
                val flag = Path().apply {
                    moveTo(w * 0.66f, h * 0.14f)
                    quadraticTo(w * 0.92f, h * 0.24f, w * 0.88f, h * 0.46f)
                }
                drawPath(flag, tint, style = stroke)
                drawOval(
                    tint,
                    topLeft = Offset(w * 0.24f, h * 0.66f),
                    size = Size(w * 0.44f, h * 0.28f),
                    style = stroke,
                )
            }
            Tab.YOU -> {
                drawCircle(tint, radius = w * 0.19f, center = Offset(w * 0.50f, h * 0.32f), style = stroke)
                val shoulders = Path().apply {
                    moveTo(w * 0.16f, h * 0.90f)
                    quadraticTo(w * 0.18f, h * 0.62f, w * 0.50f, h * 0.62f)
                    quadraticTo(w * 0.82f, h * 0.62f, w * 0.84f, h * 0.90f)
                }
                drawPath(shoulders, tint, style = stroke)
            }
        }
    }
}

@Composable
private fun NavSearchIcon(tint: Color) {
    Canvas(Modifier.size(27.dp)) {
        val stroke = DrawStroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(
            tint,
            radius = size.width * 0.30f,
            center = Offset(size.width * 0.44f, size.height * 0.44f),
            style = stroke,
        )
        drawLine(
            tint,
            Offset(size.width * 0.66f, size.height * 0.66f),
            Offset(size.width * 0.86f, size.height * 0.86f),
            stroke.width,
            StrokeCap.Round,
        )
    }
}

/**
 * Green liquid-glass switch used for every toggle in the app: oversized glass
 * capsule thumb protruding from the track, chromatic edge, spring squash on
 * tap and drag.
 */
@Composable
fun LiquidGlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    testTag: String = "liquid_switch",
) {
    val reduceMotion = LocalReduceMotion.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentChecked by rememberUpdatedState(checked)
    val currentOnChange by rememberUpdatedState(onCheckedChange)
    val fraction = remember { Animatable(if (checked) 1f else 0f) }
    var dragging by remember { mutableStateOf(false) }
    var squash by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(checked, dragging) {
        if (!dragging) {
            val target = if (checked) 1f else 0f
            if (reduceMotion) fraction.snapTo(target)
            else fraction.animateTo(target, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium))
        }
    }
    val trackColor = if (fraction.value > 0.5f) GlassGreen else Color(0xFF3A3A3C)
    Box(
        modifier = modifier
            .size(width = 64.dp, height = 38.dp)
            .semantics {
                role = Role.Switch
                stateDescription = if (checked) "on" else "off"
            }
            .testTag(testTag)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    currentOnChange(!currentChecked)
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        squash = (dragAmount / 60f).coerceIn(-0.18f, 0.18f)
                        val next = (fraction.value + dragAmount / size.width).coerceIn(0f, 1f)
                        scope.launch { fraction.snapTo(next) }
                    },
                    onDragEnd = {
                        dragging = false
                        squash = 0f
                        val target = fraction.value >= 0.5f
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        if (target != currentChecked) currentOnChange(target)
                        else scope.launch {
                            fraction.animateTo(
                                if (target) 1f else 0f,
                                spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium),
                            )
                        }
                    },
                    onDragCancel = {
                        dragging = false
                        squash = 0f
                        scope.launch { fraction.animateTo(if (currentChecked) 1f else 0f) }
                    },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(Capsule())
                .background(trackColor.copy(alpha = if (enabled) 1f else 0.4f))
                .background(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.22f), Color.Transparent),
                    ),
                ),
        )
        // Oversized glass thumb.
        Box(
            modifier = Modifier
                .offset { IntOffset(x = (2f + fraction.value * 20f).dp.roundToPx(), y = 0) }
                .size(width = 42.dp, height = 34.dp)
                .graphicsLayer {
                    scaleX = 1f + squash
                    scaleY = 1f - squash * 0.5f
                }
                .shadow(8.dp, Capsule())
                .clip(Capsule())
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (fraction.value > 0.5f) 0.98f else 0.72f),
                            Color.White.copy(alpha = if (fraction.value > 0.5f) 0.86f else 0.55f),
                        ),
                    ),
                )
                .border(1.dp, Color.White.copy(alpha = 0.65f), Capsule())
                .border(1.dp, Color.White.copy(alpha = 0.35f), Capsule()),
        )
    }
}

@Composable
fun MiniPlayer(
    backdrop: Backdrop?,
    song: Song,
    isPlaying: Boolean,
    resolving: Boolean,
    progress: Float,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    isFavorite: Boolean = false,
    onToggleFavorite: () -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlass(backdrop, shape = LensShape, lensAmountDp = 16f, chromatic = false)
            .clip(Capsule())
            .clickable { onOpen() }
            .testTag("mini_player"),
    ) {
        Row(
            modifier = Modifier.padding(start = 8.dp, end = 6.dp, top = 7.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(song, Modifier.size(48.dp), corner = 24)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(song.title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    song.artist, style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF98989F),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onToggleFavorite, modifier = Modifier.testTag("mini_player_favorite")) {
                Icon(
                    Icons.Rounded.Favorite,
                    contentDescription = stringResource(
                        if (isFavorite) R.string.unfavorite else R.string.favorite,
                    ),
                    tint = if (isFavorite) Color(0xFFFF453A) else Color(0xFF98989F),
                    modifier = Modifier.size(24.dp),
                )
            }
            if (resolving) {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
            } else {
                IconButton(onClick = onToggle, modifier = Modifier.testTag("mini_player_toggle")) {
                    Icon(
                        if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            IconButton(onClick = onNext, modifier = Modifier.testTag("mini_player_next")) {
                Icon(Icons.Rounded.SkipNext, contentDescription = stringResource(R.string.next), modifier = Modifier.size(28.dp))
            }
        }
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 26.dp).height(2.dp)
                .clip(Capsule())
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
        ) {
            Box(
                Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(2.5.dp).background(EmberBrush),
            )
        }
    }
}

/** Mini equalizer bars; animates only while playing and motion is allowed. */
@Composable
fun EqBars(isPlaying: Boolean, modifier: Modifier = Modifier, color: Color = EmberOrange) {
    val reduceMotion = LocalReduceMotion.current
    val phase = if (isPlaying && !reduceMotion) {
        val transition = rememberInfiniteTransition(label = "eqBars")
        val value by transition.animateFloat(
            initialValue = 0f, targetValue = (2 * Math.PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
            label = "eqPhase",
        )
        value
    } else 0f
    Canvas(modifier.size(width = 22.dp, height = 16.dp).testTag("eq_bars")) {
        val barWidth = size.width / 5f
        for (i in 0 until 4) {
            val level = if (isPlaying) 0.35f + 0.6f * abs(sin(phase + i * 1.3f)) else 0.25f
            val h = size.height * level
            drawRoundRect(
                color = color,
                topLeft = Offset(i * barWidth * 1.25f, size.height - h),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

/** Dynamic Island pill: current lyric line + mini equalizer, tap opens player. */
@Composable
fun DynamicIslandPill(
    backdrop: Backdrop?,
    lyricLine: String,
    isPlaying: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .liquidGlass(
                backdrop, shape = LensShape, lensAmountDp = 14f,
                tint = Color.Black.copy(alpha = 0.88f),
            )
            .clip(Capsule())
            .clickable { onOpen() }
            .padding(horizontal = 14.dp, vertical = 7.dp)
            .testTag("dynamic_island"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        EqBars(isPlaying, color = Color(0xFF64D2FF))
        Text(
            lyricLine,
            color = Color.White,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
                .semantics { contentDescription = lyricLine },
        )
    }
}

/** Original streak flame drawn with Canvas; gentle flicker when allowed. */
@Composable
fun StreakFlame(
    lit: Boolean,
    animate: Boolean,
    modifier: Modifier = Modifier,
) {
    val reduceMotion = LocalReduceMotion.current
    val flicker = if (animate && lit && !reduceMotion) {
        val transition = rememberInfiniteTransition(label = "flame")
        val value by transition.animateFloat(
            initialValue = 0.96f, targetValue = 1.05f,
            animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Reverse),
            label = "flameScale",
        )
        value
    } else 1f
    Canvas(
        modifier.size(72.dp)
            .graphicsLayer { scaleX = flicker; scaleY = 2f - flicker }
            .testTag("streak_flame"),
    ) {
        val w = size.width
        val h = size.height
        fun flamePath(scale: Float, yShift: Float): Path = Path().apply {
            val cx = w / 2f
            moveTo(cx, h * (0.02f + yShift))
            cubicTo(
                cx + w * 0.10f * scale, h * 0.28f,
                cx + w * 0.42f * scale, h * 0.42f,
                cx + w * 0.40f * scale, h * 0.68f,
            )
            cubicTo(
                cx + w * 0.38f * scale, h * 0.92f,
                cx + w * 0.18f * scale, h * 0.99f,
                cx, h * 0.99f,
            )
            cubicTo(
                cx - w * 0.18f * scale, h * 0.99f,
                cx - w * 0.38f * scale, h * 0.92f,
                cx - w * 0.40f * scale, h * 0.68f,
            )
            cubicTo(
                cx - w * 0.42f * scale, h * 0.42f,
                cx - w * 0.12f * scale, h * 0.30f,
                cx - w * 0.06f * scale, h * 0.16f,
            )
            cubicTo(cx - w * 0.02f, h * 0.24f, cx + w * 0.02f, h * 0.14f, cx, h * (0.02f + yShift))
            close()
        }
        drawCircle(
            Brush.radialGradient(listOf(EmberOrange.copy(alpha = if (lit) 0.35f else 0.18f), Color.Transparent)),
            radius = w * 0.52f, center = Offset(w / 2f, h * 0.58f),
        )
        val outer = Brush.verticalGradient(
            listOf(EmberYellow, EmberOrange, EmberRed).map { if (lit) it else it.copy(alpha = 0.55f) },
        )
        drawPath(flamePath(1f, 0f), outer)
        val inner = Brush.verticalGradient(listOf(Color(0xFFFFF3C4), EmberAmber))
        drawPath(flamePath(0.55f, 0.30f), inner)
    }
}

@Composable
fun EmptyState(title: String, body: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Rounded.MusicNote, contentDescription = null,
            modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
