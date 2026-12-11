"""Prepare LOCAL visual review sheets from a quarantined video proposal report.

No network, no training, no automatic rights/label approval. Keep the source
and generated images on an authorized local device. Dependencies: numpy,
Pillow, imageio-ffmpeg. The report's exact source transform must match.
"""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess

import imageio_ffmpeg
import numpy as np
from PIL import Image, ImageDraw

TRANSFORM = "fps 2, full frame resized from 640x360 to 320x320"
IGNORE = 255
SIZE = 320


def digest(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


def select_frames(frames, masks, limit):
    """Greedy coverage/diversity ranking, not a correctness estimate."""
    remaining = [i for i, mask in enumerate(masks) if np.any(mask != IGNORE)]
    chosen = []
    features = [np.asarray(Image.fromarray(f).resize((32, 18)), dtype=np.float32) / 255.
                for f in frames]
    covered = set()
    while remaining and len(chosen) < limit:
        def score(i):
            ids = set(np.unique(masks[i]).tolist()) - {IGNORE}
            novelty = len(ids - covered)
            diversity = min((float(np.abs(features[i] - features[j]).mean())
                             for j in chosen), default=0.)
            coverage = np.count_nonzero(masks[i] != IGNORE) / (SIZE * SIZE)
            return (novelty + 3. * diversity + coverage, -i)
        best = max(remaining, key=score)
        chosen.append(best)
        covered.update(set(np.unique(masks[best]).tolist()) - {IGNORE})
        remaining.remove(best)
    return chosen


def prepare(video, report_dir, output, limit=3):
    report = json.loads((report_dir / "inference.json").read_text(encoding="utf-8"))
    schema = json.loads(Path(__file__).with_name("classes.json").read_text(encoding="utf-8"))
    if (report["source_transform"] != TRANSFORM or report["ignore_id"] != IGNORE
            or schema["ignore_id"] != IGNORE or report["source"]["sha256"] != digest(video)
            or report["training_performed"] is not False):
        raise ValueError("Unexpected report, transform or source bytes")
    count = report["frame_count"]
    if not isinstance(count, int) or not 1 <= count <= 12 or len(report["frames"]) != count:
        raise ValueError("Unexpected frame count")
    raw = subprocess.check_output([imageio_ffmpeg.get_ffmpeg_exe(), "-v", "error",
        "-threads", "2", "-i", str(video), "-an", "-vf", "fps=2,scale=640:360",
        "-frames:v", str(count), "-f", "rawvideo", "-pix_fmt", "rgb24", "pipe:1"], timeout=45)
    frames = np.frombuffer(raw, np.uint8).reshape(-1, 360, 640, 3)
    if len(frames) != count:
        raise ValueError("Decoded frame count changed")
    masks = []
    for i, row in enumerate(report["frames"]):
        expected = f"proposal_{i:02d}.png"
        if row["frame"] != i or row["proposal"] != expected or row["training_eligible"] is not False:
            raise ValueError("Unexpected proposal record")
        path = report_dir / "proposals" / expected
        if digest(path) != row["proposal_sha256"]:
            raise ValueError("Proposal digest mismatch")
        with Image.open(path) as im:
            if im.mode != "L" or im.size != (SIZE, SIZE):
                raise ValueError("Expected grayscale 320px mask")
            mask = np.array(im)
        if np.any((mask != IGNORE) & (mask >= len(schema["classes"]))):
            raise ValueError("Invalid class")
        masks.append(mask)
    selected = select_frames(frames, masks, limit)
    output.mkdir(parents=True, exist_ok=False)
    rows = []
    colors = {10: (255, 170, 45), 20: (20, 220, 220), 21: (240, 100, 220)}
    for i in selected:
        # Preserve source aspect ratio in preview; stretch the proposal back
        # to match the exact full-frame resize used during model inference.
        rgb = frames[i].copy()
        mask = np.array(Image.fromarray(masks[i]).resize((640, 360), Image.Resampling.NEAREST))
        overlay = rgb.copy()
        for c in np.unique(mask):
            if c == IGNORE:
                continue
            color = colors.get(int(c), (130, 200, 80))
            overlay[mask == c] = (.45 * rgb[mask == c] + .55 * np.array(color)).astype(np.uint8)
        sheet = Image.new("RGB", (1280, 420), (22, 24, 28))
        sheet.paste(Image.fromarray(rgb), (0, 0))
        sheet.paste(Image.fromarray(overlay), (640, 0))
        draw = ImageDraw.Draw(sheet)
        draw.text((10, 365), f"Source frame {i} | {i/2:.1f} s", fill="white")
        draw.text((650, 365), "UNREVIEWED model proposals, not labels", fill="white")
        names = [schema["classes"][int(c)]["name"] for c in np.unique(mask) if c != IGNORE]
        draw.text((10, 390), ", ".join(names), fill="white")
        filename = f"review_{i:02d}.png"
        sheet.save(output / filename)
        rows.append(dict(frame=i, preview=filename, preview_sha256=digest(output / filename),
                         proposal_sha256=report["frames"][i]["proposal_sha256"],
                         training_eligible=False, rights_status="unreviewed",
                         privacy_status="unreviewed", label_status="unreviewed"))
    result = dict(scope="Local visual review only. No dataset or approval.",
                  source=report["source"], model_sha256=report["model_sha256"],
                  source_group="video_" + report["source"]["sha256"],
                  training_eligible=False, commercial_training_authorized=False,
                  selected=rows)
    (output / "review.json").write_text(json.dumps(result, indent=2, ensure_ascii=False),
                                        encoding="utf-8")
    print(f"Prepared {len(rows)} local review sheets; no training approval.")


def self_test():
    frames = np.zeros((4, 360, 640, 3), np.uint8)
    frames[2] = 220
    masks = [np.full((SIZE, SIZE), IGNORE, np.uint8) for _ in frames]
    masks[0][:10] = 20
    masks[1][:10] = 20
    masks[2][:10] = 10
    assert select_frames(frames, masks, 2) == [0, 2]
    assert select_frames(frames, masks, 4) == [0, 2, 1]
    assert select_frames(frames, [np.full_like(m, IGNORE) for m in masks], 3) == []
    print("Selection self-test passed")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--video", type=Path)
    parser.add_argument("--report-dir", type=Path)
    parser.add_argument("--output", type=Path)
    parser.add_argument("--limit", type=int, default=3, choices=range(1, 13))
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
    else:
        if not all((args.video, args.report_dir, args.output)):
            parser.error("--video, --report-dir and --output are required")
        prepare(args.video, args.report_dir, args.output, args.limit)
