"""Draws docs/images/banner.svg. All text is turned into shapes, so it looks the same everywhere.

Run from the repository root: pip install fonttools==4.60.1 cairocffi==1.7.1 && python docs/images/banner.py
"""
import pathlib
import sys

from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.ttLib import TTFont

ROOT = pathlib.Path(__file__).resolve().parents[2]
sys.path[:0] = [str(ROOT / "qa"), str(ROOT / "tools")]
import app_icon  # noqa: E402
import ink  # noqa: E402

FONTS = ROOT / "app/src/main/res/font"
W, H = 1280, 400
INK, BLUE = "#20242F", "#2356D8"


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
        points = points[:-1][::3] + points[-1:]
        d = f"M{points[0][0]:.1f},{points[0][1]:.1f}"
        for a, b in zip(points[1:], points[2:] + points[-1:]):
            d += f"Q{a[0]:.1f},{a[1]:.1f} {(a[0] + b[0]) / 2:.1f},{(a[1] + b[1]) / 2:.1f}"
        paths.append(d)
    return f'<path fill="none" stroke="{INK}" stroke-width="{height * 0.1:.1f}" stroke-linecap="round" stroke-linejoin="round" d="{" ".join(paths)}"/>', end


def icon(x, y, size):
    """The launcher icon, from the script that draws the app's own."""
    lines = "".join(f"M{app_icon.STEP * k:g},0V108M0,{app_icon.STEP * k:g}H108" for k in range(1, 8))
    bars = "".join(f'<path fill="none" stroke="{color}" stroke-width="{app_icon.BAR}" stroke-linecap="round" d="{d}"/>' for color, d in ((app_icon.INK, app_icon.TOP), (app_icon.BLUE, app_icon.BOTTOM)))
    return (f'<clipPath id="icon"><rect x="18" y="18" width="72" height="72" rx="19"/></clipPath><g transform="translate({x} {y}) scale({size / 72}) translate(-18 -18)">'
            f'<g clip-path="url(#icon)"><rect width="108" height="108" fill="#fff"/><path d="{lines}" stroke="{app_icon.SQUARES}" stroke-width=".9"/>{bars}</g>'
            f'<rect x="18.4" y="18.4" width="71.2" height="71.2" rx="18.6" fill="none" stroke="#20242F" stroke-opacity=".16" stroke-width=".8"/></g>')


def main():
    grid = "".join(f"M{x},0V{H}" for x in range(40, W, 40)) + "".join(f"M0,{y}H{W}" for y in range(40, H, 40))
    parts = [icon(80, 60, 104), text("LiveMaths Note", "nunito_extrabold", 208, 116, 58, INK, spacing=-0.8)[0],
             text("Write anything by hand and end it with =", "nunito_semibold", 210, 156, 25, "#616776")[0]]
    for y, words, answer, seed in ((262, "7 × 8 =", "56", 11), (342, "x² − 5x + 6 = 0", "x = 2, 3", 5)):
        drawn, end = writing(words, 84, y, 36, seed)
        parts += [drawn, text(answer, "caveat", end + 16, y - 2, 67, BLUE)[0]]
    drawn, _ = writing("Pythagoras theorem =", 742, 110, 33, 4)
    parts.append(drawn)
    for y, words in ((156, "Statement"), (196, "In a right-angled triangle with legs a, b"), (236, "and hypotenuse c, a² + b² = c²."), (316, "Proof"), (356, "The altitude to the hypotenuse cuts c ...")):
        shape, end = text(words, "caveat", 742, y, 37, BLUE)
        parts.append(shape)
        if " " not in words:
            parts.append(f'<path fill="none" stroke="{BLUE}" stroke-width="2.4" stroke-linecap="round" d="M740,{y + 9}C{740 + (end - 740) * 0.3:.0f},{y + 7} {740 + (end - 740) * 0.7:.0f},{y + 9} {end + 2:.0f},{y + 7}"/>')
    body = "\n".join(parts)
    svg = f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" role="img" aria-label="LiveMaths Note. Write anything by hand, end it with an equals sign, and the answer appears.">
<defs><clipPath id="card"><rect width="{W}" height="{H}" rx="28"/></clipPath></defs>
<g clip-path="url(#card)"><rect width="{W}" height="{H}" fill="#FFFEFC"/><path d="{grid}" stroke="#DCE6F1" stroke-width="1.2"/></g>
{body}
<rect x=".75" y=".75" width="{W - 1.5}" height="{H - 1.5}" rx="27.5" fill="none" stroke="#D5DAE2" stroke-width="1.5"/>
</svg>
'''
    (ROOT / "docs/images/banner.svg").write_text(svg)


if __name__ == "__main__":
    main()
