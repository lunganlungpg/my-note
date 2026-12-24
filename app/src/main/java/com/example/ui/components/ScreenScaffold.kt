package com.example.ui.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale

/** Size of the app's window, which is smaller than the screen in split screen. */
@Composable
fun windowWidth(): Dp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }

@Composable
fun windowHeight(): Dp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }

/** For writing numbers the way the phone's language does. */
@Composable
fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

/** Typing on a phone held sideways leaves about 150 dp: only what is being typed should use it. */
@Composable
fun isCramped(): Boolean = WindowInsets.ime.getBottom(LocalDensity.current) > 0 && windowHeight() < 480.dp

/**
 * Closes the phone's keyboard. Before Android 9 a view that gives up the focus gets it straight back, which would
 * open the keyboard again, so there the text field keeps it.
 */
@Composable
fun rememberCloseKeyboard(): () -> Unit {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) focus.clearFocus()
        keyboard?.hide()
    }
}

/**
 * A full screen with its name at the top. Content is centred and never wider than [maxWidth], so it reads well on tablets.
 *
 * @param onBack null for places that are reached from the bar at the bottom.
 */
@Composable
fun ScreenScaffold(
    title: String,
    tag: String,
    onBack: (() -> Unit)?,
    maxWidth: Dp = 720.dp,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        contentAlignment = Alignment.TopCenter,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .testTag(tag),
    ) {
        // The keyboard makes the screen shorter, so a list scrolls the field you type in into view
        Column(Modifier.widthIn(max = maxWidth).fillMaxSize().imePadding()) {
            if (!isCramped()) Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = if (onBack == null) SCREEN_EDGE else 6.dp, end = 8.dp),
            ) {
                if (onBack != null) ToolButton(AppIcons.Back, "Back", onBack, Modifier.testTag("back_button"))
                Text(
                    title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = if (onBack == null && windowHeight() > 480.dp) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.weight(1f).padding(start = if (onBack == null) 0.dp else 2.dp).semantics { heading() },
                )
                actions()
            }
            content()
        }
    }
}

/** Space between the edge of the screen and what is on it. */
val SCREEN_EDGE = 18.dp

/** Space for the navigation bar at the end of a scrolling list. */
@Composable
fun BottomInsetSpacer() = Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime).only(WindowInsetsSides.Bottom)))
