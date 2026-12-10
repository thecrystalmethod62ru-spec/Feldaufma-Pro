#!/usr/bin/env python3
"""Development-only diagnostic bridge. Run on a trusted PC, not in the APK.

Reads only the allowlisted diagnostic event buffer through adb run-as (debug
APK required). Uploads to an explicitly selected PRIVATE GitHub repository
using the PC's existing gh authentication. No credentials enter the phone.
"""
import argparse
import hashlib
import json
import pathlib
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PACKAGE = "de.feldaufmass.pro"
MAX_BYTES = 65536
EVENTS = frozenset("""
APP_START MAIN_RESUME MAIN_PAUSE AR_RESUME AR_PAUSE
AR_SEARCH AR_MANUAL_RECOMMENDED AR_NO_REFERENCE AR_UNAVAILABLE
AR_PAUSED AR_TRACKING_WAIT AR_MANUAL_ACTIVE AR_IDLE
AR_VISUALLY_APPLIED AR_APPLICATION_REJECTED UNCAUGHT_EXCEPTION
LEARNING_MAINTENANCE_COMPLETED LEARNING_MAINTENANCE_FAILED
AI_NAVIGATION_HANDLED AI_NAVIGATION_FAILED
AI_PROFILE_DEFAULT_SAVED AI_PROFILE_SAVE_FAILED
AI_PIPE_DIAMETER_SAVED AI_PIPE_DIAMETER_FAILED
""".split())


def command(args, *, body=None, timeout=30):
    result = subprocess.run(args, input=body, stdout=subprocess.PIPE,
                            stderr=subprocess.PIPE, timeout=timeout, check=False)
    if result.returncode:
        # Never echo arbitrary subprocess output, which could contain secrets.
        raise RuntimeError(f"{args[0]} command failed (exit {result.returncode})")
    return result.stdout


def require_private(repo):
    raw = command(["gh", "repo", "view", repo, "--json", "visibility,nameWithOwner"])
    info = json.loads(raw)
    if info.get("visibility") != "PRIVATE" or info.get("nameWithOwner","").lower() != repo.lower():
        raise ValueError("Destination must be the explicitly selected PRIVATE repository")


def parse_events(raw):
    if len(raw) > MAX_BYTES or b"<!DOCTYPE" in raw.upper() or b"<!ENTITY" in raw.upper():
        raise ValueError("Diagnostic XML too large or unsupported")
    root = ET.fromstring(raw)
    if root.tag != "map":
        raise ValueError("Invalid preferences")
    nodes = root.findall("./string[@name='eventsV1']")
    if len(nodes) != 1:
        raise ValueError("No unique diagnostic history")
    rows = (nodes[0].text or "").split(";")
    if rows[0] != "1" or len(rows) > 257:
        raise ValueError("Unknown or oversized history")
    events = []
    for row in rows[1:]:
        time_text, sep, event = row.partition(",")
        if not sep or not re.fullmatch(r"[0-9]{1,16}",time_text) or event not in EVENTS:
            raise ValueError("Unknown diagnostic event; update the bridge before export")
        events.append({"utc_ms":int(time_text),"event":event})
    return events


def capture(serial=None):
    adb = ["adb"] + (["-s",serial] if serial else [])
    raw = command(adb + ["exec-out","run-as",PACKAGE,"cat",
                        "shared_prefs/ai_diagnostics.xml"])
    events = parse_events(raw)
    if not events:
        return None
    package = command(adb + ["shell","dumpsys","package",PACKAGE])
    code = re.search(rb"(?m)^\s*versionCode=([0-9]{1,10})\b",package)
    version = re.search(rb"(?m)^\s*versionName=([0-9A-Za-z._-]{1,40})\s*$",package)
    if not code or not version:
        raise ValueError("Cannot verify installed APK version")
    # Discard all other device/package metadata.
    return {"schema":1,"kind":"debug_diagnostic_events",
            "version_code":int(code.group(1)),
            "version_name":version.group(1).decode("ascii"),
            "events":events}


def send_once(repo, serial, state_dir, dry_run=False):
    if not dry_run:
        require_private(repo)
    report = capture(serial)
    if report is None:
        return "No events yet"
    raw = json.dumps(report,indent=2,sort_keys=True,ensure_ascii=True)
    digest = hashlib.sha256(raw.encode()).hexdigest()
    if dry_run:
        print(raw)
        return "Dry run; nothing uploaded"
    state_dir.mkdir(mode=0o700,parents=True,exist_ok=True)
    key = hashlib.sha256(repo.lower().encode()).hexdigest()
    state = state_dir / (key+".sha256")
    if state.exists() and state.read_text(encoding="ascii").strip() == digest:
        return "No new diagnostic events"
    # Check immediately before transfer as well. Do not retry an uncertain
    # issue creation automatically within this call.
    require_private(repo)
    title = f"Feldaufmaß debug {report['version_code']} · {digest[:12]}"
    body = ("Development-only allowlisted events. No raw OpenCV traces, "
            "project geometry, photos, GPS or user notes.\n\n"
            f"SHA-256: {digest}\n\n```json\n{raw}\n```\n")
    command(["gh","issue","create","--repo",repo,"--title",title,
             "--body-file","-"],body=body.encode(),timeout=60)
    temp = state.with_suffix(".tmp")
    temp.write_text(digest+"\n",encoding="ascii")
    temp.replace(state)
    return "Private diagnostic report uploaded"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", required=True,help="Explicit private diagnostic repository owner/name")
    parser.add_argument("--serial",help="Optional adb device selector (never uploaded)")
    parser.add_argument("--watch",action="store_true",help="Keep running while this PC is available")
    parser.add_argument("--interval",type=int,default=900,help="Seconds between checks, minimum 300")
    parser.add_argument("--dry-run",action="store_true",help="Show sanitized local report without uploading")
    args = parser.parse_args()
    if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+",args.repo) or args.interval<300:
        parser.error("Use owner/repo and interval >= 300")
    if args.dry_run and args.watch:
        parser.error("Dry run is one-shot")
    state = pathlib.Path.home()/".feldaufmass-dev"
    while True:
        try:
            print(send_once(args.repo,args.serial,state,args.dry_run),flush=True)
        except (RuntimeError, ValueError, OSError, subprocess.TimeoutExpired, ET.ParseError) as err:
            print(f"Bridge stopped this transfer: {type(err).__name__}",file=sys.stderr,flush=True)
            if not args.watch:
                return 2
        if not args.watch:
            return 0
        time.sleep(args.interval)


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except KeyboardInterrupt:
        raise SystemExit(0)
