"""Fit isolated fitting and house-connection heads on original synthetic masks."""
import argparse
import hashlib
from io import BytesIO
import json
from pathlib import Path
from zipfile import ZipFile

import numpy as np
import sklearn
from PIL import Image
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import roc_auc_score
from sklearn.preprocessing import StandardScaler
import tensorflow as tf

from dataset import NUM_CLASSES, digest, validate

SIZE = 320
UTILITY_IDS = (12, 13, 14, 15, 16, 17)
TARGETS = {"fitting": 16, "house_connection": 17}


def checked_mask(image, mask):
    if mask.mode != "L" or image.size != mask.size:
        raise ValueError("RGB and class mask must be pixel-aligned")
    labels = np.asarray(mask)
    if np.any((labels >= NUM_CLASSES) & (labels != 255)):
        raise ValueError("Mask contains an unknown semantic ID")
    return labels


def infer(extractor, image):
    rgb = np.asarray(image.convert("RGB").resize((SIZE, SIZE)), dtype=np.float32) / 255
    feature, scores = extractor(rgb[None], training=False)
    feature = feature.numpy()[0]
    ys = np.arange(SIZE) * feature.shape[0] // SIZE
    xs = np.arange(SIZE) * feature.shape[1] // SIZE
    return feature[ys[:, None], xs], scores.numpy()[0]


def fit_heads(extractor, rows, fitting_pipe_only=False):
    rng = np.random.default_rng(58)
    features, classes = [], []
    for image_path, mask_path in rows:
        with Image.open(image_path) as image, Image.open(mask_path) as mask:
            checked_mask(image, mask)
            labels = np.asarray(mask.resize((SIZE, SIZE), Image.Resampling.NEAREST))
            positions = []
            for class_id in UTILITY_IDS:
                available = np.flatnonzero(labels.ravel() == class_id)
                count = min(512, available.size)
                if count:
                    positions.append(rng.choice(available, count, replace=False))
            if not positions:
                continue
            indices = np.concatenate(positions)
            embedding, _ = infer(extractor, image)
        features.append(embedding.reshape(-1, embedding.shape[-1])[indices])
        classes.append(labels.ravel()[indices])
    if not features:
        raise ValueError("Training data has no utility pixels")
    x, y = np.concatenate(features), np.concatenate(classes)
    scaler = StandardScaler().fit(x)
    scaled = scaler.transform(x)
    heads = {}
    for name, target in TARGETS.items():
        include = np.isin(y, (14, 15, 16)) if fitting_pipe_only and name == "fitting" else np.ones(y.shape, dtype=bool)
        binary = y[include] == target
        if binary.any() and (~binary).any():
            head = LogisticRegression(C=0.1, class_weight="balanced", solver="liblinear", random_state=58)
            heads[name] = head.fit(scaled[include], binary)
    return scaler, heads, {int(k): int((y == k).sum()) for k in UTILITY_IDS}


def diagnostics(extractor, scaler, heads, rows, targets):
    observations = {name: {"checkpoint": [], "candidate": []} for name in targets}
    per_photo = {}
    for key, image, mask in rows:
        labels = checked_mask(image, mask)
        embedding, scores = infer(extractor, image)
        normalized = scaler.transform(embedding.reshape(-1, embedding.shape[-1])) if heads else None
        resized = {}
        # The binary comparison is conditional on labeled utility pixels.
        # Neither the crop location nor a utility mask is passed to the model.
        for name, (target, compared) in targets.items():
            valid = np.isin(labels, compared)
            if not valid.any():
                continue
            truth = labels[valid] == target
            utility = scores[..., list(compared)].sum(axis=-1)
            raw = {"checkpoint": scores[..., target] / np.maximum(utility, 1e-8)}
            if name in heads:
                logits = heads[name].decision_function(normalized).reshape(SIZE, SIZE)
                raw["candidate"] = 1 / (1 + np.exp(-np.clip(logits, -80, 80)))
            resized[name] = {}
            for variant, values in raw.items():
                probability = np.asarray(
                    Image.fromarray(values.astype(np.float32)).resize(image.size, Image.Resampling.BILINEAR)
                )[valid]
                observations[name][variant].append((truth, probability))
                resized[name][variant] = metrics(truth, probability, include_auc=False)
        per_photo[key] = resized
    pooled = {}
    for name, variants in observations.items():
        pooled[name] = {}
        for variant, pairs in variants.items():
            if pairs:
                truths, predictions = zip(*pairs)
                pooled[name][variant] = metrics(np.concatenate(truths), np.concatenate(predictions))
    macro = {}
    for name in targets:
        macro[name] = {}
        for variant in ("checkpoint", "candidate"):
            values = [
                rows.get(name, {}).get(variant, {}).get("balanced_accuracy")
                for rows in per_photo.values()
            ]
            valid = [value for value in values if value is not None]
            if valid:
                macro[name][variant] = {"images": len(valid), "balanced_accuracy": float(np.mean(valid))}
    return {"pixels_pooled": pooled, "image_macro": macro, "per_image": per_photo}


def metrics(truth, probability, include_auc=True):
    prediction = probability >= 0.5
    positive, negative = int(truth.sum()), int((~truth).sum())
    tp, fp = int((prediction & truth).sum()), int((prediction & ~truth).sum())
    recall = tp / positive if positive else None
    fpr = fp / negative if negative else None
    result = {
        "positive": positive, "negative": negative,
        "true_positive": tp, "false_positive": fp,
        "recall": recall, "false_positive_rate": fpr,
        "balanced_accuracy": (recall + 1 - fpr) / 2 if positive and negative else None,
    }
    if include_auc:
        result["auc"] = float(roc_auc_score(truth, probability)) if positive and negative else None
    return result


def synthetic_rows(rows):
    for image_path, mask_path in rows:
        with Image.open(image_path) as image, Image.open(mask_path) as mask:
            yield Path(image_path).name, image, mask


def sha_bytes(data):
    return hashlib.sha256(data).hexdigest()


def real_rows(mask_zip, photo_zip):
    with ZipFile(mask_zip) as masks, ZipFile(photo_zip) as photos:
        references = json.loads(masks.read("report.json"))["rows"]
        index = {row["source_index"]: row for row in json.loads(photos.read("report.json"))["rows"]}
        for row in references:
            if row["training_eligible"] is not False:
                raise ValueError("Expected the diagnostic-only review archive")
            if not row["mask"]:
                continue
            source_index = row["source_index"]
            source = index[source_index]
            mask = masks.read(row["mask"])
            image = photos.read(source["review_image"])
            if (sha_bytes(mask) != row["mask_sha256"]
                    or sha_bytes(image) != row["review_jpeg_sha256"]
                    or source["original_sha256"] != row["original_sha256"]):
                raise ValueError(f"Hash mismatch for diagnostic image {source_index}")
            with Image.open(BytesIO(image)) as rgb, Image.open(BytesIO(mask)) as labels:
                yield str(source_index), rgb, labels


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("checkpoint", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--real-diagnostics", nargs=2, type=Path, metavar=("MASK_ZIP", "PHOTO_ZIP"))
    parser.add_argument("--fitting-pipe-only", action="store_true",
                        help="Train the fitting head against classes 14 and 15 only")
    args = parser.parse_args()
    manifest = json.loads(args.manifest.read_text())
    for row in manifest["samples"]:
        if (row["source_type"] not in {"synthetic_3d_v44", "synthetic_generated_reviewed"}
                or row.get("real_world_review") is not None):
            raise ValueError("This transfer experiment accepts only original synthetic datasets")
    groups = validate(args.manifest)
    tf.keras.utils.set_random_seed(58)
    model = tf.keras.models.load_model(args.checkpoint, compile=False)
    if model.input_shape[1:] != (SIZE, SIZE, 3) or model.output_shape[1:] != (SIZE, SIZE, NUM_CLASSES):
        raise ValueError("Unexpected checkpoint input or class schema")
    decoder = model.get_layer("re_lu_7")
    extractor = tf.keras.Model(model.input, [decoder.output, model.output])
    scaler, heads, counts = fit_heads(extractor, groups["train"], args.fitting_pipe_only)
    if not heads:
        raise ValueError("No targets were present in the synthetic training masks")
    args.output.mkdir(parents=True, exist_ok=False)
    artifacts = {}
    for name, head in heads.items():
        path = args.output / f"{name}.npz"
        np.savez(path, mean=scaler.mean_, scale=scaler.scale_, coef=head.coef_, intercept=head.intercept_)
        artifacts[name] = digest(path)
    targets = {name: (class_id, UTILITY_IDS) for name, class_id in TARGETS.items()}
    report = {
        "round": 60 if args.fitting_pipe_only else 58, "production_approved": False,
        "fitting_negative_class_ids": [14, 15] if args.fitting_pipe_only else [12, 13, 14, 15, 17],
        "scope": "Frozen decoder transfer. Synthetic site splits. Real partial masks are a previously inspected single-source diagnostic.",
        "checkpoint_sha256": digest(args.checkpoint), "decoder_layer": decoder.name,
        "manifest_sha256": digest(args.manifest), "candidate_sha256": artifacts,
        "split_images": {name: len(rows) for name, rows in groups.items()},
        "data": [
            {"split": row["split"], "site_group": row["site_group"],
             "image": row["image"], "image_sha256": digest(args.manifest.parent / row["image"]),
             "mask": row["mask"], "mask_sha256": digest(args.manifest.parent / row["mask"])}
            for row in manifest["samples"]
        ],
        "train_samples_by_class": counts, "real_train_images": 0,
        "synthetic_validation": diagnostics(extractor, scaler, heads, synthetic_rows(groups["val"]), targets),
        "synthetic_test": diagnostics(extractor, scaler, heads, synthetic_rows(groups["test"]), targets),
        "software": {"tensorflow": tf.__version__, "numpy": np.__version__,
                     "scikit_learn": sklearn.__version__, "pillow": Image.__version__},
    }
    if args.real_diagnostics:
        report["real_diagnostic_zip_sha256"] = [digest(path) for path in args.real_diagnostics]
        report["real_diagnostic"] = diagnostics(
            extractor, scaler, heads, real_rows(*args.real_diagnostics), {"fitting": (16, (15, 16))}
        )
    (args.output / "report.json").write_text(json.dumps(report, indent=2) + "\n")


if __name__ == "__main__":
    main()
