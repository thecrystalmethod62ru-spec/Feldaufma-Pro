"""Read-only public Roboflow Universe intake. Never publishes images or trains."""
import argparse
import collections
import hashlib
import io
import json
import math
import os
from pathlib import Path, PurePosixPath
import re
import tempfile
import time
import zipfile
from urllib.parse import urlparse, urljoin
import requests
from PIL import Image, ImageOps

Image.MAX_IMAGE_PIXELS = 25_000_000
MAX_ZIP = 256 * 1024**2
MAX_EXPANDED = 768 * 1024**2
MAX_FILE = 25 * 1024**2
ALLOWED_HOSTS = {"app.roboflow.com", "storage.googleapis.com",
                 "universe.roboflow.com", "api.roboflow.com"}
SLUG = re.compile(r"^[A-Za-z0-9][A-Za-z0-9_-]{0,99}$")
EXT = {".jpg", ".jpeg", ".png", ".webp"}
LICENSES = {"CC BY 4.0", "Public Domain", "CC0", "MIT"}

class IntakeError(Exception):
    pass

def api(path, key, params=None, pending=False):
    for attempt in range(12 if pending else 1):
        with requests.get("https://api.roboflow.com/" + path,
                          params=params, headers={"Authorization": "Bearer " + key},
                          timeout=(10, 30), allow_redirects=False, stream=True) as resp:
            if pending and resp.status_code == 202:
                time.sleep(10)
                continue
            if resp.status_code != 200:
                raise IntakeError("Roboflow HTTP " + str(resp.status_code))
            body = bytearray()
            for chunk in resp.iter_content(65536):
                body.extend(chunk)
                if len(body) > 4 * 1024**2:
                    raise IntakeError("API response too large")
            return json.loads(body)
    raise IntakeError("Export still pending; retry in a later run")

def download(url, out):
    # Never forward API authentication to the signed download endpoint.
    for _ in range(6):
        u = urlparse(url)
        if (u.scheme != "https" or u.hostname not in ALLOWED_HOSTS
                or u.username or u.password or u.port not in (None, 443)):
            raise IntakeError("Download host outside allowlist")
        with requests.get(url, timeout=(10, 45), stream=True,
                          allow_redirects=False) as resp:
            if resp.is_redirect:
                url = urljoin(url, resp.headers["Location"])
                continue
            if resp.status_code != 200:
                raise IntakeError("Download HTTP " + str(resp.status_code))
            total = 0
            start = time.monotonic()
            digest = hashlib.sha256()
            with out.open("wb") as file:
                for chunk in resp.iter_content(65536):
                    total += len(chunk)
                    if total > MAX_ZIP or time.monotonic()-start > 180:
                        raise IntakeError("Download exceeded budget")
                    digest.update(chunk)
                    file.write(chunk)
            return total, digest.hexdigest()
    raise IntakeError("Too many download redirects")

def audit(path):
    counters = collections.Counter()
    classes = collections.Counter()
    split_counts = collections.Counter()
    seen = {}
    split_conflicts = set()
    with zipfile.ZipFile(path) as z:
        infos = z.infolist()
        if len(infos) > 15000 or sum(i.file_size for i in infos) > MAX_EXPANDED:
            raise IntakeError("Archive exceeds expanded budget")
        names = set()
        for i in infos:
            p = PurePosixPath(i.filename)
            if (p.is_absolute() or ".." in p.parts or "\\" in i.filename or
                    i.filename in names or i.file_size > MAX_FILE or i.flag_bits & 1):
                raise IntakeError("Unsafe ZIP member")
            names.add(i.filename)
        for i in infos:
            p = PurePosixPath(i.filename)
            if p.suffix.lower() not in EXT or p.parent.name != "images":
                continue
            counters["image_files"] += 1
            split = p.parent.parent.name
            try:
                with Image.open(io.BytesIO(z.read(i))) as im:
                    if im.width * im.height > Image.MAX_IMAGE_PIXELS:
                        raise ValueError("Oversized image")
                    rgb = ImageOps.exif_transpose(im).convert("RGB")
                    h = hashlib.sha256(str(rgb.size).encode() + rgb.tobytes()).hexdigest()
                    fullhd = max(rgb.size) >= 1920 and min(rgb.size) >= 1080
            except Exception:
                counters["decode_failures"] += 1
                continue
            if h in seen:
                counters["exact_decoded_duplicates"] += 1
                if seen[h] != split:
                    split_conflicts.add(h)
                continue
            seen[h] = split
            counters["unique_decoded_images"] += 1
            split_counts[split] += 1
            counters["fullhd_unique"] += int(fullhd)
            label = str(p.parent.parent / "labels" / p.with_suffix(".txt").name)
            if label not in names:
                counters["missing_labels"] += 1
                continue
            raw = z.read(label)
            if len(raw) > 256000:
                counters["invalid_label_files"] += 1
                continue
            try:
                lines = [line.split() for line in raw.decode("utf-8").splitlines() if line.strip()]
                valid = []
                for line in lines:
                    # Reject boxes: a polygon has >=3 coordinate pairs.
                    if len(line) < 7 or len(line) % 2 != 1 or not line[0].isdigit():
                        raise ValueError("Not a polygon")
                    pts = [float(s) for s in line[1:]]
                    if not all(math.isfinite(v) and 0 <= v <= 1 for v in pts):
                        raise ValueError("Invalid coordinates")
                    xy = list(zip(pts[::2], pts[1::2]))
                    area = abs(sum(x*y2-x2*y for (x,y),(x2,y2) in
                                   zip(xy,xy[1:]+xy[:1]))) / 2
                    if area <= 0:
                        raise ValueError("Degenerate polygon")
                    valid.append(int(line[0]))
            except (ValueError, UnicodeError):
                counters["invalid_label_files"] += 1
                continue
            if valid:
                counters["images_with_polygon_rows"] += 1
                classes.update(valid)
            else:
                counters["empty_label_files"] += 1
        counters["cross_split_duplicate_groups"] = len(split_conflicts)
    return dict(counters), dict(split_counts), dict(classes)

def public_metadata(data, expected):
    project = data.get("project", {})
    version = data.get("version", {})
    if project.get("id") != expected or project.get("public") is not True:
        raise IntakeError("Not a verified public project")
    if project.get("license") not in LICENSES:
        raise IntakeError("License not in candidate allowlist")
    if project.get("type") != "instance-segmentation":
        raise IntakeError("Only instance segmentation is accepted for this pilot")
    return {"id": expected, "type": project["type"], "license_reported": project["license"],
            "version_images_reported": version.get("images"),
            "project_classes_reported": project.get("classes", {}),
            "augmentation_reported": bool(version.get("augmentation"))}

def self_test():
    from PIL import Image
    image = io.BytesIO()
    Image.new("RGB",(20,20),(1,2,3)).save(image,format="PNG")
    with tempfile.TemporaryDirectory() as d:
        path = Path(d)/"test.zip"
        with zipfile.ZipFile(path,"w") as z:
            for split in ("train","test"):
                z.writestr(split+"/images/a.png",image.getvalue())
                z.writestr(split+"/labels/a.txt","0 0 0 1 0 1 1")
        counts,_,classes = audit(path)
        assert counts["unique_decoded_images"] == 1
        assert counts["cross_split_duplicate_groups"] == 1
        assert counts["images_with_polygon_rows"] == 1
        assert classes == {0:1}
    print("Roboflow bridge self-test passed")

def main():
    p = argparse.ArgumentParser()
    p.add_argument("--queue",type=Path)
    p.add_argument("--output",type=Path)
    p.add_argument("--self-test",action="store_true")
    args = p.parse_args()
    if args.self_test:
        self_test()
        return
    key = os.environ.get("ROBOFLOW_API_KEY","").strip()
    if not key:
        raise IntakeError("Add ROBOFLOW_API_KEY in GitHub Actions repository secrets")
    job = json.loads(args.queue.read_text())
    mode = job["mode"]
    report = {"schema":1,"mode":mode,"status":"quarantine_only",
              "training_eligible_count":0,"production_approved":False}
    if mode == "search":
        terms = job["query"]
        if not isinstance(terms,str) or not 1 <= len(terms) <= 200:
            raise IntakeError("Invalid query")
        results = api("universe/search",key,{"q":terms,"limit":12})["results"]
        report["results"] = [{k:r[k] for k in ("name","url","type","classes","images","license","latestVersion")
                               if k in r} for r in results[:12]]
    elif mode == "audit":
        ws, project, version = job["workspace"],job["project"],job["version"]
        if not SLUG.fullmatch(ws) or not SLUG.fullmatch(project) or type(version) is not int or not 1<=version<=10000:
            raise IntakeError("Invalid dataset selector")
        ref = f"{ws}/{project}/{version}"
        report["source"] = "https://universe.roboflow.com/"+ws+"/"+project+"/dataset/"+str(version)
        meta = api(ref,key)
        report["project"] = public_metadata(meta,ws+"/"+project)
        export = api(ref+"/yolov8",key,pending=True)
        public_metadata(export,ws+"/"+project)
        with tempfile.TemporaryDirectory() as d:
            archive = Path(d)/"dataset.zip"
            report["archive_bytes"],report["archive_sha256"] = download(export["export"]["link"],archive)
            report["counts"],report["split_counts"],report["polygon_rows_by_export_class_id"] = audit(archive)
        report["limitations"] = ["Publisher license claim is not proof of original rights.",
                                  "Polygon syntax is not semantic or visual correctness.",
                                  "Exact decoded duplicates only; original/site groups and near duplicates still need review.",
                                  "No archive or image pixels published. No training performed."]
    else:
        raise IntakeError("Unknown queue mode")
    args.output.parent.mkdir(parents=True,exist_ok=True)
    args.output.write_text(json.dumps(report,indent=2,ensure_ascii=False)+"\n")
    print("Roboflow intake report saved; no training approval")

if __name__ == "__main__":
    try:
        main()
    except IntakeError as exc:
        raise SystemExit(str(exc))
    except Exception as exc:
        # Never log signed URLs, server bodies or exception strings from HTTP libraries.
        raise SystemExit("Roboflow intake failed: "+type(exc).__name__)
