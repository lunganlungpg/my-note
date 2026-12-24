"""Writes ui/components/AppIcons.kt from the npm package @phosphor-icons/core (MIT licence).

    npm install @phosphor-icons/core@2.1.1
    python tools/icons.py node_modules
"""
import re
import sys
from pathlib import Path

# Name in the app: icon, weight, and whether it turns around in right-to-left languages
ICONS = {
    "Back": ("arrow-left", "regular", True),
    "CaretLeft": ("caret-left", "bold", True),
    "CaretRight": ("caret-right", "bold", True),
    "CaretUp": ("caret-up", "bold", False),
    "CaretDown": ("caret-down", "bold", False),
    "Forward": ("arrow-right", "regular", True),
    "Close": ("x", "regular", False),
    "Plus": ("plus", "bold", False),
    "Minus": ("minus", "bold", False),
    "More": ("dots-three", "bold", False),
    "Undo": ("arrow-u-up-left", "regular", True),
    "Redo": ("arrow-u-up-right", "regular", True),
    "Text": ("text-t", "regular", False),
    "Calculator": ("calculator", "regular", False),
    "Equals": ("equals", "bold", False),
    "Pdf": ("file-pdf", "regular", False),
    "Graph": ("chart-line", "regular", False),
    "Assistant": ("chat-circle", "regular", False),
    "AssistantOn": ("chat-circle", "bold", False),
    "Calendar": ("calendar-blank", "regular", False),
    "CalendarOn": ("calendar-blank", "bold", False),
    "Notes": ("notebook", "regular", True),
    "NotesOn": ("notebook", "bold", True),
    "Settings": ("gear-six", "regular", False),
    "SettingsOn": ("gear-six", "bold", False),
    "Rename": ("pencil-simple-line", "regular", False),
    "Edit": ("pencil-simple", "regular", False),
    "Copy": ("copy", "regular", False),
    "Duplicate": ("stack-plus", "regular", False),
    "Paste": ("clipboard-text", "regular", False),
    "Delete": ("trash", "regular", False),
    "SelectAll": ("selection-all", "regular", False),
    "Palette": ("palette", "regular", False),
    "HideTools": ("corners-out", "regular", False),
    "ShowTools": ("corners-in", "regular", False),
    "Done": ("check-circle", "fill", False),
    "Check": ("check", "bold", False),
    "Problem": ("warning-circle", "regular", False),
    "Again": ("arrow-clockwise", "regular", False),
    "Search": ("magnifying-glass", "regular", False),
    "Clip": ("paperclip", "regular", False),
    "Save": ("download-simple", "regular", False),
    "Load": ("upload-simple", "regular", False),
    "OpenLink": ("arrow-square-out", "regular", True),
    "Fonts": ("text-aa", "regular", False),
    "Key": ("key", "regular", False),
    "Finger": ("hand-pointing", "regular", False),
    "Pressure": ("wave-sine", "regular", False),
    "Shapes": ("shapes", "regular", False),
    "Angle": ("angle", "regular", False),
    "Moon": ("moon", "regular", False),
    "FullScreen": ("frame-corners", "regular", False),
    "Side": ("sidebar-simple", "regular", True),
    "Aside": ("hand-swipe-right", "regular", True),
    "Free": ("piggy-bank", "regular", False),
    "Swap": ("arrows-down-up", "regular", False),
    "Careful": ("brain", "regular", False),
    "Shown": ("eye", "regular", False),
    "Hidden": ("eye-slash", "regular", False),
    "Trace": ("crosshair-simple", "regular", False),
    "Points": ("dots-six", "bold", False),
    "Home": ("house-simple", "regular", False),
    "Pen": ("pencil-simple", "regular", False),
    "Send": ("arrow-up", "bold", False),
    "Stop": ("stop", "fill", False),
    "Picture": ("image", "regular", False),
    "Share": ("export", "regular", False),
    "Backspace": ("backspace", "regular", True),
    "Shorter": ("arrows-in-line-vertical", "regular", False),
    "Longer": ("arrows-out-line-vertical", "regular", False),
    "Steps": ("list-numbers", "regular", False),
    "Exam": ("exam", "regular", False),
    "Restore": ("arrow-counter-clockwise", "regular", True),
}

HEADER = '''package com.example.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Icons from Phosphor (https://phosphoricons.com, MIT licence). Written by tools/icons.py; change them there. */
object AppIcons {
    private fun icon(name: String, path: String, turns: Boolean = false): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 256f, 256f, autoMirror = turns)
            .addPath(addPathNodes(path), fill = SolidColor(Color.Black)).build()

'''


def path_of(modules: Path, icon: str, weight: str) -> str:
    suffix = "" if weight == "regular" else f"-{weight}"
    svg = (modules / f"@phosphor-icons/core/assets/{weight}/{icon}{suffix}.svg").read_text()
    assert 'viewBox="0 0 256 256"' in svg, icon
    paths = re.findall(r'<path[^>]*\bd="([^"]+)"', svg)
    assert paths and svg.count("<path") == len(paths) and not re.search(r"<(rect|circle|line|poly)", svg), icon
    return "".join(paths)


def main(modules: Path, out: Path):
    lines = [HEADER]
    for name, (icon, weight, turns) in ICONS.items():
        lines.append(f'    val {name} by lazy {{ icon("{name}", "{path_of(modules, icon, weight)}"{", turns = true" if turns else ""}) }}\n')
    lines.append("}\n")
    out.write_text("".join(lines))
    print(len(ICONS), "icons,", out.stat().st_size, "bytes")


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(__file__).resolve().parents[1] / "app/src/main/java/com/example/ui/components/AppIcons.kt")
