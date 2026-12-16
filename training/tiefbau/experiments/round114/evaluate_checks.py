"""Evaluate frozen checkpoints on the separately staged round 114 public checks."""
import argparse
from collections import defaultdict
import json
from pathlib import Path
import sys

import numpy as np
from PIL import Image
import tensorflow as tf

EXPERIMENTS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(EXPERIMENTS / "round112"))
from fit_pilot import IGNORE, NUM_CLASSES, SIZE, diagnostic_originals, digest, local_path, metrics


def load_checks(manifest, experiment):
    root = manifest.resolve().parent
    older = json.loads(experiment.read_text())["samples"]
    forbidden = diagnostic_originals() | {identity for row in older for identity in row["source_identities"]}
    groups = defaultdict(list)
    by_photo = {}
    seen = set()
    for row in json.loads(manifest.read_text())["samples"]:
        sha = row["source_sha256"]
        if sha in forbidden or sha in seen or row["id"] in by_photo or row["domain"] not in {"field", "bench"}:
            raise ValueError("Check image overlaps known data or has an invalid grouping")
        seen.add(sha)
        photo = local_path(root, row["image"])
        mask = local_path(root, row["mask"])
        if digest(photo) != row["image_sha256"] or digest(mask) != row["mask_sha256"]:
            raise ValueError("Check inputs differ from the staged review")
        with Image.open(photo) as image, Image.open(mask) as labels:
            if image.size != labels.size or image.getexif() or labels.mode != "L":
                raise ValueError("Public crop lacks its review geometry or has embedded metadata")
            rgb = np.asarray(image.convert("RGB").resize((SIZE, SIZE), Image.Resampling.BILINEAR),
                             dtype=np.float32) / 255
            target = np.asarray(labels.resize((SIZE, SIZE), Image.Resampling.NEAREST), dtype=np.int32)
        if np.any((target >= NUM_CLASSES) & (target != IGNORE)) or not (target != IGNORE).any():
            raise ValueError("Invalid public check mask")
        pair = (rgb, target)
        groups[row["domain"]].append(pair)
        by_photo[row["id"]] = [pair]
    if set(groups) != {"field", "bench"}:
        raise ValueError("Both held-out field and separate bench groups are required")
    return groups, by_photo


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("experiment", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("checkpoints", type=Path, nargs="+")
    args = parser.parse_args()
    groups, by_photo = load_checks(args.manifest, args.experiment)
    report = {
        "scope": "Partial-mask audit on independently sourced field frames and a separate bench group.",
        "used_in_fitting_or_epoch_selection": False,
        "public_cohort_sha256": digest(args.manifest),
        "scene_counts": {name: len(images) for name, images in groups.items()},
        "models": [],
    }
    for checkpoint in args.checkpoints:
        model = tf.keras.models.load_model(checkpoint, compile=False, safe_mode=True)
        report["models"].append({
            "checkpoint": str(checkpoint.name), "sha256": digest(checkpoint),
            "domains": {name: metrics(model, images) for name, images in groups.items()},
            "images": {name: metrics(model, rows) for name, rows in by_photo.items()},
        })
    args.output.write_text(json.dumps(report, indent=2) + "\n")
