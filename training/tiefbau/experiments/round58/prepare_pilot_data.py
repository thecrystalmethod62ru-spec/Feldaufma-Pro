"""Reassemble the round 58 pilot using the exact recovered original pairs."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil

import numpy as np
from PIL import Image

RECOVERED = (
    ("Baustellengraben mit Rohr und Flansch.png", "0_mask.png",
     "2464a3ca878c1326ed5e737e4c64d349a1c99806f0f108099f8e3e705c288482",
     "4bd16114ab7f521a09374cea7a141892ef0ac2dc1a05725123c1e9a3447ca3d1"),
    ("Schwarze Leitungen im Grabenaushub.png", "0_mask(1).png",
     "b183d084759cc635069f99ec177f3c4a9f66be80c430d799280e9ff116b266da",
     "0db5df056abdf9244ca89eeae2edd91659f152d05ae4e95f7f63286b08a038ea"),
    ("Строительная площадка с кабельными катушками.png", "0_mask(2).png",
     "dd50faeebc0121f70b74492f101b7d8809ad6c901995090fd4c5fea0dd119085",
     "2466be77f8979b6807a90188ab603280ad2968517659029e3ec401e6631a3260"),
    ("Кабели и корни в песчаной траншее.png", "0_mask(3).png",
     "860b2a99bddfba0670b312ecaf6f2e6690378582a72854e085d8e2868a87ac2e",
     "bd5416662480a35c884f3dab5b936447b6329b5e9e6d19854feba969148733ee"),
    ("Подключение трубы в строительной траншее.png", "0_mask(4).png",
     "b9f90fe58392fa6e2175668faf30951848e8a481a3c924af83400ba0ed7cb729",
     "0e05ffc54cc9f84dc19bee03046234f0f94858ac7a809486540fc4fdc6876c7a"),
)


def checked_bytes(path, expected):
    data = path.read_bytes()
    if hashlib.sha256(data).hexdigest() != expected:
        raise ValueError(f"Different source bytes: {path.name}")
    return data


def prepare(procedural, controls, recovered, output):
    output.mkdir()
    (output / "images").mkdir()
    (output / "masks").mkdir()
    rows = []
    audit = []
    for split, base, count, source in (
        ("train", 110000, 8, procedural), ("val", 150000, 4, controls), ("test", 190000, 4, controls)
    ):
        for index in range(count):
            seed, visit = base + index // 2, index % 2
            filename = f"{split}_{seed}_{visit}.png"
            image, mask = f"images/{filename}", f"masks/{filename}"
            shutil.copyfile(source / image, output / image)
            shutil.copyfile(source / mask, output / mask)
            rows.append(dict(image=image, mask=mask, split=split, site_group=f"procedural_3d_{seed}",
                             source_type="synthetic_3d_v44", commercial_training_authorized=True,
                             rights_record="original procedural geometry and materials; no external assets"))
    for index, (image_file, mask_file, image_digest, mask_digest) in enumerate(RECOVERED):
        image = f"images/recovered_{index}.png"
        mask = f"masks/recovered_{index}.png"
        (output / image).write_bytes(checked_bytes(recovered / image_file, image_digest))
        (output / mask).write_bytes(checked_bytes(recovered / mask_file, mask_digest))
        if index == 4:
            # The blue service branch goes to the wall on the right. Restrict
            # this correction to the original pipe pixels in that region.
            # The main and the class-16 saddles, elbows, and couplings stay intact.
            with Image.open(output / mask) as raw:
                if raw.size != (1672, 941) or raw.mode != "L":
                    raise ValueError("Unexpected house connection source geometry")
                labels = np.array(raw)
            branch = labels[200:480, 790:1325]
            selected = branch == 14
            changed = int(selected.sum())
            if not changed:
                raise ValueError("No branch pixels eligible for the correction")
            branch[selected] = 17
            Image.fromarray(labels).save(output / mask)
            audit.append({"image": image, "source_mask_sha256": mask_digest, "from_class": 14,
                          "to_class": 17, "branch_rectangle_xyxy": [790, 200, 1325, 480],
                          "changed_pixels": changed})
        rows.append(dict(image=image, mask=mask, split="train", site_group=f"recovered_generated_{index}",
                         source_type="synthetic_generated_reviewed", commercial_training_authorized=True,
                         rights_record="project-generated synthetic image and project pixel mask"))
    (output / "manifest.json").write_text(json.dumps({"schema_version": 1, "samples": rows}, indent=2) + "\n")
    (output / "mask-audit.json").write_text(json.dumps(audit, indent=2) + "\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("procedural", "controls", "recovered", "output"):
        parser.add_argument(name, type=Path)
    prepare(**vars(parser.parse_args()))
