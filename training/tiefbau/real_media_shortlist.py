"""Prioritize verified-source metadata for review; never authorize training."""
import argparse,collections,json,re
from pathlib import Path
from real_world_discovery import LICENSES
from real_world_source_resolution import resolve

GROUPS={
 "cable":r"kabel|cabl[eé]|underground power|elektr|electric",
 "fitting":r"muffe|schieber|formst.ck|flange|coupling|valve|fitting|rohrverbinder",
 "pipe":r"pipe|rohr|water main|waterline|canalisation|leiding|sewer",
 "trench":r"graben|trench|tranch.e|excavat|tiefbau|sleuf",
 "fixed_landmark":r"curb|bordstein|manhole|schachtdeckel|facade|pavement|sidewalk",
}
DISTRACTOR=r"archaeolog|arch.olog|archéolog|military|world war|battle|soldier|trench warfare|museum|drawing|diagram|historic map"
MAX_BYTES=100_000_000

def profile(row):
    title=str(row.get("title","")).lower()
    desc=str(row.get("description","")).lower()[:3000]
    query=str(row.get("query","")).lower()
    hits={g:4*bool(re.search(p,title))+2*bool(re.search(p,desc))+bool(re.search(p,query)) for g,p in GROUPS.items()}
    group=max(hits,key=hits.get)
    strong=sum(v>=4 for v in hits.values())
    score=sum(hits.values())+strong-10*bool(re.search(DISTRACTOR,title+" "+desc))
    if hits[group]==0:group="other"
    return group,score,hits

def shortlist(rows,limit=20):
    if not 1<=limit<=20:raise ValueError("review limit")
    groups=collections.defaultdict(list);seen=set()
    for r in rows:
        if r.get("training_eligible") is not False or r.get("commercial_training_authorized") is not False:
            raise ValueError("Unexpected authorization")
        if LICENSES.get(r.get("license_url"))!=r.get("license") or not r.get("author"):raise ValueError("Missing license metadata")
        sha=r["source_sha1"]
        if sha in seen:continue
        seen.add(sha)
        if not 0<r["bytes"]<=25_000_000:continue
        group,score,hits=profile(r)
        if group=="other" or score<=0:continue
        groups[group].append({**r,"review_topic":group,"metadata_relevance_score":score,"metadata_topic_hits":hits})
    for g in groups:groups[g].sort(key=lambda r:(-r["metadata_relevance_score"],r["bytes"],r["source_sha1"]))
    selected=[];total=0
    while len(selected)<limit and any(groups.values()):
        for group in GROUPS:
            if len(selected)>=limit:break
            if not groups[group]:continue
            r=groups[group].pop(0)
            if total+r["bytes"]<=MAX_BYTES:
                selected.append(r);total+=r["bytes"]
    return dict(status="candidate_inventory_only",candidates=selected,planned_bytes=total,
                selected_by_topic=dict(collections.Counter(r["review_topic"] for r in selected)),
                training_eligible_count=0,production_approved=False,
                scope="Metadata relevance hints only. Verify image content, privacy, labels and rights independently.")

def main(source,output):
    data=json.loads(source.read_text())
    if data["status"]!="metadata_only_not_training_data" or data["summary"]["training_eligible_count"]!=0:raise ValueError("Invalid source inventory")
    rows=data["commons_candidates"]
    if len(rows)!=data["summary"]["commons_candidates"]:raise ValueError("Count mismatch")
    leads=data["openverse_leads"]
    if len(leads)!=data["summary"]["openverse_unverified_leads"]:raise ValueError("Lead mismatch")
    leads=sorted(leads,key=lambda r:-profile(r)[1])
    checked=resolve({"status":"external_metadata_leads_only","leads":leads},
        {"status":"candidate_inventory_only","candidates":rows},limit=20)
    result=shortlist(checked["candidates"])
    result["source_run"]=48862478254
    result["source_resolution"]=checked["openverse_resolution"]
    result["unresolved_flickr_leads"]=sum(r["source"]=="flickr" for r in leads)
    with output.open("x",encoding="utf-8") as f:json.dump(result,f,indent=2,ensure_ascii=False)
    print("REAL_MEDIA_SHORTLIST",json.dumps({k:v for k,v in result.items() if k!="candidates"}),flush=True)

def self_test():
    base=dict(license="CC-BY-4.0",license_url="https://creativecommons.org/licenses/by/4.0/",
              author="Example",training_eligible=False,commercial_training_authorized=False,bytes=10_000_000)
    rows=[dict(base,source_sha1=str(i),title=t,query="") for i,t in enumerate(
      ["Kabelgraben","water valve coupling","water main pipe","road trench","manhole cover","military trench warfare"])]
    result=shortlist(rows+[rows[0]])
    assert len(result["candidates"])==5 and len(result["selected_by_topic"])==5
    assert result["planned_bytes"]<=MAX_BYTES
    assert all(not r["training_eligible"] for r in result["candidates"])
    try:shortlist([{**rows[0],"training_eligible":True}])
    except ValueError:pass
    else:raise AssertionError("Unexpected approval accepted")
    print("REAL_MEDIA_SHORTLIST_SELF_TEST_OK")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("--source",type=Path);p.add_argument("--output",type=Path);p.add_argument("--self-test",action="store_true")
    a=p.parse_args()
    if a.self_test:self_test()
    else:
        if not a.source or not a.output:p.error("source and output required")
        main(a.source,a.output)
