"""Compare two experimental reports only when evaluation inputs match.
No automatic promotion or field accuracy claims."""
import argparse
import json
from pathlib import Path
import math

def compare(base, candidate):
    for key in ("test_content_sha256","evaluation_sha256","schema_version","input"):
        if key not in base or base[key]!=candidate.get(key):
            raise ValueError(f"Incomparable reports: {key}")
    for key in ("test_content_sha256","evaluation_sha256"):
        fingerprint=base[key]
        if not isinstance(fingerprint,str) or len(fingerprint)!=64 or any(c not in "0123456789abcdef" for c in fingerprint):
            raise ValueError("Invalid fingerprint: "+key)
    if base.get("runtime","keras_float32")!=candidate.get("runtime","keras_float32"):
        raise ValueError("Different inference runtimes; re-evaluate both exported models")
    if base.get("split_counts",{}).get("test")!=candidate.get("split_counts",{}).get("test"):
        raise ValueError("Different test split size")
    def delta(a,b):
        if a is None or b is None:return None
        if not (math.isfinite(a) and math.isfinite(b)):raise ValueError("Nonfinite metric")
        return b-a
    def class_deltas(a,b):
        signature=lambda rows:[(r["id"],r["class"],r["test_pixels"]) for r in rows]
        if signature(a)!=signature(b):raise ValueError("Different evaluation labels")
        result=[{"class":x["class"],"iou_delta":delta(x["iou"],y["iou"])} for x,y in zip(a,b)]
        vals=[r["iou_delta"] for r in result if r["iou_delta"] is not None]
        return {"mean_iou_delta":sum(vals)/len(vals) if vals else None,"classes":result}
    def policy_deltas(a,b):
        if [r["confidence_threshold"] for r in a]!=[r["confidence_threshold"] for r in b]:
            raise ValueError("Different thresholds")
        out=[]
        for x,y in zip(a,b):
            for key in ("movable_test_pixels","stable_test_pixels"):
                if x[key]!=y[key]:raise ValueError("Different reference evidence")
            out.append({"threshold":x["confidence_threshold"],
                **{k+"_delta":delta(x[k],y[k]) for k in (
                "semantic_stable_precision","semantic_stable_recall",
                "movable_false_candidate_rate","nonstable_false_candidate_rate","abstention_rate")}})
        return out
    def condition(a,b):
        return {**class_deltas(a["class_metrics"],b["class_metrics"]),
                "reference_policy":policy_deltas(a["reference_policy_metrics"],b["reference_policy_metrics"])}
    if base.get("stress_scope")!=candidate.get("stress_scope"):
        raise ValueError("Different stress definitions")
    a,b=base["stress_metrics"],candidate["stress_metrics"]
    if set(a)!=set(b):raise ValueError("Different stress conditions")
    return {"scope":"matching test bytes, evaluation protocol and label support; synthetic results are not field evidence",
            "baseline_model":base["model_sha256"],"candidate_model":candidate["model_sha256"],
            "clean":condition(base,candidate),
            "stress":{k:condition(a[k],b[k]) for k in sorted(a)}}

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("baseline",type=Path)
    p.add_argument("candidate",type=Path)
    args=p.parse_args()
    print(json.dumps(compare(json.loads(args.baseline.read_text()),json.loads(args.candidate.read_text())),indent=2))
