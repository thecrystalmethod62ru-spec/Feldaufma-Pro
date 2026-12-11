"""Explore related construction albums and video collections, metadata only.
Separate license review tiers; no changes to training allowlists."""
import argparse,collections,json,re,time
from pathlib import Path
from urllib.error import HTTPError
from real_media_scale import fetch
from real_world_discovery import API,getmeta,license_url,LICENSES,host_is
from real_media_shortlist import profile

ROOTS=("Trenches (infrastructure)","Pipe construction","Pipelines under construction",
       "Cable lining","Underground cables","Underground construction","Videos of construction",
       "Videos of infrastructure","Micro-trenching")
TOPICS=("pipe laying","water pipeline construction","underground cable installation",
        "trench excavation","Kabelverlegung","Rohrleitungsbau","water main construction","road construction")
MAX_REQUESTS=72
PAGE_SIZE=50
EXCLUDE=re.compile(r"warfare|military|archaeolog|archéolog|battle|fortification|military cemetery",re.I)
SA={f"https://creativecommons.org/licenses/by-sa/{v}/":f"CC-BY-SA-{v}" for v in ("2.0","2.5","3.0","4.0")}
def tier(meta):
    url=license_url(getmeta(meta,"LicenseUrl"));short=getmeta(meta,"LicenseShortName")
    if url in LICENSES:return "standard_license_candidate",LICENSES[url]
    if url in SA:return "sharealike_review_required",SA[url]
    if short.lower() in ("public domain","no restrictions","pdm-owner","public domain mark"):
        return "public_domain_evidence_required",short
    return "other_or_conflicting_rights",short

def item(page,collection,topic):
    info=(page.get("imageinfo") or [{}])[0];meta=info.get("extmetadata",{})
    mime=info.get("mime","")
    if mime not in ("image/jpeg","image/png","video/webm","video/ogg","video/mp4"):return None
    if not host_is(info.get("url",""),"upload.wikimedia.org") or not host_is(info.get("descriptionurl",""),"commons.wikimedia.org"):return None
    hash_=info.get("sha1","")
    if not re.fullmatch(r"[a-z0-9]{31,40}",hash_):return None
    if min(info.get("width",0),info.get("height",0))<360 or not info.get("size",0)>0:return None
    rights,lic=tier(meta)
    restrictions=getmeta(meta,"Restrictions")
    if restrictions and restrictions.lower() not in ("none","no restrictions"):rights="reported_restrictions_review_required"
    return dict(page_id=page["pageid"],title=page["title"],source_page=info["descriptionurl"],
                source_sha1=hash_,original_url=info["url"],source_timestamp=info.get("timestamp"),
                mime=mime,width=info["width"],height=info["height"],bytes=info["size"],
                license=lic,license_url=getmeta(meta,"LicenseUrl"),rights_tier=rights,
                author=getmeta(meta,"Artist"),credit=getmeta(meta,"Credit"),restrictions=restrictions,
                description=getmeta(meta,"ImageDescription"),query=topic,collections=[collection],
                training_eligible=False,commercial_training_authorized=False,downloaded=False)

def discover(provider=fetch,pause=True):
    rows={};errors=[];visited=set();requests=0;stop=False
    queue=collections.deque(("category",root,root,0,{}) for root in ROOTS)
    queue.extend(("video",topic,topic,0,{}) for topic in TOPICS)
    completed=[]
    fixed=dict(action="query",format="json",formatversion=2,prop="imageinfo",
               iiprop="url|size|sha1|mime|timestamp|extmetadata",
               iiextmetadatafilter="LicenseUrl|LicenseShortName|Artist|Credit|Restrictions|ImageDescription",maxlag=5)
    while queue and requests<MAX_REQUESTS:
        kind,name,root,depth,cont=queue.popleft()
        if not cont:
            key=(kind,name)
            if key in visited:continue
            visited.add(key)
        if pause and requests:time.sleep(2)
        requests+=1
        args=dict(generator="categorymembers",gcmtitle="Category:"+name,gcmtype="file|subcat",gcmnamespace="6|14",gcmlimit=PAGE_SIZE) if kind=="category" else dict(generator="search",gsrnamespace=6,gsrsearch=name+" filetype:video",gsrlimit=PAGE_SIZE)
        try:data=provider(API,{**fixed,**args,**cont})
        except (OSError,ValueError,RuntimeError) as exc:
            errors.append(dict(collection=name,error=str(exc)[:240]))
            if (isinstance(exc,HTTPError) and exc.code in (403,429)) or "maxlag" in str(exc).lower():stop=True;break
            continue
        completed.append(dict(kind=kind,collection=name,root=root,depth=depth))
        for page in data.get("query",{}).get("pages",[]):
            if page.get("ns")==14:
                title=page.get("title","")
                if kind=="category" and depth<2 and title.startswith("Category:") and not EXCLUDE.search(title):
                    queue.append(("category",title[9:],root,depth+1,{}))
                continue
            row=item(page,name,root)
            if not row:continue
            key=row["source_sha1"]
            if key in rows:
                if name not in rows[key]["collections"]:rows[key]["collections"].append(name)
            else:
                group,score,_=profile(row);row.update(topic_hint=group,metadata_relevance_score=score)
                rows[key]=row
        nxt=data.get("continue",{})
        if isinstance(nxt,dict) and nxt and nxt!=cont and set(nxt)<={"continue","gcmcontinue","gsroffset","iicontinue"}:
            queue.append((kind,name,root,depth,nxt))
    counts=collections.Counter()
    for r in rows.values():counts[("video:" if r["mime"].startswith("video/") else "photo:")+r["rights_tier"]]+=1
    summary=dict(requests=requests,collections_visited=len(visited),unique_media=len(rows),
                photos=sum(r["mime"].startswith("image/") for r in rows.values()),
                videos=sum(r["mime"].startswith("video/") for r in rows.values()),
                rights_tiers=dict(counts),remaining_tasks=len(queue),rate_stop=stop,errors=len(errors),
                training_eligible_count=0,downloaded=0)
    return dict(schema_version=1,status="collection_metadata_review_only",summary=summary,
                completed=completed,errors=errors,remaining_queue=list(queue),candidates=list(rows.values()),
                production_approved=False,commercial_training_authorized=False,
                scope="No media download. Public domain and share-alike are separate rights-review queues, not training permission.")

def self_test():
    assert tier({"LicenseShortName":{"value":"Public domain"}})[0]=="public_domain_evidence_required"
    assert tier({"LicenseUrl":{"value":"https://creativecommons.org/licenses/by-sa/4.0/"}})[0]=="sharealike_review_required"
    assert tier({"LicenseUrl":{"value":"https://creativecommons.org/licenses/by-nc/4.0/"}})[0]=="other_or_conflicting_rights"
    info=dict(url="https://upload.wikimedia.org/a.webm",descriptionurl="https://commons.wikimedia.org/wiki/File:A.webm",
        sha1="a"*40,mime="video/webm",width=640,height=480,size=123,
        extmetadata={"Artist":{"value":"Example"},"LicenseShortName":{"value":"Public domain"}})
    def fixture(url,args):
        pages=[dict(ns=6,pageid=1,title="File:A.webm",imageinfo=[info])]
        if args["generator"]=="categorymembers" and args["gcmtitle"]=="Category:"+ROOTS[0]:
            pages.append(dict(ns=14,title="Category:Example album"))
        return {"query":{"pages":pages}}
    r=discover(fixture,False)
    assert r["summary"]["videos"]==1 and r["summary"]["collections_visited"]==len(ROOTS)+len(TOPICS)+1
    assert r["summary"]["training_eligible_count"]==0 and not r["candidates"][0]["downloaded"]
    print("REAL_COLLECTION_SELF_TEST_OK")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("--output",type=Path);p.add_argument("--self-test",action="store_true");a=p.parse_args()
    if a.self_test:self_test()
    else:
        if not a.output:p.error("output required")
        d=discover()
        with a.output.open("x",encoding="utf-8") as f:json.dump(d,f,indent=2,ensure_ascii=False)
        print("REAL_COLLECTION_SUMMARY",json.dumps(d["summary"]),flush=True)
        if not d["completed"]:raise RuntimeError("All requests failed")
