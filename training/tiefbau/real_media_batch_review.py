"""Resumable technical review of a fixed real-photo inventory.
Metadata checkpoints only, no training admission or media persistence."""
import argparse,collections,hashlib,json,shutil,tempfile
from pathlib import Path
from real_media_shortlist import profile,GROUPS
from real_world_discovery import LICENSES
from real_world_quarantine import quarantine

BATCH_SIZE=20
BATCH_BYTES=100_000_000
MAX_BATCHES=3
MAX_ATTEMPTS=2

def sha(path):return hashlib.sha256(path.read_bytes()).hexdigest()

def inventory(path):
    d=json.loads(path.read_text())
    if d["status"]!="metadata_only_not_training_data" or d["summary"]["training_eligible_count"]!=0:raise ValueError("Invalid source")
    rows=d["commons_candidates"]
    if len(rows)!=d["summary"]["commons_candidates"]:raise ValueError("Inventory mismatch")
    result={}
    for r in rows:
        k=r["source_sha1"]
        if k in result or r["training_eligible"] is not False or r["commercial_training_authorized"] is not False:raise ValueError("Unsafe or duplicate inventory")
        if LICENSES.get(r["license_url"])!=r["license"] or not r["author"] or not 0<r["bytes"]<=25_000_000:raise ValueError("Invalid candidate")
        result[k]=r
    if len({r["page_id"] for r in rows})!=len(rows):raise ValueError("Duplicate page")
    return result

def fresh(source,rows,prior):
    state=dict(schema_version=1,source_sha256=sha(source),source_run=48862478254,
               records={},batch_count=0,training_eligible_count=0,production_approved=False)
    if prior:
        report=json.loads(prior.read_text())
        if report["status"]!="quarantine_report_only" or report["training_eligible_count"]!=0:raise ValueError("Unexpected prior")
        for r in report["rows"]:
            k=r["source_sha1"]
            if k not in rows:continue
            if r["training_eligible"] is not False or r["commercial_training_authorized"] is not False:raise ValueError("Unexpected approval")
            state["records"][k]=dict(status="integrity_verified",attempts=1,review=r)
    return state

def validate_state(state,source,rows):
    if state["source_sha256"]!=sha(source) or state["source_run"]!=48862478254:raise ValueError("Inventory changed")
    if state["training_eligible_count"]!=0 or state["production_approved"] is not False:raise ValueError("Unsafe checkpoint")
    if not set(state["records"])<=set(rows):raise ValueError("Unknown checkpoint candidates")
    for k,r in state["records"].items():
        if not 1<=r["attempts"]<=MAX_ATTEMPTS:raise ValueError("Invalid attempts")
        if r["status"] not in ("integrity_verified","retry_pending","technical_failure"):raise ValueError("Unexpected status")
        if r["status"]=="integrity_verified":
            review=r["review"]
            if review["source_sha1"]!=k or review["training_eligible"] is not False or review["commercial_training_authorized"] is not False:raise ValueError("Unsafe prior review")
            if review["page_id"]!=rows[k]["page_id"]:raise ValueError("Prior source mismatch")

def plan(rows,state):
    groups=collections.defaultdict(list)
    for k,r in rows.items():
        prev=state["records"].get(k,{})
        if prev.get("status") in ("integrity_verified","technical_failure"):continue
        group,score,hits=profile(r)
        groups[group].append({**r,"review_topic":group,"metadata_relevance_score":score})
    for g in groups:groups[g].sort(key=lambda r:(state["records"].get(r["source_sha1"],{}).get("attempts",0),-r["metadata_relevance_score"],r["bytes"],r["source_sha1"]))
    batch=[];total=0
    while len(batch)<BATCH_SIZE and any(groups.values()):
        for group in (*GROUPS,"other"):
            if len(batch)>=BATCH_SIZE:break
            if not groups[group]:continue
            r=groups[group].pop(0)
            if total+r["bytes"]<=BATCH_BYTES:batch.append(r);total+=r["bytes"]
    return batch,total

def summarize(rows,state):
    counts=collections.Counter(r["status"] for r in state["records"].values())
    return dict(inventory=len(rows),integrity_verified=counts["integrity_verified"],
        pending_unattempted=len(rows)-len(state["records"]),retry_pending=counts["retry_pending"],
        technical_failure=counts["technical_failure"],batches=state["batch_count"],
        training_eligible_count=0)

def save(state,output):
    tmp=output.with_suffix(".tmp")
    tmp.write_text(json.dumps(state,indent=2,ensure_ascii=False))
    tmp.replace(output)

def run(source,out,prior=None,previous=None,reviewer=quarantine,batches=MAX_BATCHES):
    if not 1<=batches<=MAX_BATCHES:raise ValueError("Invalid run budget")
    rows=inventory(source);out.mkdir(parents=True,exist_ok=True)
    state=json.loads(previous.read_text()) if previous else fresh(source,rows,prior)
    validate_state(state,source,rows)
    shutil.copyfile(source,out/"source-inventory.json")
    target=out/"checkpoint.json"
    state["summary"]=summarize(rows,state);save(state,target)
    for i in range(batches):
        batch,planned=plan(rows,state)
        if not batch:break
        assert len(batch)<=BATCH_SIZE and planned<=BATCH_BYTES
        with tempfile.TemporaryDirectory() as tmp:
            report=reviewer({"status":"candidate_inventory_only","candidates":batch},Path(tmp)/"media",limit=len(batch))
        if report["status"]!="quarantine_report_only" or report["training_eligible_count"]!=0:raise ValueError("Invalid review result")
        successes={r["source_sha1"]:r for r in report["rows"]}
        errors={r["page_id"]:r["error"] for r in report["errors"]}
        if len(successes)+len(errors)!=len(batch):raise ValueError("Incomplete batch result")
        for r in batch:
            k=r["source_sha1"];attempt=state["records"].get(k,{}).get("attempts",0)+1
            if k in successes:
                item=successes[k]
                if item["training_eligible"] is not False or item["commercial_training_authorized"] is not False:raise ValueError("Unexpected approval")
                state["records"][k]=dict(status="integrity_verified",attempts=attempt,review=item)
            elif r["page_id"] in errors:
                state["records"][k]=dict(status="retry_pending" if attempt<MAX_ATTEMPTS else "technical_failure",
                    attempts=attempt,error=errors[r["page_id"]])
            else:raise ValueError("Missing review result")
        state["batch_count"]+=1
        state["summary"]=summarize(rows,state);validate_state(state,source,rows);save(state,target)
        print("REAL_MEDIA_BATCH",json.dumps(dict(batch=i+1,planned_bytes=planned,attempted=len(batch),verified=len(successes),errors=len(errors),cumulative=state["summary"])),flush=True)
    print("REAL_MEDIA_CHECKPOINT",json.dumps(state["summary"]),flush=True)
    return state

def self_test():
    base=dict(license="CC-BY-4.0",license_url="https://creativecommons.org/licenses/by/4.0/",
              author="Example",training_eligible=False,commercial_training_authorized=False,bytes=10_000_000,title="water pipe")
    rows=[dict(base,source_sha1=f"{i:040x}",page_id=i) for i in range(24)]
    def mock(inv,root,limit):
        accepted=[r for r in inv["candidates"] if r["page_id"]!=0]
        errors=[dict(page_id=0,error="fixture") for r in inv["candidates"] if r["page_id"]==0]
        return dict(status="quarantine_report_only",training_eligible_count=0,rows=accepted,errors=errors)
    with tempfile.TemporaryDirectory() as d:
        root=Path(d);source=root/"source.json"
        source.write_text(json.dumps(dict(status="metadata_only_not_training_data",summary=dict(training_eligible_count=0,commons_candidates=len(rows)),commons_candidates=rows)))
        first=run(source,root/"first",reviewer=mock,batches=1)
        assert first["summary"]["integrity_verified"]==9
        second=run(source,root/"second",previous=root/"first"/"checkpoint.json",reviewer=mock,batches=3)
        assert second["summary"]["integrity_verified"]==23 and second["summary"]["technical_failure"]==1
        assert second["summary"]["pending_unattempted"]==0 and second["summary"]["retry_pending"]==0
        assert second["summary"]["training_eligible_count"]==0
    print("REAL_MEDIA_BATCH_SELF_TEST_OK")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("--source",type=Path);p.add_argument("--output",type=Path)
    p.add_argument("--prior",type=Path);p.add_argument("--previous",type=Path);p.add_argument("--self-test",action="store_true")
    a=p.parse_args()
    if a.self_test:self_test()
    else:
        if not a.source or not a.output:p.error("source and output required")
        run(a.source,a.output,a.prior,a.previous)
