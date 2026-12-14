"""Research-only branch fitting head. Predicts visible tee/saddle appearance,
not network connectivity or service role. Unlabeled utility surfaces are ignored.
Fixed split and 0.5 threshold; original validation has no branch positives.
"""
import argparse, hashlib, json
from pathlib import Path
from collections import Counter
import cv2
import numpy as np
from PIL import Image
from scipy.special import expit
from sklearn.linear_model import LogisticRegression
from sklearn.preprocessing import StandardScaler
from sklearn.metrics import roc_auc_score
import tensorflow as tf

TARGET=(4,7)
SIZE=320
def digest(p):
    with p.open("rb") as f: return hashlib.file_digest(f,"sha256").hexdigest()
def read(p, rgb=False):
    with Image.open(p) as im: return np.asarray(im.convert("RGB") if rgb else im)
def context(rgb,z):
    gray=cv2.cvtColor(rgb,cv2.COLOR_RGB2GRAY)
    dx=cv2.Sobel(gray,cv2.CV_32F,1,0,ksize=3)/8
    dy=cv2.Sobel(gray,cv2.CV_32F,0,1,ksize=3)/8
    extras=[]
    for k in (9,25):
        def avg(a): return cv2.boxFilter(a,-1,(k,k),normalize=True,borderType=cv2.BORDER_REFLECT_101)
        xx,yy,xy=np.maximum(avg(dx*dx),0),np.maximum(avg(dy*dy),0),avg(dx*dy)
        energy=np.maximum(xx+yy,0)
        extras.extend([np.sqrt(energy),np.clip(np.sqrt(np.maximum((xx-yy)**2+4*xy**2,0))/(energy+1e-6),0,1),
                       np.sqrt(np.maximum(avg(gray*gray)-avg(gray)**2,0)),
                       np.mean(np.abs(z-avg(z)),axis=-1)])
    result=np.concatenate([z,np.stack(extras,-1)],axis=-1)
    if not np.isfinite(result).all():
        raise ValueError('Non-finite branch context features')
    return result
def metrics(y,p):
    y=y.astype(bool); pred=p>=.5
    pos=int(y.sum()); neg=int((~y).sum())
    tp=int((pred&y).sum()); fp=int((pred&~y).sum())
    rec=tp/pos if pos else None; fpr=fp/neg if neg else None
    return dict(positive=pos,negative=neg,tp=tp,fp=fp,recall=rec,false_positive_rate=fpr,
                balanced_accuracy=(rec+1-fpr)/2 if pos and neg else None,
                auc=float(roc_auc_score(y,p)) if pos and neg else None)
def main():
    p=argparse.ArgumentParser()
    p.add_argument("root",type=Path);p.add_argument("reference",type=Path);p.add_argument("output",type=Path)
    a=p.parse_args()
    a.output.mkdir(parents=True,exist_ok=False)
    chunks=[json.loads((a.root/f"manifest-{i}.json").read_text()) for i in range(10)]
    header={k:v for k,v in chunks[0].items() if k!="samples"}
    assert all({k:v for k,v in c.items() if k!="samples"}==header for c in chunks)
    assert header["fitting_family_ids"]["T_Stueck"]==4 and header["fitting_family_ids"]["Anbohrbruecke"]==7
    rows=sorted((r for c in chunks for r in c["samples"]),key=lambda r:r["image"])
    assert Counter(r["split"] for r in rows)=={"train":800,"val":100,"test":100}
    assert len({r["image"] for r in rows})==1000
    ref=json.loads(a.reference.read_text())
    expected={r["image"]:r for r in ref["data"]}
    assert len(expected)==1000
    sites={}
    coverage={s:Counter() for s in ("train","val","test")}
    base=Path(__file__).resolve().parent.parent/"round58"/"experimental_synthetic_head_round8.keras"
    assert digest(base)=="0d261b2d34906743f363aeab54226a6b8231b7afcdfdb5aff2a4376674f43253"
    model=tf.keras.models.load_model(base,compile=False)
    extractor=tf.keras.Model(model.input,model.get_layer("re_lu_7").output)
    rng=np.random.default_rng(73)
    train=[];labels=[];weights=[]
    # Only annotated fitting pixels for training; unknown utility pixels and
    # non-fitting background are not assigned a fitting family.
    def get(row):
        f=read(a.root/row["fitting_family_mask"])
        ins=read(a.root/row["fitting_instance_mask"])
        sem=read(a.root/row["mask"])
        assert f.shape==ins.shape==sem.shape==(SIZE,SIZE)
        assert np.all(np.isin(f,[1,2,3,4,5,6,7,8,255]))
        inv={int(k):v for k,v in row["fitting_instances"].items()}
        assert set(np.unique(ins[ins!=255])).issubset(inv)
        assert np.array_equal(f!=255,ins!=255)
        assert np.all(np.isin(sem[f!=255],[12,13,14,15,16,17]))
        for k,v in inv.items():
            m=ins==k
            assert int(m.sum())==v["visible_pixels"] and np.all(f[m]==v["family_id"])
        return f,ins,sem,inv
    def features(row):
        rgb=read(a.root/row["image"],True).astype(np.float32)/255
        assert rgb.shape==(SIZE,SIZE,3)
        z=extractor(rgb[None],training=False).numpy()[0]
        z=z[(np.arange(SIZE)*z.shape[0]//SIZE)[:,None],np.arange(SIZE)*z.shape[1]//SIZE]
        assert z.shape==(SIZE,SIZE,16)
        return context(rgb,z).reshape(-1,24)
    for row in rows:
        s=row["split"];site=row["site_group"]
        assert sites.setdefault(site,s)==s
        e=expected[row["image"]]
        assert e["split"]==s and e["site_group"]==site and e["mask"]==row["mask"]
        assert digest(a.root/row["image"])==e["image_sha256"]
        assert digest(a.root/row["mask"])==e["mask_sha256"]
        f,ins,sem,inv=get(row)
        for k,v in inv.items():
            if v["visible_pixels"]: coverage[s][str(v["family_id"])]+=1
        if s!="train" or not np.any(f!=255): continue
        x=features(row)
        for k,v in inv.items():
            idx=np.flatnonzero(ins.ravel()==k)
            if not len(idx):continue
            idx=rng.choice(idx,min(128,len(idx)),replace=False)
            train.append(x[idx]);labels.append(np.full(len(idx),int(v["family_id"] in TARGET)))
            weights.append(np.full(len(idx),1/len(idx))) # equal weight per visible instance
    x=np.concatenate(train); y=np.concatenate(labels); w=np.concatenate(weights)
    assert set(y)=={0,1}
    for c in (0,1): w[y==c]*=len(w)/(2*w[y==c].sum())
    heads={}
    for name,n in (("latent",16),("spatial",24)):
        scaler=StandardScaler().fit(x[:,:n],sample_weight=w)
        lr=LogisticRegression(C=.1,solver="liblinear",random_state=73).fit(scaler.transform(x[:,:n]),y,sample_weight=w)
        path=a.output/(name+".npz")
        np.savez(path,mean=scaler.mean_,scale=scaler.scale_,coef=lr.coef_,intercept=lr.intercept_)
        heads[name]=(scaler,lr,n)
    out={"scope":"Conditional branch-vs-other annotated fitting pixels; also sampled definite nonutility background activation (not full-scene detection). Fixed threshold. No real data or deployment.", "production_approved":False,"train_pixels_sampled":len(y),"coverage_visible_instances":coverage,"reference_report_sha256":digest(a.reference),"baseline_sha256":digest(base),"threshold":.5,"heads":{name:digest(a.output/(name+".npz")) for name in heads},"evaluation":{}}
    for s in ("val","test"):
        obs={n:[] for n in heads}; bg={n:[] for n in heads}; per={n:[] for n in heads}
        for row in rows:
            if row["split"]!=s:continue
            f,ins,sem,inv=get(row)
            valid=f.ravel()!=255
            nonutility=np.flatnonzero(np.isin(sem.ravel(),list(range(1,12))+list(range(18,23))) & ~valid)
            if len(nonutility)>512:nonutility=rng.choice(nonutility,512,replace=False)
            if not valid.any() and not len(nonutility):continue
            z=features(row)
            t=np.isin(f.ravel()[valid],TARGET)
            for name,(sc,lr,n) in heads.items():
                probability=expit(lr.decision_function(sc.transform(z[:,:n])))
                obs[name].append((t,probability[valid]))
                bg[name].append(probability[nonutility])
                for k,v in inv.items():
                    m=ins.ravel()==k
                    if m.any():
                        per[name].append({"image":row["image"],"site":row["site_group"],"family":v["family_id"],"pixels":int(m.sum()),"activation":float((probability[m]>=.5).mean())})
        out["evaluation"][s]={}
        for name in heads:
            yy,pp=zip(*obs[name]);b=np.concatenate(bg[name])
            out["evaluation"][s][name]={"conditional":metrics(np.concatenate(yy),np.concatenate(pp)),"nonutility_background_samples":int(b.size),"nonutility_activation":float((b>=.5).mean()) if len(b) else None,"per_visible_instance":per[name]}
    (a.output/"report.json").write_text(json.dumps(out,indent=2)+"\n")
    print(json.dumps({"coverage":coverage,"metrics":{s:{n:{k:v for k,v in z.items() if k!="per_visible_instance"} for n,z in d.items()} for s,d in out["evaluation"].items()}},indent=2))
if __name__=="__main__": main()
