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
        !active || level == StreakLevel.COLD -> Color(0xFF7A8288)
        level == StreakLevel.PRISM_LEGEND -> Color(0xFFFF2970)
        level == StreakLevel.MYTHIC_VIBE -> Color(0xFFA855F7)
        level == StreakLevel.BLUE_HEAT -> Color(0xFF006BFF)
        level == StreakLevel.FRESH_BEAT -> Color(0xFF00B84D)
        level == StreakLevel.WARM_VIBE -> Color(0xFFF59E0B)
        else -> Color(0xFFFF3B0A)
    }
    val inner = if (active && level != StreakLevel.COLD) Color(0xFFFFECB3) else Color(0xFFE0E0E0)
    val scale = 0.66f + 0.05f * level.ordinal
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
