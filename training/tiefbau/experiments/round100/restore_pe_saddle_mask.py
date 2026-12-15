"""Reproduce the quarantined round 100 PE saddle mask from its round 99 ZIP."""
import argparse
from hashlib import file_digest, sha256
from io import BytesIO
import json
from pathlib import Path
from zipfile import ZipFile

from PIL import Image, ImageDraw

ARCHIVE_SHA256 = "51dfb7ec04209f25ce39db96eaa66bdffbd89d7ed20f3b97ba0f8e96317ed73e"
REPORT = Path(__file__).with_name("staging_report.json")


def restore(archive):
    with archive.open("rb") as stream:
        if file_digest(stream, "sha256").hexdigest() != ARCHIVE_SHA256:
            raise ValueError("Source ZIP SHA-256 mismatch; use the original round 99 artifact")
    report = json.loads(REPORT.read_text(encoding="utf-8"))
    row = next(row for row in report["rows"] if row["id"] == "pe_saddle")
    if row["split"] != "quarantine" or row["training_eligible"] is not False:
        raise ValueError("This tool only restores quarantined draft masks")
    with ZipFile(archive) as source:
        original = source.read("original.jpg")
        mask = source.read("pipe_draft.png")
    if sha256(original).hexdigest() != row["image_sha256"]:
        raise ValueError("Original photo digest mismatch")
    if sha256(mask).hexdigest() != report["original_pipe_mask_sha256"]:
        raise ValueError("Original mask digest mismatch")
    spec = report["refinement"]
    rw, rh = spec["reference_size"]
    with Image.open(BytesIO(mask)) as image:
        if image.format != "PNG" or image.mode != "L" or image.size != tuple(row["size"]):
            raise ValueError("Invalid draft mask format or dimensions")
        width, height = image.size
        draw = ImageDraw.Draw(image)
        for polygon, label in (("erase_polygon", "erase_class"), ("new_polygon", "new_class")):
            points = [(round(x * width / rw), round(y * height / rh)) for x, y in spec[polygon]]
            if len(points) < 3 or any(not (0 <= x < width and 0 <= y < height) for x, y in points):
                raise ValueError("Invalid refinement polygon")
            draw.polygon(points, fill=spec[label])
        counts = {str(label): count for label, count in enumerate(image.histogram()) if count}
        if counts != row["counts"]:
            raise ValueError("Restored class coverage differs from the round 100 report")
        output = BytesIO()
        image.save(output, format="PNG", compress_level=6)
    result = output.getvalue()
    if sha256(result).hexdigest() != row["mask_sha256"]:
        raise ValueError("Restored PNG digest differs from the report; check Pillow/zlib versions")
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("round99_zip", type=Path)
    parser.add_argument("output_png", type=Path)
    args = parser.parse_args()
    result = restore(args.round99_zip)
    with args.output_png.open("xb") as output:
        output.write(result)
    print(f"Restored unapproved mask SHA-256: {sha256(result).hexdigest()}")


if __name__ == "__main__":
    main()
