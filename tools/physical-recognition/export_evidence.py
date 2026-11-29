"""Gather the small, text-only evidence needed for the remaining AruCoGate verification into one folder (and a zip).

Run it through export-evidence.ps1. It reads the local evidence root (pilot, engineering, replays), the G6 timing
reports and a little metadata. It copies only json, csv, txt, md and vhd files up to a size limit. Photographs, PDFs and
other binaries are left out and only counted. Nothing in the evidence root is changed or deleted.
"""

import argparse
from collections import Counter
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import platform
import shutil
import subprocess
import sys
import zipfile

TEXT = {".json", ".csv", ".txt", ".md", ".vhd"}
DEFAULT_DIRS = ("pilot", "engineering", "replays", "physical", "device-checks")
MAX_FILE = 2_000_000
G6_SIGNATURE = "G6 timing benchmark for SRS PR-05"
SKIP_DIRS = {".git", "node_modules", ".gradle", "AppData", "Windows", "Program Files", "Program Files (x86)",
             "$Recycle.Bin", "__pycache__", "site-packages", ".venv"}
PACKAGE = "com.arucogate"


def sha(path):
    h = hashlib.sha256()
    with open(path, "rb") as stream:
        for block in iter(lambda: stream.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()


def walk(root, max_depth=None):
    root = Path(root)
    base = len(root.parts)
    for current, dirs, files in os.walk(root):
        depth = len(Path(current).parts) - base
        dirs[:] = [d for d in dirs if d not in SKIP_DIRS and not (max_depth is not None and depth >= max_depth)]
        for name in files:
            yield Path(current) / name


def run(cmd, cwd=None):
    try:
        done = subprocess.run(cmd, capture_output=True, timeout=60, cwd=cwd)
        return done.stdout.decode("utf-8", errors="replace").strip() if done.returncode == 0 else None
    except (OSError, subprocess.SubprocessError):
        return None


def copy_evidence(evidence, out, include_dirs):
    """Copy the text evidence. Returns (manifest rows, excluded counter, notes)."""
    rows, excluded, notes = [], Counter(), []
    seen = {}  # sha256 -> relative path of a file copied from a non-replay folder
    ordered = sorted(include_dirs, key=lambda d: d == "replays")  # replays last, so duplicates are recognised
    for top in ordered:
        folder = evidence / top
        if not folder.is_dir():
            notes.append(f"Not found, skipped: {folder}")
            continue
        for path in sorted(walk(folder)):
            rel = path.relative_to(evidence)
            suffix = path.suffix.lower()
            size = path.stat().st_size
            screenshot = top == "device-checks" and suffix == ".png" and path.name.endswith("_screen.png") and size <= 1_500_000
            if path.name.startswith(".") or (suffix not in TEXT and not screenshot):
                excluded[suffix or "(none)"] += 1
                continue
            if size > MAX_FILE:
                excluded["(over size limit)"] += 1
                notes.append(f"Too large, skipped: {rel} ({size} bytes)")
                continue
            digest = sha(path)
            if top == "replays" and digest in seen:
                excluded["(duplicate of an earlier file)"] += 1
                continue
            target = out / "evidence" / rel
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(path, target)
            if top != "replays":
                seen.setdefault(digest, rel.as_posix())
            rows.append({"path": f"evidence/{rel.as_posix()}", "bytes": size, "sha256": digest})
    return rows, excluded, notes


def root_records(evidence, out):
    """Endorsement, approval and similar small records sitting beside the session folders."""
    rows = []
    for path in sorted(evidence.glob("*.json")) + sorted(evidence.glob("*/*.json")):
        low = path.name.lower()
        if any(word in low for word in ("endorse", "approval")) and path.stat().st_size <= MAX_FILE:
            rel = path.relative_to(evidence)
            target = out / "evidence" / rel
            if not target.exists():
                target.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(path, target)
                rows.append({"path": f"evidence/{rel.as_posix()}", "bytes": path.stat().st_size, "sha256": sha(path)})
    return rows


def find_g6(explicit, roots, max_depth):
    found = {}
    for item in explicit:
        path = Path(item)
        if path.is_file():
            found[sha(path)] = path
    for root in roots:
        if not Path(root).is_dir():
            continue
        for path in walk(root, max_depth):
            if path.suffix.lower() not in {".txt", ".log", ".md", ""}:
                continue
            try:
                if path.stat().st_size > 1_000_000:
                    continue
                with open(path, "rb") as stream:
                    head = stream.read(65536).decode("utf-8", errors="replace")
            except OSError:
                continue
            if G6_SIGNATURE in head:
                found.setdefault(sha(path), path)
    return found


def pull_private(adb, serial, folder, suffix):
    """Read small files from the app's private storage (debug build, run-as). Returns {name: bytes}."""
    if not adb:
        return {}
    base = [adb] + (["-s", serial] if serial else [])

    def call(*args):
        done = subprocess.run(base + list(args), capture_output=True, timeout=45)
        return done.stdout if done.returncode == 0 else None

    listing = call("shell", "run-as", PACKAGE, "ls", "-1", folder)
    if not listing:
        return {}
    pulled = {}
    for name in listing.decode("utf-8", errors="replace").split():
        if name.endswith(suffix):
            body = call("exec-out", "run-as", PACKAGE, "cat", f"{folder}/{name}")
            if body:
                pulled[name] = body
    return pulled


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--evidence-root", required=True)
    parser.add_argument("--out", required=True, help="Folder to create (it must not exist or must be empty)")
    parser.add_argument("--repo", help="The local clone, for the commit and APK metadata")
    parser.add_argument("--g6", nargs="*", default=[], help="G6 report files, if you know where they are")
    parser.add_argument("--g6-search", nargs="*", default=[], help="Extra folders to search for G6 reports")
    parser.add_argument("--include-dirs", nargs="*", default=list(DEFAULT_DIRS))
    parser.add_argument("--adb", help="adb.exe: also read G6 reports still on the phone")
    parser.add_argument("--serial")
    parser.add_argument("--no-zip", action="store_true")
    args = parser.parse_args(argv)

    evidence = Path(args.evidence_root).resolve()
    if not evidence.is_dir():
        sys.exit(f"Evidence root not found: {evidence}")
    out = Path(args.out).resolve()
    if out.exists() and any(out.iterdir()):
        sys.exit(f"{out} is not empty. Give a new folder so nothing is overwritten.")
    out.mkdir(parents=True, exist_ok=True)

    rows, excluded, notes = copy_evidence(evidence, out, args.include_dirs)
    rows += root_records(evidence, out)

    home = Path.home()
    roots = [evidence, Path.cwd(), home / "Downloads", home / "Desktop", home / "Documents",
             Path("C:/CodexWorkspace"), Path("C:/ClaudeWorkspace")]
    if args.repo:
        roots.append(Path(args.repo))
    roots += [Path(p) for p in args.g6_search]
    g6 = find_g6(args.g6, roots, max_depth=6)
    g6_rows = []
    for index, (digest, path) in enumerate(sorted(g6.items(), key=lambda kv: kv[1].stat().st_mtime), 1):
        target = out / "g6" / f"g6-report-{index:02}-{path.name}"
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(path, target)
        g6_rows.append({"path": target.relative_to(out).as_posix(), "source": str(path), "bytes": path.stat().st_size,
                        "sha256": digest, "modified_utc": datetime.fromtimestamp(path.stat().st_mtime, timezone.utc).isoformat(timespec="seconds")})
    for name, body in pull_private(args.adb, args.serial, "files/g6_timing", ".txt").items():
        digest = hashlib.sha256(body).hexdigest()
        if digest in g6:
            continue
        target = out / "g6" / f"device-{name}"
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(body)
        g6_rows.append({"path": target.relative_to(out).as_posix(), "source": f"phone files/g6_timing/{name}",
                        "bytes": len(body), "sha256": digest})
    device_rows = []
    for folder, suffix in (("files/ir", ".json"), ("files/vhdl", ".vhd")):
        for name, body in pull_private(args.adb, args.serial, folder, suffix).items():
            target = out / "device-private" / folder.split("/")[1] / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(body)
            device_rows.append({"path": target.relative_to(out).as_posix(), "bytes": len(body),
                                "sha256": hashlib.sha256(body).hexdigest()})
    if not g6_rows:
        notes.append("NO G6 REPORT FOUND. Re-run with -G6 <file> or -G6Search <folder>.")

    repo = args.repo
    meta = {
        "created_utc": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "exporter": "tools/physical-recognition/export_evidence.py",
        "host": {"platform": platform.platform(), "python": sys.version.split()[0]},
        "evidence_root": str(evidence),
        "top_level_entries_not_included": sorted(p.name for p in evidence.iterdir() if p.name not in args.include_dirs
                                                 and not p.name.lower().endswith(".json")),
        "git": {"head": run(["git", "rev-parse", "HEAD"], repo), "branch": run(["git", "branch", "--show-current"], repo),
                "status_short": run(["git", "status", "--short"], repo)} if repo else None,
        "excluded_by_type": dict(excluded),
        "notes": notes,
        "files": rows,
        "g6_reports": g6_rows,
        "phone_private_files": device_rows,
    }
    (out / "manifest.json").write_text(json.dumps(meta, indent=2) + "\n", encoding="utf-8")

    sessions = sorted({Path(r["path"]).parts[1:3] for r in rows if Path(r["path"]).name == "session.json"})
    irs = [r for r in rows if r["path"].endswith("/ir.json")]
    lines = ["# Evidence package", "",
             f"Created {meta['created_utc']}. Files: {len(rows)} evidence, {len(g6_rows)} G6 report(s). "
             f"Total {sum(r['bytes'] for r in rows) + sum(r['bytes'] for r in g6_rows) + sum(r['bytes'] for r in device_rows):,} bytes.", "",
             "| Session | ir.json | report.txt | result_*.txt | .vhd |", "|---|---|---|---|---|"]
    for top, name in sessions:
        prefix = f"evidence/{top}/{name}/"
        mine = [r["path"] for r in rows if r["path"].startswith(prefix)]
        lines.append(f"| {top}/{name} | {sum(p.endswith('/ir.json') for p in mine)} | "
                     f"{sum(p.endswith('/report.txt') for p in mine)} | "
                     f"{sum('/result_' in p for p in mine)} | {sum(p.endswith('.vhd') for p in mine)} |")
    lines += ["", f"IR files in total: {len(irs)}. Excluded by type: {dict(excluded) or 'none'}.", ""]
    lines += [f"- {n}" for n in notes]
    (out / "INDEX.md").write_text("\n".join(lines) + "\n", encoding="utf-8")

    if not args.no_zip:
        archive = out.with_suffix(".zip")
        with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED) as bundle:
            for path in sorted(out.rglob("*")):
                if path.is_file():
                    bundle.write(path, path.relative_to(out).as_posix())
        print(f"Zip: {archive} ({archive.stat().st_size:,} bytes)")
    print((out / "INDEX.md").read_text(encoding="utf-8"))
    print(f"Package folder: {out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
