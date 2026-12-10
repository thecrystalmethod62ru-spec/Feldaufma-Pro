"""Conservative validation-only selection of experimental Tiefbau models."""
import argparse
import json
import math
from pathlib import Path
from dataset import CLASSES
from quality_gate import STRESS,MIN_PRECISION,MAX_MOVABLE_FALSE,MIN_CLEAN_RECALL,MIN_STRESS_RECALL

def rate(v):
    if v is None:return None
    if isinstance(v,bool) or not isinstance(v,(int,float)) or not math.isfinite(v) or not 0<=v<=1:
        raise ValueError("Invalid metric")
    return float(v)

def summarize(report):
    if report.get("evaluation_split")!="val" or report.get("status")!="experimental_not_release_approved" or report.get("runtime")!="tflite_float32_cpu_2_threads":
        raise ValueError("Require exported validation-only report")
    for k in ("validation_content_sha256","evaluation_sha256","model_sha256"):
        v=report.get(k)
        if not isinstance(v,str) or len(v)!=64 or any(c not in "0123456789abcdef" for c in v):
            raise ValueError("Invalid fingerprint: "+k)
    rows=report["class_metrics"]
    expected=[(c["id"],c["name"]) for c in CLASSES["classes"]]
    if [(r["id"],r["class"]) for r in rows]!=expected:raise ValueError("Class schema mismatch")
    if any(type(r["test_pixels"]) is not int or r["test_pixels"]<0 for r in rows):raise ValueError("Invalid class support")
    ious=[rate(r["iou"]) for r in rows]
    valid=[v for v in ious[1:] if v is not None]
    if not valid:raise ValueError("No validation foreground")
    cases={"clean":report,**{k:report["stress_metrics"][k] for k in STRESS}}
    risk=[]
    for name,case in cases.items():
        matches=[r for r in case["reference_policy_metrics"] if r["confidence_threshold"]==.95]
        if len(matches)!=1:raise ValueError("Missing policy metrics")
        r=matches[0]
        values=[r[k] for k in ("movable_test_pixels","stable_test_pixels","stable_candidate_pixels")]
        if any(type(v) is not int or v<0 for v in values):raise ValueError("Invalid reference support")
        movable,stable,candidates=values
        if not movable or not stable:raise ValueError("Missing validation risk support")
        false=rate(r["movable_false_candidate_rate"]);precision=rate(r["semantic_stable_precision"]);recall=rate(r["semantic_stable_recall"])
        if false is None or recall is None or (candidates and precision is None):raise ValueError("Missing rate")
        precision=0. if precision is None else precision
        risk.append(dict(case=name,false_rate=false,precision=precision,recall=recall,
            support=[movable,stable],candidate_pixels=candidates,
            meets_provisional_rates=bool(candidates and false<=MAX_MOVABLE_FALSE and precision>=MIN_PRECISION and
                recall>=(MIN_CLEAN_RECALL if name=="clean" else MIN_STRESS_RECALL))))
    return dict(model_sha256=report["model_sha256"],mean_foreground_iou=sum(valid)/len(valid),
        risk=risk,validation_content_sha256=report["validation_content_sha256"],
        evaluation_sha256=report["evaluation_sha256"],class_support=[r["test_pixels"] for r in rows],
        validation_count=report["split_counts"]["val"])

def choose(incumbent,candidate):
    a,b=map(summarize,(incumbent,candidate))
    for k in ("validation_content_sha256","evaluation_sha256","class_support","validation_count"):
        if a[k]!=b[k]:raise ValueError("Non-comparable validation: "+k)
    blockers=[]
    for x,y in zip(a["risk"],b["risk"]):
        if x["support"]!=y["support"]:raise ValueError("Non-comparable risk support")
        # No regression in movable false proposals, precision or recall in any stress case.
        if y["false_rate"]>x["false_rate"]+1e-12:blockers.append(y["case"]+": movable false rate increased")
        if y["precision"]+1e-12<x["precision"]:blockers.append(y["case"]+": precision decreased")
        if y["recall"]+1e-12<x["recall"]:blockers.append(y["case"]+": recall decreased")
    if b["mean_foreground_iou"]<=a["mean_foreground_iou"]+1e-6:blockers.append("no foreground IoU improvement")
    return dict(status="experimental_validation_selection_only",selected="incumbent" if blockers else "candidate",
        blockers=blockers,incumbent=a,candidate=b,production_approved=False)

def self_test():
    from copy import deepcopy
    p=dict(confidence_threshold=.95,movable_test_pixels=10000,stable_test_pixels=10000,
           stable_candidate_pixels=6000,movable_false_candidate_rate=.0005,
           semantic_stable_precision=.995,semantic_stable_recall=.55)
    r=dict(evaluation_split="val",status="experimental_not_release_approved",
           runtime="tflite_float32_cpu_2_threads",validation_content_sha256="a"*64,
           evaluation_sha256="b"*64,model_sha256="c"*64,split_counts={"val":12},
           class_metrics=[dict(id=c["id"],**{"class":c["name"]},test_pixels=100,iou=.3) for c in CLASSES["classes"]],
           reference_policy_metrics=[p],stress_metrics={k:{"reference_policy_metrics":[p.copy()]} for k in STRESS})
    n=deepcopy(r);n["model_sha256"]="d"*64;n["class_metrics"][12]["iou"]=.4
    assert choose(r,n)["selected"]=="candidate"
    n["stress_metrics"]["combined"]["reference_policy_metrics"][0]["movable_false_candidate_rate"]=.001
    assert choose(r,n)["selected"]=="incumbent"
    for k,v in (("evaluation_split","test"),("validation_content_sha256","e"*64)):
        try:choose(r,{**n,k:v})
        except ValueError:pass
        else:raise AssertionError("Invalid comparison accepted")
    print("VALIDATION_SELECTION_SELF_TEST_OK")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--incumbent",type=Path);p.add_argument("--candidate",type=Path)
    p.add_argument("--output",type=Path);p.add_argument("--self-test",action="store_true");a=p.parse_args()
    if a.self_test:self_test()
    else:
        if not all((a.incumbent,a.candidate,a.output)):p.error("all paths required")
        result=choose(json.loads(a.incumbent.read_text()),json.loads(a.candidate.read_text()))
        with a.output.open("x",encoding="utf-8") as f:json.dump(result,f,indent=2)
        print(result["selected"])
