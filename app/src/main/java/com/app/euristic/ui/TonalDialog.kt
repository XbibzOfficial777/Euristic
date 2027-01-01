package com.app.euristic.ui

import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.kyant.shapes.Capsule

/**
 * Solid tonal dialogs (Nocturnal Vinyl): 34dp radius, opaque
 * surfaceContainer, 1dp hairline, centred bold title, pill
 * buttons. Dim only -- no blur-behind, no backdrop sampling.
 * One motion: a spring on graphicsLayer (scale + alpha); the
 * platform window animation is switched OFF.
 */

val TonalDialogShape = RoundedCornerShape(34.dp)
val TonalSheetShape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)
val TonalMenuShape = RoundedCornerShape(20.dp)

/** Hairline rim for tonal dropdown menus. */
@Composable
fun tonalMenuBorder(): androidx.compose.foundation.BorderStroke {
    val dark = MaterialTheme.colorScheme.surface.luminanceIsDark()
    return androidx.compose.foundation.BorderStroke(
        0.8.dp,
        if (dark) Color.White.copy(alpha = 0.18f)
        else Color.White.copy(alpha = 0.6f),
    )
}


/**
 * Applies dim to the enclosing dialog/sheet window
 * and kills the platform window animation (the Compose spring in
 * [TonalAlertDialog] / the sheet's own slide is the one motion).
 * Call as the first thing inside a Dialog or ModalBottomSheet
 * content. No-op outside a dialog window.
 */
@Composable
fun TonalWindowEffect(dimAmount: Float = 0.36f) {
    // Solid tonal dialogs: dim only, NO window blur-behind (2027-01-01).
    val view = LocalView.current
    SideEffect {
        var parent = view.parent
        while (parent != null && parent !is DialogWindowProvider) {
            parent = (parent as? android.view.View)?.parent
        }
        val window = (parent as? DialogWindowProvider)?.window
            ?: return@SideEffect
        val attrs = window.attributes
        attrs.windowAnimations = 0
        attrs.dimAmount = dimAmount
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.attributes = attrs
    }
}

/** Solid tonal surface for a dialog container. */
@Composable
fun Modifier.tonalDialogSurface(shape: RoundedCornerShape = TonalDialogShape): Modifier =
    this
        .clip(shape)
        .background(MaterialTheme.colorScheme.surfaceContainer, shape)
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)

/** Container colour for ModalBottomSheet so the sheet matches the
 *  dialog glass (alpha follows blur availability, like above). */
@Composable
fun tonalSheetContainerColor(): Color =
    MaterialTheme.colorScheme.surfaceContainer

/**
 * Drop-in replacement for Material3 AlertDialog, tonal look: centred title/body, pill buttons (side by side, or
 * one full-width pill like the reference "Batal"). Button slots
 * keep their own click/enabled/testTag; give them
 * `Modifier.fillMaxWidth().heightIn(min = 52.dp)` so the whole
 * pill is the tap target. No pressStretch here -- one feedback
 * (the clipped ripple) is enough inside a dialog.
 */
@Composable
fun TonalAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    // Accepted for drop-in compatibility with the old call sites;
    // the glass tint is theme/blur driven, not caller driven.
    @Suppress("UNUSED_PARAMETER") containerColor: Color = Color.Unspecified,
) {
    val reduceMotion = LocalReduceMotion.current
    val enter = remember { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!reduceMotion) {
            enter.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 420f))
        }
    }
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        TonalWindowEffect()
        val dark = MaterialTheme.colorScheme.surface.luminanceIsDark()
        Column(
            modifier
                .padding(horizontal = 28.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .graphicsLayer {
                    // Layer phase only: spring frames never recompose.
                    val p = enter.value
                    alpha = p.coerceIn(0f, 1f)
                    val scale = 0.92f + 0.08f * p
                    scaleX = scale
                    scaleY = scale
                }
                .tonalDialogSurface()
                .padding(horizontal = 22.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (title != null) {
                CompositionLocalProvider(
                    LocalContentColor provides MaterialTheme.colorScheme.onSurface,
                ) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        androidx.compose.material3.ProvideTextStyle(
                            MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                            ),
                        ) { title() }
                    }
                }
            }
            if (text != null) {
                CompositionLocalProvider(
                    LocalContentColor provides
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                ) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        androidx.compose.material3.ProvideTextStyle(
                            MaterialTheme.typography.bodyMedium.copy(
                                textAlign = TextAlign.Center,
                            ),
                        ) { text() }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (dismissButton != null) {
                    TonalDialogPill(dark, Modifier.weight(1f)) { dismissButton() }
                }
                TonalDialogPill(dark, Modifier.weight(1f)) { confirmButton() }
            }
        }
    }
}

@Composable
private fun TonalDialogPill(
    dark: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .heightIn(min = 52.dp)
            .clip(Capsule())
            .background(
                if (dark) Color.White.copy(alpha = 0.14f)
                else Color.Black.copy(alpha = 0.06f),
            )
            .border(
                0.7.dp,
                if (dark) Color.White.copy(alpha = 0.16f)
                else Color.White.copy(alpha = 0.55f),
                Capsule(),
            ),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides MaterialTheme.colorScheme.onSurface,
        ) {
            androidx.compose.material3.ProvideTextStyle(
                TextStyle(
                    fontSize = MaterialTheme.typography.titleMedium.fontSize,
                    fontWeight = FontWeight.SemiBold,
                ),
            ) { content() }
        }
    }
}
