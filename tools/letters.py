#!/usr/bin/env python3
"""Makes qa/letters.json: the centre lines of a handwriting font, so test pages look like real writing.

    pip install fonttools pillow scikit-image && python3 tools/letters.py

Every letter becomes a few strokes in units of the font size, with y pointing down and 0 on the baseline.
"""
import json
import math
import pathlib

import numpy as np
from PIL import Image, ImageDraw, ImageFont
from skimage.morphology import skeletonize

ROOT = pathlib.Path(__file__).resolve().parent.parent
FONT = ROOT / "app/src/main/res/font/caveat.ttf"
LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+−×÷=()[]/,.'°²³√∫πθ?!≤≥≠"
SIZE = 320
PAD = 90


def pixels(ch):
    font = ImageFont.truetype(str(FONT), SIZE)
    width = int(font.getlength(ch)) + 2 * PAD
    image = Image.new("L", (width, SIZE * 2), 0)
    ImageDraw.Draw(image).text((PAD, SIZE + 40), ch, font=font, fill=255, anchor="ls")
    return np.array(image) > 110, font.getlength(ch) / SIZE


def neighbours(p, points):
    y, x = p
    return [(y + dy, x + dx) for dy in (-1, 0, 1) for dx in (-1, 0, 1) if (dy or dx) and (y + dy, x + dx) in points]


def branches(points):
    """Splits the skeleton into lines between ends and crossings."""
    knots = {p for p in points if len(neighbours(p, points)) != 2}
    used, lines = set(), []
    for start in sorted(knots):
        for step in neighbours(start, points):
            if (start, step) in used:
                continue
            line = [start, step]
            used.add((start, step))
            while line[-1] not in knots:
                onward = [q for q in neighbours(line[-1], points) if q != line[-2] and q not in line[-3:]]
                if not onward:
                    break
                line.append(onward[0])
            used.add((line[-1], line[-2]))
            lines.append(line)
    seen = {p for line in lines for p in line}
    rest = points - seen
    while rest:  # closed rings such as the letter o
        line = [min(rest)]
        while True:
            onward = [q for q in neighbours(line[-1], points) if q in rest and q not in line]
            if not onward:
                break
            line.append(onward[0])
        lines.append(line + [line[0]])
        rest -= set(line)
    return lines


def direction(line, at_start):
    part = line[:14] if at_start else line[-14:][::-1]
    (y0, x0), (y1, x1) = part[0], part[-1]
    return math.atan2(y1 - y0, x1 - x0)


def joined(lines):
    """A pen goes straight on where lines cross, so lines that continue each other become one."""
    lines = [l for l in lines if len(l) > 9 or len(lines) == 1]
    while True:
        best = None
        for i, a in enumerate(lines):
            for j, b in enumerate(lines):
                if i >= j:
                    continue
                for ai in (True, False):
                    for bi in (True, False):
                        p, q = (a[0] if ai else a[-1]), (b[0] if bi else b[-1])
                        if math.dist(p, q) > 12:
                            continue
                        turn = abs((direction(a, ai) - direction(b, bi) + math.pi) % (2 * math.pi) - math.pi)
                        bend = math.pi - turn
                        if bend < 0.85 and (best is None or bend < best[0]):
                            best = (bend, i, j, ai, bi)
        if best is None:
            return lines
        _, i, j, ai, bi = best
        a, b = lines[i], lines[j]
        whole = (a[::-1] if ai else a) + (b if bi else b[::-1])
        lines = [l for k, l in enumerate(lines) if k not in (i, j)] + [whole]


def smooth(line):
    pts = [(x, y) for y, x in line]
    for _ in range(12):
        pts = [pts[0]] + [((a[0] + 2 * b[0] + c[0]) / 4, (a[1] + 2 * b[1] + c[1]) / 4) for a, b, c in zip(pts, pts[1:], pts[2:])] + [pts[-1]]
    kept = [pts[0]]
    for p in pts:
        if math.dist(p, kept[-1]) >= 8:
            kept.append(p)
    if math.dist(kept[-1], pts[-1]) > 1:
        kept.append(pts[-1])
    # Mostly from the left or the top, the way people write
    if (kept[0][0] + kept[0][1] * 0.6) > (kept[-1][0] + kept[-1][1] * 0.6):
        kept.reverse()
    return kept


def main():
    out = {}
    for ch in LETTERS:
        mask, advance = pixels(ch)
        skeleton = {(int(y), int(x)) for y, x in zip(*np.nonzero(skeletonize(mask)))}
        strokes = [smooth(l) for l in joined(branches(skeleton))]
        strokes.sort(key=lambda s: min(p[0] for p in s))
        out[ch] = {
            "advance": round(advance, 3),
            "strokes": [[[round((x - PAD) / SIZE, 3), round((y - SIZE - 40) / SIZE, 3)] for x, y in s] for s in strokes],
        }
    (ROOT / "qa/letters.json").write_text(json.dumps(out, ensure_ascii=False, separators=(",", ":")) + "\n")
    print(len(out), "letters,", (ROOT / "qa/letters.json").stat().st_size, "bytes")


main()
