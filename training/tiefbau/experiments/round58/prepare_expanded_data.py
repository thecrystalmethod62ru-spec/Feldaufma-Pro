"""Reassemble Actions shards and build a paired procedural-plus-recovery dataset."""
import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path
import shutil
from zipfile import ZipFile

import numpy as np
from PIL import Image

FILE_ROLES = ("image", "mask", "fitting_family_mask", "fitting_instance_mask")
COUNTS = {"train": 80, "val": 10, "test": 10}


def write_json(path, value):
    path.write_text(json.dumps(value, indent=2) + "\n")


def prepare(shards, pilot, output, target_image=None):
    output.mkdir()
    rows, archive_hashes, files = [], {}, set()
    header = None
    for index in range(10):
        archive = shards / f"original-synthetic-shard-{index}.zip"
        archive_hashes[archive.name] = hashlib.sha256(archive.read_bytes()).hexdigest()
        with ZipFile(archive) as source:
            data = json.loads(source.read(f"manifest-{index}.json"))
            chunk = data.pop("samples")
            if header is not None and data != header:
                raise ValueError(f"Inconsistent shard schema: {index}")
            header = data
            if Counter(row["split"] for row in chunk) != {"train": 8, "val": 1, "test": 1}:
                raise ValueError(f"Incomplete 100-image shard: {index}")
            for row in chunk:
                for role in FILE_ROLES:
                    name = Path(row[role])
                    if (name.is_absolute() or len(name.parts) != 2 or ".." in name.parts
                            or name.suffix != ".png" or name in files):
                        raise ValueError(f"Invalid or duplicate shard path: {name}")
                    files.add(name)
                    destination = output / name
                    destination.parent.mkdir(exist_ok=True)
                    destination.write_bytes(source.read(name.as_posix()))
            rows.extend(chunk)
    rows.sort(key=lambda row: row["image"])
    if Counter(row["split"] for row in rows) != COUNTS:
        raise ValueError("Unexpected merged split counts")
    coverage = {part: Counter() for part in COUNTS}
    for row in rows:
        with Image.open(output / row["image"]) as image, Image.open(output / row["mask"]) as mask:
            image.load()
            if image.size != mask.size or mask.mode != "L":
                raise ValueError("Invalid generated pair")
            labels = np.asarray(mask)
            present = set(np.unique(labels).tolist()) - {255}
            if present != set(row["visible_classes"]) or len(present) < 3 or max(present) >= 23:
                raise ValueError(f"Inconsistent generated labels: {row['mask']}")
            coverage[row["split"]].update(present)
        with Image.open(output / row["fitting_family_mask"]) as family, Image.open(
                output / row["fitting_instance_mask"]) as instances:
            if family.mode != "L" or instances.mode != "L":
                raise ValueError("Fitting masks must use integer grayscale IDs")
            family_ids, instance_ids = np.asarray(family), np.asarray(instances)
        if family_ids.shape != labels.shape or instance_ids.shape != labels.shape:
            raise ValueError("Unaligned fitting masks")
        known = instance_ids != 255
        if not np.array_equal(family_ids != 255, known) or np.any(~np.isin(labels[known], (12, 13, 14, 15, 16, 17))):
            raise ValueError("Fitting annotations conflict with semantic labels")
        inventory = {int(key): item for key, item in row["fitting_instances"].items()}
        if not set(np.unique(instance_ids[known])) <= set(inventory):
            raise ValueError("Fitting instance missing from manifest")
        for identifier, item in inventory.items():
            pixels = instance_ids == identifier
            if int(pixels.sum()) != item["visible_pixels"] or np.any(family_ids[pixels] != item["family_id"]):
                raise ValueError("Inconsistent fitting family or visible pixel count")
    write_json(output / "manifest.json", {**header, "samples": rows})
    earlier = [
        row for row in json.loads((pilot / "manifest.json").read_text())["samples"]
        if row["source_type"] == "synthetic_generated_reviewed"
    ]
    if len(earlier) != 5 or any(row["split"] != "train" for row in earlier):
        raise ValueError("Expected five recovered training-only pairs")
    for row in earlier:
        for role in ("image", "mask"):
            name = Path(row[role])
            if name.is_absolute() or len(name.parts) != 2 or ".." in name.parts or name in files:
                raise ValueError(f"Invalid recovered pair path: {name}")
            files.add(name)
            shutil.copyfile(pilot / name, output / name)
    added = earlier
    if target_image is not None:
        annotation_root = Path(__file__).parent
        target_mask = annotation_root / "targeted-fitting-mask.png"
        annotation = json.loads((annotation_root / "targeted-fitting-annotation.json").read_text())
        for role, source, name in (
            ("source_image", target_image, "images/targeted_fitting.png"),
            ("mask", target_mask, "masks/targeted_fitting.png"),
        ):
            data = source.read_bytes()
            if hashlib.sha256(data).hexdigest() != annotation[f"{role}_sha256"]:
                raise ValueError(f"Different targeted scene bytes: {source.name}")
            (output / name).write_bytes(data)
        added = earlier + [
            dict(image="images/targeted_fitting.png", mask="masks/targeted_fitting.png",
                 split="train", site_group="round58_targeted_generated_fitting",
                 source_type="synthetic_generated_reviewed", commercial_training_authorized=True,
                 rights_record="project-generated synthetic image and project pixel mask")
        ]
    write_json(output / "manifest-mixed.json", {**header, "samples": rows + added})
    write_json(output / "coverage.json", {
        "procedural_split_images": COUNTS, "restored_train_images_added": len(earlier),
        "targeted_train_images_added": len(added) - len(earlier),
        "procedural_images_containing_class": {
            split: dict(sorted(counter.items())) for split, counter in coverage.items()
        },
        "shard_archive_sha256": archive_hashes,
    })


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("shards", "pilot", "output"):
        parser.add_argument(name, type=Path)
    parser.add_argument("--target-image", type=Path)
    prepare(**vars(parser.parse_args()))
