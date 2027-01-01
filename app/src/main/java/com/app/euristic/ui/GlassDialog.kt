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
 * iOS 26 liquid-glass dialogs (Auvalys reference screenshot
 * 2026-12-31: "Mengunduh pembaruan" -- big 34dp radius, dark
 * translucent glass with the page blurred behind it, hairline
 * specular rim, centred bold title, full-width pill button).
 *
 * A dialog/sheet is its own window, so the Kyant backdrop of the
 * main window cannot be sampled from inside it. The cheap correct
 * blur is the platform window blur-behind (API 31+): ONE compositor
 * pass over the static window behind, no Compose layer re-record,
 * no AGSL shader in the app process. Radius is tiered
 * ([DeviceTierPolicy.dialogBlurDp]); LOW / API < 31 / cross-window
 * blur disabled by the user all fall back to a near-opaque tint, so
 * text never double-exposes over a sharp page.
 *
 * Animation budget, deliberately single: the platform window
 * animation is switched OFF and the only motion is one spring on a
 * graphicsLayer (scale + alpha, layer phase, no recomposition).
 * The old stack ran window fade/scale + Material surface + a
 * liquidStretch pointer tracker on every button at once.
 */

val GlassDialogShape = RoundedCornerShape(34.dp)
val GlassSheetShape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)
val GlassMenuShape = RoundedCornerShape(20.dp)

/** Hairline rim for glass dropdown menus (draw-only, no blur:
 *  menus are small and short-lived, a blur pass would cost more
 *  than the menu). */
@Composable
fun glassMenuBorder(): androidx.compose.foundation.BorderStroke {
    val dark = MaterialTheme.colorScheme.surface.luminanceIsDark()
    return androidx.compose.foundation.BorderStroke(
        0.8.dp,
        if (dark) Color.White.copy(alpha = 0.18f)
        else Color.White.copy(alpha = 0.6f),
    )
}


/**
 * Applies blur-behind + dim to the enclosing dialog/sheet window
 * and kills the platform window animation (the Compose spring in
 * [GlassAlertDialog] / the sheet's own slide is the one motion).
 * Call as the first thing inside a Dialog or ModalBottomSheet
 * content. No-op outside a dialog window.
 */
@Composable
fun GlassWindowEffect(dimAmount: Float = 0.36f) {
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

/**
 * Glass surface for a dialog container: translucent tint (alpha
 * follows whether blur-behind is really running), specular top
 * light, hairline rim. Draw-only -- no backdrop pass, no shader.
 */
@Composable
fun Modifier.glassDialogSurface(shape: RoundedCornerShape = GlassDialogShape): Modifier =
    this
        .clip(shape)
        .background(MaterialTheme.colorScheme.surfaceContainer, shape)
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)

/** Container colour for ModalBottomSheet so the sheet matches the
 *  dialog glass (alpha follows blur availability, like above). */
@Composable
fun glassSheetContainerColor(): Color =
    MaterialTheme.colorScheme.surfaceContainer

/**
 * Drop-in replacement for Material3 AlertDialog with the iOS 26
 * glass look: centred title/body, pill buttons (side by side, or
 * one full-width pill like the reference "Batal"). Button slots
 * keep their own click/enabled/testTag; give them
 * `Modifier.fillMaxWidth().heightIn(min = 52.dp)` so the whole
 * pill is the tap target. No liquidStretch here -- one feedback
 * (the clipped ripple) is enough inside a dialog.
 */
@Composable
fun GlassAlertDialog(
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
        GlassWindowEffect()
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
                .glassDialogSurface()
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
                    GlassDialogPill(dark, Modifier.weight(1f)) { dismissButton() }
                }
                GlassDialogPill(dark, Modifier.weight(1f)) { confirmButton() }
            }
        }
    }
}

@Composable
private fun GlassDialogPill(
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
