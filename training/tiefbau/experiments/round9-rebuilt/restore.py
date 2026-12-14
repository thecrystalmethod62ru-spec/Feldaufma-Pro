"""Reconstruct the exact learned arrays of the experimental round9-rebuilt candidate.
The .keras container bytes may differ because saving adds metadata/timestamps.
This is NOT the lost original round9 and must not be used as an approved release.
Usage: python restore.py output.keras
"""
import os
os.environ.setdefault("KERAS_BACKEND", "torch")
import argparse
import base64
import hashlib
import json
from pathlib import Path
import keras
import numpy as np

def sha(data):
    return hashlib.sha256(data).hexdigest()

def restore(output):
    root = Path(__file__).resolve().parent
    d = json.loads((root / "head_delta.json").read_text())
    base = root.parent / "round58" / "experimental_synthetic_head_round8.keras"
    if sha(base.read_bytes()) != d["base_sha256"]:
        raise ValueError("Wrong baseline checkpoint")
    kb = base64.b64decode(d["kernel_b64"], validate=True)
    bb = base64.b64decode(d["bias_b64"], validate=True)
    if sha(kb + bb) != d["weight_payload_sha256"]:
        raise ValueError("Corrupt head payload")
    m = keras.models.load_model(base, compile=False)
    initial = m.get_weights()
    k = np.frombuffer(kb, dtype="<f4").reshape(d["kernel_shape"]).copy()
    b = np.frombuffer(bb, dtype="<f4").copy()
    m.get_layer("class_probabilities").set_weights([k, b])
    weights = m.get_weights()
    if not all(np.array_equal(a,b) for a,b in zip(initial[:-2], weights[:-2])):
        raise AssertionError("Unexpected feature-extractor mutation")
    if Path(output).exists():
        raise FileExistsError(output)
    m.save(output)
    restored = keras.models.load_model(output, compile=False)
    if not all(np.array_equal(a,b) for a,b in zip(weights, restored.get_weights())):
        raise AssertionError("Reloaded weights changed")
    print("Verified checkpoint:", output)
    print("Head payload SHA256:", d["weight_payload_sha256"])

if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("output")
    restore(p.parse_args().output)
