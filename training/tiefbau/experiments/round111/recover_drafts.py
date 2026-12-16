"""Reassemble rounds 104–110 in a private directory without promoting drafts."""
import argparse
from collections import Counter
import hashlib
from io import BytesIO
import json
from pathlib import Path, PurePosixPath
import re
from zipfile import ZipFile

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
TAXONOMY = json.loads((ROOT / "classes.json").read_text())
CLASS_IDS = {row["id"] for row in TAXONOMY["classes"]}
IGNORE = TAXONOMY["ignore_id"]
IMAGE_EXTENSIONS = {".jpg", ".jpeg", ".png", ".webp"}


def sha(data):
    return hashlib.sha256(data).hexdigest()


def file_sha(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def metadata(data):
    return json.loads(data)


def checked_zip(path, checksums):
    if not path.is_file():
        raise FileNotFoundError(path)
    checksums[path.name] = file_sha(path)
    return ZipFile(path)


def index_round104(source, checksums):
    with checked_zip(source / "Tiefbau_draft_masks_round104.zip", checksums) as archive:
        index = metadata(archive.read("draft_index.json"))
        by_id = {row["id"]: row for row in index["samples"]}
        if len(by_id) != len(index["samples"]):
            raise ValueError("Duplicate photo ID in the round 104 registry")
        for record in index["mask_records"]:
            row = by_id[record["id"]]
            if record["image_sha256"] != row["sha256"]:
                raise ValueError(f'Photo hash disagrees with registry: {record["id"]}')
            yield {
                "id": record["id"], "round": 104, "image_sha256": row["sha256"],
                "source_sha256": None, "dimensions": [row["width"], row["height"]],
                "scene_hint": row["provisional_series"], "prior_id_candidate": None,
                "mask_sha256": record["mask_sha256"],
            }, archive.read(record["mask"]), None


def recovered_rounds(source, checksums):
    origins = {}
    for cycle in range(106, 111):
        path, = source.glob(f"Tiefbau_round{cycle}_*.zip")
        with checked_zip(path, checksums) as archive:
            report = metadata(archive.read(f"round{cycle}_report.json"))
            if cycle == 106:
                origins = {row["candidate_id"][-4:]: row for row in report["rows"]}
            records = report.get("drafts", report.get("rows"))
            if records is None:
                records = []
                for member in archive.namelist():
                    stub = PurePosixPath(member)
                    if stub.suffix == ".jpg" and stub.parent.name == "images":
                        name = stub.stem
                        image = archive.read(member)
                        mask = archive.read(f"quarantine/masks/{name}.png")
                        # Round 107 only has aggregate checksums/counts. Record the
                        # observed hashes, with this distinction in the manifest.
                        records.append({
                            "id": name, "image_sha256": sha(image),
                            "mask_sha256": sha(mask),
                            "checksum_basis": "computed_from_archive",
                        })
            for record in records:
                name = record["id"]
                original = origins[name[-4:]]
                if record.get("source_sha256", original["source_sha256"]) != original["source_sha256"]:
                    raise ValueError(f"Original hash disagrees with round 106: {name}")
                yield {
                    "id": name, "round": cycle, "image_sha256": record["image_sha256"],
                    "source_sha256": original["source_sha256"],
                    "dimensions": original["dimensions"],
                    "scene_hint": None, "prior_id_candidate": original["prior_id"],
                    "mask_sha256": record["mask_sha256"],
                    "checksum_basis": record.get("checksum_basis", "previous_report"),
                }, archive.read(f"quarantine/masks/{name}.png"), archive.read(
                    f"quarantine/images/{name}.jpg"
                )


def inspect_mask(data, record):
    if sha(data) != record["mask_sha256"]:
        raise ValueError(f'Mask hash mismatch: {record["id"]}')
    with Image.open(BytesIO(data)) as mask:
        if mask.format != "PNG" or mask.mode != "L" or list(mask.size) != record["dimensions"]:
            raise ValueError(f'Mask format or dimensions mismatch: {record["id"]}')
        counts = {i: count for i, count in enumerate(mask.histogram()) if count}
    if set(counts) - (CLASS_IDS | {IGNORE}) or not set(counts) & CLASS_IDS:
        raise ValueError(f'Invalid class values: {record["id"]}')
    return counts


def inspect_photo(data, expected_size):
    with Image.open(BytesIO(data)) as image:
        if list(image.size) != expected_size:
            raise ValueError("Photo dimensions differ from mask")
        image.load()
        has_metadata = bool(image.getexif()) or any(
            key not in {"jfif", "jfif_version", "jfif_unit", "jfif_density"}
            for key in image.info
        )
        return has_metadata, sha(image.convert("RGB").tobytes())


def match_originals(archives, wanted):
    for path in archives:
        with ZipFile(path) as archive:
            for member in archive.infolist():
                if PurePosixPath(member.filename).suffix.lower() not in IMAGE_EXTENSIONS:
                    continue
                data = archive.read(member)
                digest = sha(data)
                if digest in wanted:
                    yield digest, data


def write_json(path, data):
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def assemble(source, output, photo_archives):
    output.mkdir(mode=0o700, parents=True, exist_ok=False)
    masks = output / "masks"
    masks.mkdir()
    checksums = {}
    mask_audit = source / "Tiefbau_round105_mask_audit.json"
    previous_audit = metadata(mask_audit.read_bytes())
    checksums[mask_audit.name] = file_sha(mask_audit)
    if file_sha(source / "Tiefbau_draft_masks_round104.zip") != previous_audit["archive_sha256"]:
        raise ValueError("Round 104 ZIP differs from the round 105 audit")

    drafts = list(index_round104(source, checksums)) + list(recovered_rounds(source, checksums))
    needed = {row["image_sha256"] for row, _, photo in drafts if photo is None}
    matched = dict(match_originals(photo_archives, needed))
    seen_images = {}
    seen_pixels = {}
    records = []
    duplicate_ids = {}
    provisional_collisions = []
    registry_ids = {row["id"] for row, _, _ in drafts if row["round"] == 104}
    for row, mask, photo in drafts:
        name = row["id"]
        if not re.fullmatch(r"(?:tiefbau|r10[6-9]|r110)_\d{4}", name):
            raise ValueError("Unexpected draft ID")
        counts = inspect_mask(mask, row)
        photo = photo if photo is not None else matched.get(row["image_sha256"])
        state = "matching_photo_unavailable"
        pixel_hash = None
        if photo is not None:
            if sha(photo) != row["image_sha256"]:
                raise ValueError(f"Photo hash mismatch: {name}")
            has_metadata, pixel_hash = inspect_photo(photo, row["dimensions"])
            state = "photo_needs_metadata_cleanup" if has_metadata else "visual_review_pending"
        if row["prior_id_candidate"] in registry_ids:
            provisional_collisions.append([name, row["prior_id_candidate"]])
        pixel_key = (tuple(row["dimensions"]), pixel_hash)
        previous = seen_images.get(row["image_sha256"]) or seen_pixels.get(pixel_key)
        if previous is not None:
            if previous["mask_sha256"] != row["mask_sha256"]:
                raise ValueError(f'Duplicate photo has conflicting masks: {previous["id"]} and {name}')
            duplicate_ids[name] = previous["id"]
            continue
        masks.joinpath(f"{name}.png").write_bytes(mask)
        row.update({
            "mask": f"masks/{name}.png", "class_pixels": counts,
            "photo_status": state, "split": "quarantine", "training_eligible": False,
        })
        records.append(row)
        seen_images[row["image_sha256"]] = row
        if pixel_hash is not None:
            seen_pixels[pixel_key] = row
    summary = {
        "drafts": len(records), "round_counts": dict(Counter(row["round"] for row in records)),
        "photo_status": dict(Counter(row["photo_status"] for row in records)),
        "supported_classes": sorted({c for row in records for c in row["class_pixels"] if c != IGNORE}),
        "duplicate_ids": duplicate_ids, "provisional_id_collisions": provisional_collisions,
    }
    write_json(output / "draft-index.json", {
        "status": "quarantine_only", "training_performed": False,
        "archive_sha256": checksums, "summary": summary, "samples": records,
    })
    print(json.dumps(summary, indent=2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--photo-archive", type=Path, action="append", default=[])
    args = parser.parse_args()
    assemble(args.source, args.output, args.photo_archive)
