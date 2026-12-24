"""Temporary: starts the app without some of its drawing and sees whether the emulator lives on."""
import os
import subprocess
import time

from device import *  # noqa: F401,F403

off = os.environ["OFF"]
launch(4, qa_key="AIzaSyFAKEKEYFORTESTS0123456789", qa_off=off)
for second in range(10):
    alive = adb("get-state", timeout=15).strip()
    log(off, second * 4, "s:", alive)
    if alive != "device":
        break
    time.sleep(4)
if alive == "device":
    show("first", 700)
    # A little life: pick tools, open a panel, go to the notes
    for tag in ("tool_eraser", "tool_pen", "tool_pen", "panel_close", "maths_button", "panel_close", "open_library_button"):
        tap(tag)
    show("later", 700)
log("RESULT", off, "=>", "alive" if adb("get-state", timeout=15).strip() == "device" else "GONE")
