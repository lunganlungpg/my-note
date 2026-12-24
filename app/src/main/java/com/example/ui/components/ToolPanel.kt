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

/**
 * A tool that opens beside the page instead of over it: from the bottom on phones held upright, and at the side
 * on tablets and phones in landscape. The page stays visible and can still be written on.
 */
@Composable
fun ToolPanel(
    visible: Boolean,
    title: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    tag: String = "tool_panel",
    tall: Boolean = false,
    sideOnLeft: Boolean = false,
    /** Keeps toolbars below a bottom panel in reach. */
    bottomGap: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(enabled = visible, onBack = onClose)
    BoxWithConstraints(modifier.fillMaxSize()) {
        val beside = maxWidth >= 600.dp
        val fullHeight = maxHeight
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn() + if (beside) slideInHorizontally { if (sideOnLeft) -it / 3 else it / 3 } else slideInVertically { it / 3 },
            exit = fadeOut() + if (beside) slideOutHorizontally { if (sideOnLeft) -it / 3 else it / 3 } else slideOutVertically { it / 3 },
            modifier = Modifier.align(if (beside) (if (sideOnLeft) Alignment.CenterStart else Alignment.CenterEnd) else Alignment.BottomCenter),
        ) {
            Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime)).padding(8.dp).padding(bottom = if (beside) 0.dp else bottomGap)) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 10.dp,
                    modifier = Modifier
                        .then(
                            if (beside) Modifier.widthIn(min = 320.dp, max = 400.dp).then(if (tall) Modifier.fillMaxHeight() else Modifier)
                            else Modifier.fillMaxWidth().heightIn(max = fullHeight * if (tall) 0.86f else 0.66f),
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
