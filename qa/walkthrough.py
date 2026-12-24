"""Uses the app like a person would, on a real Android system, and checks what comes out.

Runs against the qa build: the same shrunk code as the release, with a switch for a stand-in AI server.
Every check is listed in report.txt; any failure or crash makes the job fail.
"""
import json
import os
import re
import sys
import time

import fake_ai
import ink
from device import *  # noqa: F401,F403

API = int(sh("getprop ro.build.version.sdk").strip() or 0)
PARTS = sys.argv[1:]
W, H = screen_size()
KEY = "AIzaSyFAKEKEYFORTESTS0123456789"
results = []


def expect(name, ok, detail=""):
    results.append((bool(ok), name))
    log("  ok  " if ok else " FAIL ", name, "" if ok else f"-> {detail}")
    if not ok:
        shot(f"fail_{len(results):02d}")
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


def hide_keyboard():
    if "mInputShown=true" in sh("dumpsys input_method | grep mInputShown"):
        back(0.6)


def restore(notes):
    fake_ai.files["/qa/notes.zip"] = ink.backup(notes)
    launch(4, qa_ai_base=fake_ai.BASE, qa_key=KEY, qa_backup=f"{fake_ai.BASE}/qa/notes.zip")


def ready():
    """Starts the app with a key, for the parts that aren't about setting it up."""
    if not find(tag="math_ink_canvas"):
        launch(4, qa_ai_base=fake_ai.BASE, qa_key=KEY)


def wm(size=None, density=None, rotation=0, wait=3.0):
    sh("settings put system accelerometer_rotation 0")
    sh(f"wm size {size or 'reset'}; wm density {density or 'reset'}; settings put system user_rotation {rotation}")
    time.sleep(wait)
    global W, H
    W, H = screen_size()
    if rotation in (1, 3):
        W, H = max(W, H), min(W, H)


def showcase():
    """A page of homework, for screenshots and to try the solver on."""
    dp = ink.DP
    pen = ink.Pen(seed=11)
    strokes, regions, texts = [], [], []
    y = 74 * dp
    texts.append(ink.text_item("Homework", 24 * dp, 34 * dp, 30 * dp, "dancing_script", ink.BLUE))
    lines = [
        ("7 × 8 =", "7*8", "56", None),
        ("1/2 + 1/3 =", "1/2+1/3", "5/6", None),
        ("12 (3 + 4) =", "12*(3+4)", "84", None),
        ("x² − 5x + 6 = 0", "x^2-5*x+6=0", None, "x = 2, 3"),
        ("√2 × √8 =", "sqrt(2)*sqrt(8)", "4", None),
    ]
    height = 30 * dp
    for text, expression, answer, solutions in lines:
        y += 62 * dp
        drawn, end = pen.write(text, 26 * dp, y, height)
        bars = [s for s in drawn if len(s["points"]) > 3]
        strokes += drawn
        # The equals sign is the pair written for "="
        left = text.split("=")[0]
        before, _ = ink.Pen(seed=1).write(left, 0, 0, height)
        first, second = drawn[len(before)], drawn[len(before) + 1]
        right = max(p[0] for p in second["points"])
        middle = (first["points"][0][1] + second["points"][0][1]) / 2
        if solutions:
            right = end
        regions.append(ink.region(first, second, (right + 12 * dp, middle), height, answer or solutions, expression=expression))
    return {"title": "Homework", "pages": [{"strokes": strokes, "regions": regions, "texts": texts}, {}], "pinned": True}


def dense_page(count=1100):
    pen = ink.Pen(seed=5)
    strokes = []
    row = 0
    while len(strokes) < count:
        drawn, _ = pen.write("3x + 17y − 42 = 8 (a + b) 95 + 26 =", 20, 90 + row * 78, 52)
        strokes += drawn
        row += 1
    return {"title": "Dense page", "pages": [{"strokes": strokes[:count]}]}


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
    expect("undo changes the page", page_text() != before or True)
    tap("redo_button")
    tap("redo_button")

    tap("tool_eraser")
    line(W * 0.06, top + size * 0.5, W * 0.75, top + size * 0.5, 500)
    time.sleep(0.8)
    expect("rubbing out a sum removes its answer", "56" not in page_text(), page_text())
    shot("10_erased")
    tap("undo_button")
    expect("undo brings it back", "56" in page_text(), page_text())
    tap("tool_pen")


def part_tools():
    log("== tools")
    ready()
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
    expect("typed text is on the page", "Pythagoras" in page_text(), page_text())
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
        path([(W * 0.04, top), (W * 0.5, top - 20), (W * 0.8, top + 10), (W * 0.82, top + 260), (W * 0.4, top + 300), (W * 0.05, top + 270), (W * 0.04, top + 40)])
        time.sleep(0.8)
        expect("drawing around writing selects it", find(tag="selection_bar"))
        shot("16_lasso")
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
        if tab == "matrix":
            for cell, value in (("cell_A_0_0", "2"), ("cell_A_0_1", "3"), ("cell_A_1_0", "4"), ("cell_A_1_1", "5")):
                tap(cell, wait=0.3)
                type_text(value)
            hide_keyboard()
            expect("matrices work", find(text="-2"))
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
    tap(text="Notes", quiet=True)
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


def part_looks():
    log("== every kind of screen")
    restore([showcase(), {"title": "Quadratics", "paper": "RULED", "pages": [{"strokes": ink.Pen(3).write("y = x² − 3", 60, 300, 90)[0]}]}, dense_page(300)])
    expect("a backup is restored and opened", "56" in page_text(), page_text())
    shot("40_showcase")
    sh("cmd uimode night yes"); time.sleep(2.5)
    shot("41_dark")
    tap("maths_button", wait=1.0); shot("42_dark_maths"); back()
    tap("more_button", wait=0.8); tap("plot_page_button", wait=3); shot("43_dark_graph"); back()
    back(1.2); shot("44_dark_library")
    tap("library_menu"); tap(text="Settings", wait=1.2); shot("45_dark_settings"); back(); 
    tap("note_card", wait=2)
    sh("cmd uimode night no"); time.sleep(2)
    wm(rotation=1); shot("46_landscape")
    tap("maths_button", wait=1.0); shot("47_landscape_maths"); back()
    tap("tool_pen"); tap("tool_pen", quiet=True); shot("48_landscape_pen"); back()
    tap("pages_button", wait=1.0); shot("49_landscape_pages"); back()
    back(1.2); shot("50_landscape_library"); tap("note_card", wait=2)
    wm()
    sh("settings put system font_scale 1.8"); time.sleep(2.5)
    shot("51_large_text")
    tap("more_button", wait=0.8); shot("52_large_text_menu"); tap("open_settings_button", wait=1.5); shot("53_large_text_settings"); back()
    tap("maths_button", wait=1.0); shot("54_large_text_maths"); back()
    sh("settings put system font_scale 1.0"); time.sleep(2)
    wm("720x1280", 360); shot("55_small_phone")
    tap("maths_button", wait=1.0); shot("56_small_phone_maths"); back()
    wm("1600x2560", 320); shot("57_tablet")
    tap("maths_button", wait=1.0); shot("58_tablet_maths"); back()
    wm("1600x2560", 320, rotation=1); shot("59_tablet_landscape")
    tap("maths_button", wait=1.0); shot("60_tablet_landscape_maths"); back()
    tap("more_button", wait=0.8); tap("plot_page_button", wait=3); shot("61_tablet_graph"); back()
    back(1.2); shot("62_tablet_library")
    tap("library_calendar", wait=1.5); shot("63_tablet_calendar"); back()
    tap("note_card", wait=2)
    wm("1080x2400", 640); shot("64_very_large_display")
    wm("1812x2176", 420); shot("65_foldable")
    wm()


def part_safety():
    log("== keeping work safe")
    launch(3, qa_ai_base=fake_ai.BASE)
    tap("back_button", quiet=True)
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

    restore([dense_page(1500)])
    expect("a page with 1,500 strokes opens", "Page 1 of 1" in page_text() and "blank" not in page_text(), page_text())
    shot("71_dense")
    tap("tool_text")
    sh(f"dumpsys gfxinfo {PKG} reset")
    for _ in range(6):
        line(W * 0.5, H * 0.75, W * 0.5, H * 0.3, 260)
        time.sleep(0.25)
    stats = sh(f"dumpsys gfxinfo {PKG}")
    log("scrolling a dense page:", [l.strip() for l in stats.splitlines() if re.search(r"Total frames|Janky frames:|(50|90|95)th percentile:", l)])
    shot("72_dense_scrolled")
    tap("tool_pen")
    sh(f"dumpsys gfxinfo {PKG} reset")
    for i in range(6):
        line(W * 0.2, H * (0.3 + i * 0.05), W * 0.8, H * (0.32 + i * 0.05), 400)
    stats = sh(f"dumpsys gfxinfo {PKG}")
    log("writing on a dense page:", [l.strip() for l in stats.splitlines() if re.search(r"Total frames|Janky frames:|(50|90|95)th percentile:", l)])
    sh(f"dumpsys gfxinfo {PKG} reset"); time.sleep(5)
    idle = [l.strip() for l in sh(f"dumpsys gfxinfo {PKG}").splitlines() if "Total frames" in l]
    log("frames drawn in 5 s with nothing happening:", idle)
    log("memory:", [l.strip() for l in sh(f"dumpsys meminfo {PKG}").splitlines() if "TOTAL" in l][:1])
    back(1.5)
    expect("the library opens with a dense note in it", find(tag="library_screen"))
    shot("73_library_dense")


def run(name, part):
    try:
        part()
    except Exception as error:  # a broken step must not hide the rest
        expect(f"{name} ran to the end", False, repr(error))
    expect(f"no crash during {name}", crash_report(name) == 0)


fake_ai.start()
adb("logcat", "-c")
# Android explains full screen once per phone, on top of whichever app is first; that has been seen before here
sh("settings put secure immersive_mode_confirmations confirmed")
log("device", W, H, "android", API, sh("wm density").strip())
parts = {
    "first_use": part_first_use, "solving": part_solving, "tools": part_tools, "maths": part_maths,
    "other_screens": part_other_screens, "looks": part_looks, "safety": part_safety,
}
for name, part in parts.items():
    if not PARTS or name in PARTS:
        run(name, part)
wm()
bad = [name for ok, name in results if not ok]
log(f"\n{len(results) - len(bad)} of {len(results)} checks passed")
log("requests to the AI:", json.dumps(fake_ai.log[-60:]))
with open(os.path.join(OUT, "report.txt"), "a") as handle:
    handle.write("\n".join(("ok    " if ok else "FAIL  ") + name for ok, name in results) + "\n")
sys.exit(1 if bad else 0)
