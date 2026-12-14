"""Round76: compare preserved round75 head, expanded training, and hard-negative reweighting.
Independent closeup validation/test are small synthetic diagnostics, not release gates.
"""
import argparse
import importlib.util
import json
from pathlib import Path
from collections import Counter
import numpy as np

spec=importlib.util.spec_from_file_location("r74",Path(__file__).resolve().parents[1]/"round74"/"background_probe.py")
r74=importlib.util.module_from_spec(spec)
spec.loader.exec_module(r74)
r73=r74.r73

def main():
    p=argparse.ArgumentParser()
    for name in ("original","reference","previous_closeups","closeups","previous_head","output"):
        p.add_argument(name,type=Path)
    a=p.parse_args()
    a.output.mkdir(parents=True,exist_ok=False)
    chunks=[json.loads((a.original/f"manifest-{i}.json").read_text()) for i in range(10)]
    old=[r for c in chunks for r in c["samples"]]
    assert Counter(r["split"] for r in old)=={"train":800,"val":100,"test":100}
    assert len({r["image"] for r in old})==1000
    ref={r["image"]:r for r in json.loads(a.reference.read_text())["data"]}
    assert len(ref)==1000
    old_sites={}
    for r in old:
        assert old_sites.setdefault(r["site_group"],r["split"])==r["split"]
    new=[]
    sites=set()
    for path in sorted(a.closeups.rglob("manifest.json")):
        for r in json.loads(path.read_text())["samples"]:
            assert r["site_group"] not in sites and r["site_group"] not in old_sites
            sites.add(r["site_group"])
            for field in ("image","mask","fitting_family_mask","fitting_instance_mask"):
                assert r73.digest(path.parent/r[field])==r["sha256"][field]
            new.append((path.parent,r))
    assert Counter((r["split"],r["target_family"]) for _,r in new)=={(s,f):6 for s in ("train","val","test") for f in (4,7)}
    prior=[]
    for path in sorted(a.previous_closeups.rglob("manifest.json")):
        for r in json.loads(path.read_text())["samples"]:
            assert r["site_group"] not in sites and r["site_group"] not in old_sites
            sites.add(r["site_group"])
            for field in ("image","mask","fitting_family_mask","fitting_instance_mask"):
                assert r73.digest(path.parent/r[field])==r["sha256"][field]
            prior.append((path.parent,r))
    assert Counter((r["split"],r["target_family"]) for _,r in prior)=={(s,f):2 for s in ("train","val","test") for f in (4,7)}
    base=Path(__file__).resolve().parents[1]/"round58"/"experimental_synthetic_head_round8.keras"
    assert r73.digest(base)=="0d261b2d34906743f363aeab54226a6b8231b7afcdfdb5aff2a4376674f43253"
    model=r73.tf.keras.models.load_model(base,compile=False)
    extractor=r73.tf.keras.Model(model.input,model.get_layer("re_lu_7").output)
    size=r73.SIZE
    def data(root,r):
        f,ins,sem=(r73.read(root/r[k]) for k in ("fitting_family_mask","fitting_instance_mask","mask"))
        assert f.shape==ins.shape==sem.shape==(size,size)
        assert np.array_equal(f!=255,ins!=255)
        inv={int(k):v for k,v in r["fitting_instances"].items()}
        assert set(np.unique(ins[ins!=255])).issubset(inv)
        for k,v in inv.items():
            m=ins==k
            assert int(m.sum())==v["visible_pixels"] and np.all(f[m]==v["family_id"])
        rgb=r73.read(root/r["image"],True).astype(np.float32)/255
        z=extractor(rgb[None],training=False).numpy()[0]
        z=z[(np.arange(size)*z.shape[0]//size)[:,None],np.arange(size)*z.shape[1]//size]
        x=r73.context(rgb,z).reshape(-1,24)
        bg=np.flatnonzero(np.isin(sem.ravel(),r74.BG)&(f.ravel()==255))
        return x,f.ravel(),ins.ravel(),inv,bg
    rng=np.random.default_rng(76)
    xx,kk,ww=[],[],[]
    def collect(root,r,boost):
        x,f,ins,inv,bg=data(root,r)
        def add(idx,kind,limit):
            if len(idx):
                idx=rng.choice(idx,min(limit,len(idx)),replace=False)
                xx.append(x[idx]);kk.append(np.full(len(idx),kind));ww.append(np.full(len(idx),boost/len(idx)))
        add(bg,0,256)
        for k,v in inv.items():
            add(np.flatnonzero(ins==k),v["family_id"] if v["family_id"] in (4,7) else 1,128)
    for r in old:
        if r["split"]!="train": continue
        e=ref[r["image"]]
        assert e["split"]==r["split"] and e["site_group"]==r["site_group"] and e["mask"]==r["mask"]
        assert r73.digest(a.original/r["image"])==e["image_sha256"]
        assert r73.digest(a.original/r["mask"])==e["mask_sha256"]
        collect(a.original,r,1)
    for root,r in prior+new:
        if r["split"]=="train": collect(root,r,4)
    x,k,w=map(np.concatenate,(xx,kk,ww))
    heads={"expanded":r74.fit(x,k,w,"aware")}
    # Mine high-scoring background exclusively from the sampled training pixels.
    # Reweight the hardest quarter within the existing background budget.
    scores=r74.predict(heads["expanded"],x[k==0])
    cutoff=float(np.quantile(scores,.75))
    hard=(k==0)
    hard[hard]=scores>=cutoff
    reweighted=w.copy()
    reweighted[hard]*=4
    heads["hard_negative"]=r74.fit(x,k,reweighted,"aware")
    assert r73.digest(a.previous_head)=="c4e98a35a09f07e4d27e378bdf8bc1c74f92be0c23a0e4669718f778cbfafcc5"
    with np.load(a.previous_head,allow_pickle=False) as p:
        previous={n:p[n] for n in ("mean","scale","coef","intercept")}
    def previous_predict(x):
        from scipy.special import expit
        return expit(((x-previous["mean"])/previous["scale"]) @ previous["coef"].T + previous["intercept"]).ravel()
    names=["round75_preserved",*heads]
    for n,(sc,h) in heads.items():
        np.savez(a.output/(n+".npz"),mean=sc.mean_,scale=sc.scale_,coef=h.coef_,intercept=h.intercept_)
    def evaluate(split):
        obs={n:[] for n in names}
        for root,r in new:
            if r["split"]!=split: continue
            x,f,ins,inv,bg=data(root,r)
            masks={0:bg,1:np.flatnonzero((f!=255)&~np.isin(f,[4,7])),4:np.flatnonzero(f==4),7:np.flatnonzero(f==7)}
            for n in names:
                prob=previous_predict(x) if n=="round75_preserved" else r74.predict(heads[n],x)
                obs[n].append({"pixels":{k:prob[m].astype(np.float32) for k,m in masks.items()},
                    "instances":[(v["family_id"],prob[ins==k].astype(np.float32)) for k,v in inv.items() if v["family_id"] in (4,7) and v["visible_pixels"]]})
        return obs
    val=evaluate("val")
    thresholds={}
    report={"scope":"Synthetic closeup comparison; twelve independent scenes per split; not real validation",
            "production_approved":False,"real_training_images":0,"frozen_backbone_sha256":r73.digest(base),
            "old_training_images":800,"prior_training_images":4,"new_training_images":12,"new_validation_images":12,"new_test_images":12,"hard_negative_cutoff":cutoff,"hard_negative_samples":int(hard.sum()),"hard_negative_weight_multiplier":4,
            "closeup_weight_multiplier":4,"calibration":{},"test":{}}
    for n,o in val.items():
        candidates=[]
        for t in np.linspace(.05,.95,19):
            m=r74.summarize(o,float(t));q=m["pixel_activation"]
            if q["0"] is not None and q["0"]<=.05 and q["1"] is not None and q["1"]<=.20 and m["macro_branch_pixel_recall"] is not None:
                candidates.append((m["macro_branch_pixel_recall"],-float(t),m))
        if candidates:
            _,neg,m=max(candidates,key=lambda v:(v[0],v[1]))
            thresholds[n]=-neg
            report["calibration"][n]={"threshold":-neg,"metrics":m}
        else: report["calibration"][n]={"status":"no_feasible_threshold"}
    for n,o in evaluate("test").items():
        report["test"][n]={"fixed_0_5":r74.summarize(o,.5),"fixed_0_85":r74.summarize(o,.85),"calibrated":r74.summarize(o,thresholds[n]) if n in thresholds else None}
    report["head_sha256"]={n:r73.digest(a.output/(n+".npz")) for n in heads}
    (a.output/"report.json").write_text(json.dumps(report,indent=2)+"\n")
    print(json.dumps(report,indent=2))
if __name__=="__main__":
    main()
