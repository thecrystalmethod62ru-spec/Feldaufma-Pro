"""Recheck Openverse Commons leads with the authoritative Commons file API.
No arbitrary source URL fetching, no automatic approval, no training data."""
import argparse
from datetime import datetime,timezone
import json
from pathlib import Path
import time
from urllib.parse import urlsplit,unquote,urlencode,parse_qs
from urllib.request import Request,build_opener,HTTPRedirectHandler
from real_world_discovery import API,UA,candidate,LICENSES

class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self,*args,**kwargs):return None

def commons_title(url):
    if not isinstance(url,str):return None
    p=urlsplit(url)
    if p.scheme!="https" or p.netloc!="commons.wikimedia.org" or p.query or p.fragment:return None
    if not p.path.startswith("/wiki/"):return None
    title=unquote(p.path[6:]).replace("_"," ")
    if not title.startswith("File:") or len(title)>400 or any(ord(c)<32 or c in "|#[]" for c in title):return None
    return title

def commons_page_id(url):
    # Openverse indexes Wikimedia descriptionshorturl, normally curid.
    if not isinstance(url,str):return None
    p=urlsplit(url)
    if p.scheme!="https" or p.netloc!="commons.wikimedia.org" or p.fragment or p.path!="/w/index.php":return None
    q=parse_qs(p.query,keep_blank_values=True)
    if set(q)!={"curid"} or len(q["curid"])!=1:return None
    raw=q["curid"][0]
    if not raw.isascii() or not raw.isdigit() or not 1<=len(raw)<=12 or int(raw)<=0:return None
    return int(raw)

def lookup(title):
    selector={"pageids":title} if type(title) is int else {"titles":title}
    args=dict(action="query",format="json",formatversion=2,**selector,
        redirects=1,prop="imageinfo",iiprop="url|size|sha1|mime|mediatype|timestamp|extmetadata",
        iiextmetadatafilter="LicenseUrl|LicenseShortName|Artist|Credit|Attribution|Restrictions|ImageDescription",maxlag=5)
    request=Request(API+"?"+urlencode(args),headers={"User-Agent":UA,"Accept":"application/json"})
    with build_opener(NoRedirect()).open(request,timeout=25) as response:
        raw=response.read(4_000_001)
    if len(raw)>4_000_000:raise ValueError("API response too large")
    result=json.loads(raw)
    if result.get("error"):raise ValueError("Commons API error")
    pages=result.get("query",{}).get("pages",[])
    if len(pages)!=1 or pages[0].get("missing"):raise ValueError("Original file not found")
    if pages[0].get("ns")!=6:raise ValueError("Not a Commons file")
    if type(title) is int and pages[0].get("pageid")!=title:raise ValueError("Page ID mismatch")
    return pages[0]

def resolve(leads,base,limit=12,fetch=lookup):
    if leads.get("status")!="external_metadata_leads_only" or base.get("status")!="candidate_inventory_only":
        raise ValueError("Unexpected inventories")
    if type(limit) is not int or not 1<=limit<=20:raise ValueError("Resolution limit 1..20")
    rows=list(base["candidates"]);seen={r["source_sha1"] for r in rows}
    counts={};attempts=0
    def count(k):counts[k]=counts.get(k,0)+1
    for lead in leads["leads"]:
        if lead.get("training_eligible") is not False or lead.get("commercial_training_authorized") is not False:
            raise ValueError("Unexpected approval in leads")
        title=commons_title(lead.get("source_page")) or commons_page_id(lead.get("source_page"))
        if not title:count("unsupported_original_provider");continue
        if attempts>=limit:count("budget_skipped");continue
        attempts+=1
        try:
            if fetch is lookup:time.sleep(2)
            page=fetch(title)
            if type(title) is int and page.get("pageid")!=title:raise ValueError("Page ID mismatch")
            row,reason=candidate(page,lead.get("query",""))
        except (OSError,ValueError,RuntimeError) as exc:
            count("source_lookup_failed");continue
        if not row:count(reason);continue
        if row["license_url"]!=lead["license_url"]:
            count("license_changed_or_conflicting");continue
        if row["source_sha1"] in seen:count("duplicate_source_hash");continue
        seen.add(row["source_sha1"])
        row.update(openverse_id=lead["openverse_id"],original_metadata_rechecked=True,
                   original_metadata_rechecked_utc=datetime.now(timezone.utc).isoformat())
        rows.append(row);count("new_candidate")
    return {**base,"candidates":rows,"openverse_resolution":{"attempts":attempts,"counts":counts},
            "training_eligible_count":0,"production_approved":False}

def self_test():
    from copy import deepcopy
    assert commons_title("https://commons.wikimedia.org/wiki/File:Demo_a.jpg")=="File:Demo a.jpg"
    for url in ("https://commons.wikimedia.org.evil.test/wiki/File:A.jpg","https://www.flickr.com/photos/a/b",
                "https://commons.wikimedia.org/wiki/File:A.jpg?x=1"):
        assert commons_title(url) is None
    info=dict(url="https://upload.wikimedia.org/wikipedia/commons/a/ab/example.jpg",
        descriptionurl="https://commons.wikimedia.org/wiki/File:Example.jpg",
        sha1="a"*40,mime="image/jpeg",mediatype="BITMAP",size=1000,width=800,height=700,
        extmetadata={"Artist":{"value":"Example"},"LicenseUrl":{"value":"https://creativecommons.org/licenses/by/4.0/"}})
    page={"title":"File:Example.jpg","pageid":123,"imageinfo":[info]}
    lead={"source_page":info["descriptionurl"],"openverse_id":"demo","license_url":"https://creativecommons.org/licenses/by/4.0/",
          "training_eligible":False,"commercial_training_authorized":False}
    base={"status":"candidate_inventory_only","candidates":[]}
    r=resolve({"status":"external_metadata_leads_only","leads":[lead,lead]},base,fetch=lambda title:page)
    assert len(r["candidates"])==1 and r["openverse_resolution"]["counts"]["duplicate_source_hash"]==1
    assert r["candidates"][0]["original_metadata_rechecked"] and not r["candidates"][0]["training_eligible"]
    r=resolve({"status":"external_metadata_leads_only","leads":[{**lead,"license_url":"https://creativecommons.org/publicdomain/zero/1.0/"}]},base,fetch=lambda title:page)
    assert not r["candidates"] and r["openverse_resolution"]["counts"]["license_changed_or_conflicting"]==1
    assert commons_page_id("https://commons.wikimedia.org/w/index.php?curid=123")==123
    for url in ("https://commons.wikimedia.org/w/index.php?curid=123&oldid=456",
                "https://commons.wikimedia.org/w/index.php?curid=123&curid=456",
                "https://commons.wikimedia.org.evil.test/w/index.php?curid=123",
                "https://commons.wikimedia.org/w/index.php?curid=-1"):
        assert commons_page_id(url) is None
    short={**lead,"source_page":"https://commons.wikimedia.org/w/index.php?curid=123"}
    r=resolve({"status":"external_metadata_leads_only","leads":[short]},base,fetch=lambda title:page if title==123 else {})
    assert len(r["candidates"])==1 and r["candidates"][0]["original_metadata_rechecked"]
    r=resolve({"status":"external_metadata_leads_only","leads":[short]},base,fetch=lambda title:{**page,"pageid":124})
    assert not r["candidates"] and r["openverse_resolution"]["counts"]["source_lookup_failed"]==1
    print("SOURCE_RESOLUTION_SELF_TEST_OK")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--leads",type=Path);p.add_argument("--base",type=Path)
    p.add_argument("--output",type=Path);p.add_argument("--limit",type=int,default=12)
    p.add_argument("--self-test",action="store_true");a=p.parse_args()
    if a.self_test:self_test()
    else:
        if not all((a.leads,a.base,a.output)):p.error("leads, base, output required")
        report=resolve(json.loads(a.leads.read_text()),json.loads(a.base.read_text()),a.limit)
        with a.output.open("x",encoding="utf-8") as f:json.dump(report,f,indent=2,ensure_ascii=False)
        print(json.dumps(report["openverse_resolution"]))
