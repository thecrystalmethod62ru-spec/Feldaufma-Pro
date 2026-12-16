"""Append privacy-cropped manual training masks to the unchanged round 112 splits."""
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
ALLOWED = {4, 9, 10, 18, 21}


def checksum(path):
    with path.open("rb") as stream:
        return sha256(stream.read()).hexdigest()


def draw_sample(data, source, plan, photo_path, mask_path):
    with Image.open(BytesIO(data)) as original:
        rgb = ImageOps.exif_transpose(original).convert("RGB")
    width, height = rgb.size
    ref_width, ref_height = source["preview_size"]
    left, top, right, bottom = plan["crop"]
    if (list(rgb.size) != source["dimensions"]
            or abs(width * ref_height - height * ref_width) > max(width, height)
            or not (0 <= left < right <= ref_width and 0 <= top < bottom <= ref_height)):
        raise ValueError("Invalid source geometry or reviewed crop")

    def native(point):
        x, y = point
        return round(x * width / ref_width), round(y * height / ref_height)

    box = (*native((left, top)), *native((right, bottom)))
    mask = Image.new("L", rgb.size, IGNORE)
    draw = ImageDraw.Draw(mask)
    for label, polygon in plan["polygons"]:
        if label not in ALLOWED or len(polygon) < 3 or any(
            not (left <= x < right and top <= y < bottom) for x, y in polygon
        ):
            raise ValueError("Invalid reviewed polygon")
        draw.polygon([native(point) for point in polygon], fill=label)
    crop = rgb.crop(box)
    Image.frombytes("RGB", crop.size, crop.tobytes()).save(photo_path, quality=94)
    mask.crop(box).save(mask_path)
    return {i: count for i, count in enumerate(mask.histogram()) if i != IGNORE and count}


def expand(base, archive_dir, source_pins, annotation_file, output):
    original = json.loads((base / "cohort.json").read_text())
    pins = json.loads(source_pins.read_text())
    annotations = json.loads(annotation_file.read_text())
    rows = original["samples"]
    identities = {sha for row in rows for sha in row["source_identities"]}
    ids = {row["id"] for row in rows}
    training_groups = {row["group"] for row in rows if row["split"] == "train"}
    if len(training_groups) != 1:
        raise ValueError("Expected the original single-source training cohort")
    output.mkdir(mode=0o700, parents=True, exist_ok=False)
    for row in rows:
        for key in ("image", "mask"):
            filename = row[key]
            if Path(filename).name != filename or checksum(base / filename) != row[f"{key}_sha256"]:
                raise ValueError("The original reviewed file changed")
            copyfile(base / filename, output / filename)
    for name, annotation in annotations.items():
        pin = pins[name]
        path = archive_dir / pin["source_archive"]
        if (not re.fullmatch(r"tiefbau_\d{4}", name) or name in ids or pin["source_sha256"] in identities
                or path.parent.resolve() != archive_dir.resolve()
                or pin["prior_id_candidates"] != [name]):
            raise ValueError("Duplicate or unexpected source identity")
        with ZipFile(path) as archive:
            data = archive.read(archive.infolist()[pin["member_index"]])
        if sha256(data).hexdigest() != pin["source_sha256"]:
            raise ValueError("The pinned original changed")
        photo, mask = output / f"{name}.jpg", output / f"{name}.png"
        pixels = draw_sample(data, pin, annotation, photo, mask)
        rows.append({
            "id": name, "group": next(iter(training_groups)), "split": "train",
            "image": photo.name, "mask": mask.name, "class_pixels": pixels,
            "source_identities": [pin["source_sha256"]],
            "image_sha256": checksum(photo), "mask_sha256": checksum(mask),
        })
        ids.add(name)
        identities.add(pin["source_sha256"])
    (output / "cohort.json").write_text(json.dumps({
        "scope": "Expanded round 113 training set, with unchanged round 112 validation and test images.",
        "round112_cohort_sha256": checksum(base / "cohort.json"),
        "annotations_sha256": checksum(annotation_file), "samples": rows,
    }, indent=2) + "\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("base", "archive_dir", "source_pins", "annotation_file", "output"):
        parser.add_argument(name, type=Path)
    expand(**vars(parser.parse_args()))
