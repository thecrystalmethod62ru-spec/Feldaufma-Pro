"""Append the visually reviewed round-61 coupling to a frozen synthetic baseline."""
import argparse
import hashlib
from io import BytesIO
import json
from pathlib import Path
from zipfile import ZipFile

from PIL import Image

IMAGE = "images/r61_001.png"
MASK = "masks/r61_001.png"
EXPECTED = {
    IMAGE: "66de3a0e644ff2cd4a63865411fbd3750050a885f9f57f50c949ab6df7f61dd9",
    MASK: "2228c3b4f89e891f691db04b88a5df2ccda6a0f98f34afc1710ac9ca3c09dbcd",
}


def append_reviewed(archive, baseline):
    baseline = Path(baseline).resolve()
    root = baseline.parent
    data = json.loads(baseline.read_text())
    if data.get("schema_version") != 1 or not isinstance(data.get("samples"), list):
        raise ValueError("Invalid baseline manifest")
    rows = data["samples"]
    with ZipFile(archive) as source:
        assets = {name: source.read(name) for name in EXPECTED}
    for name, raw in assets.items():
        if hashlib.sha256(raw).hexdigest() != EXPECTED[name]:
            raise ValueError(f"Unreviewed bytes: {name}")
    with Image.open(BytesIO(assets[IMAGE])) as rgb, Image.open(BytesIO(assets[MASK])) as mask:
        rgb.load()
        mask.load()
        if rgb.mode != "RGB" or mask.mode != "L" or rgb.size != mask.size or rgb.size != (1672, 941):
            raise ValueError("Invalid image/mask pair")
        hist = mask.histogram()
        if {i: n for i, n in enumerate(hist) if n} != {15: 250841, 16: 106731, 255: 1215780}:
            raise ValueError("Unexpected mask contents")
    site = "round61_generated_coupling_001"
    for row in rows:
        if row["site_group"] == site or IMAGE in (row["image"], row["mask"]) or MASK in (row["image"], row["mask"]):
            raise ValueError("Already included or conflicting paths")
        if hashlib.sha256((root / row["image"]).read_bytes()).hexdigest() == EXPECTED[IMAGE]:
            raise ValueError("Duplicate image")
    output = root / "manifest-round62.json"
    if any(p.exists() for p in (output, root / IMAGE, root / MASK)):
        raise FileExistsError("Refusing to overwrite existing files")
    created = []
    try:
        for name, raw in assets.items():
            dest = root / name
            dest.parent.mkdir(exist_ok=True)
            with dest.open("xb") as stream:
                created.append(dest)
                stream.write(raw)
        row = dict(image=IMAGE, mask=MASK, split="train", site_group=site,
                   source_type="synthetic_generated_reviewed",
                   commercial_training_authorized=True,
                   rights_record="Original project-generated synthetic image and visually reviewed partial project mask",
                   generation_id="54ca2763-d83d-42aa-a952-b4eed4d34a80",
                   image_sha256=EXPECTED[IMAGE], mask_sha256=EXPECTED[MASK])
        with output.open("x") as stream:
            created.append(output)
            json.dump({**data, "samples": rows + [row]}, stream, indent=2)
            stream.write("\n")
    except Exception:
        for path in reversed(created):
            path.unlink()
        raise
    return output


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    parser.add_argument("baseline", type=Path)
    args = parser.parse_args()
    print(append_reviewed(args.archive, args.baseline))
