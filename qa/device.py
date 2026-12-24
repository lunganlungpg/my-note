"""Small adb helpers shared by the emulator QA scripts."""
import base64
import io
import os
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PKG = os.environ.get("QA_PKG", "io.github.lunganlungpg.livemaths.qa")
ACTIVITY = f"{PKG}/com.example.MainActivity"
OUT = os.environ.get("QA_OUT", "qa-out")
os.makedirs(OUT, exist_ok=True)
LOG = open(os.path.join(OUT, "steps.txt"), "a", buffering=1)


def log(*parts):
    line = " ".join(str(p) for p in parts)
    print(line, flush=True)
    LOG.write(line + "\n")


def adb(*args, timeout=90, binary=False):
    try:
        done = subprocess.run(["adb", *args], capture_output=True, timeout=timeout)
    except subprocess.TimeoutExpired:
        log("TIMEOUT adb", *args)
        return b"" if binary else ""
    return done.stdout if binary else (done.stdout + done.stderr).decode("utf-8", "replace")


def sh(command, timeout=90):
    return adb("shell", command, timeout=timeout)


def shot(name):
    data = adb("exec-out", "screencap", "-p", binary=True)
    with open(os.path.join(OUT, f"{name}.png"), "wb") as handle:
        handle.write(data)


def cut_off_at():
    """Up to Android 10 uiautomator cuts everything off where the navigation bar would be, though it is hidden."""
    if int(sh("getprop ro.build.version.sdk").strip() or 0) >= 30:
        return None
    size = re.search(r" app=(\d+)x(\d+)", sh("dumpsys window displays"))
    return size and (int(size[1]), int(size[2]))


class Node:
    cut = None

    def __init__(self, element):
        self.id = element.get("resource-id", "")
        self.text = element.get("text", "")
        self.desc = element.get("content-desc", "")
        self.enabled = element.get("enabled") == "true"
        self.focused = element.get("focused") == "true"
        nums = [int(n) for n in re.findall(r"-?\d+", element.get("bounds", "[0,0][0,0]"))]
        self.box = tuple(nums[:4])

    def holds(self, x, y):
        left, top, right, bottom = self.box
        return left <= x <= right and top <= y <= bottom

    @property
    def center(self):
        left, top, right, bottom = self.box
        x, y = (left + right) // 2, (top + bottom) // 2
        if self.cut and right == self.cut[0] and right - left < (bottom - top) // 2:
            x = left + (bottom - top) // 2  # a square button
        if self.cut and bottom == self.cut[1] and bottom - top < 90:
            y = top + 63  # a line of a menu
        return x, y


def nodes(retries=3):
    Node.cut = cut_off_at()
    for _ in range(retries):
        began = time.time()
        sh("rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml")
        if time.time() - began > 8:
            # The tool waits until nothing moves any more. Taking this long means that something never stops moving.
            log(f"  ! the screen took {time.time() - began:.0f} s to come to rest")
        raw = adb("exec-out", "cat", "/sdcard/u.xml")
        start = raw.find("<?xml")
        if start >= 0:
            try:
                return [Node(e) for e in ET.fromstring(raw[start:]).iter("node")]
            except ET.ParseError:
                pass
        time.sleep(0.6)
    log("  ! uiautomator dump failed")
    still_there()
    return []


def still_there():
    """Without a phone every further step would only fail slowly. Says what the computer knows about its end."""
    if adb("get-state", timeout=20).strip().endswith("device"):
        return
    log("The emulator is gone.")
    for command in ("free -m", "ps -eo rss,etime,comm --sort=-rss | head -6", "sudo -n dmesg | tail -25"):
        log(subprocess.run(command, shell=True, capture_output=True, text=True).stdout)
    raise PhoneGone()


class PhoneGone(Exception):
    pass


def memory(label=""):
    """Megabytes used by the emulator on this computer, and by the app inside it."""
    host = subprocess.run("ps -eo rss,comm --sort=-rss | grep -m1 qemu", shell=True, capture_output=True, text=True).stdout.split()
    summary = sh(f"dumpsys meminfo -s {PKG}")
    parts = {key.strip(): int(value) // 1024 for key, value in re.findall(r"^\s*(Java Heap|Native Heap|Graphics|TOTAL|TOTAL PSS):\s+(\d+)", summary, re.M)}
    log(f"memory {label}: emulator {int(host[0]) // 1024 if host else '?'} MB, app {parts}")


def visible():
    """What is on the screen, in one line, for the log."""
    seen = [node.id.split("/")[-1] or node.text[:24] or node.desc[:24] for node in nodes(1)]
    return ", ".join(dict.fromkeys(name for name in seen if name))[:500]


def show(name, height=560):
    """Puts a small screenshot into the log itself, where it can be looked at while other phones are still busy."""
    try:
        from PIL import Image
        picture = Image.open(io.BytesIO(adb("exec-out", "screencap", "-p", binary=True))).convert("RGB")
        picture.thumbnail((height, height))
        data = io.BytesIO()
        picture.save(data, "JPEG", quality=45)
        print(f"PICTURE {name} {base64.b64encode(data.getvalue()).decode()}", flush=True)
    except Exception as error:
        log("  ! no picture:", error)


def find(tag=None, text=None, desc=None):
    for node in nodes():
        if tag and node.id.split("/")[-1] == tag:
            return node
        if text and text.lower() in node.text.lower():
            return node
        if desc and desc.lower() in node.desc.lower():
            return node
    return None


def tap(tag=None, text=None, desc=None, wait=0.9, quiet=False):
    node = find(tag, text, desc)
    if node is None:
        if not quiet:
            log("  ! not found:", tag or text or desc, "| on the screen:", visible())
        return False
    if node.box[2] <= node.box[0] or node.box[3] <= node.box[1]:
        # Further down in a list: move the list first
        width, height = screen_size()
        line(width * 0.5, height * 0.8, width * 0.5, height * 0.5, 300)
        time.sleep(1.2)
        node = find(tag, text, desc) or node
    x, y = node.center
    sh(f"input tap {x} {y}")
    time.sleep(wait)
    return True


def back(wait=0.8):
    sh("input keyevent 4")
    time.sleep(wait)


def screen_size():
    match = re.findall(r"(\d+)x(\d+)", sh("wm size"))
    return tuple(int(v) for v in match[-1])


def launch(wait=3.0, **extras):
    options = " ".join(f"--es {key} '{value}'" for key, value in extras.items())
    result = sh(f"am start -W -n {ACTIVITY} {options}")
    time.sleep(wait)
    return result


def stop():
    sh(f"am force-stop {PKG}")
    time.sleep(0.6)


def foreground():
    return PKG in sh("dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity'")


def line(x1, y1, x2, y2, ms=90, source=""):
    sh(f"input {source} swipe {int(x1)} {int(y1)} {int(x2)} {int(y2)} {ms}")


def path(points, step_ms=0):
    """One continuous stroke through several points. Needs Android 11 or later."""
    (x0, y0), rest = points[0], points[1:]
    parts = [f"input motionevent DOWN {int(x0)} {int(y0)}"]
    parts += [f"input motionevent MOVE {int(x)} {int(y)}" for x, y in rest]
    parts.append(f"input motionevent UP {int(rest[-1][0])} {int(rest[-1][1])}")
    sh("; ".join(parts), timeout=180)


# Digits and signs as straight lines in a 1 × 1 box, enough to look like writing to the app
SEGMENTS = {
    "1": [(0.5, 0, 0.5, 1)],
    "2": [(0, 0.1, 0.6, 0), (0.6, 0, 0.6, 0.45), (0.6, 0.45, 0, 1), (0, 1, 0.7, 1)],
    "7": [(0, 0, 0.7, 0), (0.7, 0, 0.25, 1)],
    "8": [(0.35, 0, 0.05, 0.25), (0.05, 0.25, 0.65, 0.75), (0.65, 0.75, 0.35, 1), (0.35, 1, 0.05, 0.75), (0.05, 0.75, 0.65, 0.25), (0.65, 0.25, 0.35, 0)],
    "+": [(0.05, 0.55, 0.65, 0.55), (0.35, 0.25, 0.35, 0.85)],
    "x": [(0.1, 0.35, 0.6, 0.85), (0.6, 0.35, 0.1, 0.85)],
    "=": [(0.05, 0.42, 0.7, 0.42), (0.05, 0.68, 0.7, 0.68)],
}


def draw(text, x, y, size):
    """Writes text with its top left corner at x, y. @return x after the last letter."""
    for ch in text:
        if ch != " ":
            for x1, y1, x2, y2 in SEGMENTS[ch]:
                line(x + x1 * size, y + y1 * size, x + x2 * size, y + y2 * size, 70)
        x += size * (0.5 if ch == " " else 0.95)
    return x


def crash_report(label):
    text = adb("logcat", "-d", "-v", "time", timeout=120)
    lines = text.splitlines()
    # Only this app: old Android versions crash some of their own apps by themselves
    hits = [i for i, l in enumerate(lines) if ("FATAL EXCEPTION" in l and any(PKG in after for after in lines[i:i + 4])) or "ANR in " + PKG in l]
    with open(os.path.join(OUT, f"logcat_{label}.txt"), "w") as handle:
        for i in hits:
            handle.write("\n".join(lines[i:i + 45]) + "\n-----\n")
        if not hits:
            handle.write("no crash or ANR\n")
    log(f"[{label}] crashes/ANRs:", len(hits))
    adb("logcat", "-c")
    return len(hits)
