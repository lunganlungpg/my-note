"""Makes handwriting and backup files for the tests, in the same formats as the app (InkCodec, NoteBackup)."""
import io
import json
import math
import random
import struct
import time
import uuid
import zipfile
import zlib

DP = 2.625  # page units per dp, see PageSpace.REFERENCE_DENSITY
INK = 0xFF1E293B
BLUE = 0xFF1D4ED8
RED = 0xFFDC2626


class Pen:
    """Writes text with single-line letters, softened and slightly uneven like a real hand."""

    def __init__(self, seed=7, color=INK, width=6.0, slant=0.1):
        from HersheyFonts import HersheyFonts
        self.random = random.Random(seed)
        self.color, self.width, self.slant = color, width, slant
        self.font = HersheyFonts()
        self.font.load_default_font("futural")
        self.clock = 1_700_000_000_000

    def stroke(self, points, **extra):
        out = []
        for i, (x, y) in enumerate(points):
            self.clock += 8
            speed = math.dist(points[i], points[i - 1]) if i else 0
            pressure = 0.62 + 0.2 * math.sin(math.pi * i / max(1, len(points) - 1)) - min(0.2, speed / 160)
            out.append((x, y, self.clock, max(0.25, min(0.95, pressure))))
        self.clock += 120
        return {"id": str(uuid.UUID(int=self.random.getrandbits(128))), "points": out, "color": self.color, "width": self.width, **extra}

    def soften(self, points):
        """Rounds corners and adds enough points to look drawn, not plotted."""
        dense = []
        for a, b in zip(points, points[1:]):
            steps = max(1, int(math.dist(a, b) / 5))
            dense += [(a[0] + (b[0] - a[0]) * k / steps, a[1] + (b[1] - a[1]) * k / steps) for k in range(steps)]
        dense.append(points[-1])
        for _ in range(4):
            dense = [dense[0]] + [
                ((p[0] + 2 * q[0] + r[0]) / 4, (p[1] + 2 * q[1] + r[1]) / 4) for p, q, r in zip(dense, dense[1:], dense[2:])
            ] + [dense[-1]]
        wobble = [self.random.uniform(0, 6.28) for _ in range(2)]
        return [(x + 0.7 * math.sin(i / 7 + wobble[0]), y + 0.7 * math.sin(i / 9 + wobble[1])) for i, (x, y) in enumerate(dense)]

    def write(self, text, x, y, height=72):
        """@return strokes, and where the next letter would go. y is the baseline."""
        strokes = []
        for ch in text:
            self.font.normalize_rendering(height)
            if ch == " ":
                x += height * 0.36
                continue
            if ch in "²³":
                small, x = self.write("2" if ch == "²" else "3", x, y - height * 0.52, height * 0.6)
                strokes += small
                continue
            if ch == "√":
                strokes.append(self.stroke(self.soften([
                    (x, y - height * 0.45), (x + height * 0.14, y - height * 0.5), (x + height * 0.3, y), (x + height * 0.5, y - height * 1.12), (x + height * 1.15, y - height * 1.14),
                ])))
                x += height * 0.52
                continue
            ch = {"×": "x", "−": "-"}.get(ch, ch)
            if ch == "=":
                w = height * self.random.uniform(0.62, 0.7)
                for dy in (0.62, 0.36):
                    tilt = self.random.uniform(-2, 2)
                    strokes.append(self.stroke(self.soften([(x, y - height * dy + tilt), (x + w / 2, y - height * dy), (x + w, y - height * dy - tilt)])))
                x += w + height * 0.2
                continue
            lines = [[(px, py) for px, py in line] for line in self.font.strokes_for_text(ch)]
            if not lines:
                continue
            scale = self.random.uniform(0.95, 1.05)
            lift = self.random.uniform(-0.03, 0.03) * height
            left = min(px for line in lines for px, _ in line)
            right = max(px for line in lines for px, _ in line)
            for line in lines:
                pts = [(x + (px - left) * scale + py * self.slant * 0.6, y - py * scale + lift) for px, py in line]
                strokes.append(self.stroke(self.soften(pts) if len(pts) > 1 else pts))
            x += (right - left) * scale + height * 0.17
        return strokes, x


def _varint(value):
    out = bytearray()
    while value > 0x7F:
        out.append(value & 0x7F | 0x80)
        value >>= 7
    out.append(value)
    return bytes(out)


def _signed(value):
    return _varint(value << 1 if value >= 0 else (-value << 1) - 1)


def encode(strokes):
    """InkCodec format, version 1."""
    out = bytearray(b"LMI\x01")
    out += _varint(len(strokes))
    for s in strokes:
        name = s["id"].encode()
        flags = (1 if s.get("highlighter") else 0) | (2 if s.get("calligraphy") else 0) | 8
        out += _varint(len(name)) + name + bytes([flags])
        out += struct.pack(">I", s["color"] & 0xFFFFFFFF) + struct.pack(">f", s["width"]) + _varint(len(s["points"]))
        lx = ly = lt = 0
        for x, y, t, _ in s["points"]:
            qx, qy = round(x * 16), round(y * 16)
            out += _signed(qx - lx) + _signed(qy - ly) + _signed(t - lt)
            lx, ly, lt = qx, qy, t
        out += bytes(round(p * 255) for _, _, _, p in s["points"])
    return bytes(out) + struct.pack(">I", zlib.crc32(bytes(out)) & 0xFFFFFFFF)


def region(first, second, anchor, line_height, answer, state="ACCEPTED", expression=None, matrix=None, checked=True, provider="Gemini · 3.5 Flash Lite"):
    return {
        "id": str(uuid.uuid4()), "eqFirstId": first["id"], "eqSecondId": second["id"], "anchorX": anchor[0], "anchorY": anchor[1],
        "lineHeight": line_height, "state": state, "answerText": answer, "isMatrix": matrix is not None, "matrixRows": matrix or [],
        "strokeHash": "", "clusteredStrokeIds": [], "hasRightHandSide": False, "expression": expression, "checkedOnDevice": checked,
        "solvedByProvider": provider,
    }


def text_item(text, x, y, size=22 * DP, font="caveat", color=INK):
    signed = color - (1 << 32) if color >= 1 << 31 else color
    return {
        "id": str(uuid.uuid4()), "text": text, "anchorX": x, "anchorY": y, "fontSizePx": size, "colorArgb": signed, "fontId": font,
        "minX": x, "minY": y - size, "maxX": x + size * len(text) * 0.5, "maxY": y + size, "wrapWidth": None,
    }


def backup(notes):
    """@param notes list of dicts with title, paper, pages; a page is {strokes, regions, texts}."""
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w", zipfile.ZIP_DEFLATED) as archive:
        index = []
        now = int(time.time() * 1000) + 120_000  # newer than anything on the device, so it opens first
        for n, note in enumerate(notes):
            pages = []
            for page in note["pages"]:
                page_id = str(uuid.uuid4())
                archive.writestr(f"ink/{page_id}.ink", encode(page.get("strokes", [])))
                pages.append({"id": page_id, "answers": json.dumps(page.get("regions", [])), "text": json.dumps(page.get("texts", []))})
            index.append({
                "id": note.get("id", str(uuid.uuid4())), "title": note["title"], "createdAt": now - n * 86_400_000, "updatedAt": note.get("time", now - n * 3_600_000),
                "paper": note.get("paper", "GRID"), "daily": note.get("daily"), "pinned": note.get("pinned", False), "lastPage": 0, "pages": pages,
            })
        archive.writestr("backup.json", json.dumps({"format": 1, "app": "LiveMaths Note", "createdAt": now, "notes": index}))
    return buffer.getvalue()
