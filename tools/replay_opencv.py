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

def replay(d, angular=True, *, pixel_factor=1.0, pose_out=None):
    if pixel_factor not in (0.8, 0.9, 1.0):
        raise ValueError('unsupported experimental pixel factor')
    if pose_out is not None:
        pose_out.clear()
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
    scale = (reprojection_scale(k) if angular else 1.) * pixel_factor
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
    if accepted and pose_out is not None:
        pose_out.update(rotation=rotation.copy(), translation=t.reshape(3).copy())
    return f"{'candidate' if accepted else 'rejected'} {n}/{total} RMS={rms:.3f}px frames={frames} normalized={rms/scale:.3f}px"

def recorded_transform(d):
    """Project-to-live transform from the recorded Android PnP and camera pose."""
    r, _ = cv2.Rodrigues(np.asarray(d["rvec"], dtype=np.float64))
    t = np.asarray(d["tvec"], dtype=np.float64)
    x,y,z,w = np.asarray(d["camera_quaternion"], dtype=np.float64)
    n = x*x+y*y+z*z+w*w
    if not np.isfinite(n) or n < 1e-8:
        raise ValueError("Invalid camera quaternion")
    s = 2/n
    live = np.array([[1-s*(y*y+z*z),s*(x*y-z*w),s*(x*z+y*w)],
                     [s*(x*y+z*w),1-s*(x*x+z*z),s*(y*z-x*w)],
                     [s*(x*z-y*w),s*(y*z+x*w),1-s*(x*x+y*y)]])
    rotation = live @ np.diag([1.,-1.,-1.]) @ r
    translation = np.asarray(d["camera_translation"], dtype=np.float64) + rotation @ (r.T @ t)
    return translation, rotation

def replay_gate(records, shadow=False):
    """Replay the 3/4-frame metric gate on recorded poses and actual checked points.

    Missing observations reset the offline sequence. Only recorded frames are
    tested; no claim that an alternate detector would have followed this path.
    """
    sequence, rows = [], []
    required = 0
    last = first = None
    context = None
    for d in records:
        if "gate_verified" not in d or not d.get("route"):
            sequence, required, last, first, context = [], 0, None, None, None
            continue
        time_ns = d["frame_timestamp_ns"]
        key = (d["registration_generation"], d["map_revision"])
        if key != context or last is None or time_ns-last > 20_000_000_000 or (
                first is not None and time_ns-first > 45_000_000_000):
            sequence, required, first, last = [], 0, None, None
        context = key
        if last is not None and time_ns <= last:
            continue
        last = time_ns
        evidence = d.get("detector_shadow") if shadow else d
        points = np.asarray(d["route"], dtype=np.float64)
        decision = "no pose"
        verified = False
        spread = 0.
        need = 0
        if evidence and evidence.get("accepted"):
            n, m = evidence["inliers"], evidence["matches"]
            need = 3 if n>=10 and 2*n>=m else 4 if n>=15 and 5*n>=2*m else 0
        if not need or not np.isfinite(points).all():
            sequence, required, first = [], 0, None
        else:
            translation, rotation = recorded_transform(evidence)
            decision = "consistent"
            for previous_t, previous_r in sequence:
                angle = np.degrees(np.arccos(np.clip((np.trace(previous_r.T @ rotation)-1)/2,-1,1)))
                delta = points @ (rotation-previous_r).T + translation-previous_t
                distance = float(np.max(np.linalg.norm(delta,axis=1)))
                spread = max(spread,distance)
                if angle > 3 or distance > .05:
                    decision = "rotation" if angle>3 else "geometry"
                    sequence, required, first = [], 0, None
                    break
            if not sequence:
                first = time_ns
            sequence.append((translation,rotation))
            required = max(required,need)
            verified = len(sequence)>=required
        rows.append({"frame":d.get("frame"),"count":len(sequence),"required":required,
                     "decision":decision,"pairwise_displacement_cm":round(spread*100,3),
                     "verified":verified,"phone_verified":d["gate_verified"],
                     "phone_applied":d.get("route_restored")})
        if verified:
            sequence, required, first = [], 0, None
    return {"frames":len(rows),"verified":sum(r["verified"] for r in rows),"details":rows}

def workspace_pose(row, prefix):
    t = np.asarray(row[prefix+"_translation"], dtype=float).reshape(3)
    q = np.asarray(row[prefix+"_quaternion"], dtype=float).reshape(4)
    length = np.linalg.norm(q)
    if not np.isfinite(t).all() or not np.isfinite(length) or abs(length-1) > .01:
        raise ValueError("Invalid workspace pose")
    x,y,z,w = q/length
    rotation = np.array([[1-2*(y*y+z*z),2*(x*y-z*w),2*(x*z+y*w)],
                         [2*(x*y+z*w),1-2*(x*x+z*z),2*(y*z-x*w)],
                         [2*(x*z-y*w),2*(y*z+x*w),1-2*(x*x+y*y)]])
    return t, rotation

def replay_workspace(records):
    """Same-frame visual/anchor residual and change since the first valid pair."""
    details = []
    baseline = context = last = None
    for row in records:
        if row.get("event") != "workspace":
            continue
        key = (row["registration_generation"],row["map_revision"],row["anchor"])
        timestamp = row["frame_timestamp_ns"]
        if context != key:
            baseline = last = None
            context = key
        if last is not None and timestamp <= last:
            continue
        last = timestamp
        if "visual_translation" not in row:
            details.append({"timestamp_ns":timestamp,"status":"no visual pose"})
            continue
        points = np.asarray(row["route"],dtype=float).reshape(-1,3)
        if not len(points) or not np.isfinite(points).all():
            raise ValueError("Invalid workspace geometry")
        a,ar = workspace_pose(row,"raw")
        v,vr = workspace_pose(row,"visual")
        t,r = ar.T @ (v-a), ar.T @ vr
        if baseline is None:
            baseline = t,r
        bt,br = baseline
        residual = np.linalg.norm(points @ (r-np.eye(3)).T+t,axis=1).max()
        drift = np.linalg.norm(points @ (r-br).T+t-bt,axis=1).max()
        details.append({"timestamp_ns":timestamp,"residual_cm":100*residual,
                        "baseline_change_cm":100*drift,"over_target":bool(residual>.05)})
    return {"samples":len(details),"over_target":sum(d.get("over_target",False) for d in details),
            "details":details}

def compare(records):
    """Same recorded inputs, fixed RNG seed, no claim of absolute accuracy."""
    workspace = replay_workspace(records)
    records = [d for d in records if d.get("event") != "workspace"]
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
    return {"summary": summary, "frames": rows, "workspace": workspace,
            "recorded_gate": replay_gate(records), "shadow_gate": replay_gate(records, shadow=True)}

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
            if d.get("event") == "workspace":
                continue
            cv2.setRNGSeed(42)
            print(f"Frame {d.get('frame', i)}: original={d.get('diagnostic')}; replay={replay(d)}")
