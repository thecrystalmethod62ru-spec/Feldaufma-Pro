"""Autonomous synthetic AR stress replay with known geometry.

These are synthetic 2D/3D correspondences and descriptors, not real camera
images or ARCore simulation. Difficult scenarios are reported even when the
baseline fails. No experiment authorizes a production parameter change.
"""
import argparse
import base64
import json
from pathlib import Path
import cv2
import numpy as np
from ar_optimize import evaluate, optimize

SCENARIOS = ("clean", "occlusion", "noise", "outliers", "severe_occlusion",
             "descriptor_damage", "mixed_degradation", "far_controls",
             "unrelated", "clustered", "few_features", "repeated_descriptors",
             "coherent_wrong_place")
NEGATIVES = {"unrelated", "clustered", "few_features", "repeated_descriptors",
             "coherent_wrong_place"}
STRICT = {"clean", "occlusion", "unrelated", "clustered", "few_features",
          "repeated_descriptors"}


def generate(seed, scenario):
    if scenario not in SCENARIOS:
        raise ValueError("unknown scenario")
    rng = np.random.default_rng(seed)
    n = 64
    xyz = rng.uniform([-2., -1.5, 3.], [2., 1.5, 7.], (n, 3)).astype(np.float32)
    if scenario == "clustered":
        xyz[:, :2] *= .0001
    r = np.zeros(3) if scenario == "clustered" else rng.uniform(-.12, .12, 3)
    t = np.zeros(3) if scenario == "clustered" else rng.uniform(-.3, .3, 3)
    focal = float(rng.choice([438,800,876,1314]))
    k = np.array([[focal,0.,640.],[0.,focal,480.],[0.,0.,1.]])
    uv, _ = cv2.projectPoints(xyz,r,t,k,None)
    uv = uv.reshape(-1,2)
    ref = rng.integers(0,256,(n,32),dtype=np.uint8)
    cur = ref.copy()
    if scenario in ("noise","mixed_degradation"):
        uv += rng.normal(0,(.8 if scenario=="noise" else 1.4)*focal/800,uv.shape)
    if scenario in ("outliers","mixed_degradation"):
        ids = rng.choice(n,16 if scenario=="outliers" else 20,replace=False)
        uv[ids] = rng.uniform([0,0],[1280,960],(len(ids),2))
    if scenario in ("descriptor_damage","mixed_degradation"):
        # Independent bit corruption (appearance-change proxy, not ORB on images).
        bits = rng.random((n,256)) < (.12 if scenario=="descriptor_damage" else .18)
        cur ^= np.packbits(bits,axis=1)
    if scenario == "unrelated":
        cur = np.bitwise_xor(ref, np.uint8(255))
        uv = rng.uniform([0,0],[1280,960],uv.shape).astype(np.float32)
    if scenario == "repeated_descriptors":
        ref[:] = ref[0]
        cur[:] = cur[0]
    if scenario in ("occlusion","severe_occlusion","few_features","mixed_degradation"):
        keep={"occlusion":32,"severe_occlusion":16,"few_features":6,"mixed_degradation":28}[scenario]
        ids = rng.choice(n,keep,replace=False)
        cur,uv = cur[ids],uv[ids]
    order = rng.permutation(len(cur))
    cur,uv = cur[order],uv[order]
    controls = [[0,0,3],[2,0,5],[-2,1,6]]
    if scenario == "far_controls":
        controls += [[30,0,5],[100,0,5],[1000,0,5]]
        uv += rng.normal(0,.2*focal/800,uv.shape)
    # coherent_wrong_place represents an indistinguishable repeated physical
    # structure at a different location. Geometry alone may accept it; this
    # is intentionally a reported vulnerability, not a strict passing fixture.
    trace = dict(schema=1, landmarks=xyz.tolist(), pixels=uv.tolist(),
                 reference_descriptors=base64.b64encode(ref.tobytes()).decode("ascii"),
                 current_descriptors=base64.b64encode(cur.tobytes()).decode("ascii"),
                 intrinsics=k.ravel().tolist())
    return dict(group=f"synthetic-{seed}",split="train" if seed%2==0 else "holdout",
                positive=scenario not in NEGATIVES,scenario=scenario,seed=seed,trace=trace,
                truth=dict(rvec=r.tolist(),tvec=t.tolist(),control_points=controls))


def run(seed_count=12, start_seed=1000):
    if type(seed_count) is not int or not 2 <= seed_count <= 100:
        raise ValueError("seed count must be 2..100")
    if type(start_seed) is not int or not 0 <= start_seed <= 1_000_000_000:
        raise ValueError("invalid start seed")
    cases = [generate(seed,s) for seed in range(start_seed,start_seed+seed_count) for s in SCENARIOS]
    rows = []
    for case in cases:
        result = evaluate(case,1.)
        required = case["scenario"] in STRICT
        rows.append(dict(seed=case["seed"],scenario=case["scenario"],required=required,
                         **result, regression=bool(required and not result["correct"])))
    return dict(schema=1,kind="synthetic_ar_self_test",seed_count=seed_count,start_seed=start_seed,
                cases=len(rows),regressions=sum(r["regression"] for r in rows),
                unsafe_candidates=sum(r["unsafe"] for r in rows),
                missed_positive=sum(r["scenario"] not in NEGATIVES and not r["accepted"] for r in rows),
                scenarios={s:dict(cases=sum(r["scenario"]==s for r in rows),
                                  correct=sum(r["scenario"]==s and r["correct"] for r in rows),
                                  unsafe=sum(r["scenario"]==s and r["unsafe"] for r in rows),
                                  max_error_m=max((r["error_m"] for r in rows if r["scenario"]==s and r["error_m"] is not None),default=None))
                           for s in SCENARIOS},
                optimization=optimize(cases),deployment_authorized=False,
                note="Synthetic PnP replay only. Exploratory failures remain visible. No ARCore, physical camera or field accuracy validation.",
                details=rows)


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--seeds",type=int,default=12)
    parser.add_argument("--start-seed",type=int,default=1000)
    parser.add_argument("--output",type=Path,required=True)
    args=parser.parse_args()
    result=run(args.seeds,args.start_seed)
    with args.output.open("x",encoding="utf-8") as out:
        json.dump(result,out,indent=2,allow_nan=False)
        out.write("\n")
    print(f'{result["cases"]} cases, {result["regressions"]} strict regressions, '
          f'{result["unsafe_candidates"]} unsafe candidates (including exploratory cases), '
          f'{result["missed_positive"]} missed positives')
    return 1 if result["regressions"] else 0


if __name__=="__main__":
    raise SystemExit(main())
