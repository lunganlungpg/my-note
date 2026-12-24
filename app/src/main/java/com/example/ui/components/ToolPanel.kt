package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Where a [ToolPanel] opens. */
enum class PanelPlace {
    /** From the bottom on phones held upright; at the right side where there is room beside the page. */
    AUTO,
    BOTTOM,
    TOP,
    START,
    END,
}

/**
 * A tool that opens beside the page instead of over it. The page stays visible and can still be written on.
 *
 * @param clear room to leave free for toolbars.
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
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(enabled = visible, onBack = onClose)
    BoxWithConstraints(modifier.fillMaxSize()) {
        val where = if (place != PanelPlace.AUTO) place else if (this.maxWidth >= 600.dp) PanelPlace.END else PanelPlace.BOTTOM
        val beside = where == PanelPlace.START || where == PanelPlace.END
        val fullHeight = maxHeight
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn() + when (where) {
                PanelPlace.START -> slideInHorizontally { -it / 3 }
                PanelPlace.END -> slideInHorizontally { it / 3 }
                PanelPlace.TOP -> slideInVertically { -it / 4 }
                else -> slideInVertically { it / 3 }
            },
            exit = fadeOut() + when (where) {
                PanelPlace.START -> slideOutHorizontally { -it / 3 }
                PanelPlace.END -> slideOutHorizontally { it / 3 }
                PanelPlace.TOP -> slideOutVertically { -it / 4 }
                else -> slideOutVertically { it / 3 }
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
            Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime)).padding(clear).padding(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 10.dp,
                    modifier = Modifier
                        .widthIn(min = 280.dp, max = if (beside) minOf(maxWidth, 400.dp) else maxWidth)
                        .then(
                            if (beside) if (tall) Modifier.fillMaxHeight() else Modifier
                            else Modifier.fillMaxWidth().heightIn(max = fullHeight * if (tall) 0.86f else 0.7f),
                        )
                        // Taps on empty parts of the panel must not draw on the page underneath
                        .pointerInput(Unit) { detectTapGestures { } }
                        .semantics { paneTitle = title }
                        .testTag(tag),
                ) {
                    Column(content = content)
                }
            }
        }
    }
}
