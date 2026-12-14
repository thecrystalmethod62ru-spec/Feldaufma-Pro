"""Review-only proposals on verified Commons utility photos; never training labels."""
import argparse
import collections
import hashlib
import io
import json
import re
import time
from pathlib import Path
from PIL import Image, ImageOps

from real_media_batch_review import inventory, validate_state
from real_media_shortlist import GROUPS, DISTRACTOR, profile
from real_world_quarantine import fetch, verify
from scene_annotation import GroundingDino, suggest, UTILITY_PROMPTS

TARGETS = ("cable", "pipe", "fitting", "trench")
MAX_IMAGES = 12
MAX_SOURCE_BYTES = 90_000_000
# Generic excavation or equipment alone is not evidence of an open utility trench.
TARGET_PATTERNS = {
    "cable": r"kabel|cabl[eé]|underground power|cable duct",
    "pipe": r"pipe|rohr|water main|waterline|canalisation|leiding|sewer|fernwärme",
    "fitting": r"muffe|schieber|formst.ck|flange|coupling|valve|fitting|rohrverbinder",
    "trench": r"graben|trench|tranch.e|sleuf|exposed utilit",
}


def select(rows, state, limit=MAX_IMAGES):
    if not 1 <= limit <= MAX_IMAGES:
        raise ValueError("Invalid photo budget")
    groups = collections.defaultdict(list)
    for key, record in state["records"].items():
        if record["status"] != "integrity_verified":
            continue
        row = rows[key]
        words = row.get("title", "") + " " + row.get("description", "")
        if re.search(DISTRACTOR, words, re.I):
            continue
        group, score, hits = profile(row)
        if group not in TARGETS or hits[group] < 2:
            continue
        if not re.search(TARGET_PATTERNS[group], words, re.I):
            continue
        if record["review"].get("original_sha256") is None:
            continue
        full_hd = max(row["width"], row["height"]) >= 1920 and min(row["width"], row["height"]) >= 1080
        groups[group].append((not full_hd, -score, row["bytes"], key))
    for group in groups:
        groups[group].sort()
    selected, total = [], 0
    while len(selected) < limit and any(groups.values()):
        for group in TARGETS:
            if len(selected) >= limit:
                break
            if not groups[group]:
                continue
            _, _, size, key = groups[group].pop(0)
            if total + size <= MAX_SOURCE_BYTES:
                selected.append((group, key))
                total += size
    return selected


def run(source, checkpoint, model_path, output):
    rows = inventory(source)
    state = json.loads(checkpoint.read_text())
    validate_state(state, source, rows)
    selection = select(rows, state)
    if not selection:
        raise ValueError("No verified utility metadata candidates")
    detector = GroundingDino(model_path)
    report = []
    errors = []
    for group, key in selection:
        row = rows[key]
        try:
            time.sleep(2)
            raw = fetch(row)
            verify(row, raw)
            digest = hashlib.sha256(raw).hexdigest()
            if digest != state["records"][key]["review"]["original_sha256"]:
                raise ValueError("Previously verified photo changed")
            with Image.open(io.BytesIO(raw)) as im:
                rgb = ImageOps.exif_transpose(im).convert("RGB")
            boxes, unknown = suggest(rgb, detector, tiles=True)
            report.append(dict(source_sha256=digest, source_page=row["source_page"],
                author=row["author"], license=row["license"], review_topic=group,
                width=rgb.width, height=rgb.height, suggestions=boxes, unmapped_phrases=unknown,
                annotation_status="unreviewed", training_eligible=False,
                commercial_training_authorized=False))
        except (OSError, ValueError, RuntimeError) as exc:
            errors.append(dict(source_page=row["source_page"], error=type(exc).__name__))
    counts = collections.Counter(b["prompt"] for r in report for b in r["suggestions"])
    summary = dict(selected=len(selection), processed=len(report), failures=len(errors),
        utility_proposals=sum(counts[p] for p in UTILITY_PROMPTS),
        trench_proposals=sum(n for p,n in counts.items() if "trench" in p),
        by_prompt=dict(counts), training_eligible=0)
    output.write_text(json.dumps(dict(status="unreviewed_utility_proposals", rows=report,
        errors=errors, summary=summary, production_approved=False),indent=2,ensure_ascii=False))
    print("TARGETED_UTILITY_PROPOSALS",json.dumps(summary),flush=True)
    if not report:
        raise RuntimeError("No photos processed")


def self_test():
    def row(title):
        return dict(title=title, description="", query="", width=1920, height=1080, bytes=1000)
    rows = dict(a=row("electrical cable trench"), b=row("water pipe"),
                c=row("pipe valve coupling"), d=row("military trench warfare"),
                e=row("excavator"), f=row("open trench"), g=row("electric excavator"),
                h=row("foundation excavation"))
    state = {"records": {k:dict(status="integrity_verified", review={"original_sha256":"a"*64}) for k in rows}}
    selected = select(rows,state)
    assert {k for _,k in selected} == {"a","b","c","f"}
    assert len(select(rows,state,2)) == 2
    state["records"]["b"]["status"] = "retry_pending"
    assert "b" not in {k for _,k in select(rows,state)}
    print("UTILITY_PHOTO_PROPOSALS_SELF_TEST_OK")


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--self-test",action="store_true")
    for arg in ("source","checkpoint","model","output"):
        p.add_argument("--"+arg,type=Path)
    a=p.parse_args()
    if a.self_test:
        self_test()
    else:
        if not all((a.source,a.checkpoint,a.model,a.output)):
            p.error("source, checkpoint, model and output required")
        run(a.source,a.checkpoint,a.model,a.output)
