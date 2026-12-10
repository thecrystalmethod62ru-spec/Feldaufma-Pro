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


def review(root):
    reference = json.loads(REFERENCE.read_text())
    rows = json.loads((root / "manifest.json").read_text())["samples"]
    findings = []
    for row in rows:
        with Image.open(root / row["image"]) as image:
            values = profile(image)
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
        findings.append(dict(image=row["image"], group=group, profile=values, flags=flags))
    return dict(reference_file=REFERENCE.name, references=reference, samples=findings)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", type=Path)
    args = parser.parse_args()
    (args.root / "photo-review.json").write_text(json.dumps(review(args.root), indent=2))
