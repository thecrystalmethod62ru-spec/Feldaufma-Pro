"""Discover real-world photo candidates via Wikimedia Commons.
Metadata only. No image download, training authorization or dataset manifests.
"""
import argparse
from datetime import datetime, timezone
from html.parser import HTMLParser
import json
from pathlib import Path
import re
import time
from urllib.parse import urlencode, urlsplit
from urllib.request import Request, urlopen

API="https://commons.wikimedia.org/w/api.php"
UA="FeldaufmassProResearch/1.0 (https://github.com/thecrystalmethod62ru-spec/Feldaufma-Pro)"
TOPICS=("Tiefbau Kabelgraben","Kabelverlegung Baustelle","Rohrleitungsbau Graben",
        "water pipe trench construction","underground cable installation trench",
        "Straßenbau Bordstein Schachtdeckel","PE Rohr Muffe Baustelle",
        "utility trench","water main construction","pipe laying excavation",
        "underground power cable trench","street construction excavation",
        "roadworks pavement curb","manhole cover","construction excavator trench",
        "Kabelgraben Hausanschluss","Rohrgraben Wasserleitung","Schieber Rohrleitung Baustelle",
        "tranchée pose canalisation","tranchée câbles électriques","aanleg waterleiding sleuf",
        "utility trench pipe fittings","water main valve installation")
LICENSES={"https://creativecommons.org/publicdomain/zero/1.0/":"CC0-1.0",
          "https://creativecommons.org/licenses/by/4.0/":"CC-BY-4.0",
          "https://creativecommons.org/licenses/by/3.0/":"CC-BY-3.0",
          "https://creativecommons.org/licenses/by/2.0/":"CC-BY-2.0"}

class PlainText(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True);self.parts=[]
    def handle_data(self,data):self.parts.append(data)

def plain(value):
    p=PlainText();p.feed(str(value));return " ".join(" ".join(p.parts).split())[:4000]

def getmeta(meta,key):
    return plain(meta.get(key,{}).get("value",""))

def license_url(value):
    p=urlsplit(value.strip())
    if p.scheme not in ("http","https") or p.netloc!="creativecommons.org" or p.query or p.fragment:
        return None
    return "https://creativecommons.org"+p.path.rstrip("/")+"/"

def host_is(value,host):
    p=urlsplit(value)
    return p.scheme=="https" and p.netloc==host and not p.fragment

def candidate(page,topic):
    infos=page.get("imageinfo",[])
    if not infos:return None,"missing_imageinfo"
    info=infos[0];meta=info.get("extmetadata",{})
    url=license_url(getmeta(meta,"LicenseUrl"))
    if url not in LICENSES:return None,"license_not_allowlisted"
    artist=getmeta(meta,"Artist")
    if not artist:return None,"missing_author"
    restrictions=getmeta(meta,"Restrictions")
    if restrictions and restrictions.lower() not in ("none","no restrictions"):
        return None,"reported_restrictions"
    if info.get("mime") not in ("image/jpeg","image/png") or info.get("mediatype")!="BITMAP":
        return None,"not_raster_photo_candidate"
    if min(info.get("width",0),info.get("height",0))<640:return None,"small_image"
    if not 0<info.get("size",0)<=25_000_000:return None,"file_size"
    original=info.get("url","");page_url=info.get("descriptionurl","")
    if not host_is(original,"upload.wikimedia.org") or not host_is(page_url,"commons.wikimedia.org"):
        return None,"unexpected_source_host"
    sha=info.get("sha1","")
    if not re.fullmatch(r"[a-z0-9]{31,40}",sha):return None,"missing_source_hash"
    return {"title":page.get("title",""),"page_id":page.get("pageid"),
        "source_page":page_url,"original_url":original,"source_sha1":sha,
        "source_timestamp":info.get("timestamp"),"mime":info["mime"],"license":LICENSES[url],"license_url":url,
        "author":artist,"credit":getmeta(meta,"Credit"),"attribution":getmeta(meta,"Attribution"),
        "description":getmeta(meta,"ImageDescription"),"query":topic,
        "width":info["width"],"height":info["height"],"bytes":info["size"],
        "status":"pending_rights_privacy_and_content_review",
        "commercial_training_authorized":False,"training_eligible":False},None

CATEGORY_TOPICS=("Trenches (infrastructure)","Sewer construction","Pipelines under construction",
                 "Pipe construction","Underground cables","Cable lining",
                 "Underground construction","Wormington-Sapperton gas pipeline",
                 "Water main constructions","Cable ducts beside rail tracks",
                 "Utility infrastructure","Underground pipelines",
                 "High-voltage underground power lines in the United Kingdom",
                 "Construction excavations","Water pipelines",
                 "District heating pipelines in Germany","District heating pipelines",
                 "Concrete pipes","Trenchless technology",
                 "Cable ducts beside rail tracks in Sweden",
                 "Cable ducts beside rail tracks in Norway",
                 "Cable ducts beside rail tracks in Denmark")
def request_page_batch(args):
    args={**args,"action":"query","format":"json","formatversion":2,
        "prop":"imageinfo","iiprop":"url|size|sha1|mime|mediatype|timestamp|extmetadata",
        "iiextmetadatafilter":"LicenseUrl|LicenseShortName|Artist|Credit|Attribution|Restrictions|ImageDescription",
        "maxlag":5}
    req=Request(API+"?"+urlencode(args),headers={"User-Agent":UA,"Accept":"application/json"})
    with urlopen(req,timeout=30) as resp:
        if not host_is(resp.geturl(),"commons.wikimedia.org"):raise RuntimeError("Unexpected API redirect")
        raw=resp.read(4_000_001)
    if len(raw)>4_000_000:raise RuntimeError("API response too large")
    result=json.loads(raw)
    if result.get("error"):raise RuntimeError("Commons API error: "+str(result["error"].get("code")))
    return result.get("query",{}).get("pages",[]),result.get("continue",{})

def request_pages(args):
    return request_page_batch(args)[0]

def search(topic,limit):
    return request_pages(dict(generator="search",gsrsearch=topic,gsrnamespace=6,gsrlimit=limit))

def category_search(topic,limit,fetch_batch=request_page_batch):
    if topic not in CATEGORY_TOPICS:raise ValueError("Unknown category")
    if type(limit) is not int or not 1<=limit<=60:raise ValueError("Category limit 1..60")
    pages=[];continuation={};seen=set()
    for _ in range(4):
        if len(pages)>=limit:break
        if continuation and fetch_batch is request_page_batch:time.sleep(2)
        batch,following=fetch_batch(dict(generator="categorymembers",gcmtitle="Category:"+topic,
            gcmnamespace=6,gcmtype="file",gcmlimit=min(20,limit-len(pages)),**continuation))
        for page in batch:
            if page.get("pageid") not in seen:
                pages.append(page);seen.add(page.get("pageid"))
        if not following or following==continuation:break
        continuation=following
    return pages[:limit]

def discover(limit=10,fetch=search,category_fetch=category_search,category_limit=60):
    if type(limit) is not int or not 1<=limit<=20:raise ValueError("limit per topic must be 1..20")
    if type(category_limit) is not int or not 1<=category_limit<=60:raise ValueError("category limit 1..60")
    accepted=[];seen=set();rejections={};errors=[];license_histogram={}
    tasks=[(topic,fetch,"text") for topic in TOPICS]
    if category_fetch is not None:tasks.extend((topic,category_fetch,"category") for topic in CATEGORY_TOPICS)
    source_counts={"text":0,"category":0}
    for i,(topic,provider,kind) in enumerate(tasks):
        if i and provider in (search,category_search):time.sleep(2)
        budget=category_limit if kind=="category" else limit
        try:pages=provider(topic,budget)
        except (OSError,ValueError,RuntimeError) as exc:
            errors.append({"query":topic,"error":str(exc)[:300]});continue
        for page in pages[:budget]:
            infos=page.get("imageinfo",[])
            meta=infos[0].get("extmetadata",{}) if infos else {}
            license_name=getmeta(meta,"LicenseShortName") or "unknown"
            license_histogram[license_name]=license_histogram.get(license_name,0)+1
            item,reason=candidate(page,topic)
            if item and item["source_sha1"] in seen:item=None;reason="duplicate_source_hash"
            if item:
                seen.add(item["source_sha1"]);item["discovery_method"]=kind;accepted.append(item)
                source_counts[kind]+=1
            else:rejections[reason]=rejections.get(reason,0)+1
    return {"schema_version":1,"status":"candidate_inventory_only",
        "retrieved_utc":datetime.now(timezone.utc).isoformat(),"provider":"Wikimedia Commons",
        "candidates":accepted,"rejections":rejections,"query_errors":errors,
        "license_histogram":license_histogram,"accepted_by_method":source_counts,
        "training_eligible_count":0,"production_approved":False,
        "scope":"metadata allowlist only; verify original license, rights, privacy, relevance and labels before any use"}

def self_test():
    from copy import deepcopy
    info=dict(url="https://upload.wikimedia.org/wikipedia/commons/a/ab/example.jpg",
        descriptionurl="https://commons.wikimedia.org/wiki/File:Example.jpg",
        sha1="a"*40,mime="image/jpeg",mediatype="BITMAP",size=1000,width=800,height=700,
        extmetadata={"Artist":{"value":"<b>Example author</b>"},
                     "LicenseUrl":{"value":"https://creativecommons.org/licenses/by/4.0/"}})
    page={"title":"File:Example.jpg","pageid":123,"imageinfo":[info]}
    item,reason=candidate(page,"test")
    assert item["author"]=="Example author" and not item["training_eligible"] and reason is None
    for url in ("https://creativecommons.org/licenses/by-nc/4.0/",
                "https://creativecommons.org/licenses/by-sa/4.0/",
                "https://creativecommons.org.evil.test/licenses/by/4.0/",""):
        bad=deepcopy(page);bad["imageinfo"][0]["extmetadata"]["LicenseUrl"]["value"]=url
        assert candidate(bad,"test")[0] is None
    bad=deepcopy(page);bad["imageinfo"][0]["extmetadata"]["Restrictions"]={"value":"personality rights"}
    assert candidate(bad,"test")[0] is None
    result=discover(2,lambda topic,limit:[page,page],category_fetch=lambda topic,limit:[page,page])
    assert len(result["candidates"])==1 and result["training_eligible_count"]==0
    assert result["rejections"]["duplicate_source_hash"]==(len(TOPICS)+len(CATEGORY_TOPICS))*2-1
    assert result["accepted_by_method"]=={"text":1,"category":0}
    result=discover(2,lambda topic,limit:[],category_fetch=lambda topic,limit:[page])
    assert result["accepted_by_method"]=={"text":0,"category":1}
    calls=[]
    def fake_batch(args):
        calls.append(args)
        if len(calls)==1:return [dict(pageid=i) for i in range(20)],{"continue":"gcmcontinue||","gcmcontinue":"next"}
        return [dict(pageid=i) for i in range(20,30)],{}
    assert len(category_search(CATEGORY_TOPICS[0],30,fetch_batch=fake_batch))==30
    assert calls[1]["gcmcontinue"]=="next" and calls[1]["gcmlimit"]==10
    print("COMMONS_DISCOVERY_SELF_TEST_OK")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--output",type=Path);p.add_argument("--limit",type=int,default=10)
    p.add_argument("--category-limit",type=int,default=60)
    p.add_argument("--self-test",action="store_true")
    a=p.parse_args()
    if a.self_test:self_test()
    else:
        if a.output is None:p.error("output required")
        report=discover(a.limit,category_limit=a.category_limit)
        with a.output.open("x",encoding="utf-8") as f:json.dump(report,f,indent=2,ensure_ascii=False)
        print("Candidates",len(report["candidates"]),"query errors",len(report["query_errors"]))
        if len(report["query_errors"])==len(TOPICS)+len(CATEGORY_TOPICS):raise RuntimeError("All discovery queries failed")
