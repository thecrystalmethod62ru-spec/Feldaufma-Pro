"""Bounded Commons original-image collector; downloaded files remain pending review."""
import argparse, hashlib, json, time, urllib.parse, urllib.request, io
from pathlib import Path
from PIL import Image

API = "https://commons.wikimedia.org/w/api.php"
LICENSES = {"CC BY 4.0", "CC BY 3.0", "CC BY 2.0", "CC0", "Public domain", "CC BY-SA 4.0", "CC BY-SA 3.0"}
def get(url, agent, limit):
    with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent":agent}), timeout=30) as r:
        data = r.read(limit+1)
        if len(data)>limit: raise ValueError("size limit")
        return data

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--out",type=Path,required=True)
    p.add_argument("--query",required=True)
    p.add_argument("--contact",required=True)
    p.add_argument("--limit",type=int,default=50)
    a=p.parse_args()
    if not 1<=a.limit<=200: p.error("limit must be 1..200")
    a.out.mkdir(parents=True,exist_ok=True)
    agent="FeldaufmassProResearch/1.0 ("+a.contact+")"
    manifest=a.out/"manifest.jsonl"
    seen=set()
    if manifest.exists():
        for line in manifest.read_text(encoding="utf-8").splitlines():
            seen.add(json.loads(line)["sha256"])
    params={"action":"query","format":"json","generator":"search","gsrsearch":a.query,"gsrnamespace":6,"gsrlimit":50,"prop":"imageinfo","iiprop":"url|mime|size|extmetadata","maxlag":5}
    count=0
    for _ in range(10):
        result=json.loads(get(API+"?"+urllib.parse.urlencode(params),agent,8*1024*1024))
        if "error" in result: raise RuntimeError(result["error"])
        for page in result.get("query",{}).get("pages",{}).values():
            info=page.get("imageinfo",[{}])[0]
            meta=info.get("extmetadata",{})
            license=meta.get("LicenseShortName",{}).get("value","")
            if license not in LICENSES or info.get("mime") not in {"image/jpeg","image/png"}: continue
            if info.get("size",0)>30*1024*1024 or min(info.get("width",0),info.get("height",0))<480: continue
            url=info.get("url","")
            if urllib.parse.urlparse(url).hostname!="upload.wikimedia.org": continue
            time.sleep(1)
            raw=get(url,agent,30*1024*1024)
            digest=hashlib.sha256(raw).hexdigest()
            if digest in seen: continue
            with Image.open(io.BytesIO(raw)) as im:
                im.verify()
            with Image.open(io.BytesIO(raw)) as im:
                im.load()
            path=a.out/(digest+(".jpg" if info["mime"]=="image/jpeg" else ".png"))
            path.write_bytes(raw)
            record={"sha256":digest,"file":path.name,"source":info.get("descriptionurl"),"original_url":url,"license":license,"metadata":meta,"training_eligible":False,"status":"pending_visual_and_rights_review"}
            with manifest.open("a",encoding="utf-8") as f: f.write(json.dumps(record,ensure_ascii=False)+"\n")
            seen.add(digest)
            count+=1
            if count>=a.limit: break
        if count>=a.limit or "continue" not in result: break
        params.update(result["continue"])
        time.sleep(1)
    print(json.dumps({"downloaded":count,"training_eligible":0}))
if __name__=="__main__": main()
