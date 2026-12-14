"""Download bounded Commons candidates to temporary quarantine, never to training."""
import argparse
import hashlib
import io
import json
from pathlib import Path
import time
from urllib.request import Request, build_opener, HTTPRedirectHandler
from PIL import Image, ImageOps
from real_world_discovery import UA, LICENSES, host_is

MAX_BYTES=25_000_000
MAX_PIXELS=40_000_000
class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self,*args,**kwargs):return None

def fetch(row):
    url=row["original_url"]
    if not host_is(url,"upload.wikimedia.org"):raise ValueError("Unexpected host")
    req=Request(url,headers={"User-Agent":UA,"Accept":"image/jpeg,image/png"})
    with build_opener(NoRedirect()).open(req,timeout=30) as resp:
        if resp.headers.get_content_type()!=row["mime"]:raise ValueError("MIME mismatch")
        return resp.read(MAX_BYTES+1)

def verify(row,raw):
    if not 0<len(raw)<=MAX_BYTES or len(raw)!=row["bytes"]:raise ValueError("Size mismatch")
    sha=hashlib.sha1(raw).hexdigest()
    source=row["source_sha1"].lower()
    if source!=sha and int(source,36)!=int(sha,16):raise ValueError("Source SHA1 mismatch")
    with Image.open(io.BytesIO(raw)) as im:
        if im.format!={"image/jpeg":"JPEG","image/png":"PNG"}[row["mime"]]:raise ValueError("Image format mismatch")
        if im.width*im.height>MAX_PIXELS:raise ValueError("Decoded image exceeds pixel budget")
        expected=(row["width"],row["height"])
        # Some Commons metadata describes orientation-corrected dimensions.
        # Accept the swap only when EXIF actually specifies a quarter-turn.
        orientation=im.getexif().get(274,1)
        if im.size!=expected and not (orientation in (5,6,7,8) and im.size==expected[::-1]):
            raise ValueError(f"Image dimensions differ: decoded {im.size}, source {expected}, orientation {orientation}")
    # Pillow PNG verify must run immediately after opening, before EXIF access.
    with Image.open(io.BytesIO(raw)) as im:
        im.verify()
    with Image.open(io.BytesIO(raw)) as im:
        out=ImageOps.exif_transpose(im).convert("RGB")
        out.thumbnail((1280,1280))
        return out

def quarantine(inventory,root,limit=12,fetcher=fetch,offset=0):
    if inventory.get("status")!="candidate_inventory_only":raise ValueError("Require candidate inventory")
    if type(limit) is not int or not 1<=limit<=20:raise ValueError("Download budget 1..20")
    if type(offset) is not int or not 0<=offset<max(1,len(inventory["candidates"])):raise ValueError("Invalid or exhausted offset")
    root=Path(root);root.mkdir(parents=True,exist_ok=False)
    saved=[];errors=[];seen=set()
    for row in inventory["candidates"][offset:offset+limit]:
        try:
            if row.get("training_eligible") is not False or row.get("commercial_training_authorized") is not False:
                raise ValueError("Unexpected approval")
            if LICENSES.get(row["license_url"])!=row["license"] or not row.get("author"):
                raise ValueError("License metadata missing")
            if not host_is(row["original_url"],"upload.wikimedia.org") or not host_is(row["source_page"],"commons.wikimedia.org"):
                raise ValueError("Unexpected source")
            if fetcher is fetch:time.sleep(2)
            raw=fetcher(row)
            im=verify(row,raw)
            sha=hashlib.sha256(raw).hexdigest()
            if sha in seen:raise ValueError("Duplicate original bytes")
            path=root/(sha+".png")
            im.save(path,format="PNG")
            seen.add(sha)
            saved.append({**row,"original_sha256":sha,"normalized_sha256":hashlib.sha256(path.read_bytes()).hexdigest(),
                "normalized_size":list(im.size),"normalization":"EXIF orientation, RGB, max 1280px, metadata omitted",
                "status":"quarantined_pending_review","training_eligible":False,"commercial_training_authorized":False})
        except (OSError,ValueError,KeyError,Image.DecompressionBombError) as exc:
            errors.append({"page_id":row.get("page_id"),"error":str(exc)[:240]})
    return {"status":"quarantine_report_only","offset":offset,"requested":min(limit,len(inventory["candidates"])-offset),"downloaded":len(saved),"rows":saved,"errors":errors,
            "training_eligible_count":0,"production_approved":False}

def self_test():
    raw=io.BytesIO()
    Image.new("RGB",(640,640),(30,40,50)).save(raw,format="PNG")
    payload=raw.getvalue()
    row={"original_url":"https://upload.wikimedia.org/example.png","source_page":"https://commons.wikimedia.org/wiki/File:Example.png",
         "source_sha1":hashlib.sha1(payload).hexdigest(),"mime":"image/png","width":640,"height":640,"bytes":len(payload),
         "license_url":"https://creativecommons.org/publicdomain/zero/1.0/","license":"CC0-1.0",
         "author":"Example","training_eligible":False,"commercial_training_authorized":False}
    import tempfile
    with tempfile.TemporaryDirectory() as d:
        result=quarantine({"status":"candidate_inventory_only","candidates":[row,row]},Path(d)/"q",fetcher=lambda r:payload)
        assert result["downloaded"]==1 and len(result["errors"])==1 and result["training_eligible_count"]==0
        assert not result["rows"][0]["training_eligible"]
    with tempfile.TemporaryDirectory() as d:
        calls=[]
        rows=[{**row,"page_id":1},{**row,"page_id":2}]
        result=quarantine({"status":"candidate_inventory_only","candidates":rows},Path(d)/"q",limit=1,fetcher=lambda r:(calls.append(r["page_id"]) or payload),offset=1)
        assert calls==[2] and result["offset"]==1 and result["downloaded"]==1
        try:quarantine({"status":"candidate_inventory_only","candidates":rows},Path(d)/"invalid",offset=2)
        except ValueError:pass
        else:raise AssertionError("Exhausted offset accepted")
    try:verify({**row,"source_sha1":"0"*40},payload)
    except ValueError:pass
    else:raise AssertionError("Corrupt source accepted")
    oriented=io.BytesIO()
    exif=Image.Exif();exif[274]=6
    Image.new("RGB",(640,800)).save(oriented,format="JPEG",exif=exif)
    payload=oriented.getvalue()
    rotated={**row,"source_sha1":hashlib.sha1(payload).hexdigest(),
             "bytes":len(payload),"mime":"image/jpeg","width":800,"height":640}
    assert verify(rotated,payload).size==(800,640)
    try:verify({**rotated,"width":801},payload)
    except ValueError:pass
    else:raise AssertionError("Mismatched dimensions accepted")
    print("QUARANTINE_SELF_TEST_OK")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--inventory",type=Path);p.add_argument("--quarantine",type=Path)
    p.add_argument("--report",type=Path);p.add_argument("--limit",type=int,default=12)
    p.add_argument("--offset",type=int,default=0)
    p.add_argument("--self-test",action="store_true");a=p.parse_args()
    if a.self_test:self_test()
    else:
        if not all((a.inventory,a.quarantine,a.report)):p.error("inventory, quarantine and report required")
        result=quarantine(json.loads(a.inventory.read_text()),a.quarantine,a.limit,offset=a.offset)
        with a.report.open("x",encoding="utf-8") as f:json.dump(result,f,indent=2,ensure_ascii=False)
        print("Quarantined",result["downloaded"],"errors",len(result["errors"]))
