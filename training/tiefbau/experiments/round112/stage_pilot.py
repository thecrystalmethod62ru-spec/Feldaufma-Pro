"""Build the private round 112 ground-crop cohort from round 111 source hashes."""
import argparse
from contextlib import ExitStack
from hashlib import sha256
from io import BytesIO
import json
from pathlib import Path
import sys
from zipfile import ZipFile

import numpy as np
from PIL import Image, ImageDraw, ImageOps

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
from dataset import IGNORE, NUM_CLASSES, diagnostic_originals, digest


def stage(checkpoint, archives, plan_path, output):
    output.mkdir(mode=0o700, parents=True, exist_ok=False)
    plan = json.loads(plan_path.read_text())
    excluded = diagnostic_originals()
    prepared = []
    seen = set()
    members = {}
    with ExitStack() as stack:
        bundle = stack.enter_context(ZipFile(checkpoint))
        rows = {r["id"]: r for r in json.loads(bundle.read("draft-index.json"))["samples"]}
        for split in ("train", "val", "test"):
            for name, crop in plan[split].items():
                row = rows[name]
                if "visual_source_match" in row:
                    original = row["visual_source_match"]
                    path = archives / "source" / original["source_archive"]
                    if path not in members:
                        members[path] = stack.enter_context(ZipFile(path))
                    source = members[path]
                    data = source.read(source.infolist()[original["member_index"]])
                    expected_sha = original["source_sha256"]
                else:
                    path, = archives.glob(f'Tiefbau_round{row["round"]}_*.zip')
                    if path not in members:
                        members[path] = stack.enter_context(ZipFile(path))
                    data = members[path].read(f"quarantine/images/{name}.jpg")
                    expected_sha = row["image_sha256"]
                identities = {expected_sha, row.get("image_sha256"), row.get("source_sha256")} - {None}
                if sha256(data).hexdigest() != expected_sha or identities & excluded or identities & seen:
                    raise ValueError(f"{name}: mismatched, duplicate or excluded source")
                seen.update(identities)
                mask_data = bundle.read(row["mask"])
                if sha256(mask_data).hexdigest() != row["mask_sha256"]:
                    raise ValueError(f"{name}: mask hash mismatch")
                photo_name, mask_name = f"{name}.jpg", f"{name}.png"
                with Image.open(BytesIO(data)) as original_image, Image.open(BytesIO(mask_data)) as original_mask:
                    photo = ImageOps.exif_transpose(original_image).convert("RGB")
                    mask = original_mask.copy()
                ref_width, ref_height, left, top, right, bottom = crop
                width, height = photo.size
                if (photo.size != mask.size or mask.mode != "L"
                        or abs(ref_width * height - ref_height * width) > max(width, height)
                        or not (0 <= left < right <= ref_width and 0 <= top < bottom <= ref_height)):
                    raise ValueError(f"{name}: invalid aligned crop")

                def native(point):
                    x, y = point
                    return round(x * width / ref_width), round(y * height / ref_height)

                for label, polygon in plan["add_polygons"].get(name, []):
                    if label not in {9, 10} or len(polygon) < 3 or any(
                        not (left <= x < right and top <= y < bottom) for x, y in polygon
                    ):
                        raise ValueError(f"{name}: invalid trench polygon")
                    extra = Image.new("1", photo.size)
                    ImageDraw.Draw(extra).polygon([native(point) for point in polygon], fill=1)
                    # Preserve existing positive labels where the two review passes intersect.
                    intersection = np.asarray(extra) & (np.asarray(mask) == IGNORE)
                    mask.paste(label, (0, 0, width, height), Image.fromarray(intersection))
                box = (*native((left, top)), *native((right, bottom)))
                photo = photo.crop(box)
                Image.frombytes("RGB", photo.size, photo.tobytes()).save(output / photo_name, quality=94)
                cropped = mask.crop(box)
                counts = {i: count for i, count in enumerate(cropped.histogram()) if count and i != IGNORE}
                if not counts or max(counts) >= NUM_CLASSES:
                    raise ValueError(f"{name}: invalid cropped label values")
                cropped.save(output / mask_name)
                prepared.append({
                    "id": name, "split": split, "image": photo_name, "mask": mask_name,
                    "source_identities": sorted(identities),
                    "group": plan["groups"][name],
                    "image_sha256": digest(output / photo_name),
                    "mask_sha256": digest(output / mask_name), "class_pixels": counts,
                })
    if any(len({r["split"] for r in prepared if r["group"] == group}) > 1
           for group in {r["group"] for r in prepared}):
        raise ValueError("A scene group spans multiple splits")
    (output / "cohort.json").write_text(json.dumps({
        "scope": "Private partial-label pilot. Review crop pixels before fitting.",
        "plan_sha256": digest(plan_path), "samples": prepared,
    }, indent=2) + "\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("checkpoint", "archives", "plan_path", "output"):
        parser.add_argument(name, type=Path)
    stage(**vars(parser.parse_args()))
