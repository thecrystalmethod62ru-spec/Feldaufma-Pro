"""Audit an external polygon-annotated pipe archive, no model fitting.
Underwater domain, CC BY metadata, original lineage and field relevance pending."""
import argparse,collections,hashlib,io,json,math,stat,zipfile
from pathlib import Path,PurePosixPath
from urllib.request import Request,build_opener,HTTPRedirectHandler
from PIL import Image

URL="https://zenodo.org/records/15792142/files/Yellow_pipes.v4i.yolov8.zip"
MD5="279e758ad2a7ea3321b93ec7b14e7b86"
CAP=16_000_000
EXPANDED_CAP=250_000_000
CLASSES=("tpipe","lpipe","coupler","pipe")
class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self,*args,**kwargs):return None

def download():
    req=Request(URL,headers={"User-Agent":"FeldaufmassProResearch/1.0 (metadata and annotation audit)"})
    with build_opener(NoRedirect()).open(req,timeout=40) as resp:
        raw=resp.read(CAP+1)
    if not 0<len(raw)<=CAP or hashlib.md5(raw).hexdigest()!=MD5:raise ValueError("Archive identity changed")
    return raw

def polygons(raw):
    counts=collections.Counter()
    for line in raw.decode("utf-8").splitlines():
        if not line.strip():continue
        fields=line.split()
        if len(fields)<7 or len(fields)%2!=1:raise ValueError("Not a polygon")
        c=int(fields[0]);xy=[float(v) for v in fields[1:]]
        if not 0<=c<len(CLASSES) or not all(math.isfinite(v) and 0<=v<=1 for v in xy):raise ValueError("Invalid polygon")
        if len(set(zip(xy[::2],xy[1::2])))<3:raise ValueError("Degenerate polygon")
        counts[CLASSES[c]]+=1
    return counts

def inspect(raw):
    splits={};seen=set();duplicates=0
    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        infos=z.infolist()
        if len(infos)>2500 or sum(f.file_size for f in infos)>EXPANDED_CAP:raise ValueError("Archive budget")
        names=set()
        for f in infos:
            p=PurePosixPath(f.filename)
            if p.is_absolute() or ".." in p.parts or "\\" in f.filename or stat.S_ISLNK(f.external_attr>>16) or f.filename in names:raise ValueError("Unsafe member")
            names.add(f.filename)
        for split in ("train","valid","test"):
            images=sorted(n for n in names if n.startswith(split+"/images/") and PurePosixPath(n).suffix.lower() in (".jpg",".jpeg",".png"))
            labels={n for n in names if n.startswith(split+"/labels/") and n.endswith(".txt")}
            counts=collections.Counter();missing=0;empty=0;unique=0
            for n in images:
                path=split+"/labels/"+PurePosixPath(n).stem+".txt"
                if path not in labels:missing+=1;continue
                labels.remove(path)
                f=z.getinfo(n);l=z.getinfo(path)
                if f.file_size>5_000_000 or l.file_size>1_000_000:raise ValueError("Member size cap")
                image=z.read(f);digest=hashlib.sha256(image).hexdigest()
                if digest in seen:duplicates+=1
                else:seen.add(digest);unique+=1
                with Image.open(io.BytesIO(image)) as im:
                    if im.width*im.height>12_000_000:raise ValueError("Pixel budget")
                    im.verify()
                c=polygons(z.read(l));counts.update(c)
                if not c:empty+=1
            splits[split]=dict(images=len(images),unique_paired_images=unique,missing_labels=missing,orphan_labels=len(labels),empty_labels=empty,polygon_instances=dict(counts))
        return dict(splits=splits,exact_duplicate_images=duplicates,images=sum(x["images"] for x in splits.values()),
                    archive_sha256=hashlib.sha256(raw).hexdigest(),archive_bytes=len(raw),
                    source_url=URL,source_md5=MD5,training_eligible=False,commercial_training_authorized=False,
                    production_approved=False,scope="Archive structure and polygon validation only. Underwater images, unknown project grouping, no verified field generalization or training permission. No images written to disk.")

def self_test():
    assert polygons(b"0 0 0 1 0 0 1\n2 0 0 1 0 1 1")=={"tpipe":1,"coupler":1}
    for x in (b"0 0 0 1 1",b"4 0 0 1 0 0 1",b"0 nan 0 1 0 0 1"):
        try:polygons(x)
        except ValueError:pass
        else:raise AssertionError("Invalid polygon accepted")
    print("PIPE_ANNOTATION_PROBE_SELF_TEST_OK")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("--output",type=Path);p.add_argument("--self-test",action="store_true");a=p.parse_args()
    if a.self_test:self_test()
    else:
        if not a.output:p.error("output required")
        d=inspect(download())
        a.output.write_text(json.dumps(d,indent=2))
        print("PIPE_ANNOTATION_PROBE",json.dumps(d),flush=True)
        if not d["images"]:raise RuntimeError("No images found")
