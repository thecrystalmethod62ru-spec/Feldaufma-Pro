"""Generate review-only masks for quarantined real photos with our own model.
No automatic approval, no network requests, no training manifest."""
import argparse
import hashlib
import json
from pathlib import Path
import numpy as np
from PIL import Image
from proposals import LocalProposer, SIZE
from dataset import CLASSES, IGNORE, NUM_CLASSES

def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

def prepare(report,root,output,model):
    if report.get("status")!="quarantine_report_only" or report.get("training_eligible_count")!=0:
        raise ValueError("Require unapproved quarantine report")
    root=Path(root).resolve();output=Path(output).resolve()
    if output.is_relative_to(root):raise ValueError("Use a separate proposal directory")
    rows=report.get("rows",[])
    if not isinstance(rows,list) or len(rows)>20:raise ValueError("Unexpected quarantine size")
    output.mkdir(parents=True,exist_ok=False)
    results=[];seen=set()
    for row in rows:
        if row.get("status")!="quarantined_pending_review" or row.get("training_eligible") is not False or row.get("commercial_training_authorized") is not False:
            raise ValueError("Unexpected quarantine approval")
        sha=row["original_sha256"]
        if len(sha)!=64 or any(c not in "0123456789abcdef" for c in sha) or sha in seen:
            raise ValueError("Invalid or duplicate source digest")
        seen.add(sha)
        path=root/(sha+".png")
        if not path.resolve().is_relative_to(root) or digest(path)!=row["normalized_sha256"]:
            raise ValueError("Quarantine image changed")
        with Image.open(path) as im:
            if im.mode!="RGB" or list(im.size)!=row["normalized_size"] or max(im.size)>1280:
                raise ValueError("Unexpected normalized image")
            rgb=np.asarray(im)
        labels=model.suggest(rgb)
        if labels.shape!=(SIZE,SIZE) or labels.dtype!=np.uint8 or not np.all((labels<NUM_CLASSES)|(labels==IGNORE)):
            raise ValueError("Invalid proposal mask")
        mask=output/(sha+".proposal.png")
        Image.fromarray(labels).save(mask)
        hist=np.bincount(labels.ravel(),minlength=256)
        results.append({"original_sha256":sha,"normalized_sha256":row["normalized_sha256"],
            "model_sha256":model.sha,"proposal_sha256":digest(mask),"proposal_file":mask.name,
            "source_page":row["source_page"],"license":row["license"],"author":row["author"],
            "proposed_classes":[{"id":i,"class":CLASSES["classes"][i]["name"],"pixels":int(hist[i])}
                                for i in range(1,NUM_CLASSES) if hist[i]],
            "abstention_fraction":float(hist[IGNORE]/labels.size),
            "status":"unreviewed_model_proposal","training_eligible":False,
            "commercial_training_authorized":False})
    return {"status":"real_world_proposals_only","proposals":results,"count":len(results),
            "training_eligible_count":0,"production_approved":False,
            "scope":"confidence is not correctness; independent human or independently verified labels required"}

def self_test():
    import tempfile
    class Stub:
        sha="1"*64
        def suggest(self,rgb):
            a=np.full((SIZE,SIZE),IGNORE,np.uint8);a[:10,:]=12;return a
    with tempfile.TemporaryDirectory() as d:
        base=Path(d);root=base/"q";root.mkdir()
        sha="a"*64;path=root/(sha+".png")
        Image.new("RGB",(640,640)).save(path)
        row={"original_sha256":sha,"normalized_sha256":digest(path),"normalized_size":[640,640],
             "source_page":"https://commons.wikimedia.org/wiki/File:Example.png",
             "license":"CC0-1.0","author":"Example","status":"quarantined_pending_review",
             "training_eligible":False,"commercial_training_authorized":False}
        report={"status":"quarantine_report_only","training_eligible_count":0,"rows":[row]}
        result=prepare(report,root,base/"p",Stub())
        assert result["count"]==1 and result["training_eligible_count"]==0
        assert result["proposals"][0]["proposed_classes"][0]["id"]==12
        assert result["proposals"][0]["abstention_fraction"]==310/320
        try:prepare({**report,"rows":[{**row,"training_eligible":True}]},root,base/"bad",Stub())
        except ValueError:pass
        else:raise AssertionError("Unexpected approval accepted")
    print("REAL_WORLD_PROPOSALS_SELF_TEST_OK")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--quarantine-report",type=Path);p.add_argument("--quarantine",type=Path)
    p.add_argument("--model",type=Path);p.add_argument("--output",type=Path)
    p.add_argument("--self-test",action="store_true");a=p.parse_args()
    if a.self_test:self_test()
    else:
        if not all((a.quarantine_report,a.quarantine,a.model,a.output)):p.error("all paths required")
        report=prepare(json.loads(a.quarantine_report.read_text()),a.quarantine,a.output,LocalProposer(a.model))
        (a.output/"proposal-report.json").write_text(json.dumps(report,indent=2))
        print("Unreviewed proposals",report["count"])
