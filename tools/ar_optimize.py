"""Offline paired PnP parameter experiments, never production authorization.

Input cases must have independent labels and, for positive cases, independently
known world-to-camera pose and control geometry. Synthetic cases are useful for
regression but are not field evidence. Separate site/session groups between
selection and validation. Run locally; do not commit private recordings.
"""
import argparse
import json
from pathlib import Path
import cv2
import numpy as np
from replay_opencv import replay

FACTORS = (1.0, 0.9, 0.8)
MAX_ERROR_M = .05


def evaluate(case, factor):
    if type(case.get("positive")) is not bool:
        raise ValueError("independent positive/negative label required")
    if not isinstance(case.get("group"), str) or not case["group"].strip():
        raise ValueError("site/session group required")
    pose = {}
    cv2.setRNGSeed(42)
    decision = replay(case["trace"], pixel_factor=factor, pose_out=pose)
    accepted = bool(pose)
    if not case["positive"]:
        return dict(accepted=accepted, correct=not accepted, unsafe=accepted, error_m=None)
    truth = case["truth"]
    rvec = np.asarray(truth["rvec"], dtype=float).reshape(3)
    t = np.asarray(truth["tvec"], dtype=float).reshape(3)
    points = np.asarray(truth["control_points"], dtype=float).reshape(-1, 3)
    if len(points)<2 or not all(np.isfinite(a).all() for a in (rvec,t,points)):
        raise ValueError("invalid independent control geometry")
    if np.max(np.linalg.norm(points-points[0], axis=1)) < .3:
        raise ValueError("insufficient control baseline")
    error = None
    if accepted:
        r, _ = cv2.Rodrigues(rvec)
        # Compare camera-to-project poses at independent project control
        # locations (equivalently compare both world-to-camera transforms).
        delta = points @ (pose["rotation"]-r).T + pose["translation"]-t
        error = float(np.max(np.linalg.norm(delta,axis=1)))
        if not np.isfinite(error):
            raise ValueError("invalid pose error")
    good = accepted and error <= MAX_ERROR_M
    return dict(accepted=accepted, correct=bool(good), unsafe=bool(accepted and not good), error_m=error)


def validate_cases(cases):
    if not isinstance(cases,list) or not cases:
        raise ValueError("empty labelled dataset")
    groups = {"train":set(), "holdout":set()}
    labels = {"train":set(), "holdout":set()}
    for c in cases:
        if c.get("split") not in groups or not isinstance(c.get("group"),str) or not c["group"].strip():
            raise ValueError("valid split and group required")
        if type(c.get("positive")) is not bool:
            raise ValueError("independent label required")
        groups[c["split"]].add(c["group"])
        labels[c["split"]].add(c["positive"])
    if groups["train"] & groups["holdout"]:
        raise ValueError("site/session leakage between train and holdout")
    if any(v != {True,False} for v in labels.values()):
        raise ValueError("both splits require positive and negative cases")


def compare_rows(cases, candidate, baseline, split):
    rows = [(c,b,a) for c,b,a in zip(cases,baseline,candidate) if c["split"]==split]
    # No extra unsafe accepts, no lost good positive cases, no worse
    # max control displacement on any shared correct positive case.
    regressions = sum((a["unsafe"] and not b["unsafe"])
                      or (c["positive"] and b["correct"] and not a["correct"])
                      or (c["positive"] and b["correct"] and a["correct"]
                          and a["error_m"] > b["error_m"] + .001)
                      for c,b,a in rows)
    improvements = sum((b["unsafe"] and not a["unsafe"])
                       or (c["positive"] and a["correct"] and not b["correct"])
                       or (c["positive"] and a["correct"] and b["correct"]
                           and a["error_m"] + .001 < b["error_m"])
                       for c,b,a in rows)
    return dict(cases=len(rows), regressions=regressions, improvements=improvements,
                unsafe=sum(a["unsafe"] for c,b,a in rows),
                correct_positive=sum(c["positive"] and a["correct"] for c,b,a in rows))


def optimize(cases, evaluator=evaluate):
    validate_cases(cases)
    base=[evaluator(c,1.0) for c in cases]
    trials=[]
    for factor in FACTORS[1:]:
        # Selection uses training cases only. The holdout is evaluated
        # once, after a single candidate is selected.
        rows=[evaluator(c,factor) if c["split"]=="train" else None for c in cases]
        score=compare_rows(cases,rows,base,"train")
        trials.append(dict(factor=factor,train=score))
    eligible=[t for t in trials if t["train"]["regressions"]==0 and t["train"]["improvements"]>0]
    selected=max(eligible,key=lambda t:(t["train"]["improvements"],t["factor"])) if eligible else None
    holdout=None
    if selected:
        factor=selected["factor"]
        rows=[evaluator(c,factor) if c["split"]=="holdout" else None for c in cases]
        holdout=compare_rows(cases,rows,base,"holdout")
    candidate=selected["factor"] if holdout and not holdout["regressions"] and holdout["improvements"]>0 else 1.0
    return dict(schema=1,kind="ar_parameter_experiment",trials=trials,
                selected_on_train=None if selected is None else selected["factor"],
                holdout=holdout,experimental_pixel_factor=candidate,
                deployment_authorized=False,
                note="Offline experiment only; field validation and explicit release review required.")


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("cases",type=Path)
    parser.add_argument("--output",type=Path)
    args=parser.parse_args()
    try:
        cases=json.loads(args.cases.read_text(encoding="utf-8"))
        result=json.dumps(optimize(cases),indent=2,allow_nan=False)+"\n"
        if args.output:
            with args.output.open("x",encoding="utf-8") as f:f.write(result)
        else:print(result,end="")
    except (ValueError,KeyError,TypeError,OSError) as exc:
        parser.exit(2,f"Experiment failed: {exc}\n")


if __name__=="__main__":
    main()
