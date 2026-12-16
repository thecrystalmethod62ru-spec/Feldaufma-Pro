"""Stage pinned open-license training examples and a separate field check."""
import argparse
import json
from pathlib import Path
import re
from shutil import copyfile
import sys

EXPERIMENTS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(EXPERIMENTS / "round114"))
from stage_checks import file_sha, stage_pair

sys.path.insert(0, str(EXPERIMENTS.parent))
from dataset import diagnostic_originals

LICENSES = {"CC0-1.0", "CC-BY-2.0", "Public domain dedication"}


def stage(base, old_public, pins_file, annotation_file, images, output):
    original = json.loads((base / "cohort.json").read_text())
    rows = original["samples"]
    forbidden = diagnostic_originals()
    forbidden.update(identity for row in rows for identity in row["source_identities"])
    forbidden.update(row["source_sha256"] for row in json.loads(old_public.read_text())["samples"])
    original_ids = {row["id"] for row in rows}
    pins = json.loads(pins_file.read_text())
    plan = json.loads(annotation_file.read_text())
    assignments = {}
    for row in rows:
        if assignments.setdefault(row["group"], row["split"]) != row["split"]:
            raise ValueError("A prior scene group crosses split boundaries")
    output.mkdir(mode=0o700, parents=True, exist_ok=False)
    train = output / "experiment"
    check = output / "fresh"
    for folder in (train, check):
        folder.mkdir(mode=0o700)
    for row in rows:
        for key in ("image", "mask"):
            filename = row[key]
            if Path(filename).name != filename or file_sha(base / filename) != row[f"{key}_sha256"]:
                raise ValueError("Previously reviewed inputs changed")
            copyfile(base / filename, train / filename)

    fresh = []
    for name, spec in plan.items():
        pin = pins[name]
        split = spec["split"]
        group = pin["group"]
        if (not re.fullmatch(r"[a-z0-9-]+", name) or name in original_ids
                or pin["sha256"] in forbidden or split not in {"train", "test"}
                or assignments.setdefault(group, split) != split
                or pin["license"] not in LICENSES or not pin["credit"]
                or not pin["source_page"].startswith("https://commons.wikimedia.org/")):
            raise ValueError("Unexpected identity, split or rights for a public photograph")
        forbidden.add(pin["sha256"])
        target = train if split == "train" else check
        photograph = images / f"{name}.jpg"
        row = stage_pair(photograph.read_bytes(), pin, spec,
                         target / f"{name}.jpg", target / f"{name}.png")
        row["id"] = name
        if split == "train":
            row.update({
                "group": group, "split": split, "source_identities": [pin["sha256"]],
                "public_rights": {k: pin[k] for k in ("sha256", "source_page", "credit", "license")},
            })
            rows.append(row)
        else:
            row.update({"source_sha256": pin["sha256"], "domain": "field", "group": group})
            fresh.append(row)
    if not fresh or len(original_ids) == len(rows):
        raise ValueError("Expected new training photos and a separate fresh field check")
    for folder, samples in ((train, rows), (check, fresh)):
        (folder / "cohort.json").write_text(json.dumps({"samples": samples}, indent=2) + "\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("base", "old_public", "pins_file", "annotation_file", "images", "output"):
        parser.add_argument(name, type=Path)
    stage(**vars(parser.parse_args()))
