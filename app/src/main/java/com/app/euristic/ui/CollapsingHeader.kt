package com.app.euristic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Scroll-collapse fraction (0 = big title fully shown, 1 = collapsed)
 * for the three main tabs, matching reference video 10: the big screen
 * title shrinks away under the anchored top bar while a small centred
 * title fades in, the search pill rises with the content, and the
 * anchored actions (+ / Acak / Bantuan+Pengaturan) never move.
 *
 * The fraction is only ever read inside graphicsLayer lambdas (draw
 * phase), so scrolling recomposes nothing; the scrim gradient is the
 * cheap stand-in for blur at the top edge (the bottom chrome already
 * carries the real backdrop blur, and these screens live inside the
 * recorded backdrop layer, where a second backdrop would re-record).
 */
@Composable
internal fun rememberCollapseFraction(state: LazyListState): State<Float> {
    val distancePx = with(LocalDensity.current) { 72.dp.toPx() }
    return remember(state, distancePx) {
        derivedStateOf {
            when {
                state.firstVisibleItemIndex > 0 -> 1f
                else -> (state.firstVisibleItemScrollOffset / distancePx)
                    .coerceIn(0f, 1f)
            }
        }
    }
}

/** Big in-list title motion: fade + slight shrink toward its start. */
internal fun Modifier.collapsingBigTitle(fraction: State<Float>): Modifier =
    graphicsLayer {
        val f = fraction.value
        alpha = 1f - f
        val scale = 1f - 0.14f * f
        scaleX = scale
        scaleY = scale
        transformOrigin = TransformOrigin(0f, 0.5f)
        translationY = -10.dp.toPx() * f
    }

/**
 * Anchored top bar over a tab's scrolling list: gradient scrim that
 * fades in with [fraction] (content slides under it), small centred
 * title, and always-visible [leading]/[trailing] actions. The scrim
 * and title carry no pointer input, so scroll gestures starting under
 * the bar still reach the list.
 */
@Composable
internal fun CollapsingTopBar(
    fraction: State<Float>,
    smallTitle: String,
    testTag: String,
    leading: @Composable () -> Unit = {},
    trailing: @Composable () -> Unit = {},
) {
    val background = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxWidth().height(88.dp)) {
        // Opaque bar zone (56dp) + short fade below. The old single
        // gradient (0.82 alpha at the title row) let white taste
        // tiles show through the small title in landscape -- header
        // read as stacked Akrab/Campur/Baru + Beranda pill
        // (verdict 2026-12-29 23:22).
        Box(
            Modifier.fillMaxWidth().height(56.dp)
                .graphicsLayer { alpha = fraction.value }
                .background(background),
        )
        Box(
            Modifier.fillMaxWidth().height(88.dp)
                .graphicsLayer { alpha = fraction.value }
                .background(
                    Brush.verticalGradient(
                        0f to background.copy(alpha = 0f),
                        0.64f to background.copy(alpha = 0.92f),
                        1f to background.copy(alpha = 0f),
                    ),
                ),
        )
        Row(
            Modifier.fillMaxWidth().height(56.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                leading()
            }
            Text(
                smallTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1.4f)
                    .graphicsLayer {
                        val f = fraction.value
                        alpha = f
                        translationY = (1f - f) * 10.dp.toPx()
                        val scale = 0.92f + 0.08f * f
                        scaleX = scale
                        scaleY = scale
                    }
                    .testTag(testTag),
            )
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                trailing()
            }
        }
    }
}
