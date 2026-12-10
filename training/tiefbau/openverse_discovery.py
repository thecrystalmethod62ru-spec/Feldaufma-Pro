"""Bounded Openverse metadata search. Results are unverified leads, not training data."""
import argparse
from datetime import datetime, timezone
import json
from pathlib import Path
import time
from urllib.parse import urlencode,urlsplit
from urllib.request import Request,build_opener,HTTPRedirectHandler
from urllib.error import HTTPError
from real_world_discovery import LICENSES, UA, license_url, plain

API="https://api.openverse.org/v1/images/"
TOPICS=("utility trench construction","underground cable installation","water pipe excavation",
        "pipe fitting valve flange","roadworks excavator","manhole cover street",
        "curb sidewalk construction","residential street facade")
class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self,*args,**kwargs):return None

def secure_url(value):
    if not isinstance(value,str):return False
    p=urlsplit(value)
    return p.scheme=="https" and bool(p.hostname) and p.username is None and p.password is None and not p.fragment

def candidate(row,topic):
    if not isinstance(row,dict):return None,"malformed"
    url=license_url(str(row.get("license_url") or ""))
    lic=LICENSES.get(url)
    if not lic:return None,"license_not_allowlisted"
    expected="cc0" if lic=="CC0-1.0" else "by"
    if row.get("license")!=expected:return None,"license_metadata_conflict"
    if row.get("mature") is not False:return None,"sensitivity_unknown"
    if row.get("category") not in (None,"photograph"):return None,"not_photograph"
    if not all(type(row.get(k)) is int and row[k]>=640 for k in ("width","height")):
        return None,"size_unknown_or_small"
    if not secure_url(row.get("foreign_landing_url")) or not secure_url(row.get("url")):
        return None,"missing_https_source"
    if not row.get("id") or not row.get("creator") or not row.get("source"):
        return None,"missing_provenance"
    return dict(openverse_id=str(row["id"]),title=plain(row.get("title","")),
        author=plain(row["creator"]),source=plain(row["source"]),
        provider=plain(row.get("provider","")),source_page=row["foreign_landing_url"],
        indexed_image_url=row["url"],license=lic,license_url=url,
        attribution=plain(row.get("attribution","")),width=row["width"],height=row["height"],
        query=topic,status="unverified_external_metadata_lead",
        training_eligible=False,commercial_training_authorized=False,
        original_source_verified=False),None

def search(topic,limit):
    args=dict(q=topic,page_size=limit,license="cc0,by",mature="false")
    req=Request(API+"?"+urlencode(args),headers={"User-Agent":UA,"Accept":"application/json"})
    with build_opener(NoRedirect()).open(req,timeout=25) as resp:
        payload=resp.read(3_000_001)
    if len(payload)>3_000_000:raise ValueError("Response exceeds budget")
    result=json.loads(payload)
    if not isinstance(result.get("results"),list):raise ValueError("Invalid search response")
    return result["results"]

def discover(limit=10,fetch=search):
    if type(limit) is not int or not 1<=limit<=15:raise ValueError("Limit 1..15")
    rows=[];seen=set();sources=set();rejected={};errors=[];queries=0
    for i,topic in enumerate(TOPICS):
        if i and fetch is search:time.sleep(4)
        queries+=1
        try:found=fetch(topic,limit)
        except (OSError,ValueError,RuntimeError) as exc:
            errors.append(dict(query=topic,error=str(exc)[:240]))
            if isinstance(exc,HTTPError) and exc.code in (403,429):break
            continue
        for item in found[:limit]:
            row,reason=candidate(item,topic)
            if row:
                if row["openverse_id"] in seen or row["source_page"] in sources:
                    row=None;reason="duplicate"
                else:
                    seen.add(row["openverse_id"]);sources.add(row["source_page"]);rows.append(row)
            if not row:rejected[reason]=rejected.get(reason,0)+1
    return dict(schema_version=1,status="external_metadata_leads_only",provider="Openverse",
        retrieved_utc=datetime.now(timezone.utc).isoformat(),queries_attempted=queries,
        leads=rows,rejections=rejected,query_errors=errors,training_eligible_count=0,
        production_approved=False,scope="No download. Verify current original source rights and privacy separately.")

def self_test():
    item=dict(id="demo",creator="Author",source="flickr",provider="flickr",
        license="by",license_url="https://creativecommons.org/licenses/by/4.0/",
        mature=False,category="photograph",width=1024,height=768,
        foreign_landing_url="https://www.flickr.com/photos/example/123",
        url="https://example.test/a.jpg")
    row,reason=candidate(item,"test")
    assert row and not row["training_eligible"] and not row["original_source_verified"]
    for change in ({"license":"by-nc"},{"mature":True},{"license_url":"https://creativecommons.org.evil.test/licenses/by/4.0/"},
                   {"url":"file:///etc/passwd"},{"category":"illustration"}):
        assert candidate({**item,**change},"test")[0] is None
    r=discover(2,lambda q,n:[item,item])
    assert len(r["leads"])==1 and r["training_eligible_count"]==0
    print("OPENVERSE_DISCOVERY_SELF_TEST_OK")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--output",type=Path);p.add_argument("--limit",type=int,default=10)
    p.add_argument("--self-test",action="store_true");a=p.parse_args()
    if a.self_test:self_test()
    else:
        if not a.output:p.error("output required")
        report=discover(a.limit)
        with a.output.open("x",encoding="utf-8") as f:json.dump(report,f,indent=2,ensure_ascii=False)
        print("Openverse leads",len(report["leads"]),"query errors",len(report["query_errors"]))
