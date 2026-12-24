"""A stand-in for the AI services, so the whole app can be tested without a key, costs or luck.

It speaks the parts of the Gemini API that the app uses. Answers to maths come from a queue that the test fills;
every picture it receives is kept, to see what a real model would have been shown.
"""
import base64
import json
import os
import threading
import time
from collections import deque
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = 8099
BASE = f"http://10.0.2.2:{PORT}"  # the computer, seen from the emulator
OUT = os.environ.get("QA_OUT", "qa-out")

answers = deque()      # dicts for the solver, or ints to fail with that HTTP status
files = {}             # path -> bytes, for backups
log = []               # (kind, model) of every request
delay = {"seconds": 0.35}
_lock = threading.Lock()
_pictures = [0]

DIAGRAM = {
    "title": "Unit circle", "subtitle": "sin 30° = 1/2", "caption": "A unit circle with the angle 30° marked.", "bg_top": "#F8FAFC", "bg_bottom": "#EEF2FF",
    "shapes": [
        {"type": "line", "x1": 250, "y1": 500, "x2": 950, "y2": 500, "stroke": "#334155", "stroke_width": 3},
        {"type": "line", "x1": 600, "y1": 180, "x2": 600, "y2": 830, "stroke": "#334155", "stroke_width": 3},
        {"type": "circle", "cx": 600, "cy": 500, "r": 260, "fill": "none", "stroke": "#2563EB", "stroke_width": 5},
        {"type": "arrow", "x1": 600, "y1": 500, "x2": 825, "y2": 370, "stroke": "#E11D48", "stroke_width": 6},
        {"type": "line", "x1": 825, "y1": 370, "x2": 825, "y2": 500, "stroke": "#0D9488", "stroke_width": 5, "dashed": True},
        {"type": "text", "x": 905, "y": 440, "text": "sin 30°", "size": 30, "color": "#0D9488", "bold": True, "align": "center"},
        {"type": "text", "x": 690, "y": 480, "text": "30°", "size": 26, "color": "#0F172A", "align": "center"},
    ],
}
CHAT = "**Line 2 has a slip.** You wrote 12 × 7 = 82.\n\n- 12 × 7 = 84\n- So 84 + 5 = 89\n\nEverything else is right."
PROOF = """**Statement:** In a right-angled triangle with legs a, b and hypotenuse c, $a^2 + b^2 = c^2$.

**Proof:** The altitude to the hypotenuse cuts c into two parts, p and q.
Both small triangles are similar to the whole one, so
- a/c = p/a ⇒ a^2 = cp
- b/c = q/b ⇒ b^2 = cq

Adding both: a^2 + b^2 = c(p + q) = c^2 ∎"""
SHORT_PROOF = "In a right-angled triangle a^2 + b^2 = c^2.\nThe altitude to c makes two triangles similar to the whole one; adding their proportions gives the result."
PIXEL = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="


def _keep_picture(data, kind):
    with _lock:
        _pictures[0] += 1
        n = _pictures[0]
    os.makedirs(OUT, exist_ok=True)
    with open(os.path.join(OUT, f"sent_{n:02d}_{kind}.jpg"), "wb") as handle:
        handle.write(base64.b64decode(data))


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def _send(self, status, body, kind="application/json"):
        data = body if isinstance(body, bytes) else json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        if self.path in files:
            return self._send(200, files[self.path], "application/zip")
        if "/models" in self.path:
            log.append(("list", ""))
            names = ["gemini-3.5-flash-lite", "gemini-4-hydrogen", "gemini-helium", "gemini-embedding-2", "gemini-3.1-flash-image"]
            return self._send(200, {"models": [{"name": f"models/{n}", "supportedGenerationMethods": ["generateContent"]} for n in names]})
        self._send(404, {"error": {"message": "not found", "status": "NOT_FOUND"}})

    def do_POST(self):
        raw = self.rfile.read(int(self.headers.get("Content-Length", 0)))
        body = json.loads(raw or b"{}")
        if self.headers.get("x-goog-api-key", "").endswith("BAD"):
            log.append(("refused key", ""))
            return self._send(400, {"error": {"code": 400, "message": "API key not valid. Please pass a valid API key.", "status": "INVALID_ARGUMENT", "details": [{"reason": "API_KEY_INVALID"}]}})
        model = self.path.split("/models/")[-1].split(":")[0]
        text = json.dumps(body)
        picture = next((p["inlineData"]["data"] for c in body.get("contents", []) for p in c["parts"] if "inlineData" in p), None)
        time.sleep(delay["seconds"])
        if self.path.endswith("/interactions"):
            return self._send(200, {"id": "i1", "status": "completed", "steps": [{"type": "model_output", "content": [{"type": "image", "mime_type": "image/png", "data": PIXEL}]}]})
        if "sum in the image" in text:
            kind, reply = "probe", "56"
        elif "drawn in bright RED" in text:
            kind = "solve"
            with _lock:
                queued = answers.popleft() if answers else {"read_as": "7*8", "answer_text": "56"}
            if isinstance(queued, int):
                log.append((f"error {queued}", model))
                return self._send(queued, {"error": {"code": queued, "message": "The model is overloaded.", "status": "UNAVAILABLE"}})
            reply = json.dumps({"needs_note": False, "is_definition": False, "is_matrix": False, "matrix_rows": [], "error": None, **queued})
        elif "student's notebook" in text:
            kind, reply = "explain", SHORT_PROOF if "at most 60 words" in text else PROOF
        elif "copy out handwritten words" in text:
            kind, reply = "ocr", json.dumps({"readable": True, "text": "Hello maths"})
        elif "graphing calculator" in text:
            kind, reply = "graph", json.dumps({"readable": True, "equations": ["y = x^2 - 3"]})
        elif "clear study diagrams" in text:
            kind, reply = "diagram", json.dumps(DIAGRAM)
        elif "google_search" in text:
            kind, reply = "search", "The theorem is named after Pythagoras, but Babylonian tablets used it a thousand years earlier."
        elif "Write a clear report" in text:
            kind, reply = "report", "Short answer\nIt was known long before Pythagoras.\n\nEvidence\n- The tablet Plimpton 322 lists such triples.\n\nStill uncertain\nWho proved it first."
        else:
            kind, reply = "chat", CHAT
        log.append((kind, model))
        if picture:
            _keep_picture(picture, kind)
        candidate = {"content": {"role": "model", "parts": [{"text": reply}]}, "finishReason": "STOP"}
        if kind == "search":
            candidate["groundingMetadata"] = {"groundingChunks": [{"web": {"uri": "https://example.org/plimpton-322", "title": "example.org"}}]}
        self._send(200, {"candidates": [candidate]})


def start():
    server = ThreadingHTTPServer(("0.0.0.0", PORT), Handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    return server
