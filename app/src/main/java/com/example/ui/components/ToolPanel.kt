package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Where a [ToolPanel] opens. */
enum class PanelPlace {
    /** From the bottom on phones held upright; at the right side where there is room beside the page. */
    AUTO,
    BOTTOM,
    TOP,
    START,
    END,
}

/** Lets a sheet follow the finger down. Let go far enough or fast enough and it closes, otherwise it slides back. */
@Stable
private class SheetPull(private val scope: CoroutineScope, private val closeAfterPx: Float, private val onClose: () -> Unit) : NestedScrollConnection {
    var offset by mutableFloatStateOf(0f)
        private set
    private var settling: Job? = null

    fun by(delta: Float): Float {
        settling?.cancel()
        val before = offset
        offset = (offset + delta).coerceAtLeast(0f)
        return offset - before
    }

    fun release(velocity: Float) {
        if (offset <= 0f) return
        if (offset > closeAfterPx || velocity > closeAfterPx * 12f) return onClose()
        settling = scope.launch { animate(offset, 0f, velocity, Motion.soft()) { value, _ -> offset = value.coerceAtLeast(0f) } }
    }

    fun reset() {
        settling?.cancel()
        offset = 0f
    }

    // A list inside scrolls first; only what it can't use moves the sheet
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        if (offset > 0f && available.y < 0f && source == NestedScrollSource.UserInput) Offset(0f, by(available.y)) else Offset.Zero

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (available.y > 0f && source == NestedScrollSource.UserInput) Offset(0f, by(available.y)) else Offset.Zero

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (offset <= 0f) return Velocity.Zero
        release(available.y)
        return available
    }
}

/**
 * A tool that opens beside the page instead of over it. The page stays visible and can still be written on.
 * On phones it is a sheet that comes up from the bottom edge and can be pulled down again.
 *
 * @param clear room to leave free for toolbars.
 * @param pull whether the sheet can be pulled down; not where that would throw away what was typed.
 */
@Composable
fun ToolPanel(
    visible: Boolean,
    title: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    tag: String = "tool_panel",
    tall: Boolean = false,
    place: PanelPlace = PanelPlace.AUTO,
    clear: PaddingValues = PaddingValues(0.dp),
    maxWidth: Dp = 440.dp,
    pull: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(enabled = visible, onBack = onClose)
    BoxWithConstraints(modifier.fillMaxSize()) {
        val where = if (place != PanelPlace.AUTO) place else if (this.maxWidth >= 600.dp) PanelPlace.END else PanelPlace.BOTTOM
        val beside = where == PanelPlace.START || where == PanelPlace.END
        val sheet = where == PanelPlace.BOTTOM && clear.calculateBottomPadding() == 0.dp && this.maxWidth < 600.dp
        val fullHeight = maxHeight
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(130)) + when (where) {
                PanelPlace.START -> slideInHorizontally(Motion.soft()) { -it / 2 }
                PanelPlace.END -> slideInHorizontally(Motion.soft()) { it / 2 }
                PanelPlace.TOP -> slideInVertically(Motion.soft()) { -it / 3 }
                else -> slideInVertically(Motion.soft()) { if (sheet) it else it / 3 }
            },
            exit = fadeOut(tween(170)) + when (where) {
                PanelPlace.START -> slideOutHorizontally(tween(190)) { -it / 2 }
                PanelPlace.END -> slideOutHorizontally(tween(190)) { it / 2 }
                PanelPlace.TOP -> slideOutVertically(tween(190)) { -it / 3 }
                else -> slideOutVertically(tween(210)) { if (sheet) it else it / 3 }
            },
            modifier = Modifier.align(
                when (where) {
                    PanelPlace.START -> Alignment.CenterStart
                    PanelPlace.END -> Alignment.CenterEnd
                    PanelPlace.TOP -> Alignment.TopCenter
                    else -> Alignment.BottomCenter
                },
            ),
        ) {
            val room = WindowInsets.safeDrawing.union(WindowInsets.ime)
            val shape = if (sheet) RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp) else RoundedCornerShape(26.dp)
            val pulled = rememberSheetPull(onClose)
            // The keyboard moves by itself; following it with a second movement would only leave a gap in between
            val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            LaunchedEffect(visible) { if (visible) pulled.reset() }
            Box(
                if (sheet) Modifier.windowInsetsPadding(room.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(top = 8.dp)
                else Modifier.windowInsetsPadding(room).padding(clear).padding(10.dp),
            ) {
                Surface(
                    shape = shape,
                    color = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = paperEdge(),
                    modifier = Modifier
                        .then(if (sheet) Modifier.offset { IntOffset(0, pulled.offset.roundToInt()) } else Modifier)
                        .softShadow(shape, 16.dp)
                        .widthIn(min = 280.dp, max = if (sheet) Dp.Unspecified else if (beside) minOf(maxWidth, 400.dp) else maxWidth)
                        .then(
                            if (beside) if (tall) Modifier.fillMaxHeight() else Modifier
                            else Modifier.fillMaxWidth().heightIn(max = fullHeight * if (tall) 0.88f else 0.72f),
                        )
                        // Taps on empty parts of the panel must not draw on the page underneath
                        .pointerInput(Unit) { detectTapGestures { } }
                        .then(
                            if (!sheet || !pull) Modifier
                            else Modifier.nestedScroll(pulled).draggable(
                                rememberDraggableState { pulled.by(it) }, Orientation.Vertical, onDragStopped = { pulled.release(it) },
                            ),
                        )
                        .semantics { paneTitle = title }
                        .testTag(tag),
                ) {
                    Column(
                        Modifier
                            .then(if (beside || typing) Modifier else Modifier.animateContentSize(Motion.soft()))
                            .then(if (sheet) Modifier.windowInsetsPadding(room.only(WindowInsetsSides.Bottom)) else Modifier),
                    ) {
                        if (sheet) {
                            Box(
                                Modifier.align(Alignment.CenterHorizontally).padding(top = 9.dp).size(width = 38.dp, height = 4.5.dp)
                                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), CircleShape),
                            )
                        }
                        content()
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberSheetPull(onClose: () -> Unit): SheetPull {
    val scope = rememberCoroutineScope()
    val close by rememberUpdatedState(onClose)
    val distance = with(LocalDensity.current) { 110.dp.toPx() }
    return remember { SheetPull(scope, distance) { close() } }
}
