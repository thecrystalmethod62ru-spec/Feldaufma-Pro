"""Local-only dataset validation; no uploads, downloads or external dependencies."""
import hashlib
import json
from pathlib import Path
import struct

CLASSES = json.loads(Path(__file__).with_name("classes.json").read_text(encoding="utf-8"))
NUM_CLASSES = len(CLASSES["classes"])
IGNORE = CLASSES["ignore_id"]

def local_path(root, value):
    if not isinstance(value, str) or not value:
        raise ValueError("Missing local file path")
    path = (root / value).resolve()
    if not path.is_relative_to(root) or not path.is_file():
        raise ValueError(f"File outside dataset or missing: {value}")
    return path

def digest(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()

def validate(manifest):
    manifest = Path(manifest).resolve()
    root = manifest.parent
    data = json.loads(manifest.read_text(encoding="utf-8"))
    if data.get("schema_version") != 1 or not isinstance(data.get("samples"), list):
        raise ValueError("Invalid manifest schema")
    sites, images, masks = {}, set(), set()
    groups = {s: [] for s in ("train", "val", "test")}
    for row in data["samples"]:
        split, site = row["split"], row["site_group"]
        if split not in groups or not isinstance(site, str) or not site.strip():
            raise ValueError("Invalid split or site group")
        if sites.setdefault(site, split) != split:
            raise ValueError("Site leakage between splits")
        if row.get("commercial_training_authorized") is not True or not str(row.get("rights_record", "")).strip():
            raise ValueError("Missing documented commercial training permission")
        assisted = row.get("reviewed_model_sha256")
        if assisted is not None:
            if split != "train" or not isinstance(assisted, str) or len(assisted)!=64 or any(c not in "0123456789abcdef" for c in assisted):
                raise ValueError("Model-assisted labels permitted only in training with valid model provenance")
        image, mask = local_path(root, row["image"]), local_path(root, row["mask"])
        if image.suffix.lower() not in (".jpg", ".jpeg", ".png") or mask.suffix.lower() != ".png":
            raise ValueError("Use JPEG/PNG images and grayscale PNG masks")
        if image == mask or image in masks or mask in masks or mask in images:
            raise ValueError("Reused or conflicting image/mask paths")
        h = digest(image)
        if h in images:
            raise ValueError("Duplicate image content")
        images.update((h, image))
        masks.add(mask)
        with mask.open("rb") as f:
            header = f.read(33)
        if len(header) != 33 or header[:8] != b"\x89PNG\r\n\x1a\n" or header[12:16] != b"IHDR":
            raise ValueError("Invalid mask PNG")
        w, h, depth, color = struct.unpack(">IIBB", header[16:26])
        if not w or not h or depth != 8 or color != 0:
            raise ValueError("Mask must be 8-bit grayscale, not RGB or palette")
        groups[split].append((str(image), str(mask)))
    if any(not rows for rows in groups.values()):
        raise ValueError("Require separate nonempty train, val and test sites")
    return groups

if __name__ == "__main__":
    import argparse
    parser = argparse.ArgumentParser()
    parser.add_argument("manifest")
    args = parser.parse_args()
    print({k: len(v) for k, v in validate(args.manifest).items()})
