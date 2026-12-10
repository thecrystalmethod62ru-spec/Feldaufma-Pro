"""Rank quarantined photographs for review, not for automatic acceptance."""
import argparse
import hashlib
import json
from pathlib import Path
import numpy as np
from PIL import Image

def features(path):
    with Image.open(path) as im:
        gray=im.convert("L")
        a=np.asarray(gray.resize((256,256),Image.Resampling.BILINEAR),dtype=np.float32)/255
        tiny=np.asarray(gray.resize((9,8),Image.Resampling.BILINEAR))
    dx=np.diff(a,axis=1);dy=np.diff(a,axis=0)
    # Exposure and sharpness are prioritization hints, not exclusion thresholds.
    return {"dark_fraction":float(np.mean(a<.06)),"bright_fraction":float(np.mean(a>.96)),
            "edge_energy":float((np.mean(np.abs(dx))+np.mean(np.abs(dy)))/2),
            "contrast":float(a.std()),"dhash":int("".join(str(int(v)) for v in (tiny[:,1:]>tiny[:,:-1]).ravel()),2)}

def rank(report,root):
    if report.get("status")!="quarantine_report_only" or report.get("training_eligible_count")!=0:
        raise ValueError("Require quarantine-only report")
    root=Path(root).resolve()
    candidates=[];seen=set()
    if len(report["rows"])>20:raise ValueError("Unexpected quarantine size")
    for row in report["rows"]:
        if row.get("status")!="quarantined_pending_review" or row.get("training_eligible") is not False or row.get("commercial_training_authorized") is not False:
            raise ValueError("Unexpected approval")
        sha=row["original_sha256"]
        if len(sha)!=64 or any(c not in "0123456789abcdef" for c in sha) or sha in seen:raise ValueError("Invalid source hash")
        seen.add(sha)
        path=root/(sha+".png")
        if not path.resolve().is_relative_to(root) or hashlib.sha256(path.read_bytes()).hexdigest()!=row["normalized_sha256"]:
            raise ValueError("Quarantine image changed")
        f=features(path)
        # Text is a weak relevance hint; never assert actual object presence.
        words=" ".join(str(row.get(k,"")) for k in ("title","description","query")).lower()
        rare=any(w in words for w in ("muffe","coupling","flange","fitting","valve","schieber","hausanschluss"))
        utility=any(w in words for w in ("cable","kabel","pipe","rohr","trench","graben","excavation"))
        score=(2 if rare else 0)+(1 if utility else 0)+min(1,f["edge_energy"]/.08)+min(1,f["contrast"]/.2)-max(f["dark_fraction"],f["bright_fraction"])
        candidates.append(dict(original_sha256=sha,source_page=row["source_page"],
            query=row.get("query",""),quality=f,review_priority_score=round(float(score),5),
            rare_object_metadata_hint=rare,utility_metadata_hint=utility,
            training_eligible=False,commercial_training_authorized=False))
    candidates.sort(key=lambda r:(-r["review_priority_score"],r["original_sha256"]))
    ordered=[];deferred=[];used=set()
    for r in candidates:
        h=r["quality"]["dhash"]
        near=next((x for x in ordered if (h^x["quality"]["dhash"]).bit_count()<=5),None)
        if near:
            r["near_duplicate_of"]=near["original_sha256"];deferred.append(r)
        else:
            ordered.append(r)
    # Interleave query groups so a single popular subject cannot dominate the review.
    queue=[]
    while ordered:
        used.clear();next_round=[]
        for r in ordered:
            if r["query"] in used:next_round.append(r);continue
            used.add(r["query"]);queue.append(r)
        ordered=next_round
    for i,r in enumerate(queue):r["review_order"]=i+1
    for r in queue+deferred:r["quality"]["dhash"]=format(r["quality"]["dhash"],"016x")
    return {"status":"review_priority_only","priority_queue":queue,"possible_near_duplicates":deferred,
            "training_eligible_count":0,"production_approved":False,
            "scope":"Heuristic image quality and metadata hints only; no semantic verification. Near duplicates are deferred, not discarded."}

def self_test():
    import tempfile
    with tempfile.TemporaryDirectory() as d:
        root=Path(d);rows=[]
        for i in range(3):
            sha=str(i)*64;path=root/(sha+".png")
            a=np.tile(np.arange(128,dtype=np.uint8),(128,1))*2
            if i==2:a=a.T.copy()
            Image.fromarray(a).convert("RGB").save(path)
            rows.append(dict(original_sha256=sha,normalized_sha256=hashlib.sha256(path.read_bytes()).hexdigest(),
                source_page="https://commons.wikimedia.org/wiki/File:Demo"+str(i)+".png",
                title="pipe valve" if i==0 else "street",query="test"+str(i),
                status="quarantined_pending_review",training_eligible=False,commercial_training_authorized=False))
        r=rank({"status":"quarantine_report_only","training_eligible_count":0,"rows":rows},root)
        assert len(r["priority_queue"])==2 and len(r["possible_near_duplicates"])==1
        assert r["priority_queue"][0]["rare_object_metadata_hint"]
        assert r["training_eligible_count"]==0
    print("REAL_WORLD_PRIORITY_SELF_TEST_OK")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--report",type=Path);p.add_argument("--quarantine",type=Path)
    p.add_argument("--output",type=Path);p.add_argument("--self-test",action="store_true");a=p.parse_args()
    if a.self_test:self_test()
    else:
        if not all((a.report,a.quarantine,a.output)):p.error("all paths required")
        result=rank(json.loads(a.report.read_text()),a.quarantine)
        with a.output.open("x",encoding="utf-8") as f:json.dump(result,f,indent=2)
        print("Review priority",len(result["priority_queue"]),"possible duplicates",len(result["possible_near_duplicates"]))
