"""Tests for device_checks.py with a scripted fake phone (no adb needed)."""

from pathlib import Path
import tempfile
import unittest
from unittest import mock

import device_checks as dc


def xml(nodes):
    body = "".join(f'<node text="{t}" bounds="[{b[0]},{b[1]}][{b[2]},{b[3]}]" clickable="true"/>' for t, b in nodes)
    return f"<hierarchy>{body}</hierarchy>"


class FakePhone:
    """screens: {state: [(text, bounds)]}; moves: {(state, text): next_state}; files: lists the app holds."""

    def __init__(self, screens, moves, state, ir=(), vhdl=(), log="", gfx=""):
        self.screens, self.moves, self.state = screens, moves, state
        self.ir, self.vhdl, self.log, self.gfx = list(ir), list(vhdl), log, gfx
        self.shells = []
        self.after = {}  # state -> callable run on entering it

    def ui(self, retries=4):
        return dc.UiDump(xml(self.screens[self.state]))

    def tap(self, x, y):
        for text, b in self.screens[self.state]:
            if b[0] <= x <= b[2] and b[1] <= y <= b[3] and (self.state, text) in self.moves:
                self.state = self.moves[(self.state, text)]
                if self.state in self.after:
                    self.after[self.state]()
                return

    def ui_full(self, until=None, max_swipes=4):
        return self.ui()

    def screenshot(self, path):
        Path(path).write_bytes(b"png")

    def private_list(self, folder):
        return list(self.ir if folder.endswith("ir") else self.vhdl)

    def shell(self, *args, check=True):
        self.shells.append(args)
        return "" if args[:1] != ("ps",) else "NAME ARGS\nsystem_server system_server"

    def run(self, *args, check=True):
        if args[:2] == ("logcat", "-d"):
            return self.log.encode()
        return b""


def box(i):
    return (0, i * 100, 1000, i * 100 + 90)


class Parsing(unittest.TestCase):
    def test_gfxinfo(self):
        text = ("Total frames rendered: 120\nJanky frames: 6 (5.00%)\n50th percentile: 7ms\n90th percentile: 12ms\n"
                "95th percentile: 18ms\n99th percentile: 40ms\nNumber Missed Vsync: 2\nNumber Slow UI thread: 3\n")
        got = dc.parse_gfxinfo(text)
        self.assertEqual((got["total_frames"], got["janky_frames"], got["janky_percent"], got["p95_ms"], got["slow_ui_thread"]),
                         (120, 6, 5.0, 18.0, 3))

    def test_log_health(self):
        text = "Choreographer: Skipped 31 frames!\nChoreographer: Skipped 5 frames!\n"
        self.assertEqual(dc.parse_log_health(text)["largest_skip"], 31)
        self.assertTrue(dc.parse_log_health("ANR in " + dc.PACKAGE)["anr"])
        self.assertTrue(dc.parse_log_health("FATAL EXCEPTION: main")["fatal"])
        self.assertFalse(dc.parse_log_health(text)["fatal"])

    def test_ui_centre_and_has(self):
        dump = dc.UiDump(xml([("Confirm", (100, 200, 300, 280)), ("Entity name", box(0))]))
        self.assertEqual(dump.centre(r"^Confirm$"), (200, 240))
        self.assertTrue(dump.has("entity"))
        self.assertIsNone(dump.centre("Nothing"))


@mock.patch.object(dc.time, "sleep", lambda s: None)
class Scrolling(unittest.TestCase):
    def test_text_below_the_fold_is_found_after_a_swipe(self):
        pages = [[("Circuit approved", box(0))], [("Saved in the app as x.vhd", box(0)), ("Save .vhd copy…", box(1))], []]

        class Scrolled(dc.Phone):
            def __init__(self):
                self.swipes = 0

            def shell(self, *args, check=True):
                if args[0] == "input":
                    self.swipes += 1
                return "Physical size: 1080x2400" if args[0] == "wm" else ""

            def ui(self, retries=4):
                return dc.UiDump(xml(pages[min(self.swipes, 2)]))
        phone = Scrolled()
        self.assertFalse(phone.ui().has("Save .vhd copy"))
        full = phone.ui_full()
        self.assertTrue(full.has("Save .vhd copy") and full.has("Circuit approved"))
        self.assertEqual(phone.swipes, 2)  # stops when a swipe shows nothing new


@mock.patch.object(dc.time, "sleep", lambda s: None)
class Flows(unittest.TestCase):
    def run_check(self, check, phone, answers=("", "y", "y", "y"), case="C01"):
        with tempfile.TemporaryDirectory() as tmp:
            run = dc.Run(phone, tmp, check, None)
            args = mock.Mock(case=case, root=Path(tmp), evidence_root=tmp, session="s")
            with mock.patch("builtins.input", side_effect=list(answers)):
                dc.CHECKS[check](run, args)
            return run.finish(), run.rows

    def review_phone(self, ir=("a.json",), after_ir=None):
        screens = {"review": [("This will be exported: 1 gate(s)", box(0)), ("Show connections (3)", box(1)),
                              ("Approve", box(2)), ("Retake", box(3))],
                   "capture": [("Take photo", box(0))]}
        phone = FakePhone(screens, {("review", "Retake"): "capture"}, "review", ir=ir)
        if after_ir is not None:
            phone.after["capture"] = lambda: phone.ir.extend(after_ir)
        return phone

    def test_hidden_text_panel_is_expanded_before_reading(self):
        screens = {"hidden": [("Show the text", box(0)), ("Retake", box(1))],
                   "shown": [("This will be exported: 2 gate(s), 4 circuit port(s) and 5 connection(s).", box(0)),
                             ("Input B has no wire", box(1)), ("Retake", box(2))]}
        phone = FakePhone(screens, {("hidden", "Show the text"): "shown"}, "hidden")
        with tempfile.TemporaryDirectory() as tmp:
            run = dc.Run(phone, tmp, "x", None)
            dump = run.snap("r", until="no wire", full=True)
        self.assertTrue(dump.has("no wire"))

    def test_reject_writes_nothing(self):
        overall, rows = self.run_check("p8a04", self.review_phone())
        self.assertEqual(overall, "PASS", rows)

    def test_reject_that_writes_a_file_fails(self):
        overall, rows = self.run_check("p8a04", self.review_phone(after_ir=["b.json"]))
        self.assertEqual(overall, dc.FAIL)

    def rejected_flow(self, leak_vhdl):
        screens = {"review": [("Input B of node_1 (AND) has no wire", box(0)), ("Approve with warnings", box(1))],
                   "naming": [("Entity name", box(0)), ("Confirm", box(1))],
                   "result": [("Circuit not accepted: no VHDL was generated", box(0)), ("Error VR-04 · node_1", box(1)),
                              ("What to do: Draw a line", box(2))]}
        phone = FakePhone(screens, {("naming", "Confirm"): "result"}, "review")
        phone.after["result"] = lambda: (phone.ir.append("saved.json"), phone.vhdl.extend(["leaked.vhd"] if leak_vhdl else []))
        moves = iter(["review", "naming"])  # the operator's progress after each prompt
        with tempfile.TemporaryDirectory() as tmp:
            run = dc.Run(phone, tmp, "tcint07-b", None)

            def fake_input(prompt=""):
                phone.state = next(moves)
                return ""
            with mock.patch("builtins.input", fake_input):
                dc.check_tcint07_b(run, mock.Mock(case="C01", root=Path(tmp)))
            return run.finish(), run.rows

    def test_rejected_circuit_leaves_no_vhdl(self):
        overall, rows = self.rejected_flow(leak_vhdl=False)
        self.assertEqual(overall, "PASS", rows)

    def test_rejected_circuit_that_leaves_vhdl_fails(self):
        overall, _ = self.rejected_flow(leak_vhdl=True)
        self.assertEqual(overall, dc.FAIL)

    def test_p8a05_faulty_board_is_rejected_and_nothing_saved(self):
        ref = dc.reference_summary("C08")
        self.assertEqual((ref["gates"], ref["ports"], ref["connections"]), (2, 5, 6))
        self.assertIn("I3", ref["cover"])
        review = [(f"This will be exported: 2 gate(s), 4 circuit port(s) and 5 connection(s). Check", box(0)),
                  ("Input B of node_2 (AND) has no wire", box(1)), ("Approve with warnings", box(2)), ("Retake", box(3))]
        phone = FakePhone({"review": review, "capture": [("Take photo", box(0))]}, {("review", "Retake"): "capture"}, "review")
        overall, rows = self.run_check("p8a05-faulty", phone, case="C08")
        self.assertEqual(overall, "PASS", rows)
        # a review that matches the reference exactly means the error was not visible: FAIL
        review[0] = ("This will be exported: 2 gate(s), 5 circuit port(s) and 6 connection(s). Check", box(0))
        phone = FakePhone({"review": review, "capture": [("Take photo", box(0))]}, {("review", "Retake"): "capture"}, "review")
        overall, _ = self.run_check("p8a05-faulty", phone, case="C08")
        self.assertEqual(overall, dc.FAIL)

    def test_permission_denied_flow(self):
        screens = {"dialog": [("Allow AruCoGate to take pictures?", box(0)), ("Don’t allow", box(1))],
                   "denied": [("The app needs the camera to photograph your circuit, and camera permission is off.", box(0)),
                              ("Turn on the Camera permission for this app in Settings, then come back.", box(1)),
                              ("Open app settings", box(2))],
                   "capture": [("Take photo", box(0))]}
        phone = FakePhone(screens, {("dialog", "Don’t allow"): "denied"}, "dialog")
        real_shell = phone.shell

        def shell(*args, check=True):
            if args[:2] == ("pm", "grant"):
                phone.state = "capture"
            return real_shell(*args, check=check)
        phone.shell = shell
        overall, rows = self.run_check("permission", phone)
        self.assertEqual(overall.split()[0], "PASS", rows)

    def test_permission_crash_fails(self):
        screens = {"denied": [("The app needs the camera to photograph your circuit, and camera permission is off.", box(0)),
                              ("Turn on the Camera permission for this app in Settings, then come back.", box(1)),
                              ("Open app settings", box(2))]}
        phone = FakePhone(screens, {}, "denied", log="FATAL EXCEPTION: main")
        overall, _ = self.run_check("permission", phone)
        self.assertEqual(overall, dc.FAIL)


if __name__ == "__main__":
    unittest.main()
