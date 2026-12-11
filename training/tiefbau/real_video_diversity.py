"""Bounded streaming diversity pilot, no stored videos, frames or training.
Metadata license candidates still require rights, privacy and content review."""
import argparse,hashlib,json,subprocess,threading,time
from pathlib import Path
from urllib.request import Request,build_opener,HTTPRedirectHandler
import numpy as np
from PIL import Image
from real_media_scale import fetch
from real_world_discovery import API,UA,LICENSES,license_url,host_is
from real_collection_discovery import item,EXCLUDE

MAX_CLIPS=3
MAX_CLIP_BYTES=30_000_000
MAX_TOTAL_BYTES=75_000_000
MAX_FRAMES=150
W,H=320,180
FRAME_BYTES=W*H*3

class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self,*args,**kwargs):return None

def select(data):
    if data["status"]!="collection_metadata_review_only" or data["summary"]["training_eligible_count"]!=0:raise ValueError("Unexpected inventory")
    candidates=[]
    for r in data["candidates"]:
        if r["training_eligible"] is not False or r["commercial_training_authorized"] is not False:raise ValueError("Unexpected approval")
        if not r["mime"].startswith("video/") or r["rights_tier"]!="standard_license_candidate":continue
        if LICENSES.get(license_url(r["license_url"]))!=r["license"] or not r["author"]:continue
        if not 0<r["bytes"]<=MAX_CLIP_BYTES or EXCLUDE.search(r["title"]):continue
        if r["metadata_relevance_score"]<4 or r["topic_hint"] not in ("cable","pipe","fitting","trench"):continue
        candidates.append(r)
    candidates.sort(key=lambda r:(-r["metadata_relevance_score"],r["bytes"],r["source_sha1"]))
    chosen=[];total=0
    for unique in (True,False):
        for r in candidates:
            if len(chosen)>=MAX_CLIPS:break
            if r in chosen or total+r["bytes"]>MAX_TOTAL_BYTES:continue
            if unique and any(c["topic_hint"]==r["topic_hint"] for c in chosen):continue
            chosen.append(r);total+=r["bytes"]
    return chosen

def recheck(row,provider=fetch):
    data=provider(API,dict(action="query",format="json",formatversion=2,pageids=row["page_id"],
      prop="imageinfo",iiprop="url|size|sha1|mime|timestamp|extmetadata",
      iiextmetadatafilter="LicenseUrl|LicenseShortName|Artist|Credit|Restrictions|ImageDescription",maxlag=5))
    pages=data.get("query",{}).get("pages",[])
    if len(pages)!=1 or pages[0].get("ns")!=6:raise ValueError("File no longer available")
    fresh=item(pages[0],"verified source",row["query"])
    if not fresh or fresh["rights_tier"]!="standard_license_candidate":raise ValueError("Source rights metadata changed")
    for k in ("page_id","source_sha1","original_url","mime","bytes","author","license"):
        if fresh[k]!=row[k]:raise ValueError("Source metadata changed: "+k)
    if license_url(fresh["license_url"])!=license_url(row["license_url"]):raise ValueError("License URL changed")
    return fresh

def signature(frame):
    image=Image.fromarray(frame)
    tiny=np.asarray(image.resize((32,18),Image.Resampling.BILINEAR),np.float32)/255
    gray=np.asarray(image.convert("L").resize((9,8),Image.Resampling.BILINEAR))
    h=int("".join(str(int(v)) for v in (gray[:,1:]>gray[:,:-1]).ravel()),2)
    return tiny,h

def diverse(frame,previous):
    tiny,h=signature(frame)
    # Both low-frequency appearance and edge ordering must be similar.
    # This is a conservative near-duplicate hint, not semantic diversity.
    for a,b in previous:
        if (h^b).bit_count()<=6 and float(np.abs(tiny-a).mean())<=.035:return False
    previous.append((tiny,h));return True

def read_exact(stream,n):
    chunks=[];size=0
    while size<n:
        part=stream.read(n-size)
        if not part:break
        chunks.append(part);size+=len(part)
    return b"".join(chunks)

def stream(row):
    if not host_is(row["original_url"],"upload.wikimedia.org"):raise ValueError("Unexpected source host")
    proc=subprocess.Popen(["ffmpeg","-v","error","-nostdin","-threads","2","-protocol_whitelist","pipe",
        "-i","pipe:0","-an","-sn","-vf","fps=1/2,scale=320:180:force_original_aspect_ratio=decrease,pad=320:180:(ow-iw)/2:(oh-ih)/2",
        "-frames:v",str(MAX_FRAMES),"-f","rawvideo","-pix_fmt","rgb24","pipe:1"],
        stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL)
    stats={};errors=[]
    def feed():
        sha1=hashlib.sha1();sha256=hashlib.sha256();size=0;connected=True
        try:
            request=Request(row["original_url"],headers={"User-Agent":UA,"Accept":row["mime"]})
            with build_opener(NoRedirect()).open(request,timeout=20) as response:
                if response.headers.get_content_type()!=row["mime"]:raise ValueError("Unexpected media type")
                while True:
                    chunk=response.read(65536)
                    if not chunk:break
                    size+=len(chunk)
                    if size>row["bytes"] or size>MAX_CLIP_BYTES:raise ValueError("Byte budget exceeded")
                    sha1.update(chunk);sha256.update(chunk)
                    if connected:
                        try:proc.stdin.write(chunk)
                        except BrokenPipeError:connected=False
            h=row["source_sha1"].lower()
            if size!=row["bytes"] or (h!=sha1.hexdigest() and int(h,36)!=int(sha1.hexdigest(),16)):raise ValueError("Source integrity mismatch")
            stats.update(bytes_received=size,source_sha256=sha256.hexdigest())
        except Exception as exc:errors.append(str(exc)[:240])
        finally:
            try:proc.stdin.close()
            except (BrokenPipeError,OSError):pass
    thread=threading.Thread(target=feed,daemon=True);thread.start()
    timer=threading.Timer(100,proc.kill);timer.start()
    frames=[];previous=[];count=0
    try:
        for i in range(MAX_FRAMES):
            raw=read_exact(proc.stdout,FRAME_BYTES)
            if not raw:break
            if len(raw)!=FRAME_BYTES:raise ValueError("Incomplete frame")
            count+=1
            if diverse(np.frombuffer(raw,np.uint8).reshape(H,W,3),previous):
                frames.append(dict(sample_index=i,nominal_seconds=2*i,preview_rgb_sha256=hashlib.sha256(raw).hexdigest(),
                                   training_eligible=False,commercial_training_authorized=False))
        if proc.wait(timeout=20)!=0:raise ValueError("Decode failed or timed out")
        thread.join(timeout=25)
        if thread.is_alive() or errors or not stats or count==0:raise ValueError("Stream verification failed: "+str(errors))
    finally:
        timer.cancel()
        if proc.poll() is None:proc.kill()
        proc.wait()
        proc.stdout.close()
    return dict(**stats,sampled_frames=count,diverse_frame_candidates=len(frames),frames=frames,
                whole_video_saved=False,frames_saved=False,training_eligible=False,commercial_training_authorized=False)

def run(source,out):
    d=json.loads(source.read_text());chosen=select(d)
    results=[];errors=[]
    for r in chosen:
        try:
            fresh=recheck(r)
            result=stream(fresh)
            results.append(dict(source=fresh,**result))
            print("REAL_VIDEO_DIVERSITY_CLIP",json.dumps(dict(page_id=r["page_id"],topic=r["topic_hint"],
                  sampled=result["sampled_frames"],diverse=result["diverse_frame_candidates"])),flush=True)
        except (OSError,ValueError,RuntimeError,subprocess.SubprocessError) as exc:
            errors.append(dict(page_id=r["page_id"],error=str(exc)[:300]))
        time.sleep(2)
    summary=dict(selected=len(chosen),verified_clips=len(results),sampled_frames=sum(r["sampled_frames"] for r in results),
                 diverse_frame_candidates=sum(r["diverse_frame_candidates"] for r in results),
                 errors=len(errors),training_eligible_count=0,source_bytes=sum(r["bytes_received"] for r in results))
    out.write_text(json.dumps(dict(status="video_diversity_diagnostic_only",summary=summary,results=results,errors=errors,
       production_approved=False,commercial_training_authorized=False,scope="Within-video visual diversity hints; no content, rights, privacy or label approval; no frame files retained."),indent=2,ensure_ascii=False))
    print("REAL_VIDEO_DIVERSITY_SUMMARY",json.dumps(summary),flush=True)

def self_test():
    previous=[]
    a=np.zeros((H,W,3),np.uint8)
    b=a.copy();b[:,:W//2]=255
    assert diverse(a,previous) and not diverse(a.copy(),previous)
    assert diverse(b,previous) and not diverse(b.copy(),previous)
    import io
    assert read_exact(io.BytesIO(b"abc"),5)==b"abc"
    print("REAL_VIDEO_DIVERSITY_SELF_TEST_OK")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("--source",type=Path);p.add_argument("--output",type=Path);p.add_argument("--self-test",action="store_true");a=p.parse_args()
    if a.self_test:self_test()
    else:
        if not a.source or not a.output:p.error("source and output required")
        run(a.source,a.output)
