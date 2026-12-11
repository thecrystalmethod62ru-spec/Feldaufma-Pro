"""Audit an external polygon-annotated pipe archive, no model fitting.
Underwater domain, CC BY metadata, original lineage and field relevance pending."""
import argparse,collections,hashlib,io,json,math,re,stat,zipfile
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

def visual_hash(im):
    pixels=list(im.convert("L").resize((9,8), Image.Resampling.LANCZOS).getdata())
    return sum((pixels[y*9+x]>pixels[y*9+x+1])<<(y*8+x) for y in range(8) for x in range(8))

def cross_split_candidates(items, threshold=5):
    counts=collections.Counter(); examples=[]
    for i,(split,name,h) in enumerate(items):
        for other_split,other_name,other_h in items[:i]:
            if split==other_split:continue
            distance=(h^other_h).bit_count()
            if distance<=threshold:
                counts["/".join(sorted((split,other_split)))]+=1
                if len(examples)<30:examples.append(dict(first=other_name,second=name,hamming=distance))
    return dict(threshold=threshold,pair_counts=dict(counts),examples=examples,
                review_required=bool(counts),method="64-bit grayscale dHash; heuristic only, not project-level independence")

def temporal_split_review(items, gap_seconds=60):
    # Filename timestamps are inferred capture times, not verified recording IDs.
    # Group globally across camera/name prefixes to avoid separating simultaneous views.
    stamps=[];unknown=[]
    for split,name,_ in items:
        m=re.search(r"_(\d{19})(?:_|\.)", PurePosixPath(name).name)
        if not m:
            unknown.append(name);continue
        stamps.append((int(m.group(1)),split,name))
    stamps.sort()
    groups=[]
    for stamp,split,name in stamps:
        if not groups or stamp-groups[-1][-1][0]>gap_seconds*1_000_000_000:
            groups.append([])
        groups[-1].append((stamp,split,name))
    summaries=[]
    for group in groups:
        counts=collections.Counter(s for _,s,_ in group)
        summaries.append(dict(first_timestamp_ns=group[0][0],last_timestamp_ns=group[-1][0],
                              images=len(group),split_counts=dict(counts),cross_split=len(counts)>1))
    return dict(gap_seconds=gap_seconds,groups=summaries,parsed_images=len(stamps),
                unknown_timestamp_images=len(unknown),unknown_examples=unknown[:10],
                cross_split_groups=sum(g["cross_split"] for g in summaries),
                review_required=bool(unknown or any(g["cross_split"] for g in summaries)),
                method="Inferred timestamp clusters only; require verified recording and project IDs before approval.")

def inspect(raw):
    splits={};seen=set();duplicates=0;visual_items=[]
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
                with Image.open(io.BytesIO(image)) as im:
                    visual_items.append((split,n,visual_hash(im)))
                c=polygons(z.read(l));counts.update(c)
                if not c:empty+=1
            splits[split]=dict(images=len(images),unique_paired_images=unique,missing_labels=missing,orphan_labels=len(labels),empty_labels=empty,polygon_instances=dict(counts))
        return dict(splits=splits,exact_duplicate_images=duplicates,visual_cross_split_review=cross_split_candidates(visual_items),temporal_cross_split_review=temporal_split_review(visual_items),images=sum(x["images"] for x in splits.values()),
                    archive_sha256=hashlib.sha256(raw).hexdigest(),archive_bytes=len(raw),
                    source_url=URL,source_md5=MD5,training_eligible=False,commercial_training_authorized=False,
                    production_approved=False,scope="Archive structure and polygon validation only. Underwater images, unknown project grouping, no verified field generalization or training permission. No images written to disk.")

def self_test():
    assert polygons(b"0 0 0 1 0 0 1\n2 0 0 1 0 1 1")=={"tpipe":1,"coupler":1}
    for x in (b"0 0 0 1 1",b"4 0 0 1 0 0 1",b"0 nan 0 1 0 0 1"):
        try:polygons(x)
        except ValueError:pass
        else:raise AssertionError("Invalid polygon accepted")
    a=Image.new("L",(90,80),128)
    assert visual_hash(a)==0
    assert cross_split_candidates([("train","a",0),("valid","b",3),("test","c",2**64-1)])["pair_counts"]=={"train/valid":1}
    assert not cross_split_candidates([("train","a",0),("train","b",0)])["review_required"]
    assert not cross_split_candidates([("train","a",0),("test","b",63)])["review_required"]
    t=1750773751026818275
    rows=[("train",f"frame_{t}_jpg.jpg",0),("valid",f"gripper_{t+2_000_000_000}_jpg.jpg",0),
          ("test",f"frame_{t+100_000_000_000}_jpg.jpg",0),("test","unknown.jpg",0)]
    temporal=temporal_split_review(rows)
    assert temporal["parsed_images"]==3 and temporal["unknown_timestamp_images"]==1
    assert len(temporal["groups"])==2 and temporal["cross_split_groups"]==1
    assert temporal["review_required"]
    assert not temporal_split_review([rows[0],rows[2]])["review_required"]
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
