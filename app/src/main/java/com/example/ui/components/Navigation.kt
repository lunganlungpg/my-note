package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** The places that are always one tap away. */
enum class Place(val label: String, val tag: String) {
    NOTES("Notes", "library_notes"),
    CALENDAR("Calendar", "library_calendar"),
    ASSISTANT("Assistant", "library_ai"),
    SETTINGS("Settings", "library_settings"),
}

private fun Place.icon(current: Boolean): ImageVector = when (this) {
    Place.NOTES -> if (current) AppIcons.NotesOn else AppIcons.Notes
    Place.CALENDAR -> if (current) AppIcons.CalendarOn else AppIcons.Calendar
    Place.ASSISTANT -> if (current) AppIcons.AssistantOn else AppIcons.Assistant
    Place.SETTINGS -> if (current) AppIcons.SettingsOn else AppIcons.Settings
}

/** True where the bar belongs at the side, to leave the height for the content. */
@Composable
fun hasSideBar(): Boolean = windowWidth() >= 600.dp || windowHeight() < 480.dp

/** The bar with the app's places and the button for a new note: at the bottom of a phone, at the side of anything wider. */
@Composable
fun AppFrame(place: Place, onGo: (Place) -> Unit, onNew: () -> Unit, content: @Composable () -> Unit) {
    if (hasSideBar()) {
        Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surface)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
                    .fillMaxHeight().width(84.dp).verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
            ) {
                NewNote(onNew, Modifier.padding(bottom = 8.dp))
                for (item in Place.entries) PlaceButton(item, item == place, Modifier.fillMaxWidth()) { onGo(item) }
            }
            VerticalDivider(thickness = 0.8.dp, color = MaterialTheme.colorScheme.outlineVariant)
            Box(Modifier.weight(1f).consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))) { content() }
        }
    } else {
        // While typing, the keyboard needs the room
        val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val bottom = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            Box(Modifier.weight(1f).then(if (typing) Modifier else Modifier.consumeWindowInsets(bottom))) { content() }
            if (!typing) {
                HorizontalDivider(thickness = 0.8.dp, color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                        .padding(horizontal = 4.dp).heightIn(min = 66.dp),
                ) {
                    for (item in Place.entries) {
                        if (item == Place.ASSISTANT) Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { NewNote(onNew) }
                        PlaceButton(item, item == place, Modifier.weight(1f)) { onGo(item) }
                    }
                }
            }
        }
    }
}

@Composable
private fun NewNote(onNew: () -> Unit, modifier: Modifier = Modifier) =
    RoundButton(AppIcons.Plus, "New note", onNew, modifier.testTag("new_note_button"), size = 52.dp, iconSize = 24.dp)

@Composable
private fun PlaceButton(place: Place, current: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val color = if (current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        modifier = modifier
            .testTag(place.tag)
            .selectable(current, source, indication = null, role = Role.Tab, onClick = onClick)
            .heightIn(min = 60.dp)
            .pressable(source, 0.92f),
    ) {
        Icon(place.icon(current), contentDescription = null, tint = color, modifier = Modifier.size(25.dp))
        SteadyText {
            Text(
                place.label, color = color, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible,
                style = MaterialTheme.typography.labelMedium, fontWeight = if (current) FontWeight.ExtraBold else FontWeight.SemiBold,
                // On a very narrow phone a long word reaches into the space beside a short one rather than losing its end
                modifier = Modifier.wrapContentWidth(unbounded = true).penUnderline(current).padding(start = 1.dp, end = 1.dp, top = 2.dp, bottom = 4.dp),
            )
        }
    }
}
