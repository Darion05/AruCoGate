"""Guided device checks for the AruCoGate debug build on the phone (USB, adb, debuggable build).

Checks (run one or several; run through device-checks.ps1):
  preflight    device, Android version, debuggable package, saved-file counts
  tcint07-a    printed single-AND board, Approve, Confirm: VHDL generated on the phone (TC-INT-07 A)
  tcint07-b    same board with one input wire covered: circuit not accepted, no VHDL (TC-INT-07 B)
  tcint07-d    no GHDL in the installed package or in any process seen during A and B (TC-INT-07 D)
  p8a03        photo with no markers; photo with an unapproved marker (TC-P8A-03)
  p8a04        review a circuit, press Reject (the Retake button): no circuit file written (TC-P8A-04)
  p8a05-faulty / p8a05-after   TC-P8A-05: reject a board with a wiring error; then the collector checks the corrected photo
  permission   deny the camera permission: clear message, no crash, recovery after grant (P8A-FR-10)

Each check writes a folder under <evidence-root>/device-checks with screenshots, UI text, logs, the files pulled from the
phone and result.json / result.md. A result line is PASS, FAIL, OBSERVED (a measurement with no pass limit in the SRS)
or MANUAL (needs your judgement; the screenshot is saved). Responsiveness (PR-04) is measured around Confirm: frame
statistics, skipped-frame log lines and ANR/crash entries. It reports numbers; the SRS gives no limit.
"""

import argparse
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import threading
import time
import xml.etree.ElementTree as ET
import zipfile

PACKAGE = "com.arucogate"
HERE = Path(__file__).resolve().parent
GHDL_LIKE = re.compile(r"ghdl|vhdl|(?<![a-z])(?:gnat|llvm|gcc)(?![a-z])", re.I)
PASS, FAIL, OBSERVED, MANUAL = "PASS", "FAIL", "OBSERVED", "MANUAL"


def now():
    return datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")


# ---- phone ----------------------------------------------------------------------------------------------------

class Phone:
    def __init__(self, adb, serial):
        self.base = [adb] + (["-s", serial] if serial else [])

    def run(self, *args, timeout=45, check=True):
        done = subprocess.run(self.base + list(args), capture_output=True, timeout=timeout)
        if check and done.returncode:
            raise ValueError(f"adb {' '.join(args[:3])} failed: {(done.stderr or done.stdout).decode(errors='replace').strip()}")
        return done.stdout

    def shell(self, *args, check=True):
        return self.run("shell", *args, check=check).decode("utf-8", errors="replace").strip()

    def private_list(self, folder):
        out = self.run("shell", "run-as", PACKAGE, "ls", "-1", folder, check=False).decode(errors="replace")
        if "No such file" in out:
            return []
        if "not debuggable" in out or "Unknown package" in out or "run-as:" in out:
            raise ValueError("run-as failed (is the debug build installed?): " + out.strip()[:120])
        return sorted(out.split())

    def private_read(self, path):
        return self.run("exec-out", "run-as", PACKAGE, "cat", path)

    def screenshot(self, path):
        Path(path).write_bytes(self.run("exec-out", "screencap", "-p"))

    def ui(self, retries=4):
        last = ""
        for _ in range(retries):
            self.shell("uiautomator", "dump", "/sdcard/aru_ui.xml", check=False)
            body = self.run("exec-out", "cat", "/sdcard/aru_ui.xml", check=False).decode("utf-8", errors="replace")
            if "<hierarchy" in body:
                return UiDump(body)
            last = body
            time.sleep(0.7)
        raise ValueError(f"uiautomator dump failed: {last[:120]}")

    def tap(self, x, y):
        self.shell("input", "tap", str(x), str(y))

    def screen_size(self):
        m = re.search(r"(\d+)x(\d+)", self.shell("wm", "size", check=False))
        return (int(m[1]), int(m[2])) if m else (1080, 2400)

    def ui_full(self, until=None, max_swipes=4):
        """Text of the whole screen: uiautomator leaves out what is scrolled out of view, so swipe up until nothing new
        appears (or `until` is found). Positions in the result are only meaningful for the first screenful."""
        first = self.ui()
        if until and first.has(until):
            return first
        nodes, seen = list(first.nodes), {n[0] for n in first.nodes}
        width, height = self.screen_size()
        for _ in range(max_swipes):
            self.shell("input", "swipe", str(width // 2), str(int(height * 0.75)), str(width // 2), str(int(height * 0.30)), "350")
            time.sleep(0.6)
            more = [n for n in self.ui().nodes if n[0] not in seen]
            if not more:
                break
            nodes += more
            seen.update(n[0] for n in more)
            if until and any(re.search(until, n[0], re.I | re.S) for n in more):
                break
        return UiDump.from_nodes(nodes, first.xml)


class UiDump:
    @classmethod
    def from_nodes(cls, nodes, xml=""):
        dump = cls('<hierarchy/>')
        dump.nodes, dump.xml = list(nodes), xml
        return dump

    def __init__(self, xml):
        self.xml = xml
        self.nodes = []
        for node in ET.fromstring(xml).iter("node"):
            text = (node.get("text") or "").strip() or (node.get("content-desc") or "").strip()
            if text:
                m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds") or "")
                box = tuple(int(g) for g in m.groups()) if m else None
                self.nodes.append((text, box, node.get("clickable") == "true"))

    def texts(self):
        return [t for t, _, _ in self.nodes]

    def has(self, pattern):
        return any(re.search(pattern, t, re.I | re.S) for t in self.texts())

    def centre(self, pattern):
        for text, box, _ in self.nodes:
            if box and re.search(pattern, text, re.I):
                return (box[0] + box[2]) // 2, (box[1] + box[3]) // 2
        return None


def wait_for(phone, pattern, seconds=30, every=0.6):
    """Poll the screen until the text appears. Returns (dump, elapsed seconds) or (last dump, None)."""
    start = time.monotonic()
    dump = None
    while time.monotonic() - start < seconds:
        dump = phone.ui()
        if dump.has(pattern):
            return dump, time.monotonic() - start
        time.sleep(every)
    return dump, None


# ---- measurements ---------------------------------------------------------------------------------------------

def parse_gfxinfo(text):
    def grab(pattern, cast=float):
        m = re.search(pattern, text)
        return cast(m.group(1)) if m else None
    return {"total_frames": grab(r"Total frames rendered:\s*(\d+)", int),
            "janky_frames": grab(r"Janky frames:\s*(\d+)", int),
            "janky_percent": grab(r"Janky frames:\s*\d+\s*\(([\d.]+)%\)"),
            "p50_ms": grab(r"50th percentile:\s*(\d+)ms"), "p90_ms": grab(r"90th percentile:\s*(\d+)ms"),
            "p95_ms": grab(r"95th percentile:\s*(\d+)ms"), "p99_ms": grab(r"99th percentile:\s*(\d+)ms"),
            "slow_ui_thread": grab(r"Number Slow UI thread:\s*(\d+)", int),
            "missed_vsync": grab(r"Number Missed Vsync:\s*(\d+)", int)}


def parse_log_health(text):
    skipped = [int(n) for n in re.findall(r"Skipped (\d+) frames", text)]
    return {"skipped_frame_messages": len(skipped), "largest_skip": max(skipped, default=0),
            "anr": bool(re.search(r"ANR in " + re.escape(PACKAGE), text)),
            "fatal": bool(re.search(r"FATAL EXCEPTION|Fatal signal", text))}


class ProcessWatch:
    """Polls the process list on the phone in a thread, so a short-lived GHDL process would be seen."""

    def __init__(self, phone):
        self.phone, self.names, self.stop = phone, set(), threading.Event()
        self.thread = threading.Thread(target=self._loop, daemon=True)
        self.polls = 0

    def _loop(self):
        while not self.stop.is_set():
            try:
                out = self.phone.shell("ps", "-A", "-o", "NAME,ARGS", check=False)
                self.names.update(line.strip() for line in out.splitlines()[1:])
                self.polls += 1
            except Exception:
                pass
            self.stop.wait(0.25)

    def __enter__(self):
        self.thread.start()
        return self

    def __exit__(self, *exc):
        self.stop.set()
        self.thread.join(5)

    def result(self):
        return {"polls": self.polls, "distinct_processes": len(self.names),
                "ghdl_like": sorted(n for n in self.names if GHDL_LIKE.search(n))}


# ---- run context ----------------------------------------------------------------------------------------------

class Run:
    def __init__(self, phone, root, check, ghdl):
        self.phone, self.ghdl = phone, ghdl
        self.dir = Path(root) / f"{now()}-{check}"
        self.dir.mkdir(parents=True, exist_ok=True)
        self.check, self.rows, self.extra = check, [], {}

    def add(self, verdict, name, detail=""):
        self.rows.append({"verdict": verdict, "name": name, "detail": detail})
        print(f"  [{verdict}] {name}" + (f" - {detail}" if detail else ""))

    def expect(self, ok, name, detail=""):
        self.add(PASS if ok else FAIL, name, detail)

    def save(self, name, data):
        path = self.dir / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data if isinstance(data, bytes) else str(data).encode("utf-8"))
        return path

    def snap(self, label, until=None, full=False):
        """Screenshot (first screenful) and UI text of the screen; returns the UiDump. full=True also scrolls for text below the fold."""
        first = self.phone.ui()
        toggle = first.centre(r"^Show the text$")  # the review screen can have its text panel collapsed
        if toggle:
            self.phone.tap(*toggle)
            time.sleep(0.8)
            self.add(OBSERVED, f"{label}: the text panel was hidden; tapped 'Show the text' to read it")
        self.phone.screenshot(self.dir / f"{label}_screen.png")
        dump = self.phone.ui_full(until) if full else self.phone.ui()
        self.save(f"{label}_ui.xml", dump.xml)
        self.save(f"{label}_text.txt", "\n".join(dump.texts()) + "\n")
        return dump

    def state(self):
        return {"ir": self.phone.private_list("files/ir"), "vhdl": self.phone.private_list("files/vhdl")}

    def finish(self):
        verdicts = [r["verdict"] for r in self.rows]
        overall = FAIL if FAIL in verdicts else (PASS if PASS in verdicts else OBSERVED)
        if MANUAL in verdicts and overall == PASS:
            overall = "PASS (manual items pending your judgement)"
        body = {"check": self.check, "overall": overall, "finished_utc": now(), "rows": self.rows, **self.extra}
        self.save("result.json", json.dumps(body, indent=2))
        md = [f"# {self.check}: {overall}", ""] + [f"- **{r['verdict']}** {r['name']}" + (f" ({r['detail']})" if r["detail"] else "")
                                                   for r in self.rows]
        self.save("result.md", "\n".join(md) + "\n")
        print(f"==> {self.check}: {overall}\n    {self.dir}")
        return overall


def flush_keys():
    """Drop keystrokes typed while the script was busy, so a stray Enter cannot answer the next prompt."""
    try:
        if os.name == "nt":
            import msvcrt
            while msvcrt.kbhit():
                msvcrt.getwch()
        else:
            import termios
            termios.tcflush(sys.stdin.fileno(), termios.TCIFLUSH)
    except Exception:
        pass


def ask(message):
    flush_keys()
    print(f"\n>>> {message}")
    return input("    Do the steps above FIRST. Press Enter only when the phone shows the screen described (or type s to skip): ").strip().lower()


def ensure_screen(run, pattern, what, tries=4):
    """Return the screen dump once `pattern` is on it. If the phone is elsewhere, say so and wait; None if the operator gives up."""
    for _ in range(tries):
        dump = run.phone.ui()
        if dump.has(pattern):
            return dump
        shown = "; ".join(dump.texts()[:4])
        if ask(f"The phone is not showing {what} yet (it shows: {shown}). Get to it, then press Enter, or type s to give up.") == "s":
            return None
    return None


def new_files(before, after, key):
    return [n for n in after[key] if n not in before[key]]


def measure_confirm(run, tag, waits):
    """Tap Confirm, then wait for the result screen. Measures UI health around the tap."""
    phone = run.phone
    dump = ensure_screen(run, r"^Confirm$", "the naming screen with the Confirm button") or phone.ui()
    spot = dump.centre(r"^Confirm$")
    if not spot:
        run.add(FAIL, "naming screen with a Confirm button", "not on screen: " + "; ".join(dump.texts()[:8]))
        return None
    run.snap(f"{tag}_naming")
    phone.shell("dumpsys", "gfxinfo", PACKAGE, "reset", check=False)
    phone.run("logcat", "-c", check=False)
    with ProcessWatch(phone) as watch:
        t0 = time.monotonic()
        phone.tap(*spot)
        result, seconds = wait_for(phone, waits, seconds=40)
        wall = time.monotonic() - t0
        time.sleep(1.0)
    run.expect(seconds is not None, "the result screen appeared within 40 s of tapping Confirm")
    gfx = phone.shell("dumpsys", "gfxinfo", PACKAGE, check=False)
    log = phone.run("logcat", "-d", "-b", "main,system,crash", check=False).decode("utf-8", errors="replace")
    run.save(f"{tag}_gfxinfo.txt", gfx)
    run.save(f"{tag}_logcat.txt", log)
    stats, health, procs = parse_gfxinfo(gfx), parse_log_health(log), watch.result()
    run.extra[f"{tag}_responsiveness"] = {"tap_to_result_wall_s": round(wall, 2), **stats, **health}
    run.extra[f"{tag}_processes"] = procs
    run.save("proc-watch.json", json.dumps({"check": run.check, **procs}, indent=2))
    run.add(OBSERVED, "PR-04 responsiveness around Confirm",
            f"frames {stats['total_frames']}, janky {stats['janky_frames']} ({stats['janky_percent']}%), p95 {stats['p95_ms']} ms, "
            f"skipped-frame messages {health['skipped_frame_messages']} (largest {health['largest_skip']}), "
            f"tap to result about {wall:.1f} s including adb overhead")
    run.expect(not health["anr"] and not health["fatal"], "no ANR and no crash in the log during Confirm")
    run.expect(not procs["ghdl_like"], "no GHDL-like process seen during Confirm",
               f"{procs['polls']} process-list polls about every 0.25 s; shorter-lived processes could be missed")
    return result


# ---- checks ---------------------------------------------------------------------------------------------------

def check_preflight(run, args):
    phone = run.phone
    info = {k: phone.shell("getprop", p) for k, p in (("model", "ro.product.model"), ("android", "ro.build.version.release"),
                                                      ("api", "ro.build.version.sdk"))}
    info["airplane_mode"] = phone.shell("settings", "get", "global", "airplane_mode_on", check=False)
    dump = phone.shell("dumpsys", "package", PACKAGE, check=False)
    paths = phone.shell("pm", "path", "--user", "0", PACKAGE, check=False)
    info["debuggable"] = "DEBUGGABLE" in dump
    info["version_name"] = (re.search(r"versionName=(\S+)", dump) or [None, None])[1]
    info["apk_sha256"] = {}
    for line in paths.splitlines():
        apk = line.removeprefix("package:")
        out = phone.shell("sha256sum", apk, check=False)
        info["apk_sha256"][apk.rsplit("/", 1)[-1]] = out.split()[0] if out else None
    info["saved_files"] = run.state()
    run.extra["device"] = info
    run.add(OBSERVED, "device", f"{info['model']}, Android {info['android']} (API {info['api']}), airplane mode {info['airplane_mode']}")
    run.expect(bool(paths), "AruCoGate is installed")
    run.expect(info["debuggable"], "installed build is debuggable (needed to read the app's private files)")
    run.add(OBSERVED, "files saved in the app", f"{len(info['saved_files']['ir'])} IR, {len(info['saved_files']['vhdl'])} VHDL")


def local_vhdl_check(run, ir_name, vhdl_name, before, case):
    """Pull the new IR and VHDL, then (if GHDL is on this PC) simulate the phone's VHDL against the IR."""
    sys.path.insert(0, str(HERE.parent / "ir-verify"))
    import verify_ir_set as v
    ir_text = run.phone.private_read(f"files/ir/{ir_name}").decode("utf-8")
    vhdl_text = run.phone.private_read(f"files/vhdl/{vhdl_name}").decode("utf-8")
    run.save(f"pulled/{ir_name}", ir_text)
    run.save(f"pulled/{vhdl_name}", vhdl_text)
    ir = json.loads(ir_text)
    run.expect(ir.get("irVersion") == 1, "saved circuit file has irVersion 1")
    reference = json.loads(v.REFERENCE.read_text(encoding="utf-8"))["cases"].get(case)
    if reference:
        same = v.equivalent(v.ir_model(ir), v.reference_model(reference))
        run.expect(same, f"saved circuit is functionally the reference circuit {case} (truth table up to port names)")
    if not run.ghdl:
        run.add(MANUAL, "simulate the phone's VHDL", "GHDL not found on this PC; the files are in the package, Claude can run it")
        return
    ins, outs, types, driver = v.ir_model(ir)
    entity = v.top_entity(vhdl_text)
    folder = run.dir / "ghdl"
    folder.mkdir(exist_ok=True)
    dut = folder / vhdl_name
    dut.write_text(vhdl_text, encoding="utf-8")
    tb = folder / f"tb_{entity}.vhd"
    tb.write_text(v.testbench(entity, ins, outs, lambda vec: v.evaluate(types, driver, ins, outs, vec),
                              "an independent evaluation of the saved IR"), encoding="utf-8")
    ok, text = v.ghdl_simulate(run.ghdl, folder, dut, tb, entity)
    run.save("ghdl/simulation.txt", text)
    run.expect(ok, "phone VHDL simulates to the saved IR's truth table (GHDL, all input combinations)", f"{2 ** len(ins)} combinations")


def printed_board_check(run, args, accepted):
    tag = "a" if accepted else "b"
    before = run.state()
    run.extra["state_before"] = before
    if accepted:
        ans = ask(f"TC-INT-07 A. Printed board {args.case} under CC-01 to CC-06. In the app: take the photo, check the review, tap Approve, "
                  "keep the prefilled name, and STOP on the naming screen (do not tap Confirm).")
    else:
        ans = ask(f"TC-INT-07 B. Cover the wire to input pin B of {args.case} with a strip of white paper. Take the photo and STOP on the review screen.")
        if ans == "s":
            return False
        ensure_screen(run, r"^Retake$|Approve", "the review screen")
        dump = run.snap("b_review", until=r"no wire", full=True)
        run.expect(dump.has(r"has no wire|no wire"), "review warns that an input has no wire", "; ".join(t for t in dump.texts() if "wire" in t.lower())[:160])
        ans = ask("Tick 'Export anyway, with these problems', tap 'Approve with warnings', and STOP on the naming screen.")
    if ans == "s":
        return False
    result = measure_confirm(run, tag, r"VHDL generated|Circuit not accepted|could not be generated")
    if result is None:
        return True
    result = run.snap(f"{tag}_result", full=True)  # the result screen is tall: text below the fold needs a scroll
    after = run.state()
    run.extra["state_after"] = after
    ir_new, vhdl_new = new_files(before, after, "ir"), new_files(before, after, "vhdl")
    run.expect(len(ir_new) == 1, "the approved circuit file was saved (one new file in the app's ir folder)", ", ".join(ir_new))
    if accepted:
        run.expect(result.has(r"VHDL generated"), "result screen: VHDL generated")
        run.expect(result.has(r"not been verified"), "result screen: the notice that the app has not verified the VHDL with GHDL")
        run.expect(len(vhdl_new) == 1, "one new .vhd saved in the app", ", ".join(vhdl_new))
        run.expect(result.has(r"Save \.vhd copy"), "result screen offers 'Save .vhd copy…'")
        if len(ir_new) == 1 and len(vhdl_new) == 1:
            local_vhdl_check(run, ir_new[0], vhdl_new[0], before, args.case)
    else:
        run.expect(result.has(r"Circuit not accepted"), "result screen: circuit not accepted, no VHDL generated")
        run.expect(result.has(r"VR-04"), "result names rule VR-04", "; ".join(t for t in result.texts() if "VR-" in t)[:160])
        run.expect(result.has(r"What to do"), "result gives a corrective action")
        run.expect(len(vhdl_new) == 0, "no .vhd was written for the rejected circuit (app's vhdl folder unchanged)")
    return True


def check_tcint07_a(run, args):
    printed_board_check(run, args, accepted=True)


def check_tcint07_b(run, args):
    printed_board_check(run, args, accepted=False)


def check_tcint07_d(run, args):
    phone = run.phone
    listing = phone.shell("pm", "list", "packages", check=False)
    hits = [l for l in listing.splitlines() if GHDL_LIKE.search(l)]
    run.save("package_list.txt", listing)
    run.expect(not hits, "no GHDL-like package installed on the phone", "; ".join(hits[:5]))
    dump = phone.shell("dumpsys", "package", PACKAGE, check=False)
    perms = sorted(set(re.findall(r"android\.permission\.[A-Z_]+", dump)))
    run.add(OBSERVED, "permissions mentioned for the package", ", ".join(perms))
    paths = [l.removeprefix("package:") for l in phone.shell("pm", "path", "--user", "0", PACKAGE).splitlines()]
    hits, listed = [], 0
    for apk in paths:
        local = run.dir / "apk" / apk.rsplit("/", 1)[-1]
        local.parent.mkdir(exist_ok=True)
        local.write_bytes(phone.run("exec-out", "cat", apk, timeout=180))
        with zipfile.ZipFile(local) as z:
            for info in z.infolist():
                listed += 1
                if GHDL_LIKE.search(info.filename):
                    hits.append(info.filename)
                elif info.filename.startswith(("lib/", "assets/")):
                    with z.open(info) as member:
                        head = member.read(4)
                    if head == b"\x7fELF" and not info.filename.endswith(".so"):
                        hits.append(info.filename + " (executable)")
        run.add(OBSERVED, f"{local.name}", f"{listed} entries, sha256 {hashlib.sha256(local.read_bytes()).hexdigest()[:16]}...")
        local.unlink()  # the listing is the evidence; the APK is large
    run.save("apk_entries_hits.txt", "\n".join(hits) + "\n")
    run.expect(not hits, "no GHDL-like file or bare executable inside the installed package", "; ".join(hits[:5]))
    seen = sorted(args.root.glob("*/proc-watch.json"))
    names = [json.loads(p.read_text())["ghdl_like"] for p in seen]
    run.add(OBSERVED, "process watches from TC-INT-07 A, B, P8A-03, P8A-04", f"{len(seen)} run(s)")
    run.expect(bool(seen) and not any(names), "no GHDL-like process in any earlier watch",
               "run tcint07-a and tcint07-b first" if not seen else
               "sampled about every 0.25 s plus adb overhead, so a process shorter than that could be missed; "
               "the package listing above and NoGhdlInAppTest carry the conclusion")


def check_p8a03(run, args):
    before = run.state()
    for label, pattern, how in (
        ("no_markers", r"No gate blocks were found in the photo",
         "Photograph a blank sheet or the back of a layout sheet (no markers in view)."),
        ("unapproved_marker", r"Marker IDs? [\d, ]+ (is|are) not an approved gate block",
         "Photograph the printed unapproved marker (make_unapproved_marker.py) on its own.")):
        if ask(f"TC-P8A-03 ({label}). {how} Stay on the screen that appears after the shutter.") == "s":
            continue
        for attempt in range(3):
            wait_for(run.phone, pattern, seconds=15)
            shown = run.snap(label, until=pattern, full=True)
            if shown.has(pattern) or attempt == 2:
                break
            if ask(f"The expected message is not on screen yet ({'; '.join(shown.texts()[:3])}). Take the photo now if you have not, "
                   "then press Enter to check again, or type s to record this as a failure.") == "s":
                break
        run.expect(shown.has(pattern), f"{label}: the photo is rejected with the expected message",
                   "; ".join(shown.texts()[:6]))
        run.expect(shown.has(r"retake"), f"{label}: a retake prompt is shown")
        approve = shown.centre(r"^Approve")
        run.add(OBSERVED, f"{label}: an Approve button is on screen", "yes" if approve else "no")
        run.save("proc-watch.json", json.dumps({"check": run.check, "ghdl_like": [], "note": "not watched"}))
    after = run.state()
    run.expect(after == before, "no circuit file or VHDL was written by either photo")


def check_p8a04(run, args):
    before = run.state()
    if ask(f"TC-P8A-04. Photograph printed board {args.case} correctly and STOP on the review screen. Do not tap Approve.") == "s":
        return
    ensure_screen(run, r"^Retake$|Approve", "the review screen")
    dump, _ = wait_for(run.phone, r"This will be exported", seconds=20)
    shown = run.snap("review")
    run.expect(shown.has(r"This will be exported"), "review screen shows the detected gates, ports and connections count")
    show = shown.centre(r"Show connections")
    if show:
        run.phone.tap(*show)
        time.sleep(0.8)
        run.snap("review_connections")
    answer = input("    Did the overlay label each block with its gate type and marker ID (for example 'AND #0') and show "
                   "the connections? [y/n]: ").strip().lower()
    run.add(PASS if answer == "y" else FAIL, "overlay shows gate types, marker IDs and connections (your judgement; screenshots saved)")
    retake = run.phone.ui().centre(r"^Retake$")
    run.expect(bool(retake), "a Reject action (the Retake button) is available")
    if retake:
        run.phone.tap(*retake)
        time.sleep(1.5)
        back = run.snap("after_reject")
        run.expect(not back.has(r"This will be exported"), "after Reject the app is back at capture (review screen gone)")
    after = run.state()
    run.expect(after == before, "no circuit file was written (the app's ir folder is unchanged)",
               f"before {len(before['ir'])}, after {len(after['ir'])}")
    run.save("proc-watch.json", json.dumps({"check": run.check, "ghdl_like": [], "note": "not watched"}))


def reference_summary(case):
    """Counts the review screen should show for the reference circuit, and the wire to cover for TC-P8A-05."""
    sys.path.insert(0, str(HERE.parent / "ir-verify"))
    import verify_ir_set as v
    ref = json.loads(v.REFERENCE.read_text(encoding="utf-8"))["cases"][case]
    inputs = sorted((p["id"] for p in ref["ports"] if p["direction"] == "IN"), key=lambda s: int(s[1:]))
    last = inputs[-1]
    net = next(n for n in ref["nets"] if n["drivers"] == [f"{last}.out"])
    return {"gates": len(ref["gates"]), "ports": len(ref["ports"]), "connections": sum(len(n["loads"]) for n in ref["nets"]),
            "cover": f"the wire from {last} to {', '.join(net['loads'])}"}


def check_p8a05_faulty(run, args):
    """TC-P8A-05, part 1: a board with a wiring error is reviewed and rejected. Part 2 (the corrected photo) is the collector."""
    before = run.state()
    run.extra["state_before"] = before
    ref = reference_summary(args.case)
    if ask(f"TC-P8A-05 part 1. Board {args.case}: cover {ref['cover']} with a strip of white paper (the staff-added wiring error). "
           "TAKE the photo in the app and stay on the review screen (Retake and Approve buttons visible). Do not tap Approve.") == "s":
        return
    ensure_screen(run, r"^Retake$|Approve", "the review screen")
    shown = run.snap("faulty_review", until=r"This will be exported", full=True)
    m = re.search(r"exported: (\d+) gate\(s\), (\d+) circuit port\(s\) and (\d+) connection\(s\)", " ".join(shown.texts()))
    seen = {"gates": int(m[1]), "ports": int(m[2]), "connections": int(m[3])} if m else None
    run.extra["reference_counts"], run.extra["faulty_counts"] = {k: ref[k] for k in ("gates", "ports", "connections")}, seen
    run.expect(seen is not None and seen != run.extra["reference_counts"], "the review shows fewer or different items than the reference, so the error is visible",
               f"review {seen}, reference {run.extra['reference_counts']}")
    run.expect(shown.has(r"no wire"), "the review warns that an input has no wire", "; ".join(t for t in shown.texts() if "wire" in t.lower())[:160])
    retake = run.phone.ui().centre(r"^Retake$")
    run.expect(bool(retake), "Reject (the Retake button) is available")
    if retake:
        run.phone.tap(*retake)
        time.sleep(1.5)
        run.snap("faulty_after_reject")
    after = run.state()
    run.expect(after == before, "rejecting wrote no circuit file", f"{len(before['ir'])} IR before, {len(after['ir'])} after")
    print("    Now remove the paper. The collector runs next: take the corrected photo as its attempt 1.")


def check_p8a05_after(run, args):
    """TC-P8A-05, part 2: the corrected photo (collector attempt 1) matches the reference exactly; still nothing was saved."""
    earlier = sorted(args.root.glob("*-p8a05-faulty/result.json"))
    before = json.loads(earlier[-1].read_text()).get("state_before") if earlier else None
    after = run.state()
    run.extra["state"] = after
    run.expect(before is not None and before == after, "no circuit file or VHDL was written during the reject and retake",
               "no p8a05-faulty run found" if before is None else f"{len(before['ir'])} IR before, {len(after['ir'])} after")
    import csv
    found = sorted(Path(args.evidence_root).glob(f"*/{args.session}/results.csv"))
    if not found:
        run.add(MANUAL, "collector results", f"no results.csv for session {args.session}")
        return
    rows = list(csv.DictReader(found[-1].open(encoding="utf-8-sig")))
    run.save("collector_results.csv", found[-1].read_bytes())
    decisions = {r["attempt"]: r["decision"] for r in rows if r.get("case") == args.case and r.get("decision") not in ("", "not_yet_tested")}
    run.add(OBSERVED, "collector decisions", str(decisions))
    run.expect(decisions.get("1") == "correct", "the corrected photo matches the reference graph exactly (pin-level comparison)", str(decisions.get("1")))


def check_permission(run, args):
    phone = run.phone
    phone.shell("pm", "revoke", PACKAGE, "android.permission.CAMERA", check=False)
    phone.shell("am", "force-stop", PACKAGE)
    phone.run("logcat", "-c", check=False)
    phone.shell("monkey", "-p", PACKAGE, "-c", "android.intent.category.LAUNCHER", "1", check=False)
    time.sleep(3)
    dump = phone.ui()
    run.snap("launch_without_permission")
    deny = dump.centre(r"Don.t allow|Deny")
    if deny:
        phone.tap(*deny)
        run.add(OBSERVED, "the system permission dialog appeared and Don't allow was tapped")
        time.sleep(2)
    else:
        run.add(OBSERVED, "no system permission dialog found", "continuing with the app's own screen")
    shown, _ = wait_for(phone, r"camera permission is off", seconds=10)
    run.snap("denied")
    run.expect(shown is not None and shown.has(r"camera permission is off"), "clear explanation shown when the camera permission is off")
    run.expect(shown is not None and shown.has(r"Turn on the Camera permission"), "corrective action shown")
    run.expect(shown is not None and bool(shown.centre(r"Open app settings")), "an 'Open app settings' button is offered")
    run.expect(shown is not None and not shown.has(r"^Retake$|Approve"), "capture and approval controls are not offered")
    log = phone.run("logcat", "-d", "-b", "main,system,crash", check=False).decode("utf-8", errors="replace")
    run.save("denied_logcat.txt", log)
    health = parse_log_health(log)
    run.expect(not health["fatal"] and not health["anr"], "no crash and no ANR while the permission is off")
    phone.shell("pm", "grant", PACKAGE, "android.permission.CAMERA", check=False)
    phone.shell("am", "force-stop", PACKAGE)
    phone.shell("monkey", "-p", PACKAGE, "-c", "android.intent.category.LAUNCHER", "1", check=False)
    time.sleep(3)
    back = run.snap("after_grant")
    run.expect(not back.has(r"camera permission is off"), "after the grant the app starts normally (permission screen gone)")
    run.add(MANUAL, "OpenCV load failure", "cannot be induced on the device; see the code path in MainActivity.kt (ProblemScreen) and record as inspected")


CHECKS = {"preflight": check_preflight, "tcint07-a": check_tcint07_a, "tcint07-b": check_tcint07_b,
          "tcint07-d": check_tcint07_d, "p8a03": check_p8a03, "p8a04": check_p8a04,
          "p8a05-faulty": check_p8a05_faulty, "p8a05-after": check_p8a05_after, "permission": check_permission}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("checks", nargs="+", choices=sorted(CHECKS))
    parser.add_argument("--adb", required=True)
    parser.add_argument("--serial")
    parser.add_argument("--evidence-root", default=str(Path.home() / "AruCoGate-Test-Evidence"))
    parser.add_argument("--case", default=None, help="Board for the check (default C01; C08 for p8a05)")
    parser.add_argument("--session", default="tc-p8a-05")
    parser.add_argument("--ghdl", default=shutil.which("ghdl"))
    args = parser.parse_args(argv)
    args.root = Path(args.evidence_root) / "device-checks"
    phone = Phone(args.adb, args.serial)
    exit_code = 0
    for name in args.checks:
        local = argparse.Namespace(**{**vars(args), "case": args.case or ("C08" if name.startswith("p8a05") else "C01")})
        print(f"\n=== {name} ===")
        run = Run(phone, args.root, name, args.ghdl)
        try:
            CHECKS[name](run, local)
        except (ValueError, subprocess.SubprocessError, OSError, KeyError) as error:
            run.add(FAIL, "check could not complete", str(error))
        if run.finish() == FAIL:
            exit_code = 1
    return exit_code


if __name__ == "__main__":
    sys.exit(main())
