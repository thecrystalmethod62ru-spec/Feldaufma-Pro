"""Warm-start the final decoder on locally reviewed real photographs."""
import argparse
from collections import Counter
import json
from pathlib import Path
import sys

import numpy as np
from PIL import Image
import tensorflow as tf

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
from dataset import CLASSES, IGNORE, NUM_CLASSES, diagnostic_originals, digest, local_path
from finetune_transfer import LAST_BLOCK
from train import SIZE

TARGETS = (9, 10, 15, 16)
EPOCHS = 8
BATCH_SIZE = 2


def load_reviewed(cohort, approval):
    cohort = cohort.resolve()
    manifest = json.loads(cohort.read_text())
    review = json.loads(approval.read_text())
    ids = {row["id"] for row in manifest["samples"]}
    mixed_sources = any("public_rights" in row for row in manifest["samples"])
    rights_mode = ("owner_authorized_and_verified_open_licenses" if mixed_sources
                   else "owner_explicitly_authorized_training")
    if (review["cohort_sha256"] != digest(cohort) or set(review["approved_ids"]) != ids
            or len(ids) != len(manifest["samples"])
            or review["training_rights"] != rights_mode):
        raise ValueError("This cohort lacks explicit approval for local training")
    excluded = diagnostic_originals()
    seen, groups = set(), {}
    out = {split: [] for split in ("train", "val", "test")}
    for row in manifest["samples"]:
        split = row["split"]
        sources = set(row["source_identities"])
        if "public_rights" in row:
            rights = row["public_rights"]
            if (split != "train" or rights["sha256"] not in sources
                    or rights["license"] not in {"CC0-1.0", "CC-BY-2.0", "Public domain dedication"}
                    or not rights["credit"] or not rights["source_page"].startswith("https://")):
                raise ValueError("Invalid reviewed rights for a public training photograph")
        if not sources or sources & excluded or sources & seen:
            raise ValueError("Missing or repeated source identity, or historical diagnostic overlap")
        seen.update(sources)
        if groups.setdefault(row["group"], split) != split:
            raise ValueError("Scene group spans multiple splits")
        photo = local_path(cohort.parent, row["image"])
        label = local_path(cohort.parent, row["mask"])
        if digest(photo) != row["image_sha256"] or digest(label) != row["mask_sha256"]:
            raise ValueError("Reviewed file contents changed")
        with Image.open(photo) as image, Image.open(label) as mask:
            if (image.getexif() or set(image.info) - {"jfif", "jfif_version", "jfif_unit", "jfif_density"}
                    or image.size != mask.size or mask.mode != "L"):
                raise ValueError("Expected reviewed metadata-free RGB and aligned grayscale masks")
            rgb = np.asarray(image.convert("RGB").resize((SIZE, SIZE), Image.Resampling.BILINEAR),
                             dtype=np.float32) / 255
            labels = np.asarray(mask.resize((SIZE, SIZE), Image.Resampling.NEAREST), dtype=np.int32)
        if np.any((labels >= NUM_CLASSES) & (labels != IGNORE)) or not (labels != IGNORE).any():
            raise ValueError("Invalid label values or no labeled pixels")
        out[split].append((rgb, labels))
    if any(not rows for rows in out.values()):
        raise ValueError("Require disjoint nonempty train, validation and test subsets")
    return out, dict(Counter(groups.values()))


def ratio(a, b):
    return float(a / b) if b else None


def metrics(model, rows):
    confusion = np.zeros((NUM_CLASSES, NUM_CLASSES), dtype=np.int64)
    for image, truth in rows:
        prob = model(image[None], training=False).numpy()[0]
        if prob.shape != (SIZE, SIZE, NUM_CLASSES) or not np.isfinite(prob).all():
            raise ValueError("Unexpected checkpoint output")
        pred = prob.argmax(axis=-1)
        valid = truth != IGNORE
        code = truth[valid] * NUM_CLASSES + pred[valid]
        confusion += np.bincount(code, minlength=NUM_CLASSES**2).reshape(confusion.shape)
    total = int(confusion.sum())
    classes = []
    for i, record in enumerate(CLASSES["classes"]):
        support, predicted, tp = map(int, (confusion[i].sum(), confusion[:, i].sum(), confusion[i, i]))
        fp, fn = predicted - tp, support - tp
        classes.append({
            "class": record["name"], "support_pixels": support,
            "precision": ratio(tp, predicted) if support else None, "recall": ratio(tp, support),
            "iou": ratio(tp, tp + fp + fn) if support else None,
            "f1": ratio(2 * tp, 2 * tp + fp + fn) if support else None,
            "false_positive_pixels": fp, "false_negative_pixels": fn,
            "false_positive_rate_on_other_labelled_pixels": ratio(fp, total - support),
        })
    present = [classes[i]["iou"] for i in TARGETS if classes[i]["iou"] is not None]
    return {"macro_iou_four_targets": float(np.mean(present)), "class_metrics": classes,
            "labeled_pixels": total, "confusion": confusion.tolist()}


def utility_context_crops(cohort):
    """Keep more source pixels around one known utility in each training photo."""
    manifest = json.loads(cohort.read_text())
    crops = []
    for row in manifest["samples"]:
        if row["split"] != "train":
            continue
        image_path = local_path(cohort.parent, row["image"])
        mask_path = local_path(cohort.parent, row["mask"])
        with Image.open(mask_path) as mask:
            data = np.asarray(mask)
            target = 16 if (data == 16).any() else 15
            ys, xs = np.nonzero(data == target)
            if not len(xs):
                continue
            width, height = mask.size
            crop_width = min(width, max(SIZE, round(width * .6)))
            crop_height = min(height, max(SIZE, round(height * .6)))
            if (crop_width, crop_height) == (width, height):
                continue
            left = int(np.clip(np.median(xs) - crop_width // 2, 0, width - crop_width))
            top = int(np.clip(np.median(ys) - crop_height // 2, 0, height - crop_height))
            box = (left, top, left + crop_width, top + crop_height)
            labels = np.asarray(mask.crop(box).resize((SIZE, SIZE), Image.Resampling.NEAREST),
                                dtype=np.int32)
        with Image.open(image_path) as image:
            rgb = np.asarray(image.crop(box).convert("RGB").resize(
                (SIZE, SIZE), Image.Resampling.BILINEAR), dtype=np.float32) / 255
        if (labels == target).any():
            crops.append((rgb, labels))
    return crops


def run(cohort, approval, checkpoint, output, wall_fp_penalty=0.0, max_wall_fp_ratio=None,
        fitting_weight_multiplier=1.0, native_utility_crops=False):
    tf.keras.utils.set_random_seed(112)
    sets, scene_domains = load_reviewed(cohort, approval)
    extra_crops = utility_context_crops(cohort.resolve()) if native_utility_crops else []
    train_rows = sets["train"] + extra_crops
    output.mkdir(mode=0o700, parents=True, exist_ok=False)
    model = tf.keras.models.load_model(checkpoint, compile=False, safe_mode=True)
    if not LAST_BLOCK <= {layer.name for layer in model.layers}:
        raise ValueError("Unexpected decoder schema")
    for layer in model.layers:
        layer.trainable = layer.name in LAST_BLOCK
    base_weights = model.get_weights()
    counts = np.zeros(NUM_CLASSES, dtype=np.int64)
    for _, labels in train_rows:
        valid = labels != IGNORE
        counts += np.bincount(labels[valid], minlength=NUM_CLASSES)
    if np.any(counts[list(TARGETS)] == 0):
        raise ValueError("A target class is missing from training")
    weight_values = np.sqrt(counts.max() / np.maximum(counts, 1)).clip(1, 6)
    weight_values[16] *= fitting_weight_multiplier
    weights = tf.constant(weight_values, dtype=tf.float32)
    optimizer = tf.keras.optimizers.Adam(learning_rate=3e-4)

    @tf.function
    def step(rgb, labels):
        valid = labels != IGNORE
        safe = tf.where(valid, labels, 0)
        sample_weight = tf.where(valid, tf.gather(weights, safe), 0.0)
        with tf.GradientTape() as tape:
            predictions = model(rgb, training=True)
            loss = tf.keras.losses.sparse_categorical_crossentropy(safe, predictions)
            objective = tf.math.divide_no_nan(
                tf.reduce_sum(loss * sample_weight), tf.reduce_sum(sample_weight),
            )
            if wall_fp_penalty:
                # The ground-truth mask marks other known classes. Unlabeled
                # pixels provide no evidence for or against the wall class.
                other = valid & (safe != 10)
                not_wall = tf.clip_by_value(1.0 - predictions[..., 10], 1e-6, 1.0)
                cost = tf.where(other, -tf.math.log(not_wall), 0.0)
                objective += wall_fp_penalty * tf.math.divide_no_nan(
                    tf.reduce_sum(cost), tf.reduce_sum(tf.cast(other, tf.float32)),
                )
        variables = model.trainable_variables
        optimizer.apply_gradients(zip(tape.gradient(objective, variables), variables))
        return objective

    baseline_val = metrics(model, sets["val"])
    baseline_wall_fp = baseline_val["class_metrics"][10]["false_positive_pixels"]
    wall_fp_cap = None if max_wall_fp_ratio is None else baseline_wall_fp * max_wall_fp_ratio
    best_key = None
    best, history = None, []
    rng = np.random.default_rng(112)
    for epoch in range(1, EPOCHS + 1):
        order = rng.permutation(len(train_rows))
        losses = []
        for start in range(0, len(order), BATCH_SIZE):
            selected = [train_rows[i] for i in order[start:start + BATCH_SIZE]]
            images, labels = map(np.stack, zip(*selected))
            losses.append(float(step(images, labels)))
        if not np.isfinite(losses).all():
            raise ValueError("Nonfinite training loss")
        validation = metrics(model, sets["val"])
        score = validation["macro_iou_four_targets"]
        wall_fp = validation["class_metrics"][10]["false_positive_pixels"]
        allowed = wall_fp_cap is None or wall_fp <= wall_fp_cap
        history.append({
            "epoch": epoch, "train_loss": float(np.mean(losses)), "validation_macro_iou": score,
            "validation_wall_false_positive_pixels": wall_fp, "validation_wall_guard_passed": allowed,
        })
        print(json.dumps(history[-1]), flush=True)
        # If every epoch exceeds the guard, retain the least false-positive
        # candidate for analysis and explicitly record the failed guard.
        key = (allowed, score if allowed else -wall_fp)
        if best_key is None or key > best_key:
            best, best_key = model.get_weights(), key
            best_epoch = epoch
    if not any(not np.array_equal(a, b) for a, b in zip(base_weights, best)):
        raise ValueError("Optimizer did not change any checkpoint weights")

    model.set_weights(best)
    candidate = output / "round112-candidate.keras"
    model.save(candidate)
    candidate_val = metrics(model, sets["val"])
    candidate_test = metrics(model, sets["test"])
    model.set_weights(base_weights)
    baseline_test = metrics(model, sets["test"])
    (output / "report.json").write_text(json.dumps({
        "training_performed": True, "production_approved": False,
        "scope": "Small real-photo crop pilot. Metrics cover only labeled pixels at 320px. "
                 "The source-held-out test remained out of optimization and epoch selection.",
        "checkpoint_sha256": digest(checkpoint), "candidate_sha256": digest(candidate),
        "cohort_sha256": digest(cohort), "review_sha256": digest(approval),
        "split_images": {name: len(items) for name, items in sets.items()},
        "source_domains": scene_domains, "optimizer_updates": int(optimizer.iterations),
        "epochs": history, "selected_epoch": best_epoch,
        "wall_fp_penalty": wall_fp_penalty, "validation_wall_fp_cap": wall_fp_cap,
        "validation_wall_guard_passed": best_key[0],
        "fitting_weight_multiplier": fitting_weight_multiplier,
        "additional_training_crops": len(extra_crops),
        "validation": {"baseline": baseline_val, "candidate": candidate_val},
        "test": {"baseline": baseline_test, "candidate": candidate_test},
    }, indent=2) + "\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("cohort", "approval", "checkpoint", "output"):
        parser.add_argument(name, type=Path)
    parser.add_argument("--wall-fp-penalty", type=float, default=0.0)
    parser.add_argument("--max-wall-fp-ratio", type=float)
    parser.add_argument("--fitting-weight-multiplier", type=float, default=1.0)
    parser.add_argument("--native-utility-crops", action="store_true")
    args = parser.parse_args()
    if (not np.isfinite(args.wall_fp_penalty) or args.wall_fp_penalty < 0
            or args.max_wall_fp_ratio is not None
            and (not np.isfinite(args.max_wall_fp_ratio) or args.max_wall_fp_ratio < 0)):
        parser.error("Wall false-positive penalty and cap ratio must be finite and nonnegative")
    if not np.isfinite(args.fitting_weight_multiplier) or args.fitting_weight_multiplier <= 0:
        parser.error("Fitting weight multiplier must be finite and positive")
    run(**vars(args))
