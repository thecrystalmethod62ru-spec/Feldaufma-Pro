"""Measure frozen checkpoint overlap with draft labels on a private workstation."""
import argparse
from io import BytesIO
from pathlib import Path

import numpy as np
from PIL import Image, ImageOps
import tensorflow as tf

from recover_drafts import IGNORE, TAXONOMY, file_sha, inspect_mask, recovered_rounds, sha, write_json

# The black pipe series needs independent utility-type confirmation.
AMBIGUOUS = {"r107_0140", "r107_0142", "r107_0143"}
CLASS_NAMES = [entry["name"] for entry in TAXONOMY["classes"]]


def load_frames(source):
    frames = []
    for row, mask, photo in recovered_rounds(source, {}):
        if row["id"] in AMBIGUOUS:
            continue
        if sha(photo) != row["image_sha256"]:
            raise ValueError(f'Photo hash mismatch: {row["id"]}')
        inspect_mask(mask, row)
        with Image.open(BytesIO(photo)) as picture, Image.open(BytesIO(mask)) as labels:
            image = ImageOps.exif_transpose(picture).convert("RGB")
            if image.size != labels.size:
                raise ValueError(f'Photo orientation differs from mask: {row["id"]}')
            rgb = np.asarray(image.resize((320, 320), Image.Resampling.BILINEAR), dtype=np.float32) / 255
            target = np.asarray(labels.resize((320, 320), Image.Resampling.NEAREST))
        frames.append((rgb, target))
    return frames


def ratio(a, b):
    return float(a / b) if b else None


def measure(frames, model):
    n = len(CLASS_NAMES)
    confusion = np.zeros((n, n), dtype=np.int64)
    for image, truth in frames:
        scores = model(image[None], training=False).numpy()[0]
        if scores.shape != (*truth.shape, n) or not np.isfinite(scores).all():
            raise ValueError("Invalid segmentation checkpoint output")
        pred = scores.argmax(axis=-1)
        valid = truth != IGNORE
        joint = truth[valid].astype(np.int64) * n + pred[valid]
        confusion += np.bincount(joint, minlength=n * n).reshape(n, n)

    rows = []
    total = int(confusion.sum())
    for i, name in enumerate(CLASS_NAMES):
        actual, predicted, tp = map(int, (confusion[i].sum(), confusion[:, i].sum(), confusion[i, i]))
        fp, fn = predicted - tp, actual - tp
        rows.append({
            "class": name, "labelled_positive_pixels": actual, "true_positive_pixels": tp,
            "false_positive_pixels": fp, "false_negative_pixels": fn,
            "precision": ratio(tp, predicted) if actual else None, "recall": ratio(tp, actual),
            "iou": ratio(tp, tp + fp + fn) if actual else None,
            "f1": ratio(2 * tp, 2 * tp + fp + fn) if actual else None,
            "false_positive_rate_on_other_labelled_pixels": ratio(fp, total - actual),
        })
    return {"labeled_pixels": total, "confusion": confusion.tolist(), "classes": rows}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("checkpoints", type=Path, nargs="+")
    args = parser.parse_args()
    frames = load_frames(args.source)
    report = {
        "status": "diagnostic_draft_overlap", "training_performed": False,
        "independent_test": False, "draft_images": len(frames),
        "excluded_ambiguous_drafts": sorted(AMBIGUOUS),
        "scope": "Metrics count only annotated pixels. Whole-scene false positives are unknown.",
        "checkpoints": [],
    }
    for path in args.checkpoints:
        model = tf.keras.models.load_model(path, compile=False, safe_mode=True)
        report["checkpoints"].append({
            "checkpoint": path.name, "sha256": file_sha(path), **measure(frames, model),
        })
    write_json(args.output, report)
