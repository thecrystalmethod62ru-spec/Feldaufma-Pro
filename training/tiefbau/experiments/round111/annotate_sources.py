"""Reproduce private partial masks from review polygons and pinned source photos."""
import argparse
from collections import defaultdict
from io import BytesIO
from pathlib import Path, PurePosixPath
from zipfile import ZipFile

from PIL import Image, ImageDraw, ImageOps

from recover_drafts import CLASS_IDS, IGNORE, metadata, sha, write_json


def render_annotations(annotations, recovery_archive, source_dir, output, private_crops):
    with ZipFile(recovery_archive) as archive:
        recovery = metadata(archive.read("round106_report.json"))
    sources = {row["candidate_id"]: row for row in recovery["rows"]}
    requested = defaultdict(dict)
    for row in metadata(annotations.read_bytes())["samples"]:
        origin = sources[row["candidate"]]
        requested[origin["source_archive"]][origin["source_sha256"]] = row

    output.mkdir(mode=0o700, parents=True, exist_ok=False)
    results = []
    for name, pending in requested.items():
        with ZipFile(source_dir / name) as archive:
            for member in archive.infolist():
                if PurePosixPath(member.filename).suffix.lower() not in {".jpg", ".jpeg", ".png"}:
                    continue
                data = archive.read(member)
                digest = sha(data)
                row = pending.pop(digest, None)
                if row is not None:
                    results.append(render_mask(data, row, digest, output, private_crops))
        if pending:
            raise ValueError(f"{len(pending)} reviewed originals missing in {name}")
    write_json(output / "new-drafts.json", {
        "status": "quarantine_only", "training_performed": False, "samples": results,
    })


def render_mask(data, row, digest, output, private_crops):
    with Image.open(BytesIO(data)) as original:
        rgb = ImageOps.exif_transpose(original).convert("RGB")
    width, height = rgb.size
    ref_width, ref_height = row["reference_size"]
    if abs(width * ref_height - height * ref_width) > max(width, height):
        raise ValueError("Reference aspect ratio differs from decoded photograph")
    mask = Image.new("L", rgb.size, IGNORE)
    draw = ImageDraw.Draw(mask)
    for class_id, polygon in row["polygons"]:
        if class_id not in CLASS_IDS or len(polygon) < 3 or any(
            not (0 <= x < ref_width and 0 <= y < ref_height) for x, y in polygon
        ):
            raise ValueError("Invalid annotation polygon")
        draw.polygon(
            [(round(x * width / ref_width), round(y * height / ref_height)) for x, y in polygon],
            fill=class_id,
        )
    name = f'r111_{row["candidate"][-4:]}'
    path = output / f"{name}.png"
    mask.save(path)
    result = {
        "id": name, "source_sha256": digest, "source_pixel_sha256": sha(rgb.tobytes()),
        "scene_cluster_hint": row["scene_cluster"], "size": list(rgb.size), "mask": path.name,
        "mask_sha256": sha(path.read_bytes()),
        "class_pixels": {i: count for i, count in enumerate(mask.histogram()) if count},
        "training_eligible": False, "split": "quarantine",
    }
    if private_crops:
        left, top, right, bottom = row["privacy_crop"]
        if not (0 <= left < right <= ref_width and 0 <= top < bottom <= ref_height):
            raise ValueError("Invalid privacy crop")
        box = (
            round(left * width / ref_width), round(top * height / ref_height),
            round(right * width / ref_width), round(bottom * height / ref_height),
        )
        crop = rgb.crop(box)
        clean = Image.frombytes("RGB", crop.size, crop.tobytes())
        crop_dir = output / "private-crops"
        crop_dir.mkdir(mode=0o700, exist_ok=True)
        photo_path = crop_dir / f"{name}.jpg"
        mask_path = crop_dir / f"{name}.png"
        clean.save(photo_path, quality=95)
        mask.crop(box).save(mask_path)
        result["privacy_crop"] = {
            "size": list(clean.size), "image_sha256": sha(photo_path.read_bytes()),
            "mask_sha256": sha(mask_path.read_bytes()), "metadata_copied": False,
            "visual_status": "review_required",
        }
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for argument in ("annotations", "recovery_archive", "source_dir", "output"):
        parser.add_argument(argument, type=Path)
    parser.add_argument("--private-crops", action="store_true")
    args = parser.parse_args()
    render_annotations(args.annotations, args.recovery_archive, args.source_dir, args.output, args.private_crops)
