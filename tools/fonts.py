"""Builds fonts in app/src/main/res/font from the npm packages @fontsource/nunito (the interface),
@fontsource/caveat (answers) and @fontsource/m-plus-rounded-1c. All are under the SIL Open Font License.

Nunito and Caveat have no roots, integrals or Greek letters. They come from Rounded M+, whose strokes end just as
round, so a formula doesn't change its look halfway. For Caveat they are slanted and made smaller, like its letters.

    npm install @fontsource/nunito@5.3.1 @fontsource/caveat@5.3.1 @fontsource/m-plus-rounded-1c@5.3.1
    pip install fonttools brotli
    python tools/fonts.py node_modules
"""
import math
import sys
import tempfile
from pathlib import Path

from fontTools.merge import Merger
from fontTools.misc.transform import Transform
from fontTools.pens.recordingPen import DecomposingRecordingPen
from fontTools.pens.transformPen import TransformPen
from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.subset import Options, Subsetter
from fontTools.ttLib import TTFont

SYMBOLS = "√π∫≈≤≥≠∞ΣλμσθαβγδΔ∂∑∏∪∩∈∉⊂⊆∅∀∃∴∵⇒⇔∠⊥∥→←′″φωρτεηΩΦΠ■□◦"
SLICES = ("58", "greek", "73", "107", "94", "63", "61", "62", "91", "93", "105", "80", "56", "latin")
# file: package, weight, weight of the symbols (Rounded M+ has no semibold), size and slant of the symbols
FONTS = {
    "nunito_medium": ("nunito", 500, 500, 1.0, 0),
    "nunito_semibold": ("nunito", 600, 500, 1.0, 0),
    "nunito_bold": ("nunito", 700, 700, 1.0, 0),
    "nunito_extrabold": ("nunito", 800, 800, 1.0, 0),
    "caveat": ("caveat", 600, 500, 0.78, 9),
}


def reshape(font, change: Transform):
    glyphs = font.getGlyphSet()
    drawn = {}
    for name in font.getGlyphOrder():
        flat = DecomposingRecordingPen(glyphs)
        glyphs[name].draw(flat)
        pen = TTGlyphPen(None)
        flat.replay(TransformPen(pen, change))
        drawn[name] = pen.glyph()
    for name, glyph in drawn.items():
        font["glyf"][name] = glyph
        glyph.recalcBounds(font["glyf"])
        font["hmtx"][name] = (round(font["hmtx"][name][0] * change[0]), getattr(glyph, "xMin", 0))


def add_glyph(font, code: int, source: str, change: Transform):
    glyphs = font.getGlyphSet()
    flat = DecomposingRecordingPen(glyphs)
    glyphs[source].draw(flat)
    pen = TTGlyphPen(None)
    flat.replay(TransformPen(pen, change))
    name = f"uni{code:04X}"
    font.setGlyphOrder(font.getGlyphOrder() + [name])
    font["glyf"][name] = pen.glyph()
    font["glyf"][name].recalcBounds(font["glyf"])
    font["hmtx"][name] = (round(font["hmtx"][source][0] * change[0]), font["glyf"][name].xMin)
    for table in font["cmap"].tables:
        if table.isUnicode():
            table.cmap[code] = name


RAISED = {"0": 0x2070, "4": 0x2074, "5": 0x2075, "6": 0x2076, "7": 0x2077, "8": 0x2078, "9": 0x2079, "+": 0x207A, "−": 0x207B, "n": 0x207F}
LOWERED = {**{str(d): 0x2080 + d for d in range(10)}, "+": 0x208A, "−": 0x208B, "n": 0x2099}


def small_figures(font):
    """Raised and lowered figures for sin⁻¹, x⁴ and a₁: the ordinary ones, made smaller and moved."""
    names, table = font.getBestCmap(), font["glyf"]
    one = table[names[ord("1")]]
    size = 0.6
    lift = table[names[0xB9]].yMax - one.yMax * size
    for wanted, shift in ((RAISED, lift), (LOWERED, -0.2 * one.yMax)):
        for char, code in wanted.items():
            if code not in names:
                add_glyph(font, code, names[ord(char)], Transform(size, 0, 0, size, 0, shift))


def build(modules: Path, out: Path):
    for name, (package, weight, symbols, size, slant) in FONTS.items():
        with tempfile.TemporaryDirectory() as folder:
            parts = []

            def keep(font):
                font.flavor = None
                parts.append(f"{folder}/{len(parts)}.ttf")
                font.save(parts[-1])

            for part in ("latin", "latin-ext"):
                keep(TTFont(modules / f"@fontsource/{package}/files/{package}-{part}-{weight}-normal.woff2"))
            base = TTFont(parts[0])
            missing = set(map(ord, SYMBOLS)) - set(base.getBestCmap())
            for part in SLICES:
                font = TTFont(modules / f"@fontsource/m-plus-rounded-1c/files/m-plus-rounded-1c-{part}-{symbols}-normal.woff2")
                wanted = missing & set(font.getBestCmap())
                if not wanted:
                    continue
                missing -= wanted
                subset = Subsetter(Options(layout_features=[], hinting=False, notdef_outline=False))
                subset.populate(unicodes=wanted)
                subset.subset(font)
                for table in ("vhea", "vmtx", "GSUB", "GPOS", "GDEF", "BASE"):
                    if table in font:
                        del font[table]
                if size != 1.0 or slant:
                    reshape(font, Transform().skew(math.radians(slant), 0).scale(size))
                keep(font)
            assert not missing, f"no glyph for {''.join(map(chr, missing))}"
            merged = Merger().merge(parts)
            small_figures(merged)
            add_glyph(merged, 0x220E, merged.getBestCmap()[ord("■")], Transform().scale(0.7))
            # Lines keep the height of the original font
            for table, fields in {"hhea": ("ascent", "descent", "lineGap"), "OS/2": (
                    "sTypoAscender", "sTypoDescender", "sTypoLineGap", "usWinAscent", "usWinDescent", "usWeightClass")}.items():
                for field in fields:
                    setattr(merged[table], field, getattr(base[table], field))
            target = out / f"{name}.ttf"
            merged.save(target)
            print(target.name, target.stat().st_size, "bytes,", len(TTFont(target).getBestCmap()), "characters")


if __name__ == "__main__":
    build(Path(sys.argv[1]), Path(__file__).resolve().parents[1] / "app/src/main/res/font")
