"""Conservative experimental screening, never approval for production AR."""
import argparse
import json
import math
from pathlib import Path

# Initial engineering targets, not validated field safety thresholds.
MIN_TEST_IMAGES=64
MIN_MOVABLE_PIXELS=10000
MIN_STABLE_PIXELS=10000
MIN_CANDIDATE_PIXELS=1000
MIN_PRECISION=.99
MAX_MOVABLE_FALSE=.001
MIN_CLEAN_RECALL=.50
MIN_STRESS_RECALL=.20
STRESS=("low_light","motion_blur","partial_occlusion","combined")

def screen(report):
    failures=[]
    def require(ok,message):
        if not ok:failures.append(message)
    def rate(value):
        return isinstance(value,(int,float)) and math.isfinite(value) and 0<=value<=1
    def count(value,minimum):
        return isinstance(value,int) and not isinstance(value,bool) and value>=minimum
    require(report.get("status")=="experimental_not_release_approved","unexpected report status")
    require(report.get("runtime")=="tflite_float32_cpu_2_threads","exported model evaluation required")
    require(count(report.get("split_counts",{}).get("test"),MIN_TEST_IMAGES),"insufficient test images")
    for key in ("test_content_sha256","evaluation_sha256","model_sha256"):
        v=report.get(key)
        require(isinstance(v,str) and len(v)==64 and all(c in "0123456789abcdef" for c in v),"missing or invalid "+key)
    stress=report.get("stress_metrics",{})
    cases={"clean":report,**{k:stress.get(k,{}) for k in STRESS}}
    for name,case in cases.items():
        rows=[p for p in case.get("reference_policy_metrics",[]) if p.get("confidence_threshold")==.95]
        if len(rows)!=1:
            failures.append(name+": missing unique 95% threshold")
            continue
        p=rows[0]
        for k,minimum in (("movable_test_pixels",MIN_MOVABLE_PIXELS),("stable_test_pixels",MIN_STABLE_PIXELS),("stable_candidate_pixels",MIN_CANDIDATE_PIXELS)):
            require(count(p.get(k),minimum),name+": insufficient "+k)
        for k,threshold,direction in (
            ("semantic_stable_precision",MIN_PRECISION,"min"),
            ("movable_false_candidate_rate",MAX_MOVABLE_FALSE,"max"),
            ("semantic_stable_recall",MIN_CLEAN_RECALL if name=="clean" else MIN_STRESS_RECALL,"min")):
            v=p.get(k)
            require(rate(v) and (v>=threshold if direction=="min" else v<=threshold),name+": "+k)
    return {"decision":"blocked" if failures else "eligible_for_isolated_field_validation_only",
            "production_approved":False,"failures":failures,
            "scope":"provisional synthetic engineering targets; no authorization to alter AR geometry"}

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("report",type=Path)
    a=p.parse_args()
    print(json.dumps(screen(json.loads(a.report.read_text())),indent=2))
