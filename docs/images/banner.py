"""Draws docs/images/banner.svg. All text is turned into shapes, so it looks the same everywhere.

Run from the repository root: pip install -r qa/requirements.txt fonttools==4.60.1 && python docs/images/banner.py
"""
import pathlib
import sys

from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.ttLib import TTFont

ROOT = pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "qa"))
import ink  # noqa: E402

FONTS = ROOT / "app/src/main/res/font"
W, H = 1280, 400


def text(words, font, x, y, size, color, spacing=0.0):
    face = TTFont(FONTS / f"{font}.ttf")
    glyphs, names, scale = face.getGlyphSet(), face.getBestCmap(), size / face["head"].unitsPerEm
    out = []
    for letter in words:
        glyph = glyphs[names[ord(letter)]]
        pen = SVGPathPen(glyphs, ntos=lambda v: f"{v:.1f}".rstrip("0").rstrip("."))
        glyph.draw(TransformPen(pen, (scale, 0, 0, -scale, x, y)))
        out.append(pen.getCommands())
        x += glyph.width * scale + spacing
    return f'<path fill="{color}" d="{"".join(out)}"/>', x


def writing(words, x, y, height, seed):
    """The same simulated handwriting that the tests use."""
    strokes, end = ink.Pen(seed=seed).write(words, x, y, height)
    paths = []
    for stroke in strokes:
        points = [(p[0], p[1]) for p in stroke["points"]]
        d = f"M{points[0][0]:.1f},{points[0][1]:.1f}"
        for a, b in zip(points[1:], points[2:] + points[-1:]):
            d += f"Q{a[0]:.1f},{a[1]:.1f} {(a[0] + b[0]) / 2:.1f},{(a[1] + b[1]) / 2:.1f}"
        paths.append(d)
    return f'<path fill="none" stroke="#1E293B" stroke-width="{height * 0.075:.1f}" stroke-linecap="round" stroke-linejoin="round" d="{" ".join(paths)}"/>', end


def icon(x, y, size):
    """The launcher icon, from the app's own drawing."""
    parts = [
        ('fill="none" stroke="#FFFFFF" stroke-width="10.5" stroke-linecap="round"', "M34.5,43.6 C44,41.6 52,43.6 60,42.8 C66,42.2 70,42.4 74.5,43.2"),
        ('fill="#FDA4AF"', "M36.5,59 H42 V71 H36.5 A6,6 0 0 1 30.5,65 A6,6 0 0 1 36.5,59 Z"), ('fill="#E2E8F0"', "M41.5,59 H46 V71 H41.5 Z"),
        ('fill="#FBBF24"', "M46,59 H65 V71 H46 Z"), ('fill="#F59E0B"', "M46,66.8 H65 V71 H46 Z"),
        ('fill="#FDE8C8"', "M65,59 L79.5,65 L65,71 Z"), ('fill="#0F172A"', "M73.7,62.6 L79.5,65 L73.7,67.4 Z"),
    ]
    drawn = "".join(f'<path {style} d="{d}"/>' for style, d in parts)
    return (f'<g transform="translate({x} {y}) scale({size / 72}) translate(-18 -18)"><rect x="18" y="18" width="72" height="72" rx="17" fill="#1D4ED8"/>'
            f'<g transform="rotate(-5 54 54)">{drawn}</g></g>')


def main():
    grid = "".join(f"M{x},0V{H}" for x in range(40, W, 40)) + "".join(f"M0,{y}H{W}" for y in range(40, H, 40))
    title, _ = text("LiveMaths Note", "plus_jakarta_sans", 214, 142, 62, "#0F172A", spacing=-1.0)
    line, _ = text("Write maths by hand. The answer appears beside it.", "plus_jakarta_sans", 218, 184, 25, "#475569")
    first, end1 = writing("7 × 8 =", 88, 318, 60, 11)
    one, _ = text("56", "caveat", end1 + 14, 314, 74, "#1D4ED8")
    second, end2 = writing("x² − 5x + 6 = 0", 500, 318, 60, 5)
    two, _ = text("x = 2, 3", "caveat", end2 + 24, 314, 74, "#1D4ED8")
    svg = f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" role="img" aria-label="LiveMaths Note. Write maths by hand. The answer appears beside it.">
<defs><clipPath id="card"><rect width="{W}" height="{H}" rx="28"/></clipPath></defs>
<g clip-path="url(#card)"><rect width="{W}" height="{H}" fill="#FFFDF8"/><path d="{grid}" stroke="#CBD5E1" stroke-opacity=".55" stroke-width="1"/></g>
{icon(80, 74, 108)}
{title}
{line}
{first}{one}
{second}{two}
<rect x=".75" y=".75" width="{W - 1.5}" height="{H - 1.5}" rx="27.5" fill="none" stroke="#CBD5E1" stroke-width="1.5"/>
</svg>
'''
    (ROOT / "docs/images/banner.svg").write_text(svg)


if __name__ == "__main__":
    main()
