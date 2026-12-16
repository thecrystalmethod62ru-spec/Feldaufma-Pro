"""Stage pinned public checks and the redacted owner fitting crop locally."""
import argparse
from hashlib import sha256
from io import BytesIO
import json
from pathlib import Path
import re
from shutil import copyfile
from zipfile import ZipFile

from PIL import Image, ImageDraw, ImageOps

IGNORE = 255
ALLOWED = {10, 14, 15, 16}


def file_sha(path):
    with path.open("rb") as stream:
        return sha256(stream.read()).hexdigest()


def stage_pair(data, source, plan, photo_path, mask_path, legacy=None):
    if sha256(data).hexdigest() != source["sha256"]:
        raise ValueError("Pinned photo digest differs")
    with Image.open(BytesIO(data)) as original:
        image = ImageOps.exif_transpose(original).convert("RGB")
    rw, rh = source["reference_size"]
    left, top, right, bottom = plan["crop"]
    width, height = image.size
    if (list(image.size) != source["size"] or abs(width * rh - height * rw) > max(width, height)
            or not (0 <= left < right <= rw and 0 <= top < bottom <= rh)):
        raise ValueError("Photo geometry does not match the reviewed crop")

    def native(point):
        x, y = point
        return round(x * width / rw), round(y * height / rh)

    if legacy is not None:
        if sha256(legacy).hexdigest() != source["mask_sha256"]:
            raise ValueError("Pinned legacy mask digest differs")
        with Image.open(BytesIO(legacy)) as loaded:
            if loaded.mode != "L" or loaded.size != image.size:
                raise ValueError("Legacy mask is not aligned")
            mask = loaded.copy()
    else:
        mask = Image.new("L", image.size, IGNORE)
        draw = ImageDraw.Draw(mask)
        for label, polygon in plan["polygons"]:
            if label not in ALLOWED or len(polygon) < 3 or any(
                not (left <= x < right and top <= y < bottom) for x, y in polygon
            ):
                raise ValueError("Invalid reviewed polygon")
            draw.polygon([native(point) for point in polygon], fill=label)
    rect = (*native((left, top)), *native((right, bottom)))
    cropped = image.crop(rect)
    Image.frombytes("RGB", cropped.size, cropped.tobytes()).save(photo_path, quality=94)
    mask.crop(rect).save(mask_path)
    return {
        "image": photo_path.name, "mask": mask_path.name,
        "image_sha256": file_sha(photo_path), "mask_sha256": file_sha(mask_path),
    }


def stage(plan_file, pins_file, public_sources, pe_legacy, owner_archive, owner_index, base, output):
    pins = json.loads(pins_file.read_text())
    plan = json.loads(plan_file.read_text())
    output.mkdir(mode=0o700, parents=True, exist_ok=False)
    fresh_dir = output / "fresh"
    fresh_dir.mkdir(mode=0o700)
    fresh = []
    commons_licenses = {"CC0-1.0", "CC-BY-2.0", "Public domain dedication"}
    for name, spec in plan.items():
        pin = pins[name]
        if (not re.fullmatch(r"[a-z0-9-]+", name) or pin["license"] not in commons_licenses
                or not pin["credit"] or not pin["source_page"]):
            raise ValueError("Explicit source rights and credit are required")
        image_path = public_sources / f"{name}.jpg"
        photo_path = fresh_dir / f"{name}.jpg"
        mask_path = fresh_dir / f"{name}.png"
        legacy = pe_legacy.read_bytes() if spec.get("legacy_mask") else None
        row = stage_pair(image_path.read_bytes(), pin, spec, photo_path, mask_path, legacy)
        row.update({"id": name, "domain": pin["domain"], "source_sha256": pin["sha256"]})
        fresh.append(row)
    (fresh_dir / "cohort.json").write_text(json.dumps({"samples": fresh}, indent=2) + "\n")

    training = output / "experiment"
    training.mkdir(mode=0o700)
    old = json.loads((base / "cohort.json").read_text())
    seen = {value for row in old["samples"] for value in row["source_identities"]}
    if seen.intersection(row["source_sha256"] for row in fresh):
        raise ValueError("New check overlaps training history")
    for row in old["samples"]:
        for key in ("image", "mask"):
            filename = row[key]
            if Path(filename).name != filename or file_sha(base / filename) != row[f"{key}_sha256"]:
                raise ValueError("Original split files were modified")
            copyfile(base / filename, training / filename)
    pin = pins["owner-fitting"]
    with ZipFile(owner_archive) as source, ZipFile(owner_index) as index:
        data = source.read(source.infolist()[pin["archive_member_index"]])
        mask = index.read("masks/tiefbau_0046.png")
    if pin["sha256"] in seen or pin["sha256"] in {row["source_sha256"] for row in fresh}:
        raise ValueError("Owner fitting overlaps a reviewed split")
    row = stage_pair(data, pin, pin, training / "owner-fitting.jpg", training / "owner-fitting.png", mask)
    row.update({
        "id": "owner-fitting", "split": "train", "group": "street-construction-source",
        "source_identities": [pin["sha256"]],
    })
    old["samples"].append(row)
    (training / "cohort.json").write_text(json.dumps({
        "round113_cohort_sha256": file_sha(base / "cohort.json"), "samples": old["samples"],
    }, indent=2) + "\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("plan_file", "pins_file", "public_sources", "pe_legacy", "owner_archive",
                 "owner_index", "base", "output"):
        parser.add_argument(name, type=Path)
    stage(**vars(parser.parse_args()))
