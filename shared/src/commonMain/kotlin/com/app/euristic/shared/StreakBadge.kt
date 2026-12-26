package com.app.euristic.shared

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Original flame badge for the listening streak, drawn with Compose
 * Multiplatform Canvas (no Material3, no icon font). Flame size/heat grows
 * with [level]; [active] false renders a dim ember.
 */
@Composable
fun StreakFlame(
    level: StreakLevel,
    active: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
) {
    val outer = when {
        !active -> Color(0xFF9E9E9E)
        level == StreakLevel.API_UNGGUN -> Color(0xFFD84315)
        level == StreakLevel.API_BESAR -> Color(0xFFF4511E)
        level == StreakLevel.API_SEDANG -> Color(0xFFFB8C00)
        else -> Color(0xFFFFA726)
    }
    val inner = if (active) Color(0xFFFFECB3) else Color(0xFFE0E0E0)
    val scale = 0.72f + 0.07f * level.ordinal
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val baseY = h * 0.94f
        val tipY = h * (1f - scale)
        val halfW = w * 0.34f * scale
        val flame = Path().apply {
            moveTo(cx, tipY)
            cubicTo(cx + halfW * 0.9f, h * 0.42f, cx + halfW, h * 0.62f, cx + halfW * 0.72f, baseY)
            quadraticTo(cx, h * 1.02f, cx - halfW * 0.72f, baseY)
            cubicTo(cx - halfW, h * 0.62f, cx - halfW * 0.55f, h * 0.40f, cx, tipY)
            close()
        }
        drawPath(flame, outer)
        drawCircle(
            color = inner,
            radius = w * 0.13f * scale,
            center = Offset(cx, h * 0.78f),
        )
    }
}
