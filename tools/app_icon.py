#!/usr/bin/env python3
"""Draws the app icon: squared paper with an equals sign, one bar in ink and one in the blue of the answers.

    pip install cairocffi && python3 tools/app_icon.py

Writes the vector drawables for Android 8 and later and the PNGs for Android 7 from the same shapes.
"""
import pathlib
import re

import cairocffi as cairo

RES = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/res"
PAPER, SQUARES, INK, BLUE = "#FFFEFC", "#CFDCEC", "#20242F", "#2356D8"
# In the 108 × 108 space of adaptive icons, of which launchers show at least the circle of 66 in the middle
TOP = "M34.6,45 C46,43.2 60,44.2 73.6,42.2"
BOTTOM = "M34.4,65.9 C46,64.4 60,65.2 73.4,63.2"
BAR = 9.8
STEP = 13.5
LINES = "".join(f"M{x:g},0V108M0,{x:g}H108" for x in [STEP * k for k in range(1, 8)])
HEAD = '<?xml version="1.0" encoding="utf-8"?>\n'
VECTOR = '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="108dp"\n    android:height="108dp"\n    android:viewportWidth="108"\n    android:viewportHeight="108">\n%s</vector>\n'


def stroke(color, width, data, cap=True):
    return f'    <path android:strokeColor="{color}" android:strokeWidth="{width}"{" android:strokeLineCap=" + chr(34) + "round" + chr(34) if cap else ""} android:pathData="{data}" />\n'


def vectors():
    def save(name, comment, body):
        (RES / "drawable" / name).write_text(HEAD + f"<!-- {comment} -->\n" + VECTOR % body, encoding="utf-8")
    save("ic_launcher_background.xml", "Squared paper", f'    <path android:fillColor="{PAPER}" android:pathData="M0,0H108V108H0Z" />\n' + stroke(SQUARES, 0.9, LINES, False))
    save("ic_launcher_foreground.xml", "An equals sign: the question in ink, the answer in blue", stroke(INK, BAR, TOP) + stroke(BLUE, BAR, BOTTOM))
    save("ic_launcher_monochrome.xml", "One colour, for themed icons on Android 13 and later", stroke("#FFFFFFFF", BAR, TOP) + stroke("#FFFFFFFF", BAR, BOTTOM))


def draw(context, data):
    numbers = [float(n) for n in re.findall(r"-?[\d.]+", data)]
    context.move_to(*numbers[:2])
    for k in range(2, len(numbers), 6):
        context.curve_to(*numbers[k:k + 6])


def rgb(color):
    return [int(color[k:k + 2], 16) / 255 for k in (1, 3, 5)]


def png(size, path, is_round):
    """@param size in pixels. Before Android 8 the icon is its own shape, with a little room around it."""
    surface = cairo.ImageSurface(cairo.FORMAT_ARGB32, size, size)
    c = cairo.Context(surface)
    c.scale(size / 48, size / 48)
    if is_round:
        c.arc(24, 24, 22, 0, 6.2832)
    else:
        r, a, b = 9.5, 3.2, 44.8
        c.new_sub_path()
        c.arc(b - r, a + r, r, -1.5708, 0); c.arc(b - r, b - r, r, 0, 1.5708); c.arc(a + r, b - r, r, 1.5708, 3.1416); c.arc(a + r, a + r, r, 3.1416, 4.7124)
        c.close_path()
    outline = c.copy_path()
    c.save()
    c.clip()
    c.set_source_rgb(*rgb(PAPER)); c.paint()
    c.translate(24, 24); c.scale(0.62, 0.62); c.translate(-54, -54)
    c.set_source_rgb(*rgb(SQUARES)); c.set_line_width(1.1)
    for k in range(-2, 12):
        c.move_to(STEP * k, -40); c.line_to(STEP * k, 150); c.move_to(-40, STEP * k); c.line_to(150, STEP * k)
    c.stroke()
    c.set_line_cap(cairo.LINE_CAP_ROUND); c.set_line_width(BAR)
    for color, data in ((INK, TOP), (BLUE, BOTTOM)):
        c.set_source_rgb(*rgb(color)); draw(c, data); c.stroke()
    c.restore()
    # A thin edge, or the paper would disappear on a white wallpaper
    c.append_path(outline); c.set_line_width(0.7); c.set_source_rgba(*rgb(INK), 0.16); c.stroke()
    surface.write_to_png(str(path))


if __name__ == "__main__":
    vectors()
    for name, scale in (("mdpi", 1), ("hdpi", 1.5), ("xhdpi", 2), ("xxhdpi", 3), ("xxxhdpi", 4)):
        for suffix, is_round in (("", False), ("_round", True)):
            png(int(48 * scale), RES / f"mipmap-{name}" / f"ic_launcher{suffix}.png", is_round)
    print("icon written")
