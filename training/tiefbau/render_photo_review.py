"""Measure display-space differences to pinned construction photo references."""
import argparse
import json
from pathlib import Path

import numpy as np
from PIL import Image, ImageOps

REFERENCE = Path(__file__).with_name("construction_photo_profiles.json")


def profile(image):
    # Match sampling scale without stretching a portrait photo into a square.
    image = ImageOps.fit(image.convert("RGB"), (256, 256), method=Image.Resampling.LANCZOS)
    rgb = np.asarray(image, dtype=np.float32) / 255
    luma = rgb @ np.array([.2126, .7152, .0722])
    shadows, highlights = np.percentile(luma, [5, 95])
    edges = np.abs(np.diff(luma, axis=1)).mean() + np.abs(np.diff(luma, axis=0)).mean()
    return dict(median_luma=float(np.median(luma)), tonal_span=float(highlights-shadows),
                mean_chroma=float(np.ptp(rgb, axis=2).mean()), edge_energy=float(edges/2))


def material_tiles(image, labels):
    """Measure tiles wholly inside a material, excluding seams and ignore IDs."""
    width, height = image.size
    scale = 320 / min(width, height)
    size = (round(width * scale), round(height * scale))
    rgb = np.asarray(image.convert("RGB").resize(size, Image.Resampling.LANCZOS), dtype=np.float32) / 255
    ids = np.asarray(labels.resize(size, Image.Resampling.NEAREST))
    luma = rgb @ np.array([.2126, .7152, .0722])
    tiles = {}
    for y in range(0, size[1] - 11, 12):
        for x in range(0, size[0] - 11, 12):
            region = ids[y:y+12, x:x+12]
            cls = int(region[0, 0])
            if cls not in (1, 4, 8) or np.any(region != cls):
                continue
            patch = luma[y:y+12, x:x+12]
            # Contrast-normalized local variation reduces exposure sensitivity.
            contrast = float(np.std(patch) / max(.05, np.mean(patch)))
            tiles.setdefault(str(cls), []).append(contrast)
    return tiles


def reference_regions(image, rectangles):
    labels = Image.new("L", image.size, 255)
    for cls, box in rectangles:
        bounds = tuple(round(v * image.size[i % 2]) for i, v in enumerate(box))
        labels.paste(cls, bounds)
    return material_tiles(image, labels)


def material_review(tiles, reference):
    results = {}
    for cls, observations in tiles.items():
        field = [v for ref in reference for v in ref["tile_contrast"].get(cls, [])]
        if len(observations) < 4 or len(field) < 4:
            continue
        low, high = map(float, np.percentile(field, [10, 90]))
        middle = float(np.median(observations))
        status = "within_reference_range"
        if middle < low:
            status = "less_local_contrast"
        elif middle > high:
            status = "more_local_contrast"
        results[cls] = dict(render_tiles=len(observations), photo_tiles=len(field),
                            median=middle, reference_p10_p90=[low, high], finding=status)
    return results


def review(root):
    reference = json.loads(REFERENCE.read_text())
    rows = json.loads((root / "manifest.json").read_text())["samples"]
    findings = []
    for row in rows:
        with Image.open(root / row["image"]) as image, Image.open(root / row["mask"]) as labels:
            values = profile(image)
            surfaces = material_review(material_tiles(image, labels), reference)
        # Compare with images of similar framing. A difference is a prompt for
        # visual inspection, since exposure, soil color and composition can vary.
        group = "detail" if row["camera_view"] == "inspection" else "overview"
        refs = [r for r in reference if r["framing"] == group]
        flags = {}
        for name, value in values.items():
            low = min(r["profile"][name] for r in refs)
            high = max(r["profile"][name] for r in refs)
            if value < low or value > high:
                flags[name] = {"direction": "below" if value < low else "above",
                               "reference_range": [low, high]}
        findings.append(dict(image=row["image"], group=group, profile=values, flags=flags, material_contrast=surfaces))
    return dict(reference_file=REFERENCE.name, references=reference, samples=findings)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", type=Path)
    args = parser.parse_args()
    (args.root / "photo-review.json").write_text(json.dumps(review(args.root), indent=2))
