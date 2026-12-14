"""Warm-start the final Spatial AI decoder block and test for class regressions."""
import argparse
import json
from pathlib import Path

import tensorflow as tf

from dataset import IGNORE, digest, validate
from fitting_transfer_probe import diagnostics, real_rows, synthetic_rows, TARGETS, UTILITY_IDS
from train import class_weights, dataset, dataset_content_fingerprint, evaluate

LAST_BLOCK = {"separable_conv2d_7", "group_normalization_7", "class_probabilities"}


def comparisons(model, rows):
    metrics, policy = evaluate(model, dataset(rows, 2))
    ious = [entry["iou"] for entry in metrics if entry["iou"] is not None]
    return {"macro_iou": sum(ious) / len(ious), "class_metrics": metrics, "reference_policy": policy}


def utility_comparison(model, rows, targets):
    extractor = tf.keras.Model(model.input, [model.get_layer("re_lu_7").output, model.output])
    return diagnostics(extractor, None, {}, rows, targets)


def run(manifest, checkpoint, output, real_diagnostics):
    groups = validate(manifest)
    records = json.loads(manifest.read_text())["samples"]
    if any(not row["source_type"].startswith("synthetic_") or "real_world_review" in row for row in records):
        raise ValueError("This warm-start experiment accepts original synthetic samples only")
    fingerprint = dataset_content_fingerprint(groups)
    tf.keras.utils.set_random_seed(59)
    control = tf.keras.models.load_model(checkpoint, compile=False)
    candidate = tf.keras.models.load_model(checkpoint, compile=False)
    if not LAST_BLOCK <= {layer.name for layer in candidate.layers}:
        raise ValueError("Expected the original Spatial AI decoder schema")
    for layer in candidate.layers:
        layer.trainable = layer.name in LAST_BLOCK
    weights, training_pixels = class_weights(groups["train"])
    train = dataset(groups["train"], 2, training=True, weights=weights,
                    focus_crops=False, camera_augmentation=False)
    val = dataset(groups["val"], 2, weights=weights)
    candidate.compile(optimizer=tf.keras.optimizers.Adam(2e-4),
                      loss=tf.keras.losses.SparseCategoricalCrossentropy(ignore_class=IGNORE))
    history = candidate.fit(train, validation_data=val, epochs=3, callbacks=[
        tf.keras.callbacks.EarlyStopping(monitor="val_loss", patience=2, restore_best_weights=True),
    ])
    if dataset_content_fingerprint(groups) != fingerprint:
        raise ValueError("Dataset changed during training")

    output.mkdir()
    model_path = output / "experimental-last-decoder.keras"
    candidate.save(model_path)
    utility_targets = {name: (label, UTILITY_IDS) for name, label in TARGETS.items()}
    report = {
        "round": 59, "scope": "Experimental warm start of the final decoder block and multiclass head.",
        "production_approved": False, "real_train_images": 0,
        "checkpoint_sha256": digest(checkpoint), "candidate_sha256": digest(model_path),
        "manifest_sha256": digest(manifest), "dataset_content_sha256": fingerprint,
        "split_images": {name: len(rows) for name, rows in groups.items()},
        "trainable_layers": sorted(LAST_BLOCK), "training_pixels": training_pixels,
        "history": history.history,
        "synthetic_validation": {},
        "synthetic_test": {},
    }
    for name, model in (("checkpoint", control), ("candidate", candidate)):
        for split, key in (("val", "synthetic_validation"), ("test", "synthetic_test")):
            report[key][name] = comparisons(model, groups[split])
            report[key][name]["utility"] = utility_comparison(
                model, synthetic_rows(groups[split]), utility_targets
            )
        if real_diagnostics:
            report.setdefault("real_diagnostic", {})[name] = utility_comparison(
                model, real_rows(*real_diagnostics), {"fitting": (16, (15, 16))}
            )
    if real_diagnostics:
        report["real_diagnostic_zip_sha256"] = [digest(path) for path in real_diagnostics]
    (output / "report.json").write_text(json.dumps(report, indent=2) + "\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("manifest", "checkpoint", "output"):
        parser.add_argument(name, type=Path)
    parser.add_argument("--real-diagnostics", type=Path, nargs=2)
    run(**vars(parser.parse_args()))
