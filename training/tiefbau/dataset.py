"""Local-only dataset validation; no uploads, downloads or external dependencies."""
import hashlib
import json
from pathlib import Path
import struct

CLASSES = json.loads(Path(__file__).with_name("classes.json").read_text(encoding="utf-8"))
NUM_CLASSES = len(CLASSES["classes"])
IGNORE = CLASSES["ignore_id"]
DIAGNOSTIC_HOLDOUT = Path(__file__).with_name("real_photo_diagnostic_holdout_2026-12-14.json")


def diagnostic_originals():
    """Never use the already-inspected cohort as training data or blind evaluation."""
    data = json.loads(DIAGNOSTIC_HOLDOUT.read_text(encoding="utf-8"))
    rows = data.get("cohort")
    extra = data.get("additional_previously_inspected")
    if (data.get("schema_version") != 1 or not isinstance(rows, list) or not rows
            or not isinstance(extra, list) or not extra):
        raise ValueError("Invalid diagnostic photo exclusion inventory")
    originals = set()
    for row in rows + extra:
        sha = row.get("original_sha256") if isinstance(row, dict) else None
        if (not isinstance(sha, str) or len(sha) != 64 or set(sha) - set("0123456789abcdef")
                or sha in originals or row.get("training_eligible") is not False):
            raise ValueError("Invalid diagnostic photo exclusion identity")
        originals.add(sha)
    return originals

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

def validate_real_world(row,image,mask):
    """Require explicit independent review records tied to actual file bytes.
    A record is an attestation, not automatic proof of legal rights or accuracy.
    """
    review=row.get("real_world_review")
    if not isinstance(review,dict):raise ValueError("Missing real-world review record")
    if review.get("rights_status")!="reviewed_approved" or review.get("privacy_status")!="reviewed_approved" or review.get("label_status")!="independently_reviewed":
        raise ValueError("Real photo review incomplete")
    for key in ("rights_reviewer","label_reviewer","reviewed_at","license","source_page","author","rights_evidence"):
        if not isinstance(review.get(key),str) or not review[key].strip():
            raise ValueError("Missing real photo review provenance: "+key)
    if review["license"] not in ("CC0-1.0","CC-BY-2.0","CC-BY-2.5","CC-BY-3.0","CC-BY-4.0"):
        raise ValueError("Real photo license not allowed")
    image_sha = digest(image)
    if review.get("image_sha256")!=image_sha or review.get("mask_sha256")!=digest(mask):
        raise ValueError("Reviewed real photo or label bytes changed")
    if review.get("label_method") not in ("manual_independent","model_assisted_human_corrected"):
        raise ValueError("Unverified real photo labels")
    if review["label_method"]=="model_assisted_human_corrected":
        if row["split"]!="train" or row.get("reviewed_model_sha256") is None:
            raise ValueError("Assisted real photo labels require training-only model provenance")
    elif row.get("reviewed_model_sha256") is not None:
        raise ValueError("Manual independent labels must not use model proposals")
    if "source_image_id" in review:
        for key in ("source_image_id", "source_pixel_sha256"):
            sha = review.get(key)
            if not isinstance(sha, str) or len(sha) != 64 or set(sha) - set("0123456789abcdef"):
                raise ValueError("Invalid reviewed source image identity")
        annotator = review.get("annotator")
        if (not isinstance(annotator, str) or not annotator.strip()
                or annotator.strip().casefold() == review["label_reviewer"].strip().casefold()):
            raise ValueError("Source image requires a separate annotation reviewer")
    excluded = diagnostic_originals()
    # An exported PNG or crop can have different bytes from the original photo.
    if image_sha in excluded or review.get("source_image_id") in excluded:
        raise ValueError("Previously inspected diagnostic photo cannot be reused")

def source_keys(review, image_sha):
    """Keep original and delivered image identities distinct from pixel digests."""
    keys = {("bytes", image_sha)}
    for field, namespace in (("source_image_id", "bytes"), ("source_pixel_sha256", "pixels")):
        if value := review.get(field):
            keys.add((namespace, value))
    return keys


def validate(manifest):
    manifest = Path(manifest).resolve()
    root = manifest.parent
    data = json.loads(manifest.read_text(encoding="utf-8"))
    if data.get("schema_version") != 1 or not isinstance(data.get("samples"), list):
        raise ValueError("Invalid manifest schema")
    sites, source_splits, images, masks = {}, {}, set(), set()
    groups = {s: [] for s in ("train", "val", "test")}
    for row in data["samples"]:
        split, site = row["split"], row["site_group"]
        if split not in groups or not isinstance(site, str) or not site.strip():
            raise ValueError("Invalid split or site group")
        if sites.setdefault(site.strip().casefold(), split) != split:
            raise ValueError("Site leakage between splits")
        if row.get("commercial_training_authorized") is not True or not str(row.get("rights_record", "")).strip():
            raise ValueError("Missing documented commercial training permission")
        assisted = row.get("reviewed_model_sha256")
        if assisted is not None:
            if split != "train" or not isinstance(assisted, str) or len(assisted)!=64 or any(c not in "0123456789abcdef" for c in assisted):
                raise ValueError("Model-assisted labels permitted only in training with valid model provenance")
        image, mask = local_path(root, row["image"]), local_path(root, row["mask"])
        if row.get("source_type")=="real_world_reviewed" or "real_world_review" in row:
            validate_real_world(row,image,mask)
        elif str(row.get("source_type","")).startswith("real_world") or row.get("training_eligible") is False:
            raise ValueError("Quarantined real photos and unreviewed proposals are not datasets")
        if image.suffix.lower() not in (".jpg", ".jpeg", ".png") or mask.suffix.lower() != ".png":
            raise ValueError("Use JPEG/PNG images and grayscale PNG masks")
        if image == mask or image in masks or mask in masks or mask in images:
            raise ValueError("Reused or conflicting image/mask paths")
        h = digest(image)
        # Different crops/exports can have different stored bytes and site labels.
        for identity in source_keys(row.get("real_world_review", {}), h):
            if source_splits.setdefault(identity, split) != split:
                raise ValueError("Original photo identity overlaps dataset splits")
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
