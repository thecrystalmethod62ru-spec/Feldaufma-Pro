"""Additional bounded video diagnostic batch. No media or training persistence."""
import argparse,hashlib,json,subprocess,time
from pathlib import Path
from real_video_diversity import recheck,stream,MAX_CLIP_BYTES,PILOT_IDS
from real_world_discovery import LICENSES,license_url
from real_collection_discovery import SA

# Metadata/title selection only; relevance, privacy, rights and labels not approved.
# Road and pavement coverage, not verified utilities. Do not mix with held-out
# views from the same project in a future learning dataset.
BATCH_IDS=(146190755,81894881,67092857,69804059,71000934,120428314)
MAX_TOTAL_BYTES=180_000_000

def choose(data,previous):
    if data["status"]!="collection_metadata_review_only" or data["summary"]["training_eligible_count"]!=0:raise ValueError("Invalid collection inventory")
    if previous["status"]!="video_diversity_diagnostic_only" or previous["summary"]["training_eligible_count"]!=0:raise ValueError("Invalid prior report")
    seen={r["source"]["source_sha1"] for r in previous["results"]}
    selected={}
    for r in data["candidates"]:
        if r["training_eligible"] is not False or r["commercial_training_authorized"] is not False:raise ValueError("Unexpected approval")
        if r["page_id"] not in BATCH_IDS:continue
        if r["page_id"] in PILOT_IDS or r["source_sha1"] in seen:raise ValueError("Repeated source")
        if not r["mime"].startswith("video/") or not r["author"]:raise ValueError("Unexpected media")
        if r["rights_tier"] not in ("standard_license_candidate","sharealike_review_required"):raise ValueError("Rights metadata not eligible for this diagnostic")
        if {**LICENSES,**SA}.get(license_url(r["license_url"]))!=r["license"]:raise ValueError("License metadata mismatch")
        if not 0<r["bytes"]<=MAX_CLIP_BYTES:raise ValueError("Clip exceeds cap")
        if r["page_id"] in selected:raise ValueError("Duplicate page")
        selected[r["page_id"]]=r
        seen.add(r["source_sha1"])
    if set(selected)!=set(BATCH_IDS):raise ValueError("Missing selected clip")
    chosen=[selected[k] for k in BATCH_IDS]
    if sum(r["bytes"] for r in chosen)>MAX_TOTAL_BYTES:raise ValueError("Total cap exceeded")
    return chosen

def run(source,prior,out):
    d=json.loads(source.read_text());prev=json.loads(prior.read_text())
    chosen=choose(d,prev);results=[];errors=[]
    for r in chosen:
        try:
            fresh=recheck(r);result=stream(fresh)
            results.append(dict(source=fresh,**result))
            print("REAL_VIDEO_BATCH_CLIP",json.dumps(dict(page_id=r["page_id"],title=r["title"],
                sampled=result["sampled_frames"],diverse=result["diverse_frame_candidates"]),ensure_ascii=False),flush=True)
        except (OSError,ValueError,RuntimeError,subprocess.SubprocessError) as exc:
            errors.append(dict(page_id=r["page_id"],error=str(exc)[:300]))
            print("REAL_VIDEO_BATCH_ERROR",json.dumps(errors[-1]),flush=True)
        time.sleep(2)
    all_results=prev["results"]+results
    assert len({r["source"]["source_sha1"] for r in all_results})==len(all_results)
    def counts(rows):
        return dict(verified_clips=len(rows),sampled_frames=sum(r["sampled_frames"] for r in rows),
                    diverse_frame_candidates=sum(r["diverse_frame_candidates"] for r in rows),
                    source_bytes=sum(r["bytes_received"] for r in rows))
    summary=dict(selected=len(chosen),errors=len(errors),**counts(results),training_eligible_count=0)
    cumulative=counts(all_results)
    report=dict(status="video_diversity_diagnostic_only",summary=summary,cumulative=cumulative,
        source_inventory_sha256=hashlib.sha256(source.read_bytes()).hexdigest(),
        previous_report_sha256=hashlib.sha256(prior.read_bytes()).hexdigest(),
        results=all_results,errors=errors,production_approved=False,commercial_training_authorized=False,
        scope="Visual diversity only within each source; different files can depict the same project; no cross-video semantic deduplication, labels, privacy or training rights approval. No media files retained.")
    out.write_text(json.dumps(report,indent=2,ensure_ascii=False))
    print("REAL_VIDEO_BATCH_SUMMARY",json.dumps(summary),flush=True)
    print("REAL_VIDEO_BATCH_CUMULATIVE",json.dumps(cumulative),flush=True)
    if not results:raise RuntimeError("No new verified video decoded")

def self_test():
    base=dict(training_eligible=False,commercial_training_authorized=False,
        mime="video/webm",author="Fixture",rights_tier="standard_license_candidate",
        license="CC-BY-4.0",license_url="https://creativecommons.org/licenses/by/4.0/",bytes=1)
    rows=[dict(base,page_id=k,source_sha1=str(k)) for k in BATCH_IDS]
    d=dict(status="collection_metadata_review_only",summary={"training_eligible_count":0},candidates=rows)
    p=dict(status="video_diversity_diagnostic_only",summary={"training_eligible_count":0},results=[])
    assert len(choose(d,p))==len(BATCH_IDS)
    p["results"]=[{"source":rows[0]}]
    try:choose(d,p)
    except ValueError:pass
    else:raise AssertionError("Previously processed video accepted")
    print("REAL_VIDEO_BATCH_SELF_TEST_OK")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("--source",type=Path);p.add_argument("--prior",type=Path);p.add_argument("--output",type=Path);p.add_argument("--self-test",action="store_true")
    a=p.parse_args()
    if a.self_test:self_test()
    else:
        if not all((a.source,a.prior,a.output)):p.error("all paths required")
        run(a.source,a.prior,a.output)
