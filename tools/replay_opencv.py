#!/usr/bin/env python3
"""Replay recorded OpenCV PnP inputs. pip install numpy opencv-python-headless.
Usage: python tools/replay_opencv.py opencv_test.jsonl
No ARCore simulation or ground-truth accuracy claim.
"""
import base64
import json
import sys
import cv2
import numpy as np

def replay(d):
    if d["schema"] != 1:
        raise ValueError("Unsupported trace schema")
    xyz = np.asarray(d["landmarks"], np.float32).reshape(-1, 3)
    uv = np.asarray(d["pixels"], np.float32).reshape(-1, 2)
    ref = np.frombuffer(base64.b64decode(d["reference_descriptors"]), np.uint8).reshape(-1, 32)
    cur = np.frombuffer(base64.b64decode(d["current_descriptors"]), np.uint8).reshape(-1, 32)
    k = np.asarray(d["intrinsics"], np.float64).reshape(3, 3)
    if len(ref) < 2 or len(cur) < 2 or len(ref) != len(xyz) or len(cur) != len(uv):
        return "Invalid features"
    bf = cv2.BFMatcher(cv2.NORM_HAMMING)
    reverse = {m.queryIdx: m.trainIdx for pair in bf.knnMatch(cur, ref, k=2)
               if len(pair) == 2 for m, n in [pair] if m.distance < .75*n.distance}
    matches = [m for pair in bf.knnMatch(ref, cur, k=2) if len(pair) == 2
               for m, n in [pair] if m.distance < .75*n.distance
               and reverse.get(m.trainIdx) == m.queryIdx]
    if len(matches) < 12:
        return f"ORB {len(matches)}/12"
    world = np.asarray([xyz[m.queryIdx] for m in matches], np.float32)
    pixels = np.asarray([uv[m.trainIdx] for m in matches], np.float32)
    ok, r, t, indices = cv2.solvePnPRansac(world, pixels, k, None,
        iterationsCount=1000, reprojectionError=3.0, confidence=.99, flags=cv2.SOLVEPNP_EPNP)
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
    accepted = np.isfinite(rms) and rms <= (2.5 if frames == 4 else 3.0)
    return f"{'candidate' if accepted else 'rejected'} {n}/{total} RMS={rms:.3f}px frames={frames}"

if __name__ == "__main__":
    with open(sys.argv[1], encoding="utf-8") as file:
        for line in file:
            try:
                d = json.loads(line)
                print(f"Frame {d['frame']}: original={d['diagnostic']}; replay={replay(d)}")
            except (ValueError, KeyError, cv2.error) as error:
                print(f"Invalid frame: {error}")
