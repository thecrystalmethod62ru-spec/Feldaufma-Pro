#!/usr/bin/env python3
"""Persistent local experimental fitting-head training; no automatic code updates."""
import argparse
import fcntl
import hashlib
import json
import math
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import time

ROOT = Path(__file__).resolve().parent
RUN = ROOT / "continuous_training"
TRAIN_HASH = "df27ce885bbb7372cb96cdb7fc13bd706fd0599a4176053e8a90b74b26a2c6ce"
MAX_ROUNDS = 3
POLL_SECONDS = 120

def read(p):
    return json.loads(p.read_text(encoding="utf-8"))

def atomic(p, data):
    tmp = p.with_suffix(".tmp")
    tmp.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")
    tmp.replace(p)

def sha(p):
    with p.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()

def fingerprint(rows):
    keys = sorted((r["split"], r["image_sha256"], r["mask_sha256"]) for r in rows)
    return hashlib.sha256(json.dumps(keys, separators=(",", ":")).encode()).hexdigest()

def accepted(metrics):
    a, b = metrics["prior"], metrics["candidate"]
    for m in (a, b):
        if not all(math.isfinite(m[k]) and 0 <= m[k] <= 1 for k in ("balanced_accuracy", "recall", "fpr", "auc")):
            raise ValueError("Invalid metric")
    return (b["balanced_accuracy"] >= a["balanced_accuracy"] + .002
            and b["recall"] >= a["recall"] - .02
            and b["fpr"] <= a["fpr"] + .01
            and b["auc"] >= a["auc"] - .01)

def patched_train(source, round_number):
    seed = "rng=np.random.default_rng(77)"
    sample = "ids=rng.choice(ids,min(1024,len(ids)),replace=False)"
    if source.count(seed) != 1 or source.count(sample) != 1:
        raise ValueError("Training script does not match expected version")
    # Prefer hard examples from training masks ONLY; never use diagnostic masks for mining.
    repl = ("prob=expit(design(x[ids])@theta);"
            "difficulty=np.abs(prob-float(k==16))+.20;"
            "ids=rng.choice(ids,min(1024,len(ids)),replace=False,p=difficulty/difficulty.sum())")
    return source.replace(seed, "rng=np.random.default_rng(" + str(77 + round_number) + ")").replace(sample, repl)

def local_rows():
    data = read(ROOT / "photos" / "manifest.json")
    rows = data["samples"]
    if not rows or any(r["split"] not in ("train", "diagnostic") for r in rows):
        raise ValueError("Unexpected local split")
    return data, rows

def import_queue(v15):
    """Use the existing pinned, data-only queue. Never execute remote commands."""
    jobs = v15.load_queue()
    inbox = RUN / "approved_batches"
    inbox.mkdir(exist_ok=True)
    for job in jobs:
        if job["kind"] != "train_fitting":
            continue
        dest = inbox / job["id"]
        if dest.exists():
            if read(dest / "job.json") != job:
                raise ValueError("Existing job ID changed")
            continue
        with tempfile.TemporaryDirectory(dir=RUN) as tmp:
            work = Path(tmp) / "work"
            work.mkdir()
            v15.prepare_training(job, work)
            data = read(work / "photos" / "manifest.json")
            wanted = {r["image_sha256"] for r in job["samples"]}
            rows = [r for r in data["samples"] if r["image_sha256"] in wanted]
            if len(rows) != len(wanted):
                raise ValueError("Batch import mismatch")
            stage = Path(tmp) / "stage"
            stage.mkdir()
            for row in rows:
                for key in ("image", "mask"):
                    src = work / "photos" / row[key]
                    target = stage / row[key]
                    target.parent.mkdir(parents=True, exist_ok=True)
                    if not target.exists():
                        shutil.copyfile(src, target)
            atomic(stage / "rows.json", rows)
            atomic(stage / "job.json", job)
            stage.rename(dest)
            print("APPROVED BATCH SAVED", job["id"], len(rows), flush=True)

def assemble(work=None):
    """Verify every asset and decoded-pixel deduplication across all batches."""
    from PIL import Image, ImageOps
    Image.MAX_IMAGE_PIXELS = 20_000_000
    data, original = local_rows()
    entries = [(ROOT / "photos", dict(r)) for r in original]
    for folder in sorted((RUN / "approved_batches").glob("*")):
        if folder.is_dir():
            entries.extend((folder, dict(r)) for r in read(folder / "rows.json"))
    seen = {}
    rows = []
    for source, r in entries:
        paths = {}
        for key in ("image", "mask"):
            p = (source / r[key]).resolve()
            if not p.is_relative_to(source.resolve()) or sha(p) != r[key + "_sha256"]:
                raise ValueError("Asset integrity failure: " + str(p))
            paths[key] = p
        with Image.open(paths["image"]) as image, Image.open(paths["mask"]) as mask:
            image = ImageOps.exif_transpose(image).convert("RGB")
            if image.size != mask.size or mask.mode != "L":
                raise ValueError("Invalid image/mask pair")
            pixel_key = (image.size, hashlib.sha256(image.tobytes()).hexdigest())
        key = (r["split"], r["mask_sha256"])
        if pixel_key in seen:
            if key != seen[pixel_key]:
                raise ValueError("Duplicate crosses splits or has conflicting labels")
            continue
        seen[pixel_key] = key
        if work is not None:
            for k, p in paths.items():
                rel = r["split"] + "/" + k + "/" + r[k + "_sha256"] + p.suffix.lower()
                dest = work / "photos" / rel
                dest.parent.mkdir(parents=True, exist_ok=True)
                if not dest.exists():
                    shutil.copyfile(p, dest)
                r[k] = rel
        rows.append(r)
    if not any(r["split"] == "train" for r in rows) or not any(r["split"] == "diagnostic" for r in rows):
        raise ValueError("Missing training or diagnostic images")
    if work is not None:
        atomic(work / "photos" / "manifest.json", {**data, "samples": rows})
    return rows

def best_path(state):
    if state["best"] == "original":
        p = ROOT / "round76" / "prior_16.npz"
    else:
        p = (RUN / state["best"]).resolve()
        if not p.is_relative_to(RUN.resolve()):
            raise ValueError("Invalid checkpoint path")
    if sha(p) != state["best_sha256"]:
        raise ValueError("Best checkpoint missing or corrupt; refusing reset")
    return p

def initialize(rows):
    diagnostic = fingerprint([r for r in rows if r["split"] == "diagnostic"])
    file = RUN / "state.json"
    if file.exists():
        state = read(file)
        if state["diagnostic"] != diagnostic:
            raise ValueError("Fixed diagnostic set changed; refusing incomparable selection")
        best_path(state)
        return state
    state = dict(schema=1, best="original", best_sha256=sha(ROOT / "round76" / "prior_16.npz"),
                 diagnostic=diagnostic, dataset="", attempted=0, total_rounds=0,
                 production_approved=False)
    atomic(file, state)
    return state

def train_round(v15, state, expected):
    v15.original_hashes()
    source = ROOT / "train_local.py"
    if sha(source) != TRAIN_HASH:
        raise ValueError("Unexpected train_local.py version; refusing patch")
    t = v15.temp()
    if t is None or t >= 80:
        raise RuntimeError("GPU temperature unavailable or >=80 C; cooling/waiting")
    if shutil.disk_usage(RUN).free < 2_000_000_000:
        raise RuntimeError("Insufficient disk space")
    number = state["total_rounds"] + 1
    run_dir = RUN / "rounds" / ("round-" + str(number).zfill(6) + "-" + str(time.time_ns()))
    run_dir.mkdir(parents=True)
    print("TRAINING ROUND", number, "warm start", state["best"], flush=True)
    with tempfile.TemporaryDirectory(dir=RUN) as tmp:
        work = Path(tmp)
        rows = assemble(work)
        if fingerprint(rows) != expected:
            raise ValueError("Dataset changed during staging")
        shutil.copytree(ROOT / "round76", work / "round76")
        shutil.copyfile(best_path(state), work / "round76" / "prior_16.npz")
        ref = read(work / "round76" / "report.json")
        ref["prior_sha256"] = state["best_sha256"]
        atomic(work / "round76" / "report.json", ref)
        script = work / "train_local.py"
        script.write_text(patched_train(source.read_text(), number), encoding="utf-8")
        env = {**os.environ, "TF_FORCE_GPU_ALLOW_GROWTH": "true", "PYTHONUNBUFFERED": "1"}
        with (run_dir / "log.txt").open("w") as log:
            proc = subprocess.Popen([sys.executable, str(script)], cwd=work, env=env,
                                    stdout=log, stderr=subprocess.STDOUT)
            start = time.monotonic()
            try:
                while proc.poll() is None:
                    time.sleep(2)
                    t = v15.temp()
                    if t is None or t >= 85 or time.monotonic() - start > 1800:
                        raise RuntimeError("GPU thermal guard or 30-minute round limit")
                if proc.returncode:
                    raise RuntimeError("Training failed; see " + str(run_dir / "log.txt"))
            finally:
                if proc.poll() is None:
                    proc.terminate()
                    try:
                        proc.wait(timeout=10)
                    except subprocess.TimeoutExpired:
                        proc.kill()
                        proc.wait()
        reports = list((work / "local_runs").glob("*/report.json"))
        if len(reports) != 1:
            raise ValueError("Expected exactly one completed report")
        result = read(reports[0])
        candidate = reports[0].with_name("candidate.npz")
        if (result["prior_sha256"] != state["best_sha256"]
            or result["candidate_sha256"] != sha(candidate)
            or result["checkpoint_sha256"] != v15.original_hashes()["base.keras"]
            or result["production_approved"] is not False):
            raise ValueError("Training result provenance mismatch")
        promote = accepted(result["metrics"])
        shutil.copyfile(candidate, run_dir / "candidate.npz")
        result.update(round=number, dataset_sha256=expected, selected=promote,
                      previous_best_sha256=state["best_sha256"],
                      validation_scope="Repeated fitting diagnostic, not independent field test",
                      production_approved=False)
        atomic(run_dir / "report.json", result)
    v15.original_hashes()
    updated = dict(state, attempted=state["attempted"] + 1, total_rounds=number)
    if promote:
        updated.update(best=str((run_dir / "candidate.npz").relative_to(RUN)),
                       best_sha256=result["candidate_sha256"])
    atomic(RUN / "state.json", updated)
    atomic(RUN / "latest_report.json", result)
    print("ROUND COMPLETE", number, "ACCEPTED" if promote else "REJECTED",
          json.dumps(result["metrics"]), flush=True)
    return updated

def self_test():
    good = dict(balanced_accuracy=.8, recall=.8, fpr=.2, auc=.9)
    assert accepted(dict(prior=good, candidate=dict(good, balanced_accuracy=.81)))
    assert not accepted(dict(prior=good, candidate=good))
    assert not accepted(dict(prior=good, candidate=dict(good, balanced_accuracy=.81, recall=.7)))
    assert not accepted(dict(prior=good, candidate=dict(good, balanced_accuracy=.81, fpr=.25)))
    assert "difficulty" in patched_train("rng=np.random.default_rng(77)\nids=rng.choice(ids,min(1024,len(ids)),replace=False)", 1)
    assert fingerprint([]) == fingerprint([])
    print("CONTINUOUS TRAINER SELF TEST OK")

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--self-test", action="store_true")
    parser.add_argument("--once", action="store_true", help="Run at most one round")
    args = parser.parse_args()
    if args.self_test:
        self_test()
        return 0
    import spatial_trainer_v15 as v15
    v15.original_hashes()
    RUN.mkdir(exist_ok=True)
    (ROOT / "trainer_jobs").mkdir(exist_ok=True)
    with (ROOT / "trainer_jobs" / "trainer.lock").open("a") as lock:
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            print("Old trainer is still running. Stop it with Ctrl+C first.", flush=True)
            return 1
        print("Spatial AI continuous fitting trainer; no schedule. Ctrl+C to stop.", flush=True)
        last_poll = 0.0
        while True:
            try:
                if time.monotonic() - last_poll >= POLL_SECONDS or last_poll == 0:
                    last_poll = time.monotonic()
                    try:
                        import_queue(v15)
                    except Exception as e:
                        print("QUEUE ERROR; retaining existing approved data:", e, flush=True)
                rows = assemble()
                current = fingerprint(rows)
                state = initialize(rows)
                if state["dataset"] != current:
                    state.update(dataset=current, attempted=0)
                    atomic(RUN / "state.json", state)
                if state["attempted"] < MAX_ROUNDS:
                    train_round(v15, state, current)
                    if args.once:
                        return 0
                    continue
                print("WAITING FOR NEW APPROVED DATA; best checkpoint saved.", flush=True)
                if args.once:
                    return 0
                time.sleep(POLL_SECONDS)
            except Exception as e:
                print("PAUSED:", e, flush=True)
                if args.once:
                    return 1
                time.sleep(POLL_SECONDS)

if __name__ == "__main__":
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        print("\nStopped. Last completed checkpoint retained.")
