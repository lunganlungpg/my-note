package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalIsDark

/** How things move: quick to start and soft to stop. Turning animations off in Android's settings stops them here too. */
object Motion {
    /** Panels, pages and anything large. Never goes past its goal. */
    fun <T> soft(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 460f)

    /** Small things under the finger. They spring back a little. */
    fun <T> lively(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.62f, stiffness = 560f)
}

/** Gives way a little while it is held down. */
fun Modifier.pressable(source: InteractionSource, to: Float = 0.94f): Modifier = composed {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) to else 1f, Motion.lively(), label = "pressed")
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Underlines something with the pen while it is [active]. This is how the app marks what is chosen. */
fun Modifier.penUnderline(active: Boolean): Modifier = if (com.example.Probe.without("under")) this else composed {
    val color = MaterialTheme.colorScheme.primary
    val drawn = animateFloatAsState(if (active) 1f else 0f, tween(if (active) 280 else 110, easing = FastOutSlowInEasing), label = "underline")
    drawWithCache {
        val thick = 2.3.dp.toPx()
        val sway = 0.9.dp.toPx()
        val w = size.width
        val y = size.height - thick
        val path = Path().apply {
            moveTo(0f, y)
            cubicTo(w * 0.18f, y - sway * 1.5f, w * 0.36f, y + sway * 0.7f, w * 0.55f, y - sway * 0.5f)
            cubicTo(w * 0.72f, y - sway * 1.6f, w * 0.88f, y - sway * 1.2f, w, y - sway * 0.2f)
        }
        onDrawBehind {
            val share = drawn.value
            if (share > 0f) {
                clipRect(left = -thick, right = -thick + (w + 2 * thick) * share, top = 0f, bottom = size.height + thick) {
                    drawPath(path, color, style = Stroke(thick, cap = StrokeCap.Round))
                }
            }
        }
    }
}

/** A soft shadow, the way a sheet lies on a table. On dark paper it only separates layers. */
fun Modifier.softShadow(shape: Shape, lift: Dp = 9.dp): Modifier = if (com.example.Probe.without("shadow")) this else composed {
    val shade = if (LocalIsDark.current) Color.Black else Color(0xFF2A3142)
    shadow(lift, shape, clip = false, ambientColor = shade.copy(alpha = 0.7f), spotColor = shade.copy(alpha = 0.8f))
}
