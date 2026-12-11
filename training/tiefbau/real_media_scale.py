"""Bounded multi-source metadata inventory; no media download or training.
Keep independently verified Commons metadata separate from Openverse leads."""
import argparse,collections,json,time
from pathlib import Path
from urllib.parse import urlencode
from urllib.request import Request,build_opener,HTTPRedirectHandler
from urllib.error import HTTPError
import real_world_discovery as commons
import openverse_discovery as openverse

CATEGORIES=("Trenches (infrastructure)","Pipe laying","Underground cables","Water pipes",
            "Road construction","Manhole covers","Trenches","Water supply infrastructure",
            "Excavators","Construction sites","Sewerage","Pipeline construction")
TEXT=("utility trench","cable trench","pipe laying","water main construction","Kabelgraben",
      "Rohrgraben","Hausanschluss Tiefbau","Schieber Rohrleitung","roadworks trench",
      "tranchée canalisation","water pipe coupling","curb construction")
OPENVERSE=("utility trench","pipe laying","water main installation","cable trench",
           "Kabelverlegung","excavation construction","water valve construction",
           "manhole cover","road construction","curb sidewalk construction",
           "tranchée canalisation","underground cables")
LIMITS={"commons_requests":60,"openverse_requests":24,"commons_page_size":50,"openverse_page_size":20}
class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self,*args,**kwargs):return None

def fetch(url,args):
    req=Request(url+"?"+urlencode(args),headers={"User-Agent":commons.UA,"Accept":"application/json"})
    with build_opener(NoRedirect()).open(req,timeout=18) as response:
        raw=response.read(5_000_001)
    if len(raw)>5_000_000:raise ValueError("metadata response exceeds cap")
    data=json.loads(raw)
    if not isinstance(data,dict):raise ValueError("unexpected response")
    if data.get("error"):raise RuntimeError(str(data["error"])[:300])
    return data

def commons_tasks():
    for name in CATEGORIES:
        yield name,dict(generator="categorymembers",gcmtitle="Category:"+name,gcmnamespace=6,gcmtype="file",gcmlimit=50)
    for name in TEXT:
        yield name,dict(generator="search",gsrsearch=name+" filetype:bitmap",gsrnamespace=6,gsrlimit=50)

def run(provider=fetch,pause=True):
    accepted={};leads={};seen_pages=set();seen_leads=set();source_pages=set()
    counts=collections.Counter();reject=collections.Counter();licenses=collections.Counter()
    errors=[];completed=[];provider_names=collections.Counter();stop_commons=False;stop_openverse=False
    def request(name,url,args,topic):
        if pause and counts[name+"_requests"]:time.sleep(2 if name=="commons" else 4)
        counts[name+"_requests"]+=1
        try:return provider(url,args)
        except (OSError,ValueError,RuntimeError) as exc:
            errors.append(dict(provider=name,topic=topic,error=str(exc)[:240]))
            if isinstance(exc,HTTPError) and exc.code in (403,429):counts[name+"_rate_limited"]+=1
            if name=="commons" and "maxlag" in str(exc).lower():counts[name+"_rate_limited"]+=1
            return None
    fixed=dict(action="query",format="json",formatversion=2,prop="imageinfo",
               iiprop="url|size|sha1|mime|mediatype|timestamp|extmetadata",
               iiextmetadatafilter="LicenseUrl|LicenseShortName|Artist|Credit|Attribution|Restrictions|ImageDescription",maxlag=5)
    # Round-robin continuation: first page of each topic before deeper pages.
    queue=[(topic,args,{},0) for topic,args in commons_tasks()]
    while queue and counts["commons_requests"]<LIMITS["commons_requests"]:
        topic,args,continuation,depth=queue.pop(0)
        data=request("commons",commons.API,{**fixed,**args,**continuation},topic)
        if data is None:
            if counts["commons_rate_limited"]:stop_commons=True;break
            continue
        completed.append(dict(provider="commons",topic=topic,page=depth+1))
        for page in data.get("query",{}).get("pages",[]):
            counts["commons_rows_scanned"]+=1
            key=page.get("pageid")
            if key is not None and key in seen_pages:counts["commons_duplicate_pages"]+=1;continue
            if key is not None:seen_pages.add(key)
            infos=page.get("imageinfo",[])
            meta=infos[0].get("extmetadata",{}) if infos else {}
            licenses[commons.getmeta(meta,"LicenseShortName") or "unknown"]+=1
            row,reason=commons.candidate(page,topic)
            if row:
                if row["source_sha1"] in accepted:counts["commons_duplicate_hashes"]+=1
                else:accepted[row["source_sha1"]]=row
            else:reject["commons:"+reason]+=1
        nxt=data.get("continue",{})
        if nxt and depth<2:
            allowed={"continue","gcmcontinue","gsroffset","iicontinue"}
            if not isinstance(nxt,dict) or not set(nxt)<=allowed:
                errors.append(dict(provider="commons",topic=topic,error="unexpected continuation fields"))
            elif nxt!=continuation:queue.append((topic,args,nxt,depth+1))
    # Openverse is a lead index, not an authority for source rights.
    for page in (1,2):
        for topic in OPENVERSE:
            if counts["openverse_requests"]>=LIMITS["openverse_requests"]:break
            data=request("openverse",openverse.API,dict(q=topic,page=page,page_size=20,license="cc0,by",mature="false"),topic)
            if data is None:
                if counts["openverse_rate_limited"]:stop_openverse=True;break
                continue
            completed.append(dict(provider="openverse",topic=topic,page=page))
            for item in data.get("results",[]):
                counts["openverse_rows_scanned"]+=1
                row,reason=openverse.candidate(item,topic)
                if not row:reject["openverse:"+reason]+=1;continue
                if row["openverse_id"] in seen_leads or row["source_page"] in source_pages:
                    counts["openverse_duplicates"]+=1;continue
                seen_leads.add(row["openverse_id"]);source_pages.add(row["source_page"])
                leads[row["openverse_id"]]=row;provider_names[row["source"]]+=1
        if stop_openverse:break
    # Match exact Commons page URLs only; other cross-provider duplicates remain possible.
    known={r["source_page"] for r in accepted.values()}
    for key in list(leads):
        if leads[key]["source_page"] in known:
            del leads[key];counts["cross_provider_exact_page_duplicates"]+=1
    summary=dict(counts,commons_candidates=len(accepted),openverse_unverified_leads=len(leads),
                 training_eligible_count=0,images_downloaded=0,commons_rate_stop=stop_commons,
                 openverse_rate_stop=stop_openverse,query_errors=len(errors))
    return dict(schema_version=1,status="metadata_only_not_training_data",limits=LIMITS,summary=summary,
                commons_candidates=list(accepted.values()),openverse_leads=list(leads.values()),
                license_histogram=dict(licenses),rejections=dict(reject),openverse_source_histogram=dict(provider_names),
                completed=completed,errors=errors,production_approved=False,commercial_training_authorized=False,
                scope="Bounded metadata scan. Leads may overlap or be irrelevant. No image, privacy, label or rights approval.")

def self_test():
    info=dict(url="https://upload.wikimedia.org/wikipedia/commons/a/ab/example.jpg",
        descriptionurl="https://commons.wikimedia.org/wiki/File:Example.jpg",
        sha1="a"*40,mime="image/jpeg",mediatype="BITMAP",size=1000,width=800,height=700,
        extmetadata={"Artist":{"value":"Author"},"LicenseUrl":{"value":"https://creativecommons.org/licenses/by/4.0/"}})
    page=dict(pageid=1,title="File:Example.jpg",imageinfo=[info])
    other=dict(id="demo",creator="Author",source="flickr",provider="flickr",license="by",
        license_url="https://creativecommons.org/licenses/by/4.0/",mature=False,category="photograph",
        width=1024,height=768,foreign_landing_url="https://www.flickr.com/photos/example/123",
        url="https://example.test/a.jpg")
    def fixture(url,args):
        if url==commons.API:
            return dict(query={"pages":[page]},**({} if "continue" in args else {"continue":{"continue":"-||","gcmcontinue":"next"} if args["generator"]=="categorymembers" else {"continue":"-||","gsroffset":50}}))
        return {"results":[other,other]}
    r=run(fixture,False)
    assert r["summary"]["commons_candidates"]==1 and r["summary"]["openverse_unverified_leads"]==1
    assert r["summary"]["commons_requests"]==48 and r["summary"]["openverse_requests"]==24
    assert r["summary"]["training_eligible_count"]==0 and r["summary"]["images_downloaded"]==0
    assert not any(x["training_eligible"] for x in r["commons_candidates"]+r["openverse_leads"])
    def blocked(url,args):raise HTTPError(url,429,"rate limited",None,None)
    r=run(blocked,False)
    assert r["summary"]["commons_requests"]==r["summary"]["openverse_requests"]==1
    assert r["summary"]["commons_rate_stop"] and r["summary"]["openverse_rate_stop"]
    print("REAL_MEDIA_SCALE_SELF_TEST_OK")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("--output",type=Path);p.add_argument("--self-test",action="store_true")
    a=p.parse_args()
    if a.self_test:self_test()
    else:
        if not a.output:p.error("output required")
        d=run()
        with a.output.open("x",encoding="utf-8") as f:json.dump(d,f,indent=2,ensure_ascii=False)
        print("REAL_MEDIA_SCALE_SUMMARY",json.dumps(d["summary"]),flush=True)
        print("REAL_MEDIA_SCALE_REJECTIONS",json.dumps(d["rejections"]),flush=True)
        print("REAL_MEDIA_SCALE_LICENSES",json.dumps(d["license_histogram"]),flush=True)
        print("REAL_MEDIA_SCALE_PROVIDERS",json.dumps(d["openverse_source_histogram"]),flush=True)
        if not d["completed"]:raise RuntimeError("No successful metadata requests")
