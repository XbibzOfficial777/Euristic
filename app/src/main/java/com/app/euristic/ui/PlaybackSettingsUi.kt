package com.app.euristic.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.kyant.shapes.RoundedRectangle
import kotlin.math.roundToInt

/** One choice in a [GlassDropdownRow] / sheet. */
data class GlassOption<T>(
    val value: T,
    val label: String,
    val body: String = "",
)

/** Grouped card with a section title above it (reference layout). */
@Composable
fun PlaybackGroup(title: String, testTag: String, content: @Composable () -> Unit) {
    Column {
        SettingsSectionTitle(title, testTag)
        Column(
            Modifier.fillMaxWidth().clip(RoundedRectangle(20.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer),
        ) { content() }
    }
}

/** Plain value row inside a [PlaybackGroup] (chevron = opens something). */
@Composable
fun PlaybackValueRow(
    icon: ImageVector,
    title: String,
    value: String,
    testTag: String,
    body: String = "",
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .graphicsLayer { alpha = if (enabled) 1f else 0.55f }
            .glassTap { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SquircleIcon(icon)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (body.isNotBlank()) {
                Text(
                    body, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (value.isNotBlank()) {
            Text(
                value, style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(4.dp))
        }
        Icon(
            CupertinoChevronRightIcon, contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** Switch row inside a [PlaybackGroup]; the one global glass toggle. */
@Composable
fun PlaybackSwitchRow(
    icon: ImageVector,
    title: String,
    body: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SquircleIcon(icon)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (body.isNotBlank()) {
                Text(
                    body, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        LiquidGlassSwitch(checked, onCheckedChange, testTag = testTag)
    }
}

private val MenuItemHeight = 60.dp
private val MenuWidth = 308.dp

/**
 * Floating glass dropdown from a settings row (reference video
 * 2026-12-28): press the row and the glass menu springs out below it;
 * sliding the finger moves the highlight (check marks the current
 * choice), releasing on an item selects it. A plain tap leaves the
 * menu open for tap-to-select; tapping outside dismisses. TalkBack:
 * the row is a button that opens the menu, items are clickable.
 */
@Composable
fun <T> GlassDropdownRow(
    icon: ImageVector,
    title: String,
    options: List<GlassOption<T>>,
    selected: T,
    testTag: String,
    body: String = "",
    autoOpen: Boolean = false,
    onSelect: (T) -> Unit,
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val windowHeightPx =
        androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toFloat()
    var open by remember { mutableStateOf(autoOpen) }
    var highlighted by remember { mutableIntStateOf(-1) }
    var rowTopInWindow by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var rowHeightPx by remember { mutableIntStateOf(0) }
    val selectedIndex = options.indexOfFirst { it.value == selected }.coerceAtLeast(0)
    val selectedLabel = options.getOrNull(selectedIndex)?.label.orEmpty()
    LaunchedEffect(autoOpen) { if (autoOpen) open = true }

    Box {
        Row(
            Modifier.fillMaxWidth()
                .onGloballyPositioned { coords ->
                    rowTopInWindow = coords.positionInWindow().y
                    rowHeightPx = coords.size.height
                }
                .semantics {
                    role = Role.Button
                    contentDescription = "$title: $selectedLabel"
                    onClick {
                        highlighted = selectedIndex
                        open = true
                        true
                    }
                }
                .pointerInput(options, selectedIndex) {
                    val itemPx = with(density) { MenuItemHeight.toPx() }
                    val menuTopPx = rowHeightPx.toFloat()
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Main,
                        )
                        highlighted = selectedIndex
                        open = true
                        var dragged = false
                        var upPosition = down.position
                        // Track the finger: highlight follows it once it
                        // reaches the menu below the row.
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: break
                            upPosition = change.position
                            if ((change.position - down.position).getDistance() > 12f) {
                                dragged = true
                            }
                            // Scrolling away upward cancels the menu;
                            // dragging into the menu consumes the
                            // gesture so the list stops scrolling.
                            if (change.position.y < down.position.y - 48f) {
                                open = false
                                break
                            }
                            if (change.position.y >= menuTopPx) {
                                change.consume()
                                val index = ((change.position.y - menuTopPx) / itemPx)
                                    .toInt().coerceIn(0, options.lastIndex)
                                if (index != highlighted) {
                                    highlighted = index
                                    haptics.performHapticFeedback(
                                        HapticFeedbackType.SegmentTick,
                                    )
                                }
                            }
                            if (!change.pressed) break
                        }
                        if (dragged && upPosition.y >= menuTopPx) {
                            // Press-slide-release chooses.
                            options.getOrNull(highlighted)?.let { onSelect(it.value) }
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            open = false
                        }
                        // Plain tap: menu stays open for tap selection.
                    }
                }
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag(testTag),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SquircleIcon(icon)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (body.isNotBlank()) {
                    Text(
                        body, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                selectedLabel, style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Icon(
                Icons.Rounded.KeyboardArrowDown, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }

        if (open) {
            Popup(
                alignment = Alignment.TopStart,
                offset = IntOffset(0, 0),
                onDismissRequest = { open = false },
                properties = PopupProperties(
                    focusable = false,
                    usePlatformDefaultWidth = false,
                ),
            ) {
                Box(Modifier.fillMaxSize()) {
                    // Scrim: tap outside dismisses (tap-open mode).
                    Box(
                        Modifier.fillMaxSize()
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    awaitFirstDown()
                                    waitForUpOrCancellation()
                                    open = false
                                }
                            }
                            .testTag("${testTag}_scrim"),
                    )
                    var shown by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) { shown = true }
                    AnimatedVisibility(
                        visible = shown,
                        enter = fadeIn() + scaleIn(
                            initialScale = 0.9f,
                            transformOrigin = TransformOrigin(0.85f, 0f),
                            animationSpec = spring(
                                Spring.DampingRatioMediumBouncy,
                                Spring.StiffnessMedium,
                            ),
                        ),
                        exit = fadeOut() + scaleOut(targetScale = 0.94f),
                        modifier = Modifier.align(Alignment.TopEnd)
                            .offset {
                                // Clamp inside the window: a row near the
                                // bottom (or a fixture scroll landing) must
                                // not push the menu off-screen.
                                val menuHeightPx = with(density) {
                                    (MenuItemHeight * options.size + 12.dp).toPx()
                                }
                                val maxY = (windowHeightPx - menuHeightPx -
                                    with(density) { 16.dp.toPx() })
                                    .coerceAtLeast(with(density) { 16.dp.toPx() })
                                IntOffset(
                                    x = with(density) { (-8).dp.roundToPx() },
                                    y = (rowTopInWindow + rowHeightPx)
                                        .coerceIn(0f, maxY).roundToInt(),
                                )
                            },
                    ) {
                        Column(
                            Modifier.width(MenuWidth)
                                .shadow(18.dp, RoundedRectangle(24.dp))
                                .clip(RoundedRectangle(24.dp))
                                .background(
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                        .copy(alpha = 0.94f),
                                )
                                .border(
                                    1.dp, Color.White.copy(alpha = 0.14f),
                                    RoundedRectangle(24.dp),
                                )
                                .padding(vertical = 6.dp)
                                // Popup is a separate window: the root
                                // testTagsAsResourceId never reaches it
                                // (same lesson as the bottom sheets), so
                                // KVM dumps saw no *_menu resource-id.
                                .semantics { testTagsAsResourceId = true }
                                .testTag("${testTag}_menu"),
                        ) {
                            options.forEachIndexed { index, option ->
                                val isSelected = index == selectedIndex
                                val isHighlighted = index == highlighted
                                val highlightAlpha by animateFloatAsState(
                                    if (isHighlighted) 1f else 0f,
                                    spring(
                                        Spring.DampingRatioNoBouncy,
                                        Spring.StiffnessHigh,
                                    ),
                                    label = "dropdownHighlight",
                                )
                                Row(
                                    Modifier.fillMaxWidth()
                                        .height(MenuItemHeight)
                                        .padding(horizontal = 6.dp)
                                        .clip(RoundedRectangle(16.dp))
                                        .background(
                                            Color.White.copy(
                                                alpha = 0.10f * highlightAlpha,
                                            ),
                                        )
                                        .glassTap {
                                            onSelect(option.value)
                                            open = false
                                        }
                                        .padding(horizontal = 12.dp)
                                        .testTag("${testTag}_option_${option.value}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier.width(28.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (isSelected) {
                                            Icon(
                                                Icons.Rounded.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            option.label,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = if (isSelected) {
                                                FontWeight.Bold
                                            } else {
                                                FontWeight.Normal
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (option.body.isNotBlank()) {
                                            Text(
                                                option.body,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme
                                                    .onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Signal-bars glyph for the quality preset tiles (reference card). */
@Composable
fun QualityBars(level: Int, active: Boolean, modifier: Modifier = Modifier) {
    val color = if (active) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Canvas(modifier.size(width = 44.dp, height = 30.dp)) {
        val bars = 4
        val barWidth = size.width / (bars * 2 - 1)
        for (i in 0 until bars) {
            val fraction = 0.3f + 0.7f * (i + 1) / bars
            val barHeight = size.height * fraction
            drawRoundRect(
                color = if (i < level) color else color.copy(alpha = 0.35f),
                topLeft = Offset(i * barWidth * 2, size.height - barHeight),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2, barWidth / 2),
            )
        }
    }
}

/**
 * Bottom sheet choice (e.g. "Di antara lagu"): big title, check on the
 * current choice, label + description rows, glass surface.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> GlassChoiceSheet(
    title: String,
    options: List<GlassOption<T>>,
    selected: T,
    testTag: String,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit,
    footer: @Composable () -> Unit = {},
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // skipPartiallyExpanded equivalent in the new API.
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        containerColor = glassSheetContainerColor(),
        shape = GlassSheetShape,
        modifier = Modifier.testTag(testTag),
    ) {
        GlassWindowEffect(dimAmount = 0f)
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .testTag("${testTag}_content"),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            options.forEach { option ->
                val isSelected = option.value == selected
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedRectangle(16.dp))
                        .glassTap {
                            onSelect(option.value)
                            onDismiss()
                        }
                        .padding(horizontal = 8.dp, vertical = 12.dp)
                        .testTag("${testTag}_option_${option.value}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) {
                        if (isSelected) {
                            Icon(
                                Icons.Rounded.Check, contentDescription = null,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            option.label,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = if (isSelected) {
                                FontWeight.Bold
                            } else {
                                FontWeight.Normal
                            },
                        )
                        if (option.body.isNotBlank()) {
                            Text(
                                option.body,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            footer()
        }
    }
}
