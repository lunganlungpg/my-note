"""Baseline walk-through of the app that is on `main` today: screenshots plus known-suspect scenarios."""
import json
import os
import random
import sqlite3
import subprocess
import time

from device import *  # noqa: F401,F403

W, H = screen_size()
log("device", W, H, sh("getprop ro.build.version.sdk").strip(), sh("wm density").strip())


def draw_sum(x0, y0, s):
    """1 + 1 = drawn with straight strokes."""
    line(x0, y0 - s, x0, y0 + s)
    line(x0 + s, y0, x0 + 2 * s, y0)
    line(x0 + 1.5 * s, y0 - 0.5 * s, x0 + 1.5 * s, y0 + 0.5 * s)
    line(x0 + 3 * s, y0 - s, x0 + 3 * s, y0 + s)
    line(x0 + 4 * s, y0 - 0.25 * s, x0 + 5 * s, y0 - 0.22 * s)
    line(x0 + 4 * s, y0 + 0.25 * s, x0 + 5 * s, y0 + 0.28 * s)


adb("logcat", "-c")
log(launch())
shot("01_first_launch")
draw_sum(W * 0.12, H * 0.40, W * 0.07)
time.sleep(2)
shot("02_ink")
if tap("back_to_library_button", desc="library"):
    shot("03_library")
    back()
    log("after Back in library, app in foreground:", foreground())
for tag, name in (("calendar_button", "04_calendar"), ("open_ai_studio_button", "05_ai_studio")):
    if tap(tag, wait=2):
        shot(name)
        back()
if tap("settings_button", wait=1.5):
    shot("06_settings")
    back()
if tap("graph_calculator_button", wait=1.5):
    shot("07_graph")
    back()
if tap("unit_converter_button", wait=1.5):
    shot("08_units")
    back()
if tap("tool_pen_button"):
    shot("09_pen_popover")
    tap("tool_pen_button")
crash_report("walkthrough")

# Idle redraws: a still page should not keep drawing frames.
sh(f"dumpsys gfxinfo {PKG} reset")
time.sleep(6)
frames = [l for l in sh(f"dumpsys gfxinfo {PKG}").splitlines() if "Total frames" in l]
log("frames drawn in 6 s with nothing touched:", frames)

# Last stroke survives a quick kill?
draw_sum(W * 0.12, H * 0.55, W * 0.07)
stop()
launch()
shot("10_after_kill")

# Dark mode, large text, landscape, small phone, tablet
sh("cmd uimode night yes"); time.sleep(3)
shot("11_dark_mode")
sh("cmd uimode night no"); time.sleep(2)
sh("settings put system font_scale 1.6"); time.sleep(3)
shot("12_font_160")
tap("settings_button", wait=1.5); shot("13_font_160_settings"); back()
sh("settings put system font_scale 1.0"); time.sleep(2)
sh("settings put system accelerometer_rotation 0; settings put system user_rotation 1"); time.sleep(4)
shot("14_landscape")
tap("settings_button", wait=1.5); shot("15_landscape_settings"); back()
tap("graph_calculator_button", wait=1.5); shot("16_landscape_graph"); back()
sh("settings put system user_rotation 0"); time.sleep(3)
for name, size, dpi in (("17_small_phone", "720x1280", 320), ("18_tablet", "1600x2560", 320)):
    sh(f"wm size {size}; wm density {dpi}"); time.sleep(4)
    shot(name)
    if tap("back_to_library_button", desc="library", wait=1.5):
        shot(name + "_library")
        back()
sh("wm size reset; wm density reset"); time.sleep(3)
crash_report("form_factors")

# Dense page: what happens once one page's ink passes Android's 2 MB row limit?
adb("root"); time.sleep(3); adb("wait-for-device")
stop()
db = f"/data/data/{PKG}/databases/livemaths_notes.db"
for suffix in ("", "-wal", "-shm"):
    adb("pull", db + suffix, "notes.db" + suffix)
if os.path.exists("notes.db"):
    con = sqlite3.connect("notes.db")
    con.execute("PRAGMA wal_checkpoint(TRUNCATE)")
    random.seed(7)
    strokes = []
    for i in range(1100):
        x, y = 40 + (i % 40) * 25, 300 + (i // 40) * 60
        pts = [{"x": x + k * 0.61 + random.random(), "y": y + random.random() * 30, "t": 1765600000000 + k} for k in range(44)]
        xs = [p["x"] for p in pts]; ys = [p["y"] for p in pts]
        strokes.append({"id": f"s{i}", "points": pts, "color": -15065821, "width": 5.0,
                        "minX": min(xs), "minY": min(ys), "maxX": max(xs), "maxY": max(ys)})
    blob = json.dumps(strokes, separators=(",", ":"))
    con.execute("UPDATE note_pages SET strokesJson=? WHERE rowid=(SELECT MAX(rowid) FROM note_pages)", (blob,))
    con.commit(); con.execute("PRAGMA journal_mode=DELETE"); con.close()
    log("dense page JSON bytes:", len(blob), "strokes:", len(strokes))
    owner = sh(f"stat -c %u:%g /data/data/{PKG}").strip()
    sh(f"rm -f {db}-wal {db}-shm")
    adb("push", "notes.db", db)
    sh(f"chown {owner} {db}; chmod 660 {db}; restorecon {db}")
    adb("logcat", "-c")
    launch(6)
    shot("19_dense_page")
    log("dense page: app in foreground:", foreground())
    crash_report("dense_page")
    tap("back_to_library_button", desc="library", wait=2)
    shot("20_dense_library")
    log("dense library: app in foreground:", foreground())
    crash_report("dense_library")

# Random taps
sh(f"pm clear {PKG}")
launch()
out = sh(f"monkey -p {PKG} -s 42 --throttle 40 --pct-syskeys 0 --pct-appswitch 0 --ignore-security-exceptions -v 4000", timeout=420)
log("monkey:", [l for l in out.splitlines() if "CRASH" in l or "ANR" in l or "Events injected" in l][:8])
shot("21_after_monkey")
crash_report("monkey")
