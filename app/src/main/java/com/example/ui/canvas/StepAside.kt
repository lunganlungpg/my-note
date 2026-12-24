package com.example.ui.canvas

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Gets toolbars out of the way of the pen. Only the one the pen comes close to disappears, so undo and the
 * other tools stay where they are, and the space underneath can be written on.
 */
@Stable
class StepAside(private val scope: CoroutineScope, private val reachPx: Float) {
    var enabled = true

    private val places = HashMap<String, Rect>()
    private val away = mutableStateMapOf<String, Boolean>()
    private var returning: Job? = null

    fun isAway(key: String): Boolean = away[key] == true

    fun placed(key: String, bounds: Rect) {
        places[key] = bounds
    }

    fun onPenAt(x: Float, y: Float) {
        returning?.cancel()
        if (!enabled) return
        val at = Offset(x, y)
        for ((key, bounds) in places) {
            if (away[key] != true && !bounds.isEmpty && bounds.inflate(reachPx).contains(at)) away[key] = true
        }
    }

    fun onPenLifted() {
        returning?.cancel()
        if (away.isEmpty()) return
        returning = scope.launch {
            delay(RETURN_AFTER_MS)
            away.clear()
        }
    }

    private companion object {
        const val RETURN_AFTER_MS = 800L
    }
}

/** Fades out and stops taking touches while the pen is near, without moving its neighbours. */
fun Modifier.stepsAside(key: String, tools: StepAside): Modifier = composed {
    val away = tools.isAway(key)
    val alpha by animateFloatAsState(if (away) 0f else 1f, tween(if (away) 110 else 200), label = "steps_aside")
    onGloballyPositioned { tools.placed(key, it.boundsInRoot()) }
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) {
                // Not placed means not touchable: the page below gets the pen
                if (alpha > 0.05f) placeable.placeWithLayer(0, 0) { this.alpha = alpha }
            }
        }
}
