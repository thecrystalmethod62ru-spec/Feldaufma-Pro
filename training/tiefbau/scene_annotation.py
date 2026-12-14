"""Generate offline bounding-box suggestions for the construction scene review queue."""

import argparse
import hashlib
import io
import json
import math
import re
from pathlib import Path

from PIL import Image, ImageOps

from dataset import CLASSES

MODEL_ID = "IDEA-Research/grounding-dino-tiny"
MODEL_REVISION = "a2bb814dd30d776dcf7e30523b00659f4f141c71"
MODEL_SHA256 = "1a2412ef99bd74bcd3c2a246fa1e48581f8889a1300c9051974741314fc042f3"
SCENE_SOURCE = "https://data.mendeley.com/datasets/xjm2czccx9/1"
SCENE_ARCHIVE_ID = "4c3c63ca-6d46-4130-979f-25d5db6b8ba7"
# Archive positions 44 and 73 are 3D illustrations identified on visual review.
SCENE_RENDER_PIXELS = {
    "e1ed8953992c00cb6ff42e12d5fca43ba7775d33e0fa53724f7bdb86de76b3b5",
    "e064620f93db0054e376345486fa924a53b9e74174c9cd1e82ab6beec2ea82c5",
}
PROMPTS = {
    "building facade": (1,),
    "concrete retaining wall": (2,),
    "road curb": (3,),
    "asphalt pavement": (4,),
    "paving stones": (5,),
    "crushed gravel": (6,),
    "sand bed": (7,),
    "exposed soil": (8,),
    "trench bottom": (9,),
    "trench wall": (10,),
    "trench edge": (11,),
    "excavation trench": (9, 10, 11),
    "open utility trench": (9, 10, 11),
    "ditch dug in road": (9, 10, 11),
    "earthen trench wall": (10,),
    "floor of trench": (9,),
    "electrical cable": (12,),
    "cable conduit": (13,),
    "water pipe": (14, 15),
    "pipe": (13, 14, 15),
    "pipe coupling": (16,),
    "pipe valve": (16,),
    "gate valve": (16,),
    "pipe flange": (16,),
    "electrofusion coupling": (16,),
    "corrugated cable duct": (13,),
    "bundle of electrical cables": (12,),
    "pipe elbow": (16,),
    "pipe tee fitting": (16,),
    "house service connection": (17,),
    "manhole cover": (18,),
    "person": (19,),
    "excavator": (20,),
    "construction equipment": (21,),
    "vegetation": (22,),
}
UTILITY_PROMPTS = tuple(
    phrase for phrase, ids in PROMPTS.items() if any(12 <= category <= 18 for category in ids)
)
TRENCH_PROMPTS = tuple(phrase for phrase, ids in PROMPTS.items() if any(9 <= n <= 11 for n in ids))
MAX_IMAGES = 73
MAX_IMAGE_BYTES = 4_000_000
IMAGE_EXTENSIONS = {".jpg", ".jpeg", ".png", ".webp"}
REPORT_STATUS = "unreviewed_scene_box_suggestions"


def digest(value):
    return hashlib.sha256(value).hexdigest()


def is_sha(value):
    return isinstance(value, str) and re.fullmatch(r"[a-f0-9]{64}", value) is not None


def read_queue(raw):
    queue = json.loads(raw)
    if (queue.get("schema_version") != 1
            or queue.get("status") != "annotation_queue_not_training_data"
            or queue.get("source_url") != SCENE_SOURCE or queue.get("archive_id") != SCENE_ARCHIVE_ID
            or queue.get("production_approved") is not False
            or queue.get("summary", {}).get("training_eligible") != 0):
        raise ValueError("Expected the unapproved construction scene queue")
    rows = queue["rows"]
    if not 1 <= len(rows) <= MAX_IMAGES:
        raise ValueError("Unexpected queue size")
    sources, pixels = set(), set()
    for row in rows:
        source, pixel = row["source_sha256"], row["pixel_sha256"]
        if (row["annotation_status"] != "unreviewed"
                or row["training_eligible"] is not False
                or row["commercial_training_authorized"] is not False
                or not is_sha(source) or not is_sha(pixel)
                or source in sources or pixel in pixels):
            raise ValueError("Invalid, repeated or approved queue entry")
        sources.add(source)
        pixels.add(pixel)
    return rows


def decode_verified(raw, row):
    if digest(raw) != row["source_sha256"]:
        raise ValueError("Source image changed")
    with Image.open(io.BytesIO(raw), formats=["JPEG", "PNG", "WEBP"]) as image:
        if image.width * image.height > 40_000_000 or getattr(image, "n_frames", 1) != 1:
            raise ValueError("Unsupported image size or frame count")
        rgb = ImageOps.exif_transpose(image).convert("RGB")
    if rgb.size != (row["width"], row["height"]) or digest(rgb.tobytes()) != row["pixel_sha256"]:
        raise ValueError("Image geometry or decoded pixels differ from the inventory")
    return rgb


def find_sources(root, selected, max_bytes=MAX_IMAGE_BYTES):
    paths = {}
    wanted = {row["source_sha256"] for row in selected}
    for path in sorted(root.rglob("*")):
        if (path.suffix.lower() not in IMAGE_EXTENSIONS or path.is_symlink()
                or not path.is_file() or path.stat().st_size > max_bytes):
            continue
        sha = digest(path.read_bytes())
        if sha in wanted:
            paths[sha] = path
            wanted.remove(sha)
        if not wanted:
            break
    if wanted:
        raise ValueError(f"{len(wanted)} selected images missing or modified")
    return paths


def views(image, tiles):
    yield image, 0, 0, "full", tuple(PROMPTS)
    # Separate short prompt list to avoid competing with unrelated object categories.
    yield image, 0, 0, "trench_focus", TRENCH_PROMPTS
    if tiles and image.width >= 1280 and image.height >= 720:
        width, height = image.size
        left_end, right_start = math.ceil(width * .55), math.floor(width * .45)
        top_end, bottom_start = math.ceil(height * .55), math.floor(height * .45)
        for index, (left, top, right, bottom) in enumerate((
            (0, 0, left_end, top_end), (right_start, 0, width, top_end),
            (0, bottom_start, left_end, height), (right_start, bottom_start, width, height),
        )):
            yield image.crop((left, top, right, bottom)), left, top, f"tile_{index}", UTILITY_PROMPTS + TRENCH_PROMPTS


def overlap(a, b):
    left, top = max(a[0], b[0]), max(a[1], b[1])
    right, bottom = min(a[2], b[2]), min(a[3], b[3])
    intersection = max(0, right - left) * max(0, bottom - top)
    union = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - intersection
    return intersection / union


def suggest(image, detector, tiles):
    candidates = []
    unknown = 0
    for crop, left, top, view, phrases in views(image, tiles):
        for phrase, score, coordinates in detector(crop, phrases):
            phrase = " ".join(phrase.lower().strip(" .").split())
            if phrase not in phrases:
                unknown += 1
                continue
            if (not math.isfinite(score) or not .30 <= score <= 1
                    or len(coordinates) != 4 or not all(map(math.isfinite, coordinates))):
                continue
            x0, y0, x1, y1 = coordinates
            box = [max(0, math.floor(x0)) + left, max(0, math.floor(y0)) + top,
                   min(crop.width, math.ceil(x1)) + left, min(crop.height, math.ceil(y1)) + top]
            if box[0] >= box[2] or box[1] >= box[3]:
                continue
            candidates.append({"prompt": phrase, "possible_class_ids": list(PROMPTS[phrase]),
                               "score": round(score, 4), "box_xyxy": box, "view": view})
    kept = []
    for candidate in sorted(candidates, key=lambda row: -row["score"]):
        if any(candidate["prompt"] == prior["prompt"]
               and overlap(candidate["box_xyxy"], prior["box_xyxy"]) >= .65 for prior in kept):
            continue
        kept.append(candidate)
    # Preserve low-scoring utility and trench proposals even when large,
    # easy-to-detect objects dominate the frame. These remain review hints.
    utility = [b for b in kept if b["prompt"] in UTILITY_PROMPTS][:12]
    trench = [b for b in kept if any(9 <= n <= 11 for n in b["possible_class_ids"])][:6]
    selected = utility + trench
    selected_ids = {id(b) for b in selected}
    selected.extend(b for b in kept if id(b) not in selected_ids)
    return sorted(selected[:30], key=lambda row: -row["score"]), unknown


class GroundingDino:
    def __init__(self, path):
        with (path / "model.safetensors").open("rb") as weights:
            if hashlib.file_digest(weights, "sha256").hexdigest() != MODEL_SHA256:
                raise ValueError("Unexpected Grounding DINO weights")
        import torch
        from transformers import AutoModelForZeroShotObjectDetection, AutoProcessor

        torch.set_num_threads(2)
        self.torch = torch
        self.processor = AutoProcessor.from_pretrained(path, local_files_only=True, trust_remote_code=False)
        self.model = AutoModelForZeroShotObjectDetection.from_pretrained(
            path, local_files_only=True, trust_remote_code=False, use_safetensors=True,
        ).eval()

    def __call__(self, image, phrases):
        inputs = self.processor(
            images=image, text=list(phrases), return_tensors="pt",
            size={"shortest_edge": 640, "longest_edge": 960},
        )
        with self.torch.inference_mode():
            result = self.processor.post_process_grounded_object_detection(
                self.model(**inputs), input_ids=inputs.input_ids,
                threshold=.30, text_threshold=.25, target_sizes=[image.size[::-1]],
            )[0]
        return zip(result["text_labels"], result["scores"].tolist(), result["boxes"].tolist())


def generate_report(queue_raw, images, detector, limit, offset=0, tiles=False):
    queue = read_queue(queue_raw)
    selected = [row for row in queue if row["pixel_sha256"] not in SCENE_RENDER_PIXELS][offset:offset + limit]
    if not selected:
        raise ValueError("No photos selected")
    paths = find_sources(images, selected)
    results = []
    for row in selected:
        sha = row["source_sha256"]
        image = decode_verified(paths[sha].read_bytes(), row)
        boxes, unknown = suggest(image, detector, tiles)
        results.append({
            **{key: row[key] for key in ("source_sha256", "pixel_sha256", "width", "height",
                                        "near_duplicate_review_required")},
            "suggestions": boxes, "unmapped_phrases": unknown,
            "annotation_status": "unreviewed", "training_eligible": False,
        })
    return {
        "schema_version": 1, "status": REPORT_STATUS, "source_queue_sha256": digest(queue_raw),
        "source_url": SCENE_SOURCE, "archive_id": SCENE_ARCHIVE_ID,
        "model_id": MODEL_ID, "model_revision": MODEL_REVISION, "model_sha256": MODEL_SHA256,
        "box_coordinates": "xyxy_pixels_on_exif_oriented_rgb",
        "tiles_enabled": tiles, "offset": offset, "rows": results,
        "excluded_illustrations": [row["source_sha256"] for row in queue
                                   if row["pixel_sha256"] in SCENE_RENDER_PIXELS],
        "training_eligible_count": 0, "production_approved": False,
    }


def load_review_report(path):
    report = json.loads(path.read_text())
    if (report.get("schema_version") != 1 or report.get("status") != REPORT_STATUS
            or report.get("training_eligible_count") != 0
            or report.get("production_approved") is not False
            or report.get("model_sha256") != MODEL_SHA256
            or report.get("source_url") != SCENE_SOURCE or report.get("archive_id") != SCENE_ARCHIVE_ID
            or report.get("box_coordinates") != "xyxy_pixels_on_exif_oriented_rgb"):
        raise ValueError("Expected a scene proposal report for manual review")
    rows = {}
    for row in report["rows"]:
        sha = row["source_sha256"]
        if (not is_sha(sha) or not is_sha(row["pixel_sha256"]) or sha in rows
                or row["pixel_sha256"] in SCENE_RENDER_PIXELS
                or row["annotation_status"] != "unreviewed" or row["training_eligible"] is not False
                or len(row["suggestions"]) > 30):
            raise ValueError("Invalid proposal row")
        for box in row["suggestions"]:
            x0, y0, x1, y1 = box["box_xyxy"]
            if (not all(type(v) is int for v in (x0, y0, x1, y1))
                    or not (0 <= x0 < x1 <= row["width"] and 0 <= y0 < y1 <= row["height"])
                    or box["prompt"] not in PROMPTS
                    or box["possible_class_ids"] != list(PROMPTS[box["prompt"]])):
                raise ValueError("Invalid proposal geometry or class mapping")
        rows[sha] = row
    return rows


def straight_trace(start, end, opposite, image_size):
    """Build a straight, constant-width contour from two points on one edge and one on the other."""
    dx, dy = end[0] - start[0], end[1] - start[1]
    length = math.hypot(dx, dy)
    if length < 1:
        raise ValueError("Die ersten beiden Punkte müssen weiter auseinander liegen.")
    ux, uy = dx / length, dy / length
    nx, ny = -uy, ux
    ox, oy = opposite[0] - start[0], opposite[1] - start[1]
    if not 0 <= ox * ux + oy * uy <= length:
        raise ValueError("Dritten Punkt zwischen Anfang und Ende des Abschnitts setzen.")
    thickness = ox * nx + oy * ny
    if abs(thickness) < 1:
        raise ValueError("Dritten Punkt auf die gegenüberliegende Kante setzen (mindestens 1 Pixel Abstand).")
    offset_x, offset_y = thickness * nx, thickness * ny
    corners = [start, end, (end[0] + offset_x, end[1] + offset_y),
               (start[0] + offset_x, start[1] + offset_y)]
    width, height = image_size
    if not all(0 <= x < width and 0 <= y < height for x, y in corners):
        raise ValueError("Kontur würde über den Bildrand reichen. Endpunkte korrigieren oder Polygonmodus verwenden.")
    return corners


def scene_draft(row, annotator, polygons, vertices, active_class, trace_tool="polygon"):
    """Validate local draft geometry in source-image pixel coordinates."""
    if not isinstance(annotator, str) or not annotator.strip():
        raise ValueError("Missing annotator")
    if row["pixel_sha256"] in SCENE_RENDER_PIXELS:
        raise ValueError("Rendered scenes are excluded from real photo review")
    width, height = row["width"], row["height"]
    allowed = {entry["id"] for entry in CLASSES["classes"]} | {CLASSES["ignore_id"]}
    if type(active_class) is not int or active_class not in allowed:
        raise ValueError("Invalid active draft class")
    if trace_tool not in ("polygon", "strip") or (trace_tool == "strip" and len(vertices) > 2):
        raise ValueError("Invalid draft trace tool or pending points")

    def checked_points(points, minimum):
        if not isinstance(points, (list, tuple)) or len(points) < minimum:
            raise ValueError("Invalid draft polygon")
        for point in points:
            if (not isinstance(point, (list, tuple)) or len(point) != 2
                    or not all(type(value) in (int, float) for value in point)
                    or not (0 <= point[0] < width and 0 <= point[1] < height)):
                raise ValueError("Draft point outside the source image")
        return [list(point) for point in points]

    checked_polygons = []
    for points, label in polygons:
        if type(label) is not int or label not in allowed:
            raise ValueError("Invalid draft class")
        checked_polygons.append([checked_points(points, 3), label])
    draft = {
        "schema_version": 1, "status": "scene_draft", "training_eligible": False,
        "source_sha256": row["source_sha256"], "pixel_sha256": row["pixel_sha256"],
        "width": width, "height": height, "annotator": annotator.strip(),
        "polygons": checked_polygons, "vertices": checked_points(vertices, 0), "active_class": active_class,
    }
    if trace_tool == "strip" and vertices:
        draft["trace_tool"] = trace_tool
    return draft


def load_scene_draft(path, row):
    try:
        data = json.loads(path.read_bytes())
    except FileNotFoundError:
        return None
    expected = scene_draft(row, data["annotator"], data["polygons"], data["vertices"],
                           data["active_class"], data.get("trace_tool", "polygon"))
    if data != expected or data.get("training_eligible") is not False:
        raise ValueError("Draft does not match the source or draft format")
    return expected


def scene_review_record(row, annotator, label_reviewer, rights_reviewer, reviewed_at,
                        rights_evidence, image_bytes, mask_bytes):
    if row["pixel_sha256"] in SCENE_RENDER_PIXELS:
        raise ValueError("Rendered scenes are excluded from real photo review")
    reviewers = [identity.strip() for identity in (annotator, label_reviewer, rights_reviewer)]
    if not all(reviewers) or reviewers[0].casefold() == reviewers[1].casefold():
        raise ValueError("A second reviewer must verify the image contours and classes")
    if not rights_evidence.strip() or not reviewed_at:
        raise ValueError("Missing review provenance")
    with Image.open(io.BytesIO(image_bytes)) as image, Image.open(io.BytesIO(mask_bytes)) as mask:
        if (image.mode != "RGB" or digest(image.tobytes()) != row["pixel_sha256"]
                or mask.mode != "L" or mask.size != image.size):
            raise ValueError("Review pixels or annotation geometry changed")
        allowed = {entry["id"] for entry in CLASSES["classes"]}
        labels = {label for _, label in mask.getcolors(maxcolors=256)}
        if not labels <= allowed | {CLASSES["ignore_id"]} or not labels.intersection(allowed - {0}):
            raise ValueError("Mask must contain manually labelled foreground")
    return {
        "rights_status": "reviewed_approved", "privacy_status": "reviewed_approved",
        "label_status": "independently_reviewed", "annotator": reviewers[0],
        "label_reviewer": reviewers[1], "rights_reviewer": reviewers[2],
        "reviewed_at": reviewed_at, "rights_evidence": rights_evidence.strip(),
        "license": "CC-BY-4.0", "source_page": SCENE_SOURCE, "author": "Weiwei Ye",
        "source_image_id": row["source_sha256"], "source_pixel_sha256": row["pixel_sha256"],
        "image_sha256": digest(image_bytes), "mask_sha256": digest(mask_bytes),
        "label_method": "model_assisted_human_corrected",
    }


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--queue", type=Path, required=True)
    parser.add_argument("--images", type=Path, required=True)
    parser.add_argument("--model", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--limit", type=int, default=8, choices=range(1, MAX_IMAGES + 1), metavar="N")
    parser.add_argument("--offset", type=int, default=0, choices=range(MAX_IMAGES), metavar="N")
    parser.add_argument("--tiles", action="store_true", help="Also search overlapping tiles for utilities")
    args = parser.parse_args()
    report = generate_report(args.queue.read_bytes(), args.images, GroundingDino(args.model),
                             args.limit, args.offset, args.tiles)
    with args.output.open("x") as output:
        json.dump(report, output, indent=2)
    print(f"{len(report['rows'])} photos, {sum(len(row['suggestions']) for row in report['rows'])} "
          "unreviewed suggestions, 0 training labels")
