"""Notes to try the app on and to take pictures of.

    python3 qa/samples.py app/src/test/resources/samples.zip

writes them as a backup file, which the unit tests restore.
"""
import sys

import ink

DP = ink.DP
SQUARE = 24 * DP  # see PaperPattern.GRID_STEP


class Sheet:
    """One page, written line by line."""

    def __init__(self, seed=11, left=28, top=66, height=24, step=2.5):
        self.pen = ink.Pen(seed)
        self.left, self.y, self.height, self.step = left * DP, top * DP, height * DP, step * SQUARE
        self.strokes, self.regions, self.texts = [], [], []
        self.line_height = self.height * 1.15  # what the app measures, see EqualsSignDetector

    def line(self, text, answer=None, expression=None, matrix=None, state="ACCEPTED", checked=True, color=None):
        """Writes a line. The answer is placed beside the last "=" or, when the line goes on after it, at the end."""
        if color:
            self.pen.color = color
        drawn, end = self.pen.write(text, self.left, self.y, self.height)
        self.pen.color = ink.INK
        self.strokes += drawn
        if answer is not None or matrix is not None:
            first, second, right = self.bars(drawn, text)
            if text.rstrip()[-1] != "=":
                right = end
            middle = (first["points"][0][1] + second["points"][0][1]) / 2
            self.regions.append(ink.region(first, second, (right + 12 * DP, middle), self.line_height, answer, expression=expression, matrix=matrix, state=state, checked=checked))
        self.y += self.step
        return self

    def bars(self, drawn, text):
        before = sum(len(ink.LETTERS[{"-": "−"}.get(c, c)]["strokes"]) for c in text[:text.rindex("=")] if c != " ")
        first, second = drawn[before], drawn[before + 1]
        return first, second, max(p[0] for s in (first, second) for p in s["points"])

    def explained(self, text, note, width=340):
        """A name or a question that ends with "=", with the explanation under it."""
        drawn, _ = self.pen.write(text, self.left, self.y, self.height)
        self.strokes += drawn
        first, second, right = self.bars(drawn, text)
        middle = (first["points"][0][1] + second["points"][0][1]) / 2
        top = -(-(self.y + 0.3 * SQUARE) // SQUARE) * SQUARE
        lines = note.strip().count("\n") + 2
        self.regions.append(ink.region(
            first, second, (right + 12 * DP, middle), self.line_height, None, expression=text.rsplit("=", 1)[0].strip(), checked=False,
            note={"text": note.strip(), "left": self.left, "top": top, "width": width * DP, "height": (lines + 0.5) * SQUARE, "step": SQUARE},
        ))
        return self

    def gap(self, squares):
        self.y += squares * SQUARE
        return self

    def title(self, text):
        self.texts.append(ink.text_item(text, self.left, self.y - 10 * DP, 34 * DP, "caveat"))
        self.y += self.step
        return self

    def page(self):
        return {"strokes": self.strokes, "regions": self.regions, "texts": self.texts}


PYTHAGORAS = """
Statement:
In a right-angled triangle with legs a, b and hypotenuse c, a² + b² = c².
Proof:
The altitude to the hypotenuse cuts c into two parts, p and q.
Both small triangles are similar to the whole one, so
a/c = p/a ⇒ a² = cp
b/c = q/b ⇒ b² = cq
Adding: a² + b² = c(p + q) = c² ∎
"""

PHOTOSYNTHESIS = """
Plants turn light into food: carbon dioxide and water become glucose and oxygen.
6CO₂ + 6H₂O → C₆H₁₂O₆ + 6O₂
• In the light, water is split and energy is stored as ATP and NADPH.
• In the Calvin cycle this energy builds sugar from CO₂.
"""


def homework(pinned=True):
    """A page of sums: the picture of the app, and something to try the solver on."""
    sheet = Sheet(top=88).title("Homework")
    sheet.line("7 × 8 =", "56", "7*8").line("1/2 + 1/3 =", "5/6", "1/2+1/3").line("12(3 + 4) =", "84", "12*(3+4)")
    sheet.line("x² − 5x + 6 = 0", "x = 2, 3", "x^2-5*x+6=0").line("√2 × √8 =", "4", "sqrt(2)*sqrt(8)")
    return {"title": "Homework", "pages": [sheet.page(), {}], "pinned": pinned}


def theorem():
    sheet = Sheet(seed=4, top=100).explained("Pythagoras theorem =", PYTHAGORAS)
    return {"title": "Theorems", "pages": [sheet.page()]}


def library():
    calculus = Sheet(seed=21).line("∫ x² dx =", "x³/3 + C", "", checked=False).line("d/dx sin x =", "cos x", "", checked=False).line("d/dx x³ =", "3x²", "", checked=False)
    quadratics = Sheet(seed=5).line("x² − 5x + 6 = 0", "x = 2, 3", "x^2-5*x+6=0").line("(x − 2)(x − 3) = 0", color=ink.BLUE).line("y = x² − 3")
    trigonometry = Sheet(seed=8).line("sin 30° =", "1/2", "sin(30)").line("tan 45° =", "1", "tan(45)").line("cos 60° =", "1/2", "cos(60)")
    statistics = Sheet(seed=13).line("4, 8, 7, 9, 5, 12").line("mean =", "7.5", "", checked=False).line("range =", "8", "", checked=False)
    biology = Sheet(seed=3, top=78).explained("photosynthesis =", PHOTOSYNTHESIS)
    matrices = Sheet(seed=9).line("det A =", "−2", "", checked=False).line("A × B =", None, "", matrix=[["2", "1"], ["4", "3"]], checked=False)
    return [
        homework(),
        theorem(),
        {"title": "Quadratics", "pages": [quadratics.page(), Sheet(seed=2).line("x² − 4 = 0").page(), {}]},
        {"title": "Calculus", "pages": [calculus.page()]},
        {"title": "Biology", "paper": "RULED", "pages": [biology.page(), {}]},
        {"title": "Trigonometry", "pages": [trigonometry.page()]},
        {"title": "Statistics", "paper": "DOTTED", "pages": [statistics.page(), {}]},
        {"title": "Matrices", "pages": [matrices.page()]},
    ]


def dense_page(count=1100):
    pen = ink.Pen(seed=5)
    strokes = []
    row = 0
    while len(strokes) < count:
        drawn, _ = pen.write("3x + 17y − 42 = 8 (a + b) 95 + 26 =", 20, 90 + row * 78, 52)
        strokes += drawn
        row += 1
    return {"title": "Dense page", "pages": [{"strokes": strokes[:count]}]}


if __name__ == "__main__":
    notes = library()
    for n, note in enumerate(notes):
        note["id"] = f"sample-{n + 1}"
    with open(sys.argv[1], "wb") as handle:
        handle.write(ink.backup(notes))
