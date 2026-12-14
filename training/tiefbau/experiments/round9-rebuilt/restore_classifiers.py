"""Restore original recovered NPZ classifiers, without retraining.
Usage: python restore_classifiers.py OUTPUT_DIRECTORY
Checks the whole payload and each file before writing anything.
"""
import argparse
import base64
import hashlib
from pathlib import Path
import zlib

FILES = (
    ("round23_baseline_classifier.npz", 1892, "77b8bba1e9733e6f8c1d498266e307b35da1067de1da40eefb758358f9af74d0"),
    ("round30_cable_last_decoder.npz", 1634, "1fcc3e8cad324fb9b2916a394076c393a619173822a0949d62d25eb51b78aaac"),
    ("round32_cable_new_1x.npz", 1634, "c67329f89199d804424df2588bc333d26b4795d1bb33fe0236c1cdf9831208cf"),
    ("round33_cable_calibrated.npz", 1892, "5043d8aacde2f839533ecd2a25bb76363785932b441de7505bd9090930312bb2"),
    ("round36_cable_outside_trench_1x.npz", 1892, "9b09c2d923dcfa58016bfb4896df65777c76525c709fd2711a81d098fd6c2edc"),
    ("round39_cable_thin_cable_2x.npz", 1892, "2d39d9720a2d3e7ede81d86fc364fc507f72cf3992db08b7918adb761c13fe6d"),
    ("round43_cable_hose_3x.npz", 1892, "8a3f12bf3c7570dfcfeacb51197c76edf65eb95686105c1bb1e1d72cff4bfb2c"),
    ("round50_fitting_decoder.npz", 1634, "0be6d3ec6993f9a63b2d3005e0404caa2155a8d7f55f4dad5dd4603bd978aabe"),
    ("round51_fitting_decoder_texture.npz", 1922, "38f606f951c0a396c1c40f93df509470ef1cc7625e7a85f6e6e46dbf7a4ebe9c"),
    ("round52_fitting_decoder_texture.npz", 1922, "1afabdaac48a98adc7e5f9f605bd8f77f398d2b8dcf67a0c14daa21b65dbce8e"),
    ("round53_fitting_decoder_texture.npz", 1922, "2a1438003b463e188bbd4a4382ce05c434164550d532f65c5f734737ccf71f5b"),
)

def sha(b):
    return hashlib.sha256(b).hexdigest()

def restore(output):
    payload = Path(__file__).with_name("classifiers.zlib.b64").read_text().strip()
    raw = zlib.decompress(base64.b64decode(payload, validate=True))
    if len(raw) != 20128 or sha(raw) != "9ef209d2426be483b527e3039b93f580090fa741bac2c4c453a039f2d708be6d":
        raise ValueError("Invalid classifier bundle")
    offset = 0
    decoded = []
    for name, size, expected in FILES:
        b = raw[offset:offset+size]
        if len(b) != size or sha(b) != expected:
            raise ValueError("Invalid classifier: " + name)
        decoded.append((name, b))
        offset += size
    assert offset == len(raw)
    output = Path(output)
    if any((output / name).exists() for name, _ in decoded):
        raise FileExistsError("Refusing to overwrite existing classifiers")
    output.mkdir(parents=True, exist_ok=True)
    for name, b in decoded:
        with (output / name).open("xb") as f:
            f.write(b)
    print("Verified and restored", len(decoded), "original classifiers")

if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("output")
    restore(p.parse_args().output)
