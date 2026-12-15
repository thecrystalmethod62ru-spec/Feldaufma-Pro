"""Round81: adapt the frozen fitting-vs-pipe head on verified synthetic closeups.
No real training or production approval; preserve the prior. Test is never used
to choose parameters. Scene groups are separate within the round76 dataset.
"""
import argparse
from collections import Counter
import hashlib
import importlib.util
import json
from pathlib import Path
import numpy as np
from scipy.special import expit
from scipy.optimize import minimize
import tensorflow as tf

HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("r73", HERE.parent / "round73" / "branch_probe.py")
r73 = importlib.util.module_from_spec(spec)
spec.loader.exec_module(r73)

def sha(p):
    return hashlib.sha256(p.read_bytes()).hexdigest()

def main():
    p = argparse.ArgumentParser()
    for arg in ("dataset", "backbone", "prior", "output"):
        p.add_argument(arg, type=Path)
    a = p.parse_args()
    assert sha(a.prior) == "d04457c98276ca919f67a37d646a075d02598f5fb2f6b467bacac3c576956f88"
    with np.load(a.prior, allow_pickle=False) as f:
        prior = {k: f[k] for k in ("mean", "scale", "coef", "intercept")}
    assert prior["mean"].shape == prior["scale"].shape == (24,)
    assert prior["coef"].shape == (1, 24) and prior["intercept"].shape == (1,)
    assert all(np.isfinite(v).all() for v in prior.values()) and np.all(prior["scale"] > 0)
    w0 = np.r_[prior["coef"].ravel(), prior["intercept"]].astype(np.float64)
    model = tf.keras.models.load_model(a.backbone, compile=False)
    extractor = tf.keras.Model(model.input, model.get_layer("re_lu_7").output)
    original = HERE.parent / "round58" / "experimental_synthetic_head_round8.keras"
    assert sha(original) == "0d261b2d34906743f363aeab54226a6b8231b7afcdfdb5aff2a4376674f43253"
    base = tf.keras.models.load_model(original, compile=False)
    base_extractor = tf.keras.Model(base.input, base.get_layer("re_lu_7").output)
    assert len(extractor.get_weights()) == len(base_extractor.get_weights())
    assert all(np.array_equal(x, y) for x, y in zip(extractor.get_weights(), base_extractor.get_weights()))
    samples = []
    sites = set()
    hashes = set()
    for manifest in sorted(a.dataset.rglob("manifest.json")):
        for row in json.loads(manifest.read_text())["samples"]:
            assert row["source_type"] == "round76_targeted_3d"
            assert row["commercial_training_authorized"] is True
            assert row["site_group"] not in sites and row["sha256"]["image"] not in hashes
            sites.add(row["site_group"])
            hashes.add(row["sha256"]["image"])
            for key in ("image", "mask", "fitting_family_mask", "fitting_instance_mask"):
                assert sha(manifest.parent / row[key]) == row["sha256"][key]
            samples.append((manifest.parent, row))
    assert Counter((r["split"], r["target_family"]) for _, r in samples) == {
        (s, family): 6 for s in ("train", "val", "test") for family in (4, 7)}
    rng = np.random.default_rng(81)
    data = {s: [] for s in ("train", "val", "test")}
    for root, r in samples:
        rgb = r73.read(root / r["image"], True).astype(np.float32) / 255
        sem = r73.read(root / r["mask"])
        fam = r73.read(root / r["fitting_family_mask"])
        ins = r73.read(root / r["fitting_instance_mask"])
        assert rgb.shape == (320, 320, 3) and sem.shape == fam.shape == ins.shape == (320, 320)
        assert np.array_equal(fam != 255, ins != 255)
        pos = np.flatnonzero(fam.ravel() != 255)
        neg = np.flatnonzero(np.isin(sem.ravel(), [14, 15]) & (fam.ravel() == 255))
        if not len(pos) or not len(neg):
            continue
        z = extractor(rgb[None], training=False).numpy()[0]
        z = z[(np.arange(320)*z.shape[0]//320)[:,None], np.arange(320)*z.shape[1]//320]
        x = r73.context(rgb, z).reshape(-1, 24)
        if r["split"] == "train":
            pos = rng.choice(pos, min(2048, len(pos)), replace=False)
            neg = rng.choice(neg, min(2048, len(neg)), replace=False)
        xx = (x[np.r_[pos, neg]] - prior["mean"]) / prior["scale"]
        xx = np.c_[xx, np.ones(len(xx))]
        y = np.r_[np.ones(len(pos)), np.zeros(len(neg))]
        weight = np.r_[np.full(len(pos), .5 / len(pos)), np.full(len(neg), .5 / len(neg))]
        assert np.isfinite(xx).all()
        data[r["split"]].append((xx, y, weight))
    assert all(len(v) >= 6 for v in data.values()), "Insufficient pipe/fitting coverage"
    x, y, weight = (np.concatenate(v) for v in zip(*data["train"]))
    weight /= weight.sum()
    def metrics(rows, w):
        values = []
        for x, y, _ in rows:
            pred = x @ w >= 0
            recall = float(pred[y == 1].mean())
            fpr = float(pred[y == 0].mean())
            values.append((recall, fpr, (recall + 1 - fpr) / 2))
        avg = np.mean(values, axis=0)
        return dict(recall=float(avg[0]), fpr=float(avg[1]), balanced_accuracy=float(avg[2]),
                    scenes=len(values))
    candidates = {"prior": w0}
    for reg in (.01, .1, 1., 10.):
        def objective(w):
            logits = x @ w
            diff = w - w0
            loss = np.sum(weight * (np.logaddexp(0, logits) - y * logits)) + reg * np.dot(diff, diff) / 2
            grad = x.T @ (weight * (expit(logits) - y)) + reg * diff
            return loss, grad
        fit = minimize(objective, w0.copy(), jac=True, method="L-BFGS-B", options={"maxiter": 300})
        if fit.success and np.isfinite(fit.x).all():
            candidates[str(reg)] = fit.x
    assert len(candidates) > 1, "No successful optimization"
    validation = {k: metrics(data["val"], w) for k, w in candidates.items()}
    # A prior tie is resolved in favor of the unchanged model.
    selected = max(candidates, key=lambda k: (validation[k]["balanced_accuracy"], k == "prior"))
    test = {k: metrics(data["test"], candidates[k]) for k in dict.fromkeys(("prior", selected))}
    a.output.mkdir(parents=True, exist_ok=False)
    for k, w in candidates.items():
        if k != "prior":
            np.savez(a.output / ("candidate_" + k + ".npz"), mean=prior["mean"], scale=prior["scale"],
                     coef=w[:-1][None], intercept=w[-1:])
    report = dict(round=81, strategy="prior_centered_logistic_adaptation",
        source_run=49394828898, training_images=len(data["train"]), real_training_images=0,
        val_images=len(data["val"]), test_images=len(data["test"]), training_pixels=len(y),
        prior_sha256=sha(a.prior), reconstructed_backbone_archive_sha256=sha(a.backbone),
        feature_arrays_match_round8=True, validation=validation, selected_on_validation=selected,
        synthetic_test=test, candidate_sha256={p.name: sha(p) for p in a.output.glob("*.npz")},
        training_performed=True, production_approved=False, prior_overwritten=False,
        decision="research_only_preserve_prior",
        limitations=["Synthetic scenes only; no new real labels or independent real evaluation.",
                     "Conditional fitting versus pipe pixels, not full scene detection.",
                     "No Android integration or automatic promotion."])
    (a.output / "report.json").write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=2))
if __name__ == "__main__":
    main()
