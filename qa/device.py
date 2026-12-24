"""Small adb helpers shared by the emulator QA scripts. Standard library only."""
import os
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PKG = os.environ.get("QA_PKG", "com.aistudio.livemathsnote.kxmpzr")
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


class Node:
    def __init__(self, element):
        self.id = element.get("resource-id", "")
        self.text = element.get("text", "")
        self.desc = element.get("content-desc", "")
        self.enabled = element.get("enabled") == "true"
        nums = [int(n) for n in re.findall(r"-?\d+", element.get("bounds", "[0,0][0,0]"))]
        self.box = tuple(nums[:4])

    @property
    def center(self):
        left, top, right, bottom = self.box
        return (left + right) // 2, (top + bottom) // 2


def nodes(retries=3):
    for _ in range(retries):
        sh("rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml")
        raw = adb("exec-out", "cat", "/sdcard/u.xml")
        start = raw.find("<?xml")
        if start >= 0:
            try:
                return [Node(e) for e in ET.fromstring(raw[start:]).iter("node")]
            except ET.ParseError:
                pass
        time.sleep(0.6)
    log("  ! uiautomator dump failed")
    return []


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
            log("  ! not found:", tag or text or desc)
        return False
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


def launch(wait=5.0):
    result = sh(f"am start -W -n {ACTIVITY}")
    time.sleep(wait)
    return result


def stop():
    sh(f"am force-stop {PKG}")
    time.sleep(0.6)


def foreground():
    return PKG in sh("dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity'")


def line(x1, y1, x2, y2, ms=90, source=""):
    sh(f"input {source} swipe {int(x1)} {int(y1)} {int(x2)} {int(y2)} {ms}")


def crash_report(label):
    text = adb("logcat", "-d", "-v", "time", timeout=120)
    lines = text.splitlines()
    hits = [i for i, l in enumerate(lines) if "FATAL EXCEPTION" in l or "ANR in " + PKG in l]
    with open(os.path.join(OUT, f"logcat_{label}.txt"), "w") as handle:
        for i in hits:
            handle.write("\n".join(lines[i:i + 45]) + "\n-----\n")
        if not hits:
            handle.write("no crash or ANR\n")
    log(f"[{label}] crashes/ANRs:", len(hits))
    adb("logcat", "-c")
    return len(hits)
