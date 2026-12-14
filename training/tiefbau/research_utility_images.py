"""Decode all PNG candidates from the inventoried public 4TU utility ZIPs.
Technical verification only; never authorize training or persist source media.
"""
import argparse
import collections
import hashlib
import io
import json
import tempfile
import urllib.request
import zipfile
from pathlib import Path

from PIL import Image, ImageOps
from research_utility_zip import DATASET, Redirect, HOSTS

MAX_ARCHIVE=110_000_000
MAX_TOTAL=500_000_000
MAX_PNG=16_000_000
MAX_PIXELS=40_000_000
UA="FeldaufmassProResearch/1.0"


def decode(z, info):
    if info.flag_bits & 1 or not 0 < info.file_size <= MAX_PNG:
        raise ValueError("Unsupported PNG member")
    raw=z.read(info)
    with Image.open(io.BytesIO(raw),formats=["PNG"]) as im:
        if im.width*im.height > MAX_PIXELS or getattr(im,"n_frames",1)!=1:
            raise ValueError("Unsupported dimensions or frame count")
        rgb=ImageOps.exif_transpose(im).convert("RGB")
    return dict(width=rgb.width,height=rgb.height,source_sha256=hashlib.sha256(raw).hexdigest(),
                pixel_sha256=hashlib.sha256(rgb.tobytes()).hexdigest(),
                full_hd=max(rgb.size)>=1920 and min(rgb.size)>=1080)


def inspect(path, expected, seen):
    result=[]
    with zipfile.ZipFile(path) as z:
        infos=[f for f in z.infolist() if not f.is_dir() and Path(f.filename).suffix.lower()==".png"]
        expected_by_name={f["member"]:f for f in expected}
        if len(infos)!=len(expected_by_name) or {f.filename for f in infos}!=set(expected_by_name):
            raise ValueError("Directory changed")
        if len({f.filename for f in infos})!=len(infos):
            raise ValueError("Duplicate member name")
        for f in infos:
            prior=expected_by_name[f.filename]
            if f.CRC!=prior["crc32"] or f.file_size!=prior["size"]:
                raise ValueError("Member identity changed")
            row=dict(member=f.filename,crc32=f.CRC,training_eligible=False)
            try:
                row.update(decode(z,f))
                identity=(row["width"],row["height"],row["pixel_sha256"])
                row["duplicate_pixels"]=identity in seen
                seen.add(identity)
                row["status"]="decoded_unreviewed"
            except (OSError,ValueError,RuntimeError,zipfile.BadZipFile) as exc:
                row.update(status="decode_failed",reason=type(exc).__name__)
            result.append(row)
    return result


def metadata():
    req=urllib.request.Request("https://data.4tu.nl/v2/articles/"+DATASET,
        headers={"Accept":"application/json","User-Agent":UA})
    with urllib.request.build_opener(Redirect).open(req,timeout=30) as resp:
        raw=resp.read(8_000_001)
    if len(raw)>8_000_000:raise ValueError("Metadata budget")
    meta=json.loads(raw)
    if (meta["doi"]!="10.4121/"+DATASET+".v1" or meta["license"]["name"]!="CC0"
        or not meta["is_public"] or meta["is_embargoed"]):
        raise ValueError("Dataset identity or rights changed")
    return meta


def download(row,path):
    from urllib.parse import urlsplit
    url=row.get("downloadUrl") or row.get("download_url")
    parsed=urlsplit(url)
    size=int(row["size"])
    if parsed.scheme!="https" or parsed.netloc not in HOSTS or not 0<size<=MAX_ARCHIVE:
        raise ValueError("Unexpected archive URL or size")
    expected=row.get("computed_md5") or row.get("supplied_md5")
    if not isinstance(expected,str) or len(expected)!=32:
        raise ValueError("Missing publisher checksum")
    md5=hashlib.md5()
    sha=hashlib.sha256()
    count=0
    req=urllib.request.Request(url,headers={"Accept-Encoding":"identity","User-Agent":UA})
    with urllib.request.build_opener(Redirect).open(req,timeout=60) as resp,path.open("wb") as out:
        if resp.status!=200 or resp.headers.get("Content-Encoding","identity")!="identity":
            raise ValueError("Unexpected download response")
        while True:
            chunk=resp.read(1024*1024)
            if not chunk:break
            count+=len(chunk)
            if count>size:raise ValueError("Archive size exceeded")
            md5.update(chunk);sha.update(chunk);out.write(chunk)
    if count!=size or md5.hexdigest()!=expected.lower():
        raise ValueError("Archive size or MD5 mismatch")
    return sha.hexdigest()


def run(inventory,output):
    prior=json.loads(inventory.read_text())
    if (prior["source_doi"]!="10.4121/"+DATASET+".v1" or prior["license"]!="CC0-1.0"
        or prior["summary"]["scanned"]!=13 or prior["summary"]["image_candidates"]!=247):
        raise ValueError("Unexpected prior inventory")
    files={f["name"]:f for f in metadata()["files"] if f["name"].lower().endswith(".zip")}
    if len(files)!=13 or sum(int(f["size"]) for f in files.values())>MAX_TOTAL:
        raise ValueError("Archive budget exceeded")
    seen=set();results=[];errors=[]
    for archive in prior["archives"]:
        name=archive["archive"]
        try:
            row=files[name]
            if int(row["size"])!=int(archive["archive_size"]):
                raise ValueError("Archive size changed")
            with tempfile.TemporaryDirectory() as work:
                path=Path(work)/"source.zip"
                sha=download(row,path)
                images=inspect(path,archive["image_members"],seen)
            results.append(dict(site_group="4tu_"+Path(name).stem,archive=name,archive_sha256=sha,images=images))
            print("RESEARCH_IMAGE_ARCHIVE",json.dumps(dict(archive=name,decoded=sum(r["status"]=="decoded_unreviewed" for r in images),entries=len(images))),flush=True)
        except (OSError,ValueError,RuntimeError,KeyError,zipfile.BadZipFile) as exc:
            errors.append(dict(archive=name,reason=str(exc)[:180]))
    rows=[r for a in results for r in a["images"]]
    decoded=[r for r in rows if r["status"]=="decoded_unreviewed"]
    summary=dict(archives_verified=len(results),archives_failed=len(errors),decoded=len(decoded),
                 unique_pixels=len(seen),full_hd=sum(r["full_hd"] for r in decoded if not r["duplicate_pixels"]),
                 decode_failed=len(rows)-len(decoded),visual_reviewed=0,training_eligible=0)
    output.write_text(json.dumps(dict(source_doi=prior["source_doi"],license="CC0-1.0",
         status="technical_review_only",summary=summary,archives=results,errors=errors,
         production_approved=False,commercial_training_authorized=False),indent=2))
    print("RESEARCH_IMAGE_SUMMARY",json.dumps(summary),flush=True)
    if not decoded:raise RuntimeError("No verified images")


def self_test():
    buf=io.BytesIO()
    Image.new("RGB",(32,24),(12,34,56)).save(buf,format="PNG")
    with tempfile.TemporaryDirectory() as d:
        path=Path(d)/"test.zip"
        with zipfile.ZipFile(path,"w") as z:
            z.writestr("a.png",buf.getvalue())
            z.writestr("b.png",buf.getvalue())
            z.writestr("c.png",b"not png")
        with zipfile.ZipFile(path) as z:
            prior=[dict(member=f.filename,crc32=f.CRC,size=f.file_size) for f in z.infolist()]
        seen=set();rows=inspect(path,prior,seen)
        assert len(seen)==1 and rows[1]["duplicate_pixels"] and rows[2]["status"]=="decode_failed"
        assert not any(r["training_eligible"] for r in rows)
    print("RESEARCH_IMAGE_SELF_TEST_OK")


if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--self-test",action="store_true")
    p.add_argument("--inventory",type=Path)
    p.add_argument("--output",type=Path)
    a=p.parse_args()
    if a.self_test:self_test()
    elif a.inventory and a.output:run(a.inventory,a.output)
    else:p.error("inventory and output required")
