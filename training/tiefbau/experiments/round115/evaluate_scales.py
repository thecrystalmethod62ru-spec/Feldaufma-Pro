"""Compare one full-frame pass with a full pass and four overlapping native crops."""
import argparse
import json
from pathlib import Path
import sys

import numpy as np
from PIL import Image
import tensorflow as tf

EXPERIMENTS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(EXPERIMENTS / "round114"))
from evaluate_checks import load_checks
from fit_pilot import NUM_CLASSES, SIZE, digest, load_reviewed, local_path, metrics

TILE = round(.65 * SIZE)
WINDOWS = tuple((x, y) for y in (0, SIZE - TILE) for x in (0, SIZE - TILE))
TAPER = np.maximum(np.outer(np.hanning(TILE), np.hanning(TILE)), .15).astype(np.float32)[..., None]


def native_stack(photo):
    with Image.open(photo) as source:
        image = source.convert("RGB")
    width, height = image.size
    images = [image]
    for x, y in WINDOWS:
        box = (round(x * width / SIZE), round(y * height / SIZE),
               round((x + TILE) * width / SIZE), round((y + TILE) * height / SIZE))
        images.append(image.crop(box))
    return np.stack([
        np.asarray(frame.resize((SIZE, SIZE), Image.Resampling.BILINEAR), dtype=np.float32) / 255
        for frame in images
    ])


def engine(net, combined):
    def predict(batch, training=False):
        if not combined:
            return net(batch[:, 0], training=False)
        predictions = net(batch[0], training=False).numpy()
        scores = np.zeros((SIZE, SIZE, NUM_CLASSES), dtype=np.float32)
        weight = np.zeros((SIZE, SIZE, 1), dtype=np.float32)
        crops = tf.image.resize(predictions[1:], (TILE, TILE)).numpy()
        for (x, y), tile in zip(WINDOWS, crops):
            scores[y:y + TILE, x:x + TILE] += tile * TAPER
            weight[y:y + TILE, x:x + TILE] += TAPER
        return tf.convert_to_tensor((.5 * predictions[0] + .5 * (scores / weight))[None])
    return predict


def run(cohort, approval, public, baseline, candidate, output):
    # Reuse identity, label and split validation from the original experiment.
    splits, groups = load_reviewed(cohort, approval)
    _, checked_public = load_checks(public, cohort)
    full_rows = json.loads(cohort.read_text())["samples"]
    public_rows = json.loads(public.read_text())["samples"]

    def bind(rows, previously_decoded, manifest):
        return [
            (native_stack(local_path(manifest.resolve().parent, row["image"])), labels)
            for row, (_, labels) in zip(rows, previously_decoded, strict=True)
        ]

    validation = bind([r for r in full_rows if r["split"] == "val"], splits["val"], cohort)
    loaded = {name: tf.keras.models.load_model(path, compile=False, safe_mode=True)
              for name, path in (("round114", baseline), ("round115", candidate))}
    modes = {f"{name}_{'tiles' if tiled else 'full'}": engine(model, tiled)
             for name, model in loaded.items() for tiled in (False, True)}
    validations = {name: metrics(net, validation) for name, net in modes.items()}
    comparator = validations["round114_full"]
    wall_cap = comparator["class_metrics"][10]["false_positive_pixels"]
    fitting_floor = comparator["class_metrics"][16]["iou"]
    eligible = [
        name for name, results in validations.items()
        if results["class_metrics"][10]["false_positive_pixels"] <= wall_cap
        and results["class_metrics"][16]["iou"] >= fitting_floor
    ]
    chosen = max(eligible, key=lambda mode: validations[mode]["macro_iou_four_targets"])
    print(f"Selected on validation: {chosen}", flush=True)

    repeated = bind([r for r in full_rows if r["split"] == "test"], splits["test"], cohort)
    external = {
        domain: [
            bind([row], checked_public[row["id"]], public)[0]
            for row in public_rows if row["domain"] == domain
        ]
        for domain in ("field", "bench")
    }
    output.write_text(json.dumps({
        "meaning": "Pixel metrics for labeled regions of the unchanged pilot cohorts.",
        "checkpoint_sha256": {"round114": digest(baseline), "round115": digest(candidate)},
        "scene_domains": groups, "selected_on_validation": chosen, "eligible_modes": eligible,
        "max_validation_wall_false_positive_pixels": wall_cap,
        "minimum_validation_fitting_iou": fitting_floor,
        "validation": validations,
        "repeated_test": {name: metrics(net, repeated) for name, net in modes.items()},
        "previously_scored_public": {
            domain: {name: metrics(net, rows) for name, net in modes.items()}
            for domain, rows in external.items()
        },
    }, indent=2) + "\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("cohort", "approval", "public", "baseline", "candidate", "output"):
        parser.add_argument(name, type=Path)
    run(**vars(parser.parse_args()))
