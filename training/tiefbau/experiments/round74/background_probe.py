"""Round 74: exploratory background-aware branch classification.

Repartition ONLY round73 training sites. Original validation/test are not used
for training, tuning or scoring. Internal holdout is not external validation.
No Android deployment or real-world accuracy claim.
"""
import argparse
import importlib.util
import json
from collections import Counter
from pathlib import Path

import numpy as np
from sklearn.linear_model import LogisticRegression
from sklearn.model_selection import GroupShuffleSplit
from sklearn.preprocessing import StandardScaler

spec = importlib.util.spec_from_file_location(
    "round73", Path(__file__).resolve().parents[1] / "round73" / "branch_probe.py")
r73 = importlib.util.module_from_spec(spec)
spec.loader.exec_module(r73)
TARGET = (4, 7)
SIZE = r73.SIZE
BG = list(range(1, 12)) + list(range(18, 23))

def choose_splits(rows):
    groups = np.array([r["site_group"] for r in rows])
    counts = np.array([[sum(v["family_id"] == f and v["visible_pixels"] > 0
                            for v in r["fitting_instances"].values())
                        for f in TARGET] for r in rows])
    idx = np.arange(len(rows))
    # Search deterministic candidates solely from label coverage, not model scores.
    for train, rest in GroupShuffleSplit(n_splits=200, test_size=.36, random_state=74).split(idx, groups=groups):
        if (counts[train].sum(0) < 3).any():
            continue
        for a, b in GroupShuffleSplit(n_splits=50, test_size=.5, random_state=75).split(rest, groups=groups[rest]):
            cal, test = rest[a], rest[b]
            if (counts[cal].sum(0) >= 2).all() and (counts[test].sum(0) >= 2).all():
                parts = dict(train=train, calibration=cal, internal_test=test)
                assert len(set(groups[train]) & set(groups[cal])) == 0
                assert len(set(groups[train]) & set(groups[test])) == 0
                assert len(set(groups[cal]) & set(groups[test])) == 0
                return parts
    raise ValueError("Insufficient independent training site groups for both branch families; acquire new examples")

def fit(x, kind, weight, mode):
    if mode == "baseline":
        keep = kind != 0
        y = kind[keep] >= 4
        # The encoded kinds are 0 background, 1 other fitting, 4 tee, 7 saddle.
    elif mode == "aware":
        keep = np.ones(len(kind), bool)
        y = kind >= 4
    else:
        keep = np.ones(len(kind), bool)
        y = kind != 0
    xx, ww, kk = x[keep], weight[keep].copy(), kind[keep]
    # Balance semantic groups rather than letting background dominate.
    buckets = [(kk >= 4, .5), (kk == 1, .5)] if mode == "baseline" else (
        [(kk >= 4, .5), (kk == 1, .25), (kk == 0, .25)] if mode == "aware"
        else [(kk != 0, .5), (kk == 0, .5)])
    for mask, share in buckets:
        if not mask.any():
            raise ValueError("Missing training bucket")
        ww[mask] *= len(ww) * share / ww[mask].sum()
    scaler = StandardScaler().fit(xx, sample_weight=ww)
    head = LogisticRegression(C=.1, solver="liblinear", random_state=74).fit(
        scaler.transform(xx), y, sample_weight=ww)
    return scaler, head

def predict(head, x):
    s, h = head
    return h.predict_proba(s.transform(x))[:, 1]

def summarize(observations, threshold):
    # Background rates cover every definite background pixel in each evaluated scene.
    counts = Counter()
    scene_alarms = 0
    scene_count = 0
    instances = {4: [], 7: []}
    for obs in observations:
        for kind, prob in obs["pixels"].items():
            counts[(kind, "total")] += len(prob)
            counts[(kind, "active")] += int((prob >= threshold).sum())
        if len(obs["pixels"][0]):
            scene_count += 1
            scene_alarms += int((obs["pixels"][0] >= threshold).mean() >= .01)
        for family, prob in obs["instances"]:
            instances[family].append(float((prob >= threshold).mean()))
    rates = {str(k): counts[(k, "active")] / counts[(k, "total")]
             if counts[(k, "total")] else None for k in (0, 1, 4, 7)}
    macro = (rates["4"] + rates["7"]) / 2 if all(rates[str(k)] is not None for k in TARGET) else None
    return {"pixel_activation": rates, "pixel_counts": {str(k): counts[(k, "total")] for k in (0, 1, 4, 7)},
            "macro_branch_pixel_recall": macro,
            "background_scene_alarm_rate_at_1pct_area": scene_alarms / scene_count if scene_count else None,
            "background_scene_count": scene_count,
            "instance_recall_at_50pct_visible_pixels": {str(k): float(np.mean(np.array(v) >= .5)) if v else None for k,v in instances.items()},
            "instance_count": {str(k): len(v) for k,v in instances.items()}}

def main():
    p = argparse.ArgumentParser()
    p.add_argument("root", type=Path)
    p.add_argument("reference", type=Path)
    p.add_argument("output", type=Path)
    a = p.parse_args()
    a.output.mkdir(parents=True, exist_ok=False)
    chunks = [json.loads((a.root / f"manifest-{i}.json").read_text()) for i in range(10)]
    header = {k:v for k,v in chunks[0].items() if k != "samples"}
    assert all({k:v for k,v in c.items() if k != "samples"} == header for c in chunks)
    assert header["fitting_family_ids"]["T_Stueck"] == 4 and header["fitting_family_ids"]["Anbohrbruecke"] == 7
    allrows = sorted((r for c in chunks for r in c["samples"]), key=lambda r:r["image"])
    assert Counter(r["split"] for r in allrows) == {"train":800,"val":100,"test":100}
    assert len({r["image"] for r in allrows}) == 1000
    sites = {}
    for r in allrows:
        assert sites.setdefault(r["site_group"], r["split"]) == r["split"]
    rows = [r for r in allrows if r["split"] == "train"]
    expected = {r["image"]:r for r in json.loads(a.reference.read_text())["data"]}
    assert len(expected) == 1000
    parts = choose_splits(rows)
    base = Path(__file__).resolve().parents[1] / "round58" / "experimental_synthetic_head_round8.keras"
    assert r73.digest(base) == "0d261b2d34906743f363aeab54226a6b8231b7afcdfdb5aff2a4376674f43253"
    model = r73.tf.keras.models.load_model(base, compile=False)
    extractor = r73.tf.keras.Model(model.input, model.get_layer("re_lu_7").output)
    rng = np.random.default_rng(74)

    def data(row):
        e = expected[row["image"]]
        assert e["split"] == row["split"] and e["site_group"] == row["site_group"] and e["mask"] == row["mask"]
        assert r73.digest(a.root / row["image"]) == e["image_sha256"]
        assert r73.digest(a.root / row["mask"]) == e["mask_sha256"]
        f, ins, sem = (r73.read(a.root / row[k]) for k in ("fitting_family_mask","fitting_instance_mask","mask"))
        assert f.shape == ins.shape == sem.shape == (SIZE,SIZE)
        assert np.all(np.isin(f,[1,2,3,4,5,6,7,8,255]))
        inv = {int(k):v for k,v in row["fitting_instances"].items()}
        assert set(np.unique(ins[ins != 255])).issubset(inv)
        assert np.array_equal(f != 255, ins != 255)
        assert np.all(np.isin(sem[f != 255],[12,13,14,15,16,17]))
        for k,v in inv.items():
            m = ins == k
            assert int(m.sum()) == v["visible_pixels"] and np.all(f[m] == v["family_id"])
        rgb = r73.read(a.root / row["image"], True).astype(np.float32)/255
        assert rgb.shape == (SIZE,SIZE,3)
        z = extractor(rgb[None], training=False).numpy()[0]
        z = z[(np.arange(SIZE)*z.shape[0]//SIZE)[:,None],np.arange(SIZE)*z.shape[1]//SIZE]
        assert z.shape == (SIZE,SIZE,16)
        x = r73.context(rgb,z).reshape(-1,24)
        bg = np.flatnonzero(np.isin(sem.ravel(), BG) & (f.ravel() == 255))
        return x, f.ravel(), ins.ravel(), inv, bg

    xx, kk, ww = [], [], []
    def add(x, idx, kind, limit):
        if not len(idx):
            return
        idx = rng.choice(idx, min(limit,len(idx)), replace=False)
        xx.append(x[idx]); kk.append(np.full(len(idx),kind)); ww.append(np.full(len(idx),1/len(idx)))

    for i in parts["train"]:
        x,f,ins,inv,bg = data(rows[i])
        add(x,bg,0,256)
        for k,v in inv.items():
            kind = v["family_id"] if v["family_id"] in TARGET else 1
            add(x,np.flatnonzero(ins == k),kind,128)
    x,kind,weight = map(np.concatenate,(xx,kk,ww))
    assert set(kind) == {0,1,4,7}
    heads = {n:fit(x,kind,weight,n) for n in ("baseline","aware","gate")}
    for name,(sc,h) in heads.items():
        np.savez(a.output/(name+".npz"),mean=sc.mean_,scale=sc.scale_,coef=h.coef_,intercept=h.intercept_)

    def evaluate(indices):
        obs = {n:[] for n in ("baseline","aware","gated")}
        for i in indices:
            x,f,ins,inv,bg = data(rows[i])
            b = predict(heads["baseline"],x)
            scores = {"baseline":b,"aware":predict(heads["aware"],x),"gated":b*predict(heads["gate"],x)}
            masks = {0:bg,1:np.flatnonzero((f!=255)&~np.isin(f,TARGET)),4:np.flatnonzero(f==4),7:np.flatnonzero(f==7)}
            for n,prob in scores.items():
                obs[n].append({"pixels":{k:prob[m].astype(np.float32) for k,m in masks.items()},
                    "instances":[(v["family_id"],prob[ins==k].astype(np.float32)) for k,v in inv.items()
                                 if v["family_id"] in TARGET and v["visible_pixels"]]})
        return obs

    cal = evaluate(parts["calibration"])
    thresholds = {}
    report = {"scope":"Synthetic internal grouped holdout, reused round73 training corpus only. No original val/test use, no real data, no production approval.",
              "production_approved":False,"real_training_images":0,"reference_sha256":r73.digest(a.reference),
              "baseline_sha256":r73.digest(base),"train_sample_counts":dict(Counter(map(int,kind))),
              "splits":{name:{"images":[rows[i]["image"] for i in ids],"sites":sorted({rows[i]["site_group"] for i in ids})} for name,ids in parts.items()},
              "head_sha256":{n:r73.digest(a.output/(n+".npz")) for n in heads},"calibration":{},"internal_test":{}}
    # Fixed predeclared constraints; select a threshold on calibration only.
    for n,o in cal.items():
        candidates = []
        for t in np.linspace(.05,.95,19):
            m = summarize(o,float(t))
            rates=m["pixel_activation"]
            if rates["0"] <= .05 and rates["1"] <= .20:
                candidates.append((m["macro_branch_pixel_recall"],-float(t),m))
        if candidates:
            _,neg_t,m=max(candidates,key=lambda v:(v[0],v[1]))
            thresholds[n]=-neg_t
            report["calibration"][n]={"status":"feasible","threshold":-neg_t,"metrics":m}
        else:
            report["calibration"][n]={"status":"no_feasible_threshold","diagnostic_at_0_5":summarize(o,.5)}
    test = evaluate(parts["internal_test"])
    for n,o in test.items():
        report["internal_test"][n]={"fixed_0_5_diagnostic":summarize(o,.5),
                                     "calibrated":summarize(o,thresholds[n]) if n in thresholds else None}
    (a.output/"report.json").write_text(json.dumps(report,indent=2)+"\n")
    print(json.dumps({k:v for k,v in report.items() if k!="splits"},indent=2))

if __name__ == "__main__":
    main()
