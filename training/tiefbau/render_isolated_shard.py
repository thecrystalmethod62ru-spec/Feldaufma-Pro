"""Render each scheduled frame in a fresh Blender process and assemble a shard."""
import argparse
import json
from pathlib import Path
import shutil
import subprocess
from tempfile import TemporaryDirectory

SPLITS = ("train", "val", "test")
BASES = (110000, 150000, 190000)
ASSETS = ("image", "mask", "fitting_family_mask", "fitting_instance_mask")


def render_frame(root, split_index, index, focus_training, blender):
    start = [1, 1, 1]
    end = start.copy()
    start[split_index], end[split_index] = index, index + 1
    generator = Path(__file__).with_name("synthetic_3d.py")
    with TemporaryDirectory(prefix="blender-frame-") as work:
        work = Path(work)
        frame = work / "frame"
        log = work / "blender.log"
        for threads in (3, 1):
            command = [blender, "-b", "--factory-startup", "-t", str(threads),
                       "--python-exit-code", "1", "--python", str(generator), "--", str(frame)]
            for split, count in zip(SPLITS, end):
                command.extend((f"--{split}", str(count)))
            command.extend(("--start-counts", *map(str, start)))
            if focus_training:
                command.append("--focus-training")
            try:
                with log.open("wb") as stream:
                    subprocess.run(command, stdout=stream, stderr=subprocess.STDOUT, check=True, timeout=360)
            except (subprocess.CalledProcessError, subprocess.TimeoutExpired) as error:
                print(f"{SPLITS[split_index]} frame {index}, {threads} threads: {error}", flush=True)
                print("\n".join(log.read_text(errors="replace").splitlines()[-12:]), flush=True)
                if threads == 1:
                    raise
                if frame.exists():
                    shutil.rmtree(frame)
                continue
            break
        manifest = json.loads((frame / "manifest.json").read_text())
        record, = manifest.pop("samples")
        expected = (SPLITS[split_index], BASES[split_index] + index // 2, index % 2)
        if tuple(record[key] for key in ("split", "seed", "visit")) != expected:
            raise ValueError(f"Unexpected Blender frame: expected {expected}")
        for key in ASSETS:
            asset = Path(record[key])
            if asset.is_absolute() or len(asset.parts) != 2 or ".." in asset.parts:
                raise ValueError(f"Invalid frame asset path: {asset}")
            destination = root / asset
            if destination.exists():
                raise FileExistsError(destination)
            destination.parent.mkdir(exist_ok=True)
            shutil.copyfile(frame / asset, destination)
        print(f"Rendered {SPLITS[split_index]} frame {index}", flush=True)
        return manifest, record


def render(root, counts, starts, shard, shards, focus_training, blender):
    if not 0 <= shard < shards or any(not 0 <= start <= end for start, end in zip(starts, counts)):
        raise ValueError("Invalid shard or split bounds")
    root.mkdir(parents=True)
    records = []
    schema = None
    for part, (start, end) in enumerate(zip(starts, counts)):
        for index in range(start + (shard - start) % shards, end, shards):
            header, record = render_frame(root, part, index, focus_training, blender)
            if schema is not None and schema != header:
                raise ValueError("Blender frame schema changed inside one shard")
            schema = header
            records.append(record)
    if schema is None:
        raise ValueError("No frames assigned to this shard")
    (root / "manifest.json").write_text(json.dumps({**schema, "samples": records}, indent=2) + "\n")


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("root", type=Path)
    p.add_argument("--counts", nargs=3, type=int, required=True)
    p.add_argument("--starts", nargs=3, type=int, default=(0, 0, 0))
    p.add_argument("--shard", type=int, required=True)
    p.add_argument("--shards", type=int, default=10)
    p.add_argument("--focus-training", action="store_true")
    p.add_argument("--blender", default="blender")
    render(**vars(p.parse_args()))
