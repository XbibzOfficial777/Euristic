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
import androidx.compose.material.icons.rounded.FavoriteBorder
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
import androidx.compose.ui.graphics.StrokeJoin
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
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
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

/**
 * Thick chromatic rim + specular highlight for the navbar lens. [press] is
 * read inside the draw phase so press/drag frames never recompose the bar.
 * The rim is inset by half its stroke so the full band stays inside the
 * backdrop layer bounds while still reading as a raised glass edge.
 */
private fun Modifier.lensRim(press: () -> Float): Modifier = drawWithContent {
    drawContent()
    val p = press().coerceIn(0f, 1f)
    val rimWidth = (2.4f + 1.8f * p).dp.toPx()
    val inset = rimWidth / 2f
    val rimSize = Size(size.width - rimWidth, size.height - rimWidth)
    val radius = rimSize.minDimension / 2f
    val alpha = 0.62f + 0.38f * p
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
        topLeft = Offset(inset, inset),
        size = rimSize,
        cornerRadius = CornerRadius(radius, radius),
        style = Stroke(width = rimWidth),
    )
    val hairInset = rimWidth + 0.8.dp.toPx()
    drawRoundRect(
        color = Color.White.copy(alpha = 0.38f + 0.34f * p),
        topLeft = Offset(hairInset, hairInset),
        size = Size(size.width - hairInset * 2f, size.height - hairInset * 2f),
        cornerRadius = CornerRadius(radius, radius),
        style = Stroke(width = 1.1.dp.toPx()),
    )
    // Specular highlight sweeping the top edge, faint refraction at bottom.
    drawRoundRect(
        brush = Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.85f), Color.Transparent),
            startY = 0f, endY = size.height * 0.5f,
        ),
        topLeft = Offset(inset, inset),
        size = rimSize,
        cornerRadius = CornerRadius(radius, radius),
        style = Stroke(width = 1.6.dp.toPx()),
    )
    drawRoundRect(
        brush = Brush.verticalGradient(
            listOf(Color.Transparent, Color.White.copy(alpha = 0.30f)),
            startY = size.height * 0.55f, endY = size.height,
        ),
        topLeft = Offset(inset, inset),
        size = rimSize,
        cornerRadius = CornerRadius(radius, radius),
        style = Stroke(width = 1.4.dp.toPx()),
    )
}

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
    var dragNearest by remember {
        mutableIntStateOf(if (fixturePosition != null) 1 else selectedIndex)
    }
    // Squash is an Animatable so release springs back with overshoot instead
    // of snapping to zero; the fixture pose freezes a mid-drag stretch.
    val squash = remember { Animatable(if (fixturePosition != null) 0.10f else 0f) }
    var grabOffset by remember { mutableFloatStateOf(0f) }
    val searchLabel = stringResource(R.string.tab_search)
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
            squash.snapTo(0.10f)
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
                        // Magnified under the raised lens at rest too,
                        // growing further while pressed/dragged.
                        val scale = 1f + near * (0.10f + 0.14f * press.value)
                        scaleX = scale
                        scaleY = scale
                        translationY = -3.dp.toPx() * near * (0.4f + 0.6f * press.value)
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
            val lensWidth = itemWidth * 0.98f
            // Raised oval: protrudes 6dp above and below the bar at rest,
            // more while dragged (scaleY below). Overflow draws because no
            // ancestor clips; the column padding/gap absorb the overhang.
            val lensHeight = barHeight + 12.dp
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(barHeight)
                    .testTag("navbar")
                    .pointerInput(tabs.size, rtl) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                dragging = true
                                // Keep the grab point: the lens follows the
                                // finger 1:1 from where it was, no jump.
                                val pos = tabPositionForX(offset.x, size.width.toFloat(), tabs.size, rtl)
                                grabOffset = lens.value - pos
                                dragNearest = nearestTab(lens.value, tabs.size)
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                scope.launch {
                                    if (reduceMotion) press.snapTo(1f)
                                    else press.animateTo(1f, spring(0.55f, 320f))
                                }
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                val pos = (tabPositionForX(
                                    change.position.x, size.width.toFloat(), tabs.size, rtl,
                                ) + grabOffset).coerceIn(0f, tabs.lastIndex.toFloat())
                                val stretch = (dragAmount / 120f).coerceIn(-0.16f, 0.16f)
                                scope.launch { squash.snapTo(stretch) }
                                val nearest = nearestTab(pos, tabs.size)
                                if (nearest != dragNearest) {
                                    dragNearest = nearest
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                }
                                scope.launch { lens.snapTo(pos) }
                            },
                            onDragEnd = {
                                dragging = false
                                scope.launch {
                                    if (reduceMotion) squash.snapTo(0f)
                                    else squash.animateTo(0f, spring(0.45f, 300f))
                                }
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
                                scope.launch {
                                    if (reduceMotion) squash.snapTo(0f)
                                    else squash.animateTo(0f, spring(0.45f, 300f))
                                }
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
                                    // Refraction never fully off: the idle
                                    // lens still bends the tab beneath it.
                                    val eff = 0.5f + 0.5f * press.value
                                    if (lensEffectsSupported) {
                                        lens(
                                            14.dp.toPx() * eff,
                                            22.dp.toPx() * eff,
                                            depthEffect = false,
                                            chromaticAberration = true,
                                        )
                                    }
                                },
                                highlight = {
                                    Highlight.Default.copy(alpha = 0.4f + 0.6f * press.value)
                                },
                                shadow = {
                                    Shadow(
                                        radius = 16.dp,
                                        color = Color.Black.copy(
                                            alpha = 0.22f + 0.20f * press.value,
                                        ),
                                    )
                                },
                                innerShadow = { InnerShadow(radius = 8.dp) },
                                layerBlock = {
                                    val p = press.value
                                    val visual = if (rtl) (tabs.size - 1) - lens.value else lens.value
                                    val centerX = itemWidth.toPx() * (visual + 0.5f)
                                    translationX = centerX - size.width / 2f
                                    scaleX = (1f + 0.30f * p) * (1f + squash.value)
                                    scaleY = (1f + 0.16f * p) * (1f - squash.value * 0.55f)
                                },
                                onDrawSurface = {
                                    val p = press.value
                                    drawRect(Color.White.copy(alpha = 0.09f - 0.05f * p))
                                },
                            )
                            .lensRim { press.value }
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
                                scaleX = (1f + 0.30f * press.value) * (1f + squash.value)
                                scaleY = (1f + 0.16f * press.value) *
                                    (1f - squash.value * 0.55f)
                            }
                            .shadow(12.dp, LensShape)
                            .clip(LensShape)
                            .background(Color.White.copy(alpha = 0.13f))
                            .lensRim { press.value }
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
                .semantics { contentDescription = searchLabel }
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
                // Outline house: roof, walls and door as round strokes.
                val outline = DrawStroke(
                    width = 2.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round,
                )
                val roof = Path().apply {
                    moveTo(w * 0.12f, h * 0.46f)
                    lineTo(w * 0.50f, h * 0.12f)
                    lineTo(w * 0.88f, h * 0.46f)
                }
                drawPath(roof, tint, style = outline)
                val walls = Path().apply {
                    moveTo(w * 0.24f, h * 0.36f)
                    lineTo(w * 0.24f, h * 0.88f)
                    lineTo(w * 0.76f, h * 0.88f)
                    lineTo(w * 0.76f, h * 0.36f)
                }
                drawPath(walls, tint, style = outline)
                val door = Path().apply {
                    moveTo(w * 0.41f, h * 0.88f)
                    lineTo(w * 0.41f, h * 0.66f)
                    quadraticTo(w * 0.41f, h * 0.57f, w * 0.50f, h * 0.57f)
                    quadraticTo(w * 0.59f, h * 0.57f, w * 0.59f, h * 0.66f)
                    lineTo(w * 0.59f, h * 0.88f)
                }
                drawPath(door, tint, style = outline)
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
 * The one global toggle for the whole app (streak sheet reference):
 * bright-green track when ON / gray when OFF, and a translucent glass
 * CAPSULE thumb (42x34, clearly wider than tall) protruding 3dp past the
 * track ends and 2dp above/below it. The thumb glass stays low-alpha so
 * the track colour reads through it; the capsule is defined by its bright
 * refraction rim, specular highlight and shadow, never by a near-opaque
 * white fill (that read as a giant pale-green circle on device).
 * Tap or drag, spring settle ~300ms with squash, haptic on change,
 * 66x48dp touch target, TalkBack Role.Switch + toggleable state + click.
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
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val fraction = remember { Animatable(if (checked) 1f else 0f) }
    var dragging by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    var dragSquash by remember { mutableFloatStateOf(0f) }
    val pressSquash by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed && !reduceMotion) 0.10f else 0f,
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium),
        label = "switch_press_squash",
    )
    // ~300ms settle with a slight overshoot (reference toggle timing).
    val settle = spring<Float>(dampingRatio = 0.72f, stiffness = 420f)

    LaunchedEffect(checked, dragging) {
        if (!dragging) {
            val target = if (checked) 1f else 0f
            if (reduceMotion) fraction.snapTo(target) else fraction.animateTo(target, settle)
        }
    }
    val trackColor = androidx.compose.ui.graphics.lerp(
        Color(0xFF3A3A3C), GlassGreen, fraction.value,
    )
    val squash = (pressSquash + dragSquash).coerceIn(-0.16f, 0.16f)
    Box(
        modifier = modifier
            .size(width = 66.dp, height = 48.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .semantics {
                role = Role.Switch
                toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
                if (!enabled) disabled()
                onClick {
                    if (!enabled) false
                    else {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        currentOnChange(!currentChecked)
                        true
                    }
                }
            }
            .testTag(testTag)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                    },
                    onTap = {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        currentOnChange(!currentChecked)
                    },
                )
            }
            .pointerInput(enabled, rtl) {
                if (!enabled) return@pointerInput
                val travelPx = 18.dp.toPx()
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true; pressed = true },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val signed = if (rtl) -dragAmount else dragAmount
                        dragSquash = if (reduceMotion) 0f
                            else (signed / travelPx * 0.12f).coerceIn(-0.14f, 0.14f)
                        val next = (fraction.value + signed / travelPx).coerceIn(0f, 1f)
                        scope.launch { fraction.snapTo(next) }
                    },
                    onDragEnd = {
                        dragging = false
                        pressed = false
                        dragSquash = 0f
                        val target = fraction.value >= 0.5f
                        if (target != currentChecked) {
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            currentOnChange(target)
                        }
                        // LaunchedEffect springs fraction to the settled side.
                    },
                    onDragCancel = {
                        dragging = false
                        pressed = false
                        dragSquash = 0f
                    },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        // Track 54x30 centred in the 66x48 target.
        Box(
            Modifier
                .align(Alignment.Center)
                .width(54.dp)
                .height(30.dp)
                .clip(Capsule())
                .background(trackColor)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.20f),
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.16f),
                        ),
                    ),
                ),
        )
        // Glass capsule thumb 42x34: protrudes past the track on every side.
        Box(
            modifier = Modifier
                .offset {
                    val x = 3f + fraction.value * 18f
                    IntOffset(x = (if (rtl) 24f - x else x).dp.roundToPx(), y = 0)
                }
                .align(Alignment.CenterStart)
                .size(width = 42.dp, height = 34.dp)
                .graphicsLayer {
                    scaleX = 1f + squash
                    scaleY = 1f - squash * 0.45f
                }
                .shadow(6.dp, Capsule())
                .clip(Capsule())
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.34f),
                            Color.White.copy(alpha = 0.10f),
                            Color.White.copy(alpha = 0.22f),
                        ),
                    ),
                )
                .border(1.dp, Color.White.copy(alpha = 0.55f), Capsule()),
            contentAlignment = Alignment.TopCenter,
        ) {
            // Specular highlight along the top of the glass.
            Box(
                Modifier
                    .padding(top = 4.dp)
                    .width(24.dp)
                    .height(7.dp)
                    .clip(Capsule())
                    .background(Color.White.copy(alpha = 0.35f)),
            )
        }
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
                    if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = stringResource(
                        if (isFavorite) R.string.unfavorite else R.string.favorite,
                    ),
                    tint = if (isFavorite) Color(0xFFFF453A) else Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
            if (resolving) {
                CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 3.dp)
            } else {
                IconButton(onClick = onToggle, modifier = Modifier.testTag("mini_player_toggle")) {
                    Icon(
                        if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
                        tint = Color.White,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            IconButton(onClick = onNext, modifier = Modifier.testTag("mini_player_next")) {
                Icon(
                    Icons.Rounded.SkipNext,
                    contentDescription = stringResource(R.string.next),
                    tint = Color.White, modifier = Modifier.size(28.dp),
                )
            }
        }
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(2.dp)
                .clip(Capsule())
                .background(Color.White.copy(alpha = 0.18f)),
        ) {
            Box(
                Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(2.dp)
                    .background(Color.White.copy(alpha = 0.92f)),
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

/**
 * Original streak flame drawn with Canvas: three-tongued fire (tall centre
 * tongue leaning right, shorter side tongues with concave valleys) in
 * layered red/orange/yellow/pale-core paths over a warm glow, matching the
 * reference streak card. Flicker is one cheap infinite transition pivoting
 * at the flame base; nothing animates when unlit, disabled or reduce-motion.
 */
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
            initialValue = 0.97f, targetValue = 1.04f,
            animationSpec = infiniteRepeatable(tween(1150), RepeatMode.Reverse),
            label = "flameScale",
        )
        value
    } else 1f
    Canvas(
        modifier.size(72.dp)
            .graphicsLayer {
                scaleX = 2f - flicker
                scaleY = flicker
                rotationZ = (flicker - 1f) * 36f
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.96f)
            }
            .testTag("streak_flame"),
    ) {
        val w = size.width
        val h = size.height
        // Unit-space flame, shrunk toward the base centre per layer; lean
        // shifts upper points right so inner tongues nest inside the outer.
        fun flamePath(scaleX: Float, scaleY: Float, lean: Float): Path {
            fun x(v: Float) = w * (0.5f + (v - 0.5f) * scaleX + lean * (1f - v))
            fun y(v: Float) = h * (1f - (1f - v) * scaleY)
            return Path().apply {
                // Centre tongue tip, down its right flank to the valley.
                moveTo(x(0.54f), y(0.02f))
                cubicTo(x(0.60f), y(0.16f), x(0.68f), y(0.28f), x(0.70f), y(0.40f))
                // Right tongue: up to its tip, down the outer right side.
                cubicTo(x(0.75f), y(0.35f), x(0.81f), y(0.33f), x(0.86f), y(0.27f))
                cubicTo(x(0.90f), y(0.44f), x(0.92f), y(0.55f), x(0.88f), y(0.68f))
                // Rounded base.
                cubicTo(x(0.85f), y(0.89f), x(0.70f), y(0.99f), x(0.50f), y(0.99f))
                cubicTo(x(0.30f), y(0.99f), x(0.15f), y(0.89f), x(0.13f), y(0.68f))
                // Left tongue tip, down into the left valley.
                cubicTo(x(0.11f), y(0.53f), x(0.13f), y(0.41f), x(0.18f), y(0.31f))
                cubicTo(x(0.23f), y(0.40f), x(0.28f), y(0.44f), x(0.34f), y(0.46f))
                // Up the centre tongue's left flank back to the tip.
                cubicTo(x(0.38f), y(0.30f), x(0.45f), y(0.13f), x(0.54f), y(0.02f))
                close()
            }
        }
        val dim = if (lit) 1f else 0.5f
        // Warm glow halo + floor glow under the flame.
        drawCircle(
            Brush.radialGradient(
                listOf(EmberOrange.copy(alpha = 0.42f * dim), Color.Transparent),
            ),
            radius = w * 0.54f, center = Offset(w / 2f, h * 0.56f),
        )
        drawOval(
            Brush.radialGradient(
                listOf(EmberRed.copy(alpha = 0.35f * dim), Color.Transparent),
            ),
            topLeft = Offset(w * 0.14f, h * 0.86f),
            size = Size(w * 0.72f, h * 0.16f),
        )
        // Outer fire: red tips/base, orange body.
        drawPath(
            flamePath(1f, 1f, 0f),
            Brush.verticalGradient(
                listOf(
                    Color(0xFFFF3D00).copy(alpha = dim),
                    EmberOrange.copy(alpha = dim),
                    Color(0xFFE64A00).copy(alpha = dim),
                ),
            ),
        )
        drawPath(
            flamePath(1f, 1f, 0f),
            Color(0xFFD84315).copy(alpha = 0.55f * dim),
            style = DrawStroke(width = 1.4.dp.toPx(), join = StrokeJoin.Round),
        )
        // Mid fire: orange into amber/yellow.
        drawPath(
            flamePath(0.72f, 0.80f, 0.012f),
            Brush.verticalGradient(
                listOf(
                    EmberOrange.copy(alpha = dim),
                    EmberAmber.copy(alpha = dim),
                    EmberYellow.copy(alpha = dim),
                ),
            ),
        )
        // Inner fire + pale core, counter-scaled against the flicker.
        val coreScale = 0.46f + (flicker - 1f) * 0.6f
        drawPath(
            flamePath(coreScale, 0.56f, 0.02f),
            Brush.verticalGradient(
                listOf(
                    EmberYellow.copy(alpha = dim),
                    Color(0xFFFFECB3).copy(alpha = dim),
                ),
            ),
        )
        drawPath(
            flamePath(0.26f, 0.34f, 0.02f),
            Brush.verticalGradient(
                listOf(
                    Color(0xFFFFF8E1).copy(alpha = 0.95f * dim),
                    Color.White.copy(alpha = 0.92f * dim),
                ),
            ),
        )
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
