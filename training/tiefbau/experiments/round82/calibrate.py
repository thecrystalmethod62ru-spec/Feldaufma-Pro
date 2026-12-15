"""Calibrate frozen round81 candidate on synthetic validation only; real masks
are repeated diagnostic, not independent test. Never overwrite prior or fit weights."""
import argparse, hashlib, importlib.util, json, sys
from pathlib import Path
import numpy as np
from PIL import Image
from scipy.special import expit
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
    def predict(im):
        rgb=np.asarray(im.convert("RGB").resize((320,320)),dtype=np.float32)/255
        z=extractor(rgb[None],training=False).numpy()[0]
        z=z[(np.arange(320)*z.shape[0]//320)[:,None],np.arange(320)*z.shape[1]//320]
        x=r73.context(rgb,z).reshape(-1,24)
        return {k:expit(((x-h["mean"])/h["scale"])@h["coef"].T+h["intercept"]).reshape(320,320)
                for k,h in heads.items()}
    splits={"val":[],"test":[]}
    sites=set()
    for manifest in sorted(a.dataset.rglob("manifest.json")):
        for r in json.loads(manifest.read_text())["samples"]:
            if r["split"] not in splits: continue
            assert r["site_group"] not in sites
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
    base=metrics(splits["val"],"prior",.5)
    sweep=[{"threshold":float(t),**metrics(splits["val"],"candidate",float(t))} for t in np.linspace(.5,.95,46)]
    eligible=[r for r in sweep if r["fpr"]<=base["fpr"]]
    selected=max(eligible,key=lambda r:(r["recall"],r["balanced_accuracy"],r["threshold"])) if eligible else None
    t=selected["threshold"] if selected else None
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
    out=dict(round=82,source_run=49491514811,training_performed=False,weights_changed=False,
        production_approved=False,validation_prior=base,validation_sweep=sweep,selected=selected,
        repeated_synthetic_test={"prior":metrics(splits["test"],"prior",.5),"candidate_uncalibrated":metrics(splits["test"],"candidate",.5)},
        real_diagnostic={"images":len(real),"prior":pooled(real,"prior",.5),"candidate_uncalibrated":pooled(real,"candidate",.5)},
        scope="Threshold chosen on synthetic validation; synthetic test reused from round81 and real diagnostic previously inspected. Conditional fitting-vs-pipe pixels only. No independent field evaluation.")
    if t is not None:
        out["repeated_synthetic_test"]["candidate_calibrated"]=metrics(splits["test"],"candidate",t)
        out["real_diagnostic"]["candidate_calibrated"]=pooled(real,"candidate",t)
    a.output.mkdir(parents=True,exist_ok=False)
    (a.output/"report.json").write_text(json.dumps(out,indent=2)+"\n")
    print(json.dumps({k:v for k,v in out.items() if k!="validation_sweep"},indent=2))
if __name__=="__main__":
    main()
