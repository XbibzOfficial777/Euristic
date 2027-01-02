package com.app.euristic.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.rememberSliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.app.euristic.R
import com.app.euristic.data.Song
import com.app.euristic.util.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/** Shared chrome for feature screens: back header + scrollable content. */
@Composable
internal fun FeatureScaffold(
    title: String,
    testTag: String,
    onBack: () -> Unit,
    // Clearance for the floating mini-player + navbar RootScreen draws
    // above every feature screen (176dp with a song, 104dp without).
    // Default assumes the taller chrome so no caller can hide its last
    // row under the search circle again (verdict 18:46).
    bottomPadding: PaddingValues = PaddingValues(bottom = 176.dp),
    content: @Composable ColumnScopeContent.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            // Transparent: the nav page behind already paints the
            // background with the seasonal decoration over it
            // (z-order background -> seasonal -> content). Painting
            // the background again here hid the decoration on every
            // feature screen; cards cover it, empty areas show it.
            .statusBarsPadding()
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.pressStretch().testTag(testTag + "_back")) {
                Icon(
                    CupertinoBackIcon,
                    contentDescription = stringResource(R.string.back),
                )
            }
            Text(
                title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ColumnScopeContent().content()
            Spacer(Modifier.height(bottomPadding.calculateBottomPadding() + 24.dp))
        }
    }
}

/** Marker receiver so FeatureScaffold content reads like a Column scope. */
internal class ColumnScopeContent

@Composable
internal fun SectionCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { content() }
    }
}

@Composable
internal fun ToggleRow(
    title: String,
    body: String = "",
    checked: Boolean,
    testTag: String,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (body.isNotBlank()) {
                Text(
                    body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        TonalSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            testTag = testTag,
        )
    }
}

@Composable
internal fun ChoiceChips(
    options: List<Pair<String, String>>,
    selected: String,
    testTagPrefix: String,
    onSelect: (String) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (value, label) ->
            FilterChip(
                selected = selected == value,
                onClick = { onSelect(value) },
                label = { Text(label, maxLines = 1, softWrap = false) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.onSurface,
                    selectedLabelColor = MaterialTheme.colorScheme.surface,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                modifier = Modifier.pressStretch().testTag(testTagPrefix + "_" + value),
            )
        }
    }
}


/** Material3 1.5 SliderState wrapper keeping a hoisted value API. */
@Composable
internal fun EuristicSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: () -> Unit = {},
    colors: SliderColors? = null,
) {
    val state = rememberSliderState(value = value, steps = steps, trackRange = valueRange)
    LaunchedEffect(value) {
        if (kotlin.math.abs(state.value - value) > 0.0001f) state.value = value
    }
    val sliderColors = colors ?: SliderDefaults.colors()
    // Verdict HP 2026-12-28: timeline effect kurang bagus — thin elegant
    // track, glass capsule thumb that springs bigger while scrubbing
    // (like the poster sheet "Mulai dari" slider), no heavy capsule wrap.
    val interaction = remember { MutableInteractionSource() }
    val dragged by interaction.collectIsDraggedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val scrubbing = dragged || pressed
    val thumbW by animateDpAsState(if (scrubbing) 30.dp else 13.dp, spring(0.7f, 420f), label = "thumbW")
    val thumbH by animateDpAsState(if (scrubbing) 18.dp else 13.dp, spring(0.7f, 420f), label = "thumbH")
    val trackH by animateDpAsState(if (scrubbing) 5.dp else 3.dp, spring(0.8f, 420f), label = "trackH")
    Slider(
        state = state,
        interactionSource = interaction,
        onValueChange = { state.value = it; onValueChange(it) },
        modifier = modifier,
        onValueChangeFinished = onValueChangeFinished,
        colors = sliderColors,
        // Reference seek bar: thin line + small round thumb, not the
        // thick M3 track with a vertical pill thumb. The thumb carries
        // a dark ring so a white thumb/track stays visible on bright
        // artwork (screenshot verdict: seekbar not visible).
        thumb = {
            Box(
                Modifier.width(thumbW).height(thumbH).clip(RoundedCornerShape(50))
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            listOf(Color.White, Color.White.copy(alpha = 0.82f)),
                        ),
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.9f), RoundedCornerShape(50)),
            )
        },
        track = { sliderState ->
            val fraction = if (valueRange.endInclusive > valueRange.start) {
                (sliderState.value - valueRange.start) /
                    (valueRange.endInclusive - valueRange.start)
            } else {
                0f
            }
            Box(
                Modifier.fillMaxWidth().height(trackH).clip(RoundedCornerShape(50))
                    .background(sliderColors.inactiveTrackColor),
            ) {
                Box(
                    Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(trackH)
                        .clip(RoundedCornerShape(50))
                        .background(sliderColors.activeTrackColor),
                )
            }
        },
    )
}

@Composable
internal fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    testTag: String,
    steps: Int = 0,
    // Neutral white/gray track instead of the dynamic-seed primary
    // (EQ sliders turned saturated yellow with warm artwork).
    neutral: Boolean = false,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Text(
                valueText, style = MaterialTheme.typography.bodyMedium,
                color = if (neutral) scheme.onSurfaceVariant else scheme.primary,
            )
        }
        EuristicSlider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            onValueChangeFinished = onValueChangeFinished,
            modifier = Modifier.testTag(testTag),
            colors = if (neutral) {
                SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = scheme.onSurface,
                    inactiveTrackColor = scheme.onSurface.copy(alpha = 0.22f),
                )
            } else {
                null
            },
        )
    }
}

@Composable
internal fun PrimaryAction(text: String, testTag: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.pressStretch(enabled = enabled).fillMaxWidth().testTag(testTag)) {
        Text(text)
    }
}

/**
 * Neutral glass action: translucent surface + hairline border, never the
 * dynamic-seed primary fill (font picker buttons turned saturated
 * yellow with warm artwork). Selected state inverts to onSurface.
 */
@Composable
internal fun NeutralTonalAction(
    text: String,
    testTag: String,
    enabled: Boolean = true,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) {
                scheme.onSurface
            } else {
                scheme.surfaceContainerHigh
            },
            contentColor = if (selected) scheme.surface else scheme.onSurface,
            disabledContainerColor = scheme.surfaceContainerHigh.copy(alpha = 0.5f),
            disabledContentColor = scheme.onSurfaceVariant,
        ),
        border = androidx.compose.foundation.BorderStroke(
            1.dp, scheme.outlineVariant,
        ),
        modifier = Modifier.pressStretch(enabled = enabled).fillMaxWidth().testTag(testTag),
    ) {
        Text(text)
    }
}

@Composable
internal fun SecondaryAction(text: String, testTag: String, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = Modifier.pressStretch(enabled = enabled).fillMaxWidth().testTag(testTag)) {
        Text(text)
    }
}

@Composable
internal fun BodyText(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
}

/**
 * Artwork bitmap decoded at [maxDimensionPx] (power-of-two sample), never
 * full-res: callers need a color seed (256), ambient/share preview (512)
 * or an export source (1024) -- a full 1200px+ cover bitmap is ~6MB held
 * in RAM per surface. Sample size is pure + unit-testable.
 */
internal fun artworkSampleSize(width: Int, height: Int, maxDimensionPx: Int): Int {
    var sample = 1
    while (width / (sample * 2) >= maxDimensionPx && height / (sample * 2) >= maxDimensionPx) {
        sample *= 2
    }
    return sample
}

@Composable
internal fun rememberArtworkBitmap(
    song: Song?,
    imageCacheLimitMb: Int = 256,
    maxDimensionPx: Int = 512,
): Bitmap? {
    val context = LocalContext.current
    var bitmap by remember(song?.id, song?.artworkUrl, maxDimensionPx) {
        mutableStateOf<Bitmap?>(null)
    }
    LaunchedEffect(song?.id, song?.artworkUrl, maxDimensionPx) {
        val url = com.app.euristic.data.RendererParser.resizeArtwork(song?.artworkUrl.orEmpty(), maxDimensionPx)
        bitmap = if (url.isBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    Http.cachedClient(context, imageCacheLimitMb)
                        .newCall(Request.Builder().url(url).build()).execute().use { response ->
                            val bytes = response.body?.bytes() ?: return@use null
                            val bounds = BitmapFactory.Options().apply {
                                inJustDecodeBounds = true
                            }
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                            val options = BitmapFactory.Options().apply {
                                inSampleSize = artworkSampleSize(
                                    bounds.outWidth, bounds.outHeight, maxDimensionPx,
                                )
                            }
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                        }
                }.getOrNull()
            }
        }
    }
    return bitmap
}

@Composable
internal fun TonalPill(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}
