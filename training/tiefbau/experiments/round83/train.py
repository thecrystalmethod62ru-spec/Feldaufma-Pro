"""Round83 cost-sensitive warm-start; synthetic validation only, repeated real diagnostic."""
import argparse, hashlib, importlib.util, json, sys
from pathlib import Path
import numpy as np
from PIL import Image
from scipy.special import expit
from scipy.optimize import minimize
import tensorflow as tf

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parents[1]))
from fitting_transfer_probe import real_rows, checked_mask
spec = importlib.util.spec_from_file_location("r73", HERE.parent / "round73" / "branch_probe.py")
r73 = importlib.util.module_from_spec(spec)
spec.loader.exec_module(r73)

def sha(p):
    return hashlib.sha256(p.read_bytes()).hexdigest()

def main():
    parser = argparse.ArgumentParser()
    for arg in ("dataset","archive","mask_zip","photo_zip","output"):
        parser.add_argument(arg, type=Path)
    a = parser.parse_args()
    prior = a.archive / "heads/spatial93_16.npz"
    candidate = a.archive / "round81/candidate_0.01.npz"
    backbone = a.archive / "rebuilt.keras"
    assert sha(prior) == "d04457c98276ca919f67a37d646a075d02598f5fb2f6b467bacac3c576956f88"
    assert sha(candidate) == "d285b73089e5628f9848f577ed6d9892a098b8faaea482aa82518f3ad226e132"
    assert sha(backbone) == "a46d9c186f83b2ce2ee5faa73b4d49fb758cf77e8101c89183dcca1943c2dd69"
    heads = {}
    for key, path in (("prior",prior),("candidate",candidate)):
        with np.load(path,allow_pickle=False) as f:
            heads[key] = {k:f[k] for k in ("mean","scale","coef","intercept")}
    model=tf.keras.models.load_model(backbone,compile=False)
    extractor=tf.keras.Model(model.input,model.get_layer("re_lu_7").output)
    def features(im):
        rgb=np.asarray(im.convert("RGB").resize((320,320)),dtype=np.float32)/255
        z=extractor(rgb[None],training=False).numpy()[0]
        z=z[(np.arange(320)*z.shape[0]//320)[:,None],np.arange(320)*z.shape[1]//320]
        x=r73.context(rgb,z).reshape(-1,24)
        return x
    def predict(im):
        x=features(im)
        return {k:expit(((x-h["mean"])/h["scale"])@h["coef"].T+h["intercept"]).reshape(320,320) for k,h in heads.items()}
    rng=np.random.default_rng(83)
    train=[]
    train_sites=set()
    for manifest in sorted(a.dataset.rglob("manifest.json")):
        for r in json.loads(manifest.read_text())["samples"]:
            if r["split"]!="train": continue
            assert r["site_group"] not in train_sites
            train_sites.add(r["site_group"])
            root=manifest.parent
            for key in ("image","mask","fitting_family_mask"):
                assert sha(root/r[key])==r["sha256"][key]
            assert r["commercial_training_authorized"] is True
            fam=r73.read(root/r["fitting_family_mask"])
            sem=r73.read(root/r["mask"])
            pos=np.flatnonzero(fam.ravel()!=255)
            neg=np.flatnonzero(np.isin(sem.ravel(),[14,15]) & (fam.ravel()==255))
            assert len(pos) and len(neg)
            pos=rng.choice(pos,min(2048,len(pos)),replace=False)
            neg=rng.choice(neg,min(2048,len(neg)),replace=False)
            with Image.open(root/r["image"]) as im:
                x=features(im)[np.r_[pos,neg]]
            h=heads["candidate"]
            x=np.c_[(x-h["mean"])/h["scale"],np.ones(len(x))]
            y=np.r_[np.ones(len(pos)),np.zeros(len(neg))]
            w=np.r_[np.full(len(pos),.5/len(pos)),np.full(len(neg),.5/len(neg))]
            train.append((x,y,w))
    assert len(train)==12
    x,y,w=(np.concatenate(v) for v in zip(*train))
    h=heads["candidate"]
    anchor=np.r_[h["coef"].ravel(),h["intercept"]].astype(np.float64)
    for cost in (1.5,2.,3.):
        weights=w*np.where(y==0,cost,1.)
        weights/=weights.sum()
        for reg in (.01,.1,1.):
            def objective(v):
                logits=x@v
                d=v-anchor
                return (np.sum(weights*(np.logaddexp(0,logits)-y*logits))+reg*np.dot(d,d)/2,
                        x.T@(weights*(expit(logits)-y))+reg*d)
            fit=minimize(objective,anchor.copy(),jac=True,method="L-BFGS-B",options={"maxiter":300})
            if fit.success and np.isfinite(fit.x).all():
                heads[f"cost{cost}_reg{reg}"]={**h,"coef":fit.x[:-1][None],"intercept":fit.x[-1:]}
    assert len(heads)>2
    splits={"val":[],"test":[]}
    sites=set()
    for manifest in sorted(a.dataset.rglob("manifest.json")):
        for r in json.loads(manifest.read_text())["samples"]:
            if r["split"] not in splits: continue
            assert r["site_group"] not in sites and r["site_group"] not in train_sites
            sites.add(r["site_group"])
            root=manifest.parent
            for key in ("image","mask","fitting_family_mask"):
                assert sha(root/r[key])==r["sha256"][key]
            fam=r73.read(root/r["fitting_family_mask"])
            sem=r73.read(root/r["mask"])
            pos=fam!=255
            neg=np.isin(sem,[14,15]) & ~pos
            assert pos.any() and neg.any()
            with Image.open(root/r["image"]) as im:
                pred=predict(im)
            splits[r["split"]].append({k:(p[pos],p[neg]) for k,p in pred.items()})
    assert len(splits["val"])==len(splits["test"])==12
    def metrics(rows,key,t):
        vals=[]
        for r in rows:
            p,n=r[key]
            if len(p) and len(n):
                vals.append(((p>=t).mean(),(n>=t).mean()))
        assert vals
        rec,fpr=np.mean(vals,axis=0)
        return {"recall":float(rec),"fpr":float(fpr),"balanced_accuracy":float((rec+1-fpr)/2),"scenes_with_both_classes":len(vals)}
    base=metrics(splits["val"],"candidate",.54)
    sweep=[{"head":k,"threshold":float(t),**metrics(splits["val"],k,float(t))}
           for k in heads if k not in ("prior","candidate") for t in np.linspace(.35,.85,51)]
    eligible=[r for r in sweep if r["fpr"]<=base["fpr"] and r["recall"]>base["recall"]]
    selected=max(eligible,key=lambda r:(r["recall"],r["balanced_accuracy"])) if eligible else None
    t=selected["threshold"] if selected else None
    chosen=selected["head"] if selected else None
    real=[]
    for _,im,mask in real_rows(a.mask_zip,a.photo_zip):
        y=checked_mask(im,mask)
        pos=y==16
        neg=y==15
        pred=predict(im)
        real.append({k:(v[pos],v[neg]) for k,p in pred.items()
                     for v in [np.asarray(Image.fromarray(p.astype(np.float32)).resize(im.size,Image.Resampling.BILINEAR))]})
    def pooled(rows,key,t):
        p=np.concatenate([r[key][0] for r in rows]);n=np.concatenate([r[key][1] for r in rows])
        assert len(p) and len(n)
        rec=float((p>=t).mean());fpr=float((n>=t).mean())
        return dict(recall=rec,fpr=fpr,balanced_accuracy=(rec+1-fpr)/2,positive_pixels=len(p),negative_pixels=len(n))
    out=dict(round=83,source_run=49491514811,training_performed=True,training_images=len(train),
        real_training_images=0,training_pixels=len(y),candidate_heads=len(heads)-2,
        production_approved=False,validation_round82=base,validation_sweep=sweep,selected=selected,
        repeated_synthetic_test={"prior":metrics(splits["test"],"prior",.5),"round82":metrics(splits["test"],"candidate",.54)},
        real_diagnostic={"images":len(real),"prior":pooled(real,"prior",.5),"round82":pooled(real,"candidate",.54)},
        scope="Cost-sensitive head fitting on the same twelve synthetic training scenes; selection only on reused synthetic validation. Repeated real diagnostic is not independent. No production promotion.")
    a.output.mkdir(parents=True,exist_ok=False)
    if chosen is not None:
        out["repeated_synthetic_test"]["round83"]=metrics(splits["test"],chosen,t)
        out["real_diagnostic"]["round83"]=pooled(real,chosen,t)
        path=a.output/"candidate.npz"
        np.savez(path,**heads[chosen])
        out["candidate_sha256"]=sha(path)
    out["decision"]="research_only_preserve_round82" if chosen else "no_validation_improvement_preserve_round82"
    (a.output/"report.json").write_text(json.dumps(out,indent=2)+"\n")
    print(json.dumps({k:v for k,v in out.items() if k!="validation_sweep"},indent=2))
if __name__=="__main__":
    main()
