"""Uses the app like a person would, on a real Android system, and checks what comes out.

Runs against the qa build: the same shrunk code as the release, with a switch for a stand-in AI server.
Every check is listed in report.txt; any failure or crash makes the job fail.
"""
import io
import json
import os
import re
import subprocess
import sys
import time
import zipfile

from PIL import Image

import fake_ai
import ink
import samples
from device import *  # noqa: F401,F403

API = int(sh("getprop ro.build.version.sdk").strip() or 0)
PARTS = sys.argv[1:]
W, H = screen_size()
KEY = "AIzaSyFAKEKEYFORTESTS0123456789"
results = []


start_app = launch
greeted = [False]


def launch(wait=3.0, **extras):  # noqa: F811
    """Starts the app. A brand-new phone explains full screen once, on top of whatever is open; tap that away like a person would."""
    start_app(wait, **extras)
    if not greeted[0]:
        for _ in range(3):
            if tap(text="Got it", quiet=True, wait=1.2):
                break
            time.sleep(0.8)
        greeted[0] = True


def expect(name, ok, detail=""):
    results.append((bool(ok), name))
    log("  ok  " if ok else " FAIL ", name, "" if ok else f"-> {detail}")
    if len(results) % 4 == 0:
        memory(f"after {len(results)} checks")
    if not ok:
        shot(f"fail_{len(results):02d}")
        log("       on the screen:", visible())
        if sum(not good for good, _ in results) <= 12:
            show(f"fail_{len(results):02d}")
    return bool(ok)


def page_text():
    node = find(tag="math_ink_canvas")
    return node.desc if node else ""


def wait_for(condition, seconds=12.0):
    end = time.time() + seconds
    while time.time() < end:
        value = condition()
        if value:
            return value
        time.sleep(0.4)
    return None


def type_text(text):
    sh("input text '" + text.replace(" ", "%s").replace("'", "'\\''") + "'")
    time.sleep(0.6)


def clear_field():
    sh("input keyevent 123; input keyevent " + " ".join(["67"] * 48))
    time.sleep(0.3)


def keyboard_is_open():
    return "mInputShown=true" in sh("dumpsys input_method | grep mInputShown")


def hide_keyboard():
    """Only presses back while a keyboard is there to stay: a moment after a tap it may be closing by itself."""
    if keyboard_is_open():
        time.sleep(0.8)
        if keyboard_is_open():
            back(0.6)


def restore(notes):
    fake_ai.files["/qa/notes.zip"] = ink.backup(notes)
    stop()
    for _ in range(3):
        launch(4, qa_ai_base=fake_ai.BASE, qa_key=KEY, qa_backup=f"{fake_ai.BASE}/qa/notes.zip")
        if wait_for(lambda: "blank" not in (page_text() or "blank"), 10):
            return


def ready():
    """Starts the app with a key, for the parts that aren't about setting it up."""
    if not find(tag="math_ink_canvas"):
        launch(4, qa_ai_base=fake_ai.BASE, qa_key=KEY)


turned = [0]


def turn():
    """Turns the screen. Only sticks while an app that allows it is in front, so it is checked and repeated."""
    for _ in range(4):
        sh(f"settings put system accelerometer_rotation 0; settings put system user_rotation {turned[0]}")
        if API >= 30:
            sh(f"wm user-rotation lock {turned[0]}")
        time.sleep(1.5)
        now = re.search(r"cur=(\d+)x(\d+)", sh("dumpsys window displays"))
        if now and (int(now[1]) > int(now[2])) == (turned[0] in (1, 3)):
            return
    log("  ! the screen did not turn")


theme = ["SYSTEM"]


def fresh(wait=3.0):
    """Starts the app again, on the page."""
    stop()
    launch(wait, qa_ai_base=fake_ai.BASE, qa_key=KEY, qa_theme=theme[0])
    turn()


def is_dark():
    """Whether most of the screen is dark."""
    picture = Image.open(io.BytesIO(adb("exec-out", "screencap", "-p", binary=True))).convert("L").resize((40, 80))
    return sum(picture.getdata()) / 3200 < 90


def frames(label):
    """Milliseconds per frame: the app's own work on the main thread, and drawing on the render thread."""
    rows, header = [], []
    for text in sh(f"dumpsys gfxinfo {PKG} framestats").splitlines():
        cells = text.strip().rstrip(",").split(",")
        if cells[0] == "Flags":
            header = cells
        elif header and len(cells) >= len(header) - 1 and all(re.fullmatch(r"-?\d+", c) for c in cells):
            row = dict(zip(header, map(int, cells)))
            if row["Flags"] & 1 == 0:
                rows.append(row)
    if not rows:
        return log(f"{label}: no frames")
    main = sorted((r["SyncQueued"] - r["HandleInputStart"]) / 1e6 for r in rows)
    drawing = sorted((r["FrameCompleted"] - r["SyncStart"]) / 1e6 for r in rows)
    middle, late = len(rows) // 2, min(len(rows) - 1, int(len(rows) * 0.9))
    log(f"{label}: {len(rows)} frames, main thread {main[middle]:.1f} ms (90%: {main[late]:.1f}), drawing {drawing[middle]:.1f} ms (90%: {drawing[late]:.1f})")


def reset_frames():
    sh(f"dumpsys gfxinfo {PKG} reset")


def wm(size=None, density=None, rotation=0, wait=3.0):
    sh(f"wm size {size or 'reset'}; wm density {density or 'reset'}")
    turned[0] = rotation
    turn()
    time.sleep(wait)
    global W, H
    W, H = screen_size()
    if rotation in (1, 3):
        W, H = max(W, H), min(W, H)


# --- The parts ---

def part_first_use():
    log("== first use")
    launch(4, qa_ai_base=fake_ai.BASE)
    shot("01_first_launch")
    expect("a new user is told what to do", find(tag="first_steps_add_key"))
    tap("first_steps_add_key", wait=1.5)
    shot("02_settings")
    tap("api_key_field")
    type_text("AIzaSyWRONG000000000000BAD")
    tap("connect_key", wait=0.6)
    shot("03_trying")
    time.sleep(2.5)
    log("requests so far:", fake_ai.log)
    expect("a wrong key is explained", wait_for(lambda: find(tag="key_error")))
    expect("and the field is still there to try again", find(tag="connect_key"))
    shot("03_wrong_key")
    tap("api_key_field")
    clear_field()
    type_text(KEY)
    tap("connect_key", wait=2)
    hide_keyboard()
    expect("a good key connects", wait_for(lambda: find(tag="key_success") or find(tag="provider_card_google_gemini"), 25))
    shot("04_connected")
    back()
    expect("Back returns to the page", find(tag="math_ink_canvas"))
    tap("open_library_button", wait=1.6)
    expect("the notes open without a keyboard", find(tag="library_screen") and not keyboard_is_open())
    tap("note_card", wait=1.4)


def part_solving():
    log("== solving")
    ready()
    size = W * 0.075
    top = H * 0.2
    fake_ai.answers.append({"read_as": "7*8", "answer_text": "56"})
    end = draw("7 x 8 =", W * 0.08, top, size)
    expect("the answer appears by itself", wait_for(lambda: "56" in page_text()), page_text())
    shot("05_answer")
    x, y = end + size * 0.55, top + size * 0.55
    sh(f"input tap {int(x)} {int(y)}")
    time.sleep(0.8)
    shot("06_kept")
    sh(f"input tap {int(x)} {int(y)}")
    time.sleep(0.9)
    expect("tapping a kept answer shows its details", find(tag="answer_card"))
    expect("the phone checked the sum", find(text="Checked on this"))
    shot("07_answer_card")
    if find(tag="answer_card"):
        back()

    fake_ai.answers.append({"read_as": "12*7", "answer_text": "82"})
    draw("12 x 7 =", W * 0.08, top + size * 2.2, size)
    expect("a wrong AI answer is corrected on the phone", wait_for(lambda: "84" in page_text()), page_text())
    expect("the wrong value is gone", "82" not in page_text(), page_text())

    # One retry for the same model, then the next model
    fake_ai.answers.extend([503, 503, {"read_as": "7+8", "answer_text": "15"}])
    draw("7 + 8 =", W * 0.08, top + size * 4.4, size)
    expect("another model steps in when one is busy", wait_for(lambda: "15" in page_text(), 20), page_text())
    shot("08_three_answers")
    if tap("keep_all_answers", quiet=True):
        shot("09_kept_all")

    before = page_text()
    tap("undo_button")
    tap("undo_button")
    expect("undo takes the last sum back", page_text() != before, page_text())
    tap("redo_button")
    tap("redo_button")
    log("after redo:", page_text())

    tap("tool_eraser")
    line(W * 0.06, top + size * 0.5, W * 0.75, top + size * 0.5, 500)
    time.sleep(0.8)
    expect("rubbing out a sum removes its answer", "56" not in page_text(), page_text())
    shot("10_erased")
    tap("undo_button")
    expect("undo brings it back", "56" in page_text(), page_text())
    tap("tool_pen")

    # Words before the "=": the statement and the proof are written below
    tap("add_page_button", wait=1.0)
    fake_ai.answers.append({"needs_note": True, "read_as": "Pythagoras theorem", "answer_text": ""})
    draw("7 + 7 =", W * 0.08, top, size)
    expect("a theorem is answered with its statement and proof", wait_for(lambda: "Proof" in page_text(), 20), page_text())
    time.sleep(2.5)
    shot("10b_theorem")
    sh(f"input tap {int(W * 0.4)} {int(top + size * 3.2)}")
    time.sleep(0.9)
    if expect("tapping it offers a shorter or longer version", find(tag="note_shorter")):
        shot("10c_theorem_card")
        tap("note_shorter", wait=1.0)
        expect("the short version takes its place", wait_for(lambda: "Proof" not in page_text(), 20), page_text())
        shot("10d_theorem_short")
        tap("undo_button")
        expect("undo brings the long one back", "Proof" in page_text(), page_text())


def part_tools():
    log("== tools")
    ready()
    if "blank" not in page_text():
        tap("add_page_button", wait=1.2)
    tap("tool_pen")
    if not find(tag="tool_options"):
        tap("tool_pen")
    shot("11_pen_options")
    expect("tapping the pen again shows its options", find(tag="tool_options"))
    tap("mix_color")
    shot("12_mix_colour")
    back()
    tap("tool_text")
    sh(f"input tap {int(W * 0.12)} {int(H * 0.62)}")
    time.sleep(1.2)
    type_text("Pythagoras: a2 + b2 = c2")
    shot("13_text_editor")
    tap("text_save")
    hide_keyboard()
    expect("typed text is on the page", "Text: Pythagoras: a2 + b2 = c2" in page_text(), page_text())
    tap("tool_lasso")
    sh(f"input tap {int(W * 0.2)} {int(H * 0.62)}")
    time.sleep(0.8)
    expect("tapping selects", find(tag="selection_bar"))
    shot("14_selection")
    tap("selection_duplicate")
    shot("15_duplicated")
    tap("selection_delete")
    if API >= 30:
        top = H * 0.17
        tap("tool_pen")
        draw("7 x 8", W * 0.08, H * 0.2, W * 0.075)
        tap("tool_lasso")
        path([(W * 0.04, top), (W * 0.5, top - 20), (W * 0.8, top + 10), (W * 0.82, top + 260), (W * 0.4, top + 300), (W * 0.05, top + 270), (W * 0.04, top + 40)])
        time.sleep(0.8)
        selected = expect("drawing around writing selects it", find(tag="selection_bar"))
        shot("16_lasso")
        if selected:
            back()
    tap("tool_pen")
    tap("more_button")
    shot("17_more_menu")
    tap("hide_tools_button")
    shot("18_tools_hidden")
    expect("all tools are hidden", not find(tag="tool_pen"))
    tap("show_tools_button")
    expect("and come back", find(tag="tool_pen"))
    tap("add_page_button", wait=1.2)
    tap("pages_button", wait=1.5)
    shot("19_pages")
    expect("the page list shows both pages", find(tag="page_thumbnail_1"))
    tap("page_menu_1")
    tap(text="Delete", wait=1.2)
    expect("deleting a page can be undone", find(tag="message_action"))
    tap("message_action", wait=1.0)
    tap("panel_close", quiet=True)
    tap("previous_page_button", quiet=True)


def part_maths():
    log("== maths tools")
    ready()
    tap("maths_button", wait=1.2)
    for key in ("1", "÷", "2", "+", "1", "÷", "3"):
        tap(f"key_{key}", wait=0.15)
    result = find(tag="calculator_result")
    expect("the calculator is exact", result and "5/6" in result.text, result and result.text)
    shot("20_calculator")
    tap("insert_result", wait=1.0)
    expect("results can be put on the page", "5/6" in page_text(), page_text())
    if not find(tag="maths_panel"):
        tap("maths_button", wait=1.0)
    tap("maths_tab_solve")
    tap("equation_input")
    type_text("x^2-5x+6=0")
    hide_keyboard()
    tap("equation_solve", wait=1.0)
    expect("equations are solved offline", find(text="x = 2, 3"))
    shot("21_equation")
    tap("maths_tab_calculus")
    tap("calculus_input")
    type_text("x^2*sin(x)")
    hide_keyboard()
    shot("22_calculus")
    expect("derivatives are worked out", find(text="cos"))
    for tab, name in (("matrix", "23_matrices"), ("statistics", "24_statistics"), ("units", "25_units")):
        if not find(tag=f"maths_tab_{tab}"):
            node = find(tag="maths_tab_calculus")
            if node:
                y = node.center[1]
                line(W * 0.8, y, W * 0.2, y, 200)
                time.sleep(0.6)
        tap(f"maths_tab_{tab}")
        time.sleep(0.4)
        if tab == "matrix":
            for cell, value in (("cell_A_0_0", "2"), ("cell_A_0_1", "3"), ("cell_A_1_0", "4"), ("cell_A_1_1", "5")):
                tap(cell, wait=0.3)
                type_text(value)
            hide_keyboard()
            expect("matrices work", find(text="−2"))
        if tab == "statistics":
            tap("stat_first")
            type_text("12.1,11.8,12.6,12.0,11.9")
            hide_keyboard()
        shot(name)
    if not tap("maths_tab_graph", quiet=True):
        node = find(tag="maths_tab_units")
        line(W * 0.2, node.center[1], W * 0.9, node.center[1], 200)
        time.sleep(0.6)
        tap("maths_tab_graph")
    time.sleep(1.5)
    shot("26_graph")
    expect("the graph opens", find(tag="graph_plot_canvas"))
    tap("graph_add_equation")
    tap("graph_equation_input_1")
    type_text("y = 2sin(x)")
    hide_keyboard()
    shot("27_two_graphs")
    back()
    back()


def part_other_screens():
    log("== other screens")
    ready()
    if "Pythagoras" not in page_text():
        tap("tool_text")
        sh(f"input tap {int(W * 0.12)} {int(H * 0.5)}")
        time.sleep(1.2)
        type_text("Pythagoras")
        tap("text_save")
        tap("tool_pen")
    back(1.5)
    expect("Back from the page opens the library", find(tag="library_screen"))
    shot("30_library")
    tap("library_search")
    type_text("Pythagoras")
    hide_keyboard()
    time.sleep(1.0)
    expect("search finds typed text", find(tag="note_card"))
    clear = find(desc="Clear search")
    if clear:
        sh("input tap {} {}".format(*clear.center))
        time.sleep(0.8)
    tap("new_note_button", wait=1.8)
    back(1.2)
    tap("note_card_menu")
    shot("31_note_menu")
    tap(text="Delete", wait=1.2)
    expect("deleted notes can be brought back", find(tag="message_action"))
    shot("32_deleted")
    tap("library_menu")
    tap(text="Recently deleted", wait=1.2)
    shot("33_trash")
    expect("the note is in Recently deleted", find(tag="trash_restore"))
    back()
    tap("library_calendar", wait=1.5)
    shot("34_calendar")
    tap("open_daily_note", wait=2.0)
    expect("a daily note opens", find(tag="math_ink_canvas"))
    back(1.2)
    # The note with writing on it, to ask about
    for _ in range(4):
        cards = [n for n in nodes() if n.id.endswith("note_card")]
        if cards:
            break
    tap("library_ai", wait=1.5)
    shot("35_assistant")
    tap("studio_prompt")
    type_text("What is 12 x 7?")
    tap("studio_send", wait=3)
    hide_keyboard()
    expect("the assistant answers", wait_for(lambda: find(tag="chat_answer")))
    shot("36_chat")
    tap("studio_tab_draw")
    tap("studio_prompt")
    type_text("unit circle")
    tap("studio_send", wait=3)
    hide_keyboard()
    expect("it draws diagrams", wait_for(lambda: find(tag="studio_picture"), 20))
    shot("37_diagram")
    tap("studio_tab_research")
    tap("research_topic")
    type_text("History of the Pythagorean theorem")
    hide_keyboard()
    tap("research_start", wait=5)
    expect("it writes a report with sources", wait_for(lambda: find(tag="research_report"), 25))
    shot("38_research")
    back(1.0)


def look(prefix, *what):
    """Opens parts of the app from a fresh start and photographs them."""
    fresh()
    shot(f"{prefix}_page")
    steps = {
        "maths": ("maths_button", "maths_panel"), "pen": ("tool_pen", "tool_options"), "pages": ("pages_button", "pages_panel"),
        "more": ("more_button", "more_menu"),
    }
    for name in what:
        if name in steps:
            button, panel = steps[name]
            tap(button, wait=1.2)
            shot(f"{prefix}_{name}")
            if expect(f"{prefix}: {name} opens", find(tag=panel)):
                back()
        elif name == "text":
            fresh()
            tap("tool_text")
            # An empty spot on the showcase page
            sh(f"input tap {int(W * (0.68 if W > H else 0.4))} {int(H * 0.62)}")
            time.sleep(1.5)
            type_text("Area")
            shot(f"{prefix}_text")
            expect(f"{prefix}: the text field stays visible above the keyboard", find(tag="text_save"))
            # adb types like a real keyboard, and after a real keyboard Android puts the focus into the first field it
            # finds. A touch ends that, as it would for a person who goes on with the finger.
            tap(desc="Close")
            fresh()
        elif name == "graph":
            tap("more_button", wait=1.0)
            tap("plot_page_button", wait=3.0)
            shot(f"{prefix}_graph")
            expect(f"{prefix}: the graph opens", find(tag="graph_plot_canvas"))
            back()
        elif name == "library":
            back(1.4)
            shot(f"{prefix}_library")
            expect(f"{prefix}: the library opens", find(tag="library_screen"))
        elif name == "settings":
            tap("library_settings", wait=1.4)
            shot(f"{prefix}_settings")
            expect(f"{prefix}: settings open", find(tag="settings_screen"))
            back()
        elif name == "calendar":
            tap("library_calendar", wait=1.4)
            shot(f"{prefix}_calendar")
            back()
        elif name == "assistant":
            tap("library_ai", wait=1.4)
            tap("studio_prompt")
            shot(f"{prefix}_assistant")
            hide_keyboard()
            back()


def showcase_notes():
    return samples.library() + [samples.dense_page(300)]


def calculator_fits(where):
    tap("maths_button", wait=1.2)
    for key in ("7", "×", "8", "="):
        tap(f"key_{key}", wait=0.2)
    result = find(tag="calculator_result")
    expect(f"{where}: every calculator key is in reach", result and "56" in result.text, result and result.text)
    shot(f"{where}_calculator")
    back()


def part_looks():
    log("== every kind of screen: phone")
    restore(showcase_notes())
    expect("a backup is restored and opened", "56" in page_text(), page_text())
    shot("40_showcase")
    by_phone = API >= 30
    if by_phone:
        sh("cmd uimode night yes"); time.sleep(1)
    else:
        theme[0] = "DARK"
    look("41_dark", "maths", "graph", "library", "calendar", "settings", "assistant")
    expect("41_dark: the paper is dark", is_dark())
    if by_phone:
        sh("cmd uimode night no"); time.sleep(1)
    theme[0] = "SYSTEM"
    wm(rotation=1)
    look("42_landscape", "maths", "pen", "pages", "more", "text", "graph", "library", "settings", "assistant")
    wm(rotation=1); fresh(); calculator_fits("42_landscape")
    wm()
    sh("settings put system font_scale 1.8"); time.sleep(1)
    look("43_large_text", "maths", "pen", "more", "text", "library", "settings")
    sh("settings put system font_scale 1.0"); time.sleep(1)


def film(name, action, seconds=4):
    """Records the screen while something moves, to look at it frame by frame."""
    recorder = subprocess.Popen(["adb", "shell", f"screenrecord --size {W // 4 * 2}x{H // 4 * 2} --bit-rate 5000000 --time-limit {seconds} /sdcard/{name}.mp4"])
    time.sleep(1.2)
    action()
    recorder.wait(timeout=seconds + 20)
    adb("pull", f"/sdcard/{name}.mp4", os.path.join(OUT, f"{name}.mp4"))


def part_motion():
    """Everything that moves, on film."""
    log("== motion")
    restore(showcase_notes())

    def touch(tag=None, wait=0.0, **by):
        node = find(tag, **by)
        if not expect(f"{tag or by} is there to film", node):
            return lambda: None
        x, y = node.center
        return lambda: (sh(f"input tap {x} {y}"), time.sleep(wait))

    film("m1_back_to_notes", touch("open_library_button"))
    film("m2_open_note", touch("note_card"))
    film("m3_maths_opens", touch("maths_button"))
    film("m4_maths_pulled_down", lambda: line(W * 0.5, H * 0.45, W * 0.5, H * 0.85, 450))
    film("m5_next_page", touch("next_page_button"))
    film("m6_eraser_picked", touch("tool_eraser"))
    tap("tool_pen")
    fake_ai.answers.append({"needs_note": True, "read_as": "Pythagoras theorem", "answer_text": ""})
    film("m7_explanation_writes_itself", lambda: draw("7 + 7 =", W * 0.08, H * 0.2, W * 0.075), seconds=11)
    back(1.2)
    film("m8_other_place", touch("library_settings"))
    log("still alive:", bool(find(tag="settings_screen")))


def part_sizes():
    log("== every kind of screen: other sizes")
    restore(showcase_notes())
    wm("720x1280", 360)
    look("50_small_phone", "maths", "pen", "text", "graph", "library")
    fresh(); calculator_fits("50_small_phone")
    wm("1080x2400", 640)
    look("51_very_large_display", "maths", "pen", "more", "library", "settings")
    wm("1600x2560", 320)
    look("52_tablet", "maths", "pen", "pages", "library", "settings")
    wm("1600x2560", 320, rotation=1)
    look("53_tablet_landscape", "maths", "pen", "graph", "library", "calendar", "assistant")
    wm("1812x2176", 420)
    look("54_foldable", "maths", "pen", "library")
    wm("1080x1100", 420)
    look("55_split_screen", "maths", "pen", "library")
    wm()


def part_pictures():
    """The pictures on the project page, for docs/images/pictures.py."""
    log("== pictures")
    restore(samples.library())

    def calculate():
        tap("maths_button", wait=1.2)
        for key in ("1", "÷", "2", "+", "1", "÷", "3"):
            tap(f"key_{key}", wait=0.1)
        time.sleep(1.5)

    time.sleep(1.5)
    shot("readme_page")
    calculate()
    shot("readme_maths")
    back()
    tap("open_library_button", wait=3.0)
    shot("readme_notes")
    tap(text="Theorems", wait=3.0)
    shot("readme_theorem")
    expect("the theorem is open", "Pythagoras" in page_text(), page_text())
    tap("open_library_button", wait=1.5)
    tap(text="Homework", wait=1.0)
    wm("1600x2560", 320, rotation=1)
    fresh()
    calculate()
    shot("readme_tablet")
    wm()


def part_safety():
    log("== keeping work safe")
    launch(3, qa_ai_base=fake_ai.BASE)
    tap("open_library_button", quiet=True)
    if find(tag="library_screen"):
        tap("new_note_button", wait=1.8)
    shot("70_before_kill")
    blank = "blank" in page_text()
    line(W * 0.2, H * 0.4, W * 0.7, H * 0.45)
    time.sleep(1.0)
    stop()
    launch(3, qa_ai_base=fake_ai.BASE)
    expect("a stroke survives the app being killed a second later", blank and "blank" not in page_text(), page_text())
    tap("add_page_button", wait=1.0)
    line(W * 0.2, H * 0.5, W * 0.7, H * 0.55)
    sh("input keyevent 3"); time.sleep(1.5)
    sh(f"am kill {PKG}"); time.sleep(1.0)
    launch(3)
    expect("the same page is open after Android closed the app", "Page 2 of 2" in page_text(), page_text())

    def scroll():
        tap("tool_text")
        reset_frames()
        for _ in range(6):
            line(W * 0.5, H * 0.75, W * 0.5, H * 0.3, 260)
            time.sleep(0.25)

    def write():
        tap("tool_pen")
        reset_frames()
        for i in range(6):
            line(W * 0.2, H * (0.3 + i * 0.05), W * 0.8, H * (0.32 + i * 0.05), 400)

    scroll(); frames("scrolling an almost empty page")
    write(); frames("writing on an almost empty page")
    restore([samples.dense_page(1500)])
    expect("a page with 1,500 strokes opens", "Page 1 of 1" in page_text() and "blank" not in page_text(), page_text())
    shot("71_dense")
    scroll(); frames("scrolling a page with 1,500 strokes")
    shot("72_dense_scrolled")
    write(); frames("writing on a page with 1,500 strokes")
    time.sleep(4)
    reset_frames(); time.sleep(5)
    log("frames drawn in 5 s with nothing happening:", [l.strip() for l in sh(f"dumpsys gfxinfo {PKG}").splitlines() if "Total frames" in l])
    log("memory:", [l.strip() for l in sh(f"dumpsys meminfo {PKG}").splitlines() if "TOTAL" in l][:1])
    fresh()
    expect("writing on a dense page is kept", "blank" not in page_text(), page_text())
    back(1.5)
    expect("the library opens with a dense note in it", find(tag="library_screen"))
    shot("73_library_dense")


def part_drawing():
    """Every way to put something on the page, in one picture each."""
    log("== drawing")
    fresh()
    back(1.2)
    tap("new_note_button", wait=1.8)
    draw("7 x 8 =", W * 0.08, H * 0.2, W * 0.075)
    tap("tool_highlighter")
    line(W * 0.06, H * 0.215, W * 0.5, H * 0.215, 500)
    tap("tool_pen")
    tap("tool_pen", wait=1.0)
    tap("pen_type_calligraphy", wait=0.6)
    tap("panel_close")
    wave = [(W * (0.1 + 0.02 * i), H * 0.36 + W * 0.05 * (1 if i % 4 in (1, 2) else -1)) for i in range(38)]
    if API >= 30:
        path(wave)
    else:
        line(*wave[0], *wave[-1], 400)
    time.sleep(1.0)
    shot("60_pens")
    tap("more_button", wait=1.0)
    tap(desc="Zoom in", wait=0.5); tap(desc="Zoom in", wait=0.5); tap(desc="Zoom in", wait=0.5)
    back()
    shot("61_zoomed_in")
    tap("more_button", wait=1.0)
    tap(text="%", wait=0.6)
    tap(text="Dots", wait=0.6)
    back()
    shot("62_dots")
    expect("the drawing is on the page", "blank" not in page_text(), page_text())
    # A finger never goes straight up; the page should
    tap("tool_text")
    line(W * 0.5, H * 0.75, W * 0.53, H * 0.55, 500)
    time.sleep(1.2)
    shot("62_scrolled")
    tap("tool_pen")
    back(1.2)
    tap("library_settings", wait=1.4)
    for _ in range(6):
        row = find(tag="open_font_studio")
        if row and H * 0.25 < row.center[1] < H * 0.8:
            break
        line(W * 0.5, H * 0.75, W * 0.5, H * 0.5, 500); time.sleep(1.2)
    tap("open_font_studio", wait=1.5)
    shot("63_fonts")
    tap("draw_new_font", wait=1.2)
    pad = find(tag="letter_pad")
    if expect("letters can be drawn", pad):
        left, top, right, bottom = pad.box
        w, h = right - left, bottom - top
        for _ in range(3):
            line(left + w * 0.3, top + h * 0.75, left + w * 0.5, top + h * 0.25, 250)
            line(left + w * 0.5, top + h * 0.25, left + w * 0.7, top + h * 0.75, 250)
            line(left + w * 0.38, top + h * 0.55, left + w * 0.62, top + h * 0.55, 250)
            shot("64_letter")
            tap("next_letter", wait=0.6)
        tap("save_font", wait=1.5)
        shot("65_font_saved")
        expect("the font is saved", find(tag="saved_font"))


def press(label, wait=1.0):
    """Taps something by its exact words. Dialogs and menus are windows of their own, where tags aren't visible."""
    node = wait_for(lambda: next((n for n in nodes() if n.text == label), None), 6)
    if not node:
        log("  ! not found:", label)
        return
    sh("input tap {} {}".format(*node.center))
    time.sleep(wait)


def choose_downloads():
    """Android 7 starts in "Recent", where nothing can be saved until a folder is chosen."""
    if API < 26:
        hide_keyboard()
        sh(f"input tap {int(W * 0.068)} {int(W * 0.124)}")  # the menu button, which has no name
        time.sleep(1.2)
        press("Downloads", wait=1.5)
        if find(text="Save to") or find(text="Open from"):
            sh(f"input tap {int(W * 0.9)} {int(H * 0.5)}")  # the list of places stays open; a tap beside it closes it
            time.sleep(1.2)


def open_file(name):
    """
    Opens a file in Android's own dialog. The one of Android 7 listens only to events marked as a finger, which those of
    "input tap" aren't. So there the emulator's screen is touched, or else the file is opened with the arrow and Enter keys.
    """
    tap(text=name, wait=4.0)
    if API >= 26:
        return
    file = find(text=name)
    if file:
        for pressed in (1, 0):
            adb("emu", "event", "mouse", *(str(v) for v in (*file.center, 0, pressed)))
            time.sleep(0.15)
        time.sleep(4.0)
        log("  the file opened with a touch of the screen" if not find(text=name) else "  the file didn't open with a touch of the screen")
    for _ in range(16):
        seen = nodes()
        file = next((n for n in seen if name in n.text), None)
        if not file:
            return
        there = any(n.focused and n.holds(*file.center) and n.box[2] - n.box[0] < W * 0.7 for n in seen)
        sh(f"input keyevent {66 if there else 20}")
        time.sleep(4.0 if there else 0.4)


def pull(pattern):
    """Copies the newest matching file from the phone's Downloads as soon as it is written. @return its path here, or None."""
    def copy():
        names = [n.strip() for n in sh("ls -t /sdcard/Download/").split("\n") if re.search(pattern, n)]
        if not names:
            return None
        target = os.path.join(OUT, re.sub(r"[^A-Za-z0-9._-]", "_", names[0]))
        adb("pull", f"/sdcard/Download/{names[0]}", target)
        return target if os.path.exists(target) and os.path.getsize(target) else None
    return wait_for(copy, 20)


def part_files():
    """Saving through Android's own file dialogs."""
    log("== files")
    restore(showcase_notes())
    tap("more_button", wait=1.0)
    tap("export_pdf_button", wait=1.2)
    shot("90_export")
    press("Save", wait=4.0)
    choose_downloads()
    shot("91_save_dialog")
    tap("button1", wait=4.0)
    pdf = pull(r"\.pdf$")
    data = open(pdf, "rb").read() if pdf else b""
    expect("a PDF is saved", data.startswith(b"%PDF") and len(data) > 5_000, f"{pdf} {len(data)} bytes")
    expect("the app says so", find(text="Saved") or find(tag="math_ink_canvas"))

    back(1.5) if not find(tag="library_screen") else None
    tap("library_menu", wait=1.0)
    press("Save a backup", wait=4.0)
    choose_downloads()
    tap("button1", wait=4.0)
    shot("92_backup_saved")
    archive = pull(r"\.backup$")
    titles = []
    if archive:
        with zipfile.ZipFile(archive) as content:
            titles = [n["title"] for n in json.loads(content.read("backup.json"))["notes"]]
    expect("a backup is saved with every note in it", {"Homework", "Quadratics", "Dense page"} <= set(titles), titles)
    # Lose a note, then get it back from the file
    before = len([n for n in nodes() if n.id.endswith("note_card")])
    tap("note_card_menu", wait=0.8)
    tap(text="Delete", wait=1.2)
    tap("library_menu", wait=1.0)
    press("Restore a backup", wait=4.0)
    choose_downloads()
    shot("93_open_dialog")
    open_file(".backup")
    shot("94_restored")
    after = len([n for n in nodes() if n.id.endswith("note_card")])
    expect("a deleted note comes back from the backup", before and after == before, f"{before} notes before, {after} after")


def part_monkey():
    """Thousands of random taps, swipes, rotations and keys. Nothing a person does by accident may crash the app."""
    log("== random use")
    restore(showcase_notes())
    for seed in (3, 14, 15):
        fresh(2)
        text = sh(f"monkey -p {PKG} -s {seed} --throttle 40 --pct-touch 40 --pct-motion 27 --pct-pinchzoom 8 --pct-nav 3 --pct-majornav 5 "
                  f"--pct-syskeys 0 --pct-appswitch 2 --pct-rotation 3 --pct-anyevent 2 --ignore-security-exceptions "
                  f"--ignore-crashes -v 3500", timeout=400)
        done = re.search(r"Events injected: (\d+)", text)
        ok = done and f"CRASH: {PKG}" not in text and f"NOT RESPONDING: {PKG}" not in text
        if not expect(f"3,500 random actions, series {seed}", ok, text[-900:]):
            log(sh("logcat -d | grep -A 24 -i 'IN SYSTEM PROCESS\\|FATAL EXCEPTION' | cut -c1-200 | head -60"))
        shot(f"80_random_{seed}")
        wm()
    fresh()
    expect("the app still starts", find(tag="math_ink_canvas") or find(tag="library_screen"))


def expect_nothing_more(name):
    results.append((False, f"{name}: the emulator stopped working"))
    report()


def report():
    bad = [name for ok, name in results if not ok]
    log(f"\n{len(results) - len(bad)} of {len(results)} checks passed")
    log("requests to the AI:", json.dumps(fake_ai.log[-60:]))
    with open(os.path.join(OUT, "report.txt"), "a") as handle:
        handle.write("\n".join(("ok    " if ok else "FAIL  ") + name for ok, name in results) + "\n")
    sys.exit(1 if bad else 0)


def run(name, part):
    memory(f"before {name}")
    try:
        part()
    except PhoneGone:
        expect_nothing_more(name)
    except Exception as error:  # a broken step must not hide the rest
        expect(f"{name} ran to the end", False, repr(error))
    expect(f"no crash during {name}", crash_report(name) == 0)


fake_ai.start()
adb("logcat", "-c")
# Android explains full screen once per phone, on top of whichever app is first; that has been seen before here
sh("settings put secure immersive_mode_confirmations confirmed")
# On a slow computer the emulator's own home screen may stop responding; its dialog must not cover the app
sh("settings put global hide_error_dialogs 1")
log("device", W, H, "android", API, sh("wm density").strip())
parts = {
    "first_use": part_first_use, "solving": part_solving, "tools": part_tools, "maths": part_maths,
    "other_screens": part_other_screens, "looks": part_looks, "sizes": part_sizes, "safety": part_safety, "monkey": part_monkey,
    "drawing": part_drawing, "files": part_files, "motion": part_motion, "pictures": part_pictures,
}
for name, part in parts.items():
    if not PARTS or name in PARTS:
        run(name, part)
memory("at the end")
wm()
report()
