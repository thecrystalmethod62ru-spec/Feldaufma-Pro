"""Offline preflight for local annotation ZIPs. Never grants training approval."""
import argparse
import io
import json
from pathlib import Path
from zipfile import ZipFile

import numpy as np
from PIL import Image

from dataset import IGNORE
from rasterize import rasterize
from scene_annotation import decode_verified, find_sources, digest, is_sha, load_review_report, scene_draft


def check(condition, message):
    if not condition:
        raise ValueError(message)


def read_member(archive, name):
    check(archive.getinfo(name).file_size <= 32 * 1024**2, "Oversized draft member")
    return archive.read(name)


def inspect_row(archive, row, kind, queue):
    source = row["source_sha256"]
    scene = kind == "scene_draft"
    pixels = row["pixel_sha256" if scene else "oriented_rgb_sha256"]
    check(is_sha(source) and is_sha(pixels), "Invalid image identity")
    w, h = row["width"], row["height"]
    check(all(type(n) is int and n > 0 for n in (w, h)) and w*h <= 40_000_000,
          "Invalid draft dimensions")
    if scene:
        check(source in queue, "Scene missing from proposal report")
        expected = scene_draft(queue[source], row["annotator"], row["polygons"],
                               row["vertices"], row["active_class"], row.get("trace_tool", "polygon"))
        check(row == expected and not row["vertices"], "Stale or unfinished scene draft")
        polygons = expected["polygons"]
    else:
        test = kind == "unreviewed_evaluation_candidate"
        if test:
            check(row["intended_split"] == "test" and row["commercial_evaluation_authorized"] is False
                  and row["annotation_method"] == "manual_without_model_predictions",
                  "Expected an independent evaluation draft")
        polygons = [(p["polygon_xy"], p["class_id"]) for p in row["polygons"]]
        # Share coordinate and class validation with the annotation editor.
        scene_draft(dict(row, pixel_sha256=pixels), "audit", polygons, [], IGNORE)
    mask = np.full((h, w), IGNORE, dtype=np.uint8)
    for points, label in polygons:
        rasterize(mask, points, label)
    totals = {str(i): int(n) for i, n in enumerate(np.bincount(mask.ravel()))
              if n and i != IGNORE}
    check(totals, "No labelled pixels")
    if not scene:
        raw = read_member(archive, row["mask_file" if test else "draft_mask"])
        check(digest(raw) == row["mask_sha256" if test else "draft_mask_sha256"],
              "Mask checksum mismatch")
        with Image.open(io.BytesIO(raw)) as image:
            check(image.format == "PNG" and image.size == (w, h) and image.mode == "L"
                  and image.n_frames == 1 and np.array_equal(mask, np.asarray(image)),
                  "Mask and polygons disagree")
        declared = row["labelled_pixels"]
        check(declared == (sum(totals.values()) if type(declared) is int else totals),
              "Incorrect labelled pixel counts")
    return {"source_sha256": source, "pixel_sha256": pixels, "kind": kind, "width": w, "height": h,
            "labelled_pixels": totals, "training_eligible": False}


def audit(paths, queue=None, originals=None):
    results, sources, pixels = [], set(), set()
    for path in paths:
        with ZipFile(path) as archive:
            names = archive.namelist()
            check(len(names) == len(set(names)), "Duplicate ZIP member")
            files = sorted(n for n in names if n.lower().endswith(".json"))
            check(files, "Missing draft JSON")
            for name in files:
                data = json.loads(read_member(archive, name))
                kind = data["status"]
                check(data["schema_version"] == 1 and data["training_eligible"] is False
                      and kind in ("scene_draft", "unreviewed_evaluation_candidate",
                                   "unreviewed_utility_polygon_draft"), "Expected unapproved drafts")
                rows = data["samples"] if kind == "unreviewed_utility_polygon_draft" else [data]
                check(isinstance(rows, list) and rows, "Empty draft batch")
                for row in rows:
                    item = inspect_row(archive, row, kind, queue or {})
                    check(item["source_sha256"] not in sources and item["pixel_sha256"] not in pixels,
                          "Repeated source or decoded image in draft selection")
                    sources.add(item["source_sha256"])
                    pixels.add(item["pixel_sha256"])
                    results.append(item)
    check(results, "Missing draft archives")
    if originals is not None:
        # Full-resolution utility photographs exceed the scene queue limit.
        files = find_sources(originals, results, max_bytes=32 * 1024**2)
        for item in results:
            decode_verified(files[item["source_sha256"]].read_bytes(), item).close()
    return {"status": "draft_consistency_only", "training_eligible_count": 0,
            "original_images_verified": originals is not None, "drafts": results}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archives", type=Path, nargs="+")
    parser.add_argument("--proposals", type=Path)
    parser.add_argument("--originals", type=Path)
    args = parser.parse_args()
    report = load_review_report(args.proposals) if args.proposals else {}
    print(json.dumps(audit(args.archives, report, args.originals), indent=2))
