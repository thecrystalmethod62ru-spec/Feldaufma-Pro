"""Diagnostic-only positive test, no training or threshold selection.
Original filenames and masks are deliberately not admitted into the training set.
"""
import base64, hashlib, io, json, urllib.request, zlib
from pathlib import Path
import cv2
import numpy as np
from PIL import Image, ImageDraw
from scipy.special import expit
import tensorflow as tf

HERE = Path(__file__).resolve().parent
OUT = Path("round71-results")
OUT.mkdir(exist_ok=True)
sha = lambda b: hashlib.sha256(b).hexdigest()
sources = [
    dict(name="dc_wasa", title="DC WASA lead water main.jpg", author="IntangibleArts", license="CC BY 2.0", license_url="https://creativecommons.org/licenses/by/2.0/", role="confirmed residential water service", dimensions=[1000,1500], polygon_preview=[[313,625],[337,625],[335,710],[324,807],[314,879],[309,938],[279,938],[288,880],[299,802],[308,715]], preview_size=[667,1000]),
    dict(name="water_service", title="Water service.jpg", author="Rdt001", license="CC0 1.0", license_url="https://creativecommons.org/publicdomain/zero/1.0/", role="pending visual and role review", dimensions=[1536,2048]),
    dict(name="mehrsparten", title="Mehrsparten hausanschluss.JPG", author="Cschirp", license="CC BY-SA 3.0", license_url="https://creativecommons.org/licenses/by-sa/3.0/", role="indoor building entry, outside trench domain; review only", dimensions=[2223,1380]),
    dict(name="abzweig", title="Abzweigschrumpfmuffe.jpg", author="Uwe Schwöbel (Uweschwoebel)", license="CC BY-SA 3.0", license_url="https://creativecommons.org/licenses/by-sa/3.0/", role="documented house cable branch; pending visual review", dimensions=[768,576]),
]
def get_source(s):
    from urllib.parse import quote
    filename=s["title"].replace(" ","_")
    h=hashlib.md5(filename.encode()).hexdigest()
    s["source_url"]="https://commons.wikimedia.org/wiki/File:"+quote(filename)
    s["original_url"]="https://upload.wikimedia.org/wikipedia/commons/"+h[0]+"/"+h[:2]+"/"+quote(filename)
    req=urllib.request.Request(s["original_url"],headers={"User-Agent":"FeldaufmassPro research diagnostic/1.0 (https://github.com/thecrystalmethod62ru-spec/Feldaufma-Pro)"})
    with urllib.request.urlopen(req,timeout=35) as res:
        data=res.read(12*1024*1024+1)
    if len(data)>12*1024*1024: raise ValueError("Image too large")
    im=Image.open(io.BytesIO(data)).convert("RGB")
    if list(im.size)!=s["dimensions"]: raise ValueError("Unexpected original dimensions")
    s["sha256"]=sha(data)
    # Store only source originals; no modifications of share-alike images.
    (OUT/(s["name"]+".jpg")).write_bytes(data)
    return im

def get_head(round_name, filename):
    d=json.loads((HERE.parent/round_name/"weights_and_results.json").read_text())
    raw=zlib.decompress(base64.b64decode(d["payload"],validate=True))
    if sha(raw)!=d["sha256"]: raise ValueError("Bundle digest mismatch")
    offset=0
    for row in d["files"]:
        b=raw[offset:offset+row["size"]];offset+=row["size"]
        if sha(b)!=row["sha256"]: raise ValueError("Head digest mismatch")
        if row["name"]==filename:
            with np.load(io.BytesIO(b),allow_pickle=False) as h:
                return {k:h[k] for k in h.files}
    raise ValueError(filename)

def feature(extractor, im):
    a=np.asarray(im.resize((320,320)),np.float32)/255
    x=extractor(a[None],training=False).numpy()[0]
    z=x[(np.arange(320)*x.shape[0]//320)[:,None],np.arange(320)*x.shape[1]//320]
    gray=cv2.cvtColor(a,cv2.COLOR_RGB2GRAY)
    dx=cv2.Sobel(gray,cv2.CV_32F,1,0,ksize=3)/8
    dy=cv2.Sobel(gray,cv2.CV_32F,0,1,ksize=3)/8
    extra=[]
    for k in (9,25):
        avg=lambda q:cv2.boxFilter(q,-1,(k,k),normalize=True,borderType=cv2.BORDER_REFLECT_101)
        xx,yy,xy=avg(dx*dx),avg(dy*dy),avg(dx*dy)
        extra.extend([np.sqrt(xx+yy),np.sqrt((xx-yy)**2+4*xy**2)/(xx+yy+1e-6),np.sqrt(np.maximum(avg(gray*gray)-avg(gray)**2,0)),np.mean(np.abs(z-avg(z)),axis=-1)])
    return np.concatenate([z,np.stack(extra,-1)],axis=-1).reshape(-1,24)

def main():
    report={"scope":"Positive-only role diagnostic on one previously unseen source candidate; not general field accuracy. No training, no tuning, no deployment. Round8 feature extractor used because restored round9 only changed output layer. TensorFlow backend may introduce small numerical differences relative to local Torch.", "threshold":0.5,"sources":sources,"production_approved":False}
    images={}
    for s in sources:
        try:
            images[s["name"]]=get_source(s)
            s["download_status"]="verified_dimensions"
        except Exception as e:
            s["download_status"]="failed";s["error"]=str(e)
    (OUT/"report.json").write_text(json.dumps(report,indent=2))
    if "dc_wasa" not in images: raise RuntimeError("Confirmed positive unavailable")
    base=HERE.parent/"round58"/"experimental_synthetic_head_round8.keras"
    if sha(base.read_bytes())!="0d261b2d34906743f363aeab54226a6b8231b7afcdfdb5aff2a4376674f43253": raise ValueError("Wrong baseline")
    model=tf.keras.models.load_model(base,compile=False)
    extractor=tf.keras.Model(model.input,model.get_layer("re_lu_7").output)
    heads={"baseline":get_head("round66","baseline_17.npz"),"visual93":get_head("round68","candidate_17.npz"),"spatial93":get_head("round69","spatial93_17.npz")}
    im=images["dc_wasa"]
    s=sources[0]
    mask=Image.new("L",im.size,0)
    ImageDraw.Draw(mask).polygon([(round(x*im.width/667),round(y*im.height/1000)) for x,y in s["polygon_preview"]],fill=255)
    mask.save(OUT/"dc_wasa_draft_positive_mask.png")
    valid=np.asarray(mask)>0
    x=feature(extractor,im)
    report["positive_pixels"]=int(valid.sum());report["diagnostic"]={}
    for n,h in heads.items():
        d=len(h["mean"])
        p=expit((x[:,:d]-h["mean"])/h["scale"]@h["coef"].T+h["intercept"]).reshape(320,320)
        p=np.asarray(Image.fromarray(p.astype("float32")).resize(im.size,Image.Resampling.BILINEAR))[valid]
        report["diagnostic"][n]={"positive_activation_fraction":float((p>=.5).mean()),"mean_probability":float(p.mean())}
    (OUT/"report.json").write_text(json.dumps(report,indent=2)+"\n")
    print(json.dumps(report["diagnostic"],indent=2))
if __name__=="__main__": main()
