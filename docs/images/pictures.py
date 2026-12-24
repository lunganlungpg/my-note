"""Makes the framed pictures on the project page from those that WholeAppTest draws.

    pip install pillow
    ./gradlew :app:testDebugUnitTest --tests '*WholeAppTest*'
    python docs/images/pictures.py app/build/looks docs/images
"""
import sys
from pathlib import Path
from PIL import Image, ImageDraw

LOOKS, OUT = Path(sys.argv[1]), Path(sys.argv[2])
INK = (38, 42, 52, 255)


def framed(path, width, corner, edge):
    """The picture with round corners inside a thin dark frame, on nothing, so it looks right on a light and a dark page."""
    image = Image.open(path).convert("RGB")
    image = image.resize((width, round(image.height * width / image.width)), Image.LANCZOS)
    big = 4
    size = (image.width + 2 * edge, image.height + 2 * edge)

    def rounded(box, radius):
        mask = Image.new("L", (size[0] * big, size[1] * big), 0)
        ImageDraw.Draw(mask).rounded_rectangle([v * big for v in box], radius * big, fill=255)
        return mask.resize(size, Image.LANCZOS)

    out = Image.new("RGBA", size, (0, 0, 0, 0))
    out.paste(Image.new("RGBA", size, INK), (0, 0), rounded((0, 0, size[0] - 1, size[1] - 1), corner + edge))
    sheet = Image.new("RGBA", size, (0, 0, 0, 0))
    sheet.paste(image, (edge, edge))
    out.paste(sheet, (0, 0), rounded((edge, edge, size[0] - edge - 1, size[1] - edge - 1), corner))
    return out


OUT.mkdir(parents=True, exist_ok=True)
for name, source, width, corner, edge in (
    ("page", "phone_01_page", 540, 40, 9),
    ("theorem", "theorem_01_page", 540, 40, 9),
    ("notes", "phone_06_notes", 540, 40, 9),
    ("maths", "phone_03_calculator", 540, 40, 9),
    ("tablet", "wide_03_calculator", 1500, 34, 14),
):
    picture = framed(LOOKS / f"{source}.png", width, corner, edge)
    target = OUT / f"{name}.png"
    picture.save(target, optimize=True)
    print(name, picture.size, round(target.stat().st_size / 1024), "KB")
