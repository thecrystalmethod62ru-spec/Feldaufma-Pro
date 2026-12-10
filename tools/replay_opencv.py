#!/usr/bin/env python3
"""Replay recorded OpenCV PnP inputs. pip install numpy opencv-python-headless.
Usage: python tools/replay_opencv.py opencv_test.jsonl
No ARCore simulation or ground-truth accuracy claim.
"""
import base64
import json
import sys
import argparse
import time
import cv2
import numpy as np

def reprojection_scale(k):
    focal = min(k[0,0], k[1,1])
    return max(1., min(3., focal/438.)) if np.isfinite(focal) and focal > 0 else 1.

def replay(d, angular=True):
    if d["schema"] not in (1, 2):
        raise ValueError("Unsupported trace schema")
    xyz = np.asarray(d["landmarks"], np.float32).reshape(-1, 3)
    uv = np.asarray(d["pixels"], np.float32).reshape(-1, 2)
    ref = np.frombuffer(base64.b64decode(d["reference_descriptors"]), np.uint8).reshape(-1, 32)
    cur = np.frombuffer(base64.b64decode(d["current_descriptors"]), np.uint8).reshape(-1, 32)
    k = np.asarray(d["intrinsics"], np.float64).reshape(3, 3)
    if len(ref) < 2 or len(cur) < 2 or len(ref) != len(xyz) or len(cur) != len(uv):
        return "Invalid features"
    bf = cv2.BFMatcher(cv2.NORM_HAMMING)
    if d.get("global_reverse") is not None:
        reverse_rows = d["global_reverse"]
        if len(reverse_rows) != len(cur):
            return "Invalid global matches"
        reverse = {i: row for i, row in enumerate(reverse_rows) if 0 <= row < len(ref)}
    else:
        reverse = {m.queryIdx: m.trainIdx for pair in bf.knnMatch(cur, ref, k=2)
                   if len(pair) == 2 for m, n in [pair] if m.distance < .75*n.distance}
    matches = [m for pair in bf.knnMatch(ref, cur, k=2) if len(pair) == 2
               for m, n in [pair] if m.distance < .75*n.distance
               and reverse.get(m.trainIdx) == m.queryIdx]
    if len(matches) < 12:
        return f"ORB {len(matches)}/12"
    world = np.asarray([xyz[m.queryIdx] for m in matches], np.float32)
    pixels = np.asarray([uv[m.trainIdx] for m in matches], np.float32)
    scale = reprojection_scale(k) if angular else 1.
    ok, r, t, indices = cv2.solvePnPRansac(world, pixels, k, None,
        iterationsCount=1000, reprojectionError=3.0*scale, confidence=.99, flags=cv2.SOLVEPNP_EPNP)
    if not ok or indices is None:
        return "PnP failed"
    idx = indices.ravel()
    n, total = len(idx), len(matches)
    frames = 3 if n >= 10 and 2*n >= total else 4 if n >= 15 and 5*n >= 2*total else 0
    if not frames:
        return f"RANSAC {n}/{total} rejected"
    ok, r, t = cv2.solvePnP(world[idx], pixels[idx], k, None, r, t, True, cv2.SOLVEPNP_ITERATIVE)
    if not ok:
        return "Refinement failed"
    rotation, _ = cv2.Rodrigues(r)
    if np.any((world[idx] @ rotation.T + t.reshape(1,3))[:,2] <= .05):
        return "Invalid depth"
    spread = .12 if frames == 4 else .08
    if np.any(np.ptp(pixels[idx], axis=0) < spread*np.array([k[0,0], k[1,1]])):
        return "Clustered features"
    projected, _ = cv2.projectPoints(world[idx], r, t, k, None)
    rms = float(np.sqrt(np.mean(np.sum((projected.reshape(-1,2)-pixels[idx])**2, axis=1))))
    accepted = np.isfinite(rms) and rms <= (2.5 if frames == 4 else 3.0)*scale
    return f"{'candidate' if accepted else 'rejected'} {n}/{total} RMS={rms:.3f}px frames={frames} normalized={rms/scale:.3f}px"

def compare(records):
    """Same recorded inputs, fixed RNG seed, no claim of absolute accuracy."""
    rows = []
    for i, d in enumerate(records, 1):
        row = {"frame": d.get("frame", i), "original": d.get("diagnostic"),
               "original_accepted": d.get("accepted")}
        for label, angular in (("fixed_pixels", False), ("angular", True)):
            cv2.setRNGSeed(42)
            start = time.perf_counter()
            result = replay(d, angular=angular)
            row[label] = {"result": result, "accepted": result.startswith("candidate "),
                          "elapsed_ms": round((time.perf_counter()-start)*1000, 3)}
        shadow = d.get("detector_shadow")
        if shadow is not None:
            if shadow.get("timestamp_ns") != d.get("timestamp_ns"):
                raise ValueError("Detector comparison uses a different image")
            cv2.setRNGSeed(42)
            result = replay(shadow)
            row["detector_shadow"] = {
                "fast_threshold": shadow.get("fast_threshold"),
                "baseline_features": len(d["pixels"]), "shadow_features": len(shadow["pixels"]),
                "result": result, "accepted": result.startswith("candidate "),
                "phone_elapsed_ms": shadow.get("elapsed_ms"),
                "phone_accepted": shadow.get("accepted")}
        rows.append(row)
    summary = {"frames": len(rows), "fixed_pixels_accepted": sum(r["fixed_pixels"]["accepted"] for r in rows),
               "angular_accepted": sum(r["angular"]["accepted"] for r in rows),
               "improved": sum(r["angular"]["accepted"] and not r["fixed_pixels"]["accepted"] for r in rows),
               "regressed": sum(r["fixed_pixels"]["accepted"] and not r["angular"]["accepted"] for r in rows)}
    paired = [r for r in rows if "detector_shadow" in r]
    summary["detector_pairs"] = len(paired)
    summary["detector_baseline_accepted"] = sum(r["angular"]["accepted"] for r in paired)
    summary["detector_shadow_accepted"] = sum(r["detector_shadow"]["accepted"] for r in paired)
    return {"summary": summary, "frames": rows}

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("trace")
    parser.add_argument("--compare", action="store_true", help="Compare old fixed-pixel and current angular gates")
    parser.add_argument("--output", help="Save a machine-readable comparison report")
    args = parser.parse_args()
    with open(args.trace, encoding="utf-8") as file:
        records = [json.loads(line) for line in file if line.strip()]
    if args.compare or args.output:
        report = compare(records)
        if args.output:
            with open(args.output, "w", encoding="utf-8") as file:
                json.dump(report, file, indent=2)
        print(json.dumps(report["summary"], indent=2))
    else:
        for i, d in enumerate(records, 1):
            cv2.setRNGSeed(42)
            print(f"Frame {d.get('frame', i)}: original={d.get('diagnostic')}; replay={replay(d)}")
