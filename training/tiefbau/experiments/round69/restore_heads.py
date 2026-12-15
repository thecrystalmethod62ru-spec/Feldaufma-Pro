"""Restore the two round69 experimental heads without modifying active weights.

Usage: python training/tiefbau/experiments/round69/restore_heads.py NEW_OUTPUT_DIRECTORY
The round77–80 prior is spatial93_16.npz. No model promotion is implied.
"""
import base64
import hashlib
import json
from pathlib import Path
import sys
import zlib

EXPECTED = {
    "spatial93_16.npz": "d04457c98276ca919f67a37d646a075d02598f5fb2f6b467bacac3c576956f88",
    "spatial93_17.npz": "f56cb77f1dc35a3cff4484f703e53b87698b6752402245b6d07b7d7a6d3f0730",
}
BASE_SHA256 = "170afc2598ad1a2c06c3760d9be2fc3a2ebc26e3a3a3796598ce712162a3ba61"
PAYLOAD_SHA256 = "15fd1dab5dd5973c22f34e40d35599afda9f98357afa928932c38290eac8fcc1"

def sha(data):
    return hashlib.sha256(data).hexdigest()

def restore(source, output):
    record = json.loads(source.read_text(encoding="utf-8"))
    data = zlib.decompress(base64.b64decode(record["payload"], validate=True))
    if sha(data) != PAYLOAD_SHA256 or record["base_sha256"] != BASE_SHA256:
        raise ValueError("Archive or backbone identity mismatch")
    if len(data) != 3156:
        raise ValueError("Unexpected archive size")
    verified = {}
    offset = 0
    for entry in record["files"]:
        name = entry["name"]
        size = entry["size"]
        if name not in EXPECTED or name in verified or size != 1578:
            raise ValueError("Unexpected head manifest")
        chunk = data[offset:offset+size]
        if sha(chunk) != EXPECTED[name] or entry["sha256"] != EXPECTED[name]:
            raise ValueError("Head checksum mismatch")
        verified[name] = chunk
        offset += size
    if offset != len(data) or set(verified) != set(EXPECTED):
        raise ValueError("Incomplete archive")
    output.mkdir(parents=True, exist_ok=False)
    for name, chunk in verified.items():
        (output / name).write_bytes(chunk)
    print(json.dumps({"restored": EXPECTED, "required_backbone_sha256": BASE_SHA256,
                      "training_performed": False, "production_approved": False}, indent=2))

if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    restore(Path(__file__).with_name("weights_and_results.json"), Path(sys.argv[1]))
