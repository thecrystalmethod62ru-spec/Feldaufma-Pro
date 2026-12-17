"""Build an isolated mixed training dataset from reviewed real-world annotations.
Held-out data is preserved byte for byte. No network, no automatic approval."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import numpy as np
from PIL import Image, ImageOps
from dataset import validate,validate_real_world,local_path,digest,NUM_CLASSES,IGNORE,source_keys

def check_annotation(image,mask):
    with Image.open(image) as im, Image.open(mask) as labels:
        if labels.mode!="L" or im.size!=labels.size:
            raise ValueError("Reviewed mask must match image dimensions")
        a=np.asarray(labels)
        if not np.all((a<NUM_CLASSES)|(a==IGNORE)):
            raise ValueError("Invalid reviewed label IDs")
        if not np.any((a>0)&(a<NUM_CLASSES)):
            raise ValueError("No reviewed foreground pixels")
        return int(np.count_nonzero(a!=IGNORE))

def image_pixels(path):
    with Image.open(path) as image:
        rgb = ImageOps.exif_transpose(image).convert("RGB")
        return rgb.size, hashlib.sha256(rgb.tobytes()).hexdigest()


UTILITY_IDS = frozenset(range(12, 18))


def whole_frame_absence(review, mask):
    """Use only explicit class-by-class absence, never infer it from sparse masks."""
    if "whole_frame_absent_class_ids" not in review:
        return ()
    ids = review["whole_frame_absent_class_ids"]
    if (not isinstance(ids, list) or not ids
            or any(type(i) is not int or i not in UTILITY_IDS for i in ids)
            or len(ids) != len(set(ids))):
        raise ValueError("Invalid whole-frame absence classes")
    with Image.open(mask) as labels:
        if np.isin(np.asarray(labels), ids).any():
            raise ValueError("Whole-frame absence contradicts reviewed mask")
    return tuple(sorted(ids))


def reviewed_holdout(manifest, exposed_manifests):
    """Validate blind evaluation rows against every site and image exposed to development."""
    manifest = Path(manifest).resolve()
    data = json.loads(manifest.read_text())
    if (data.get("schema_version") != 1 or data.get("status") != "reviewed_real_world_evaluation_only"
            or not isinstance(data.get("samples"), list) or not data["samples"]):
        raise ValueError("Require a nonempty independent real evaluation inventory")

    exposed_sites, exposed_pixels, exposed_source_ids = set(), set(), set()
    for path in exposed_manifests:
        path = Path(path).resolve()
        for row in json.loads(path.read_text())["samples"]:
            exposed_sites.add(row["site_group"].strip().casefold())
            image = local_path(path.parent, row["image"])
            exposed_source_ids.update(source_keys(row.get("real_world_review", {}), digest(image)))
            exposed_pixels.add(image_pixels(image))

    pairs, seen_pixels, seen_sources = [], set(), set()
    for row in data["samples"]:
        site = str(row.get("site_group", "")).strip().casefold()
        review = row.get("real_world_review") or {}
        if (row.get("split") != "test" or row.get("source_type") != "real_world_reviewed"
                or row.get("training_eligible") is not False
                or row.get("commercial_evaluation_authorized") is not True
                or review.get("label_method") != "manual_independent"
                or not site.startswith("real_site_") or not site.removeprefix("real_site_")):
            raise ValueError("Require manually reviewed real photos authorized for evaluation only")
        if site in exposed_sites:
            raise ValueError("Real evaluation site overlaps a development site")
        image, mask = (local_path(manifest.parent, row[field]) for field in ("image", "mask"))
        validate_real_world(row, image, mask)
        if image.suffix.lower() not in (".jpg", ".jpeg", ".png") or mask.suffix.lower() != ".png":
            raise ValueError("Use JPEG/PNG images and grayscale PNG masks")
        with Image.open(image) as photo, Image.open(mask) as labels:
            if (photo.format not in ("JPEG", "PNG") or photo.getexif().get(274, 1) != 1
                    or getattr(photo, "n_frames", 1) != 1 or labels.format != "PNG"):
                raise ValueError("Use normalized, single-frame evaluation images and PNG masks")
        check_annotation(image, mask)
        pixels = image_pixels(image)
        identities = source_keys(review, digest(image))
        if (pixels in exposed_pixels or pixels in seen_pixels
                or identities & exposed_source_ids or identities & seen_sources):
            raise ValueError("Real evaluation image is duplicated or was exposed to development")
        seen_pixels.add(pixels)
        seen_sources.update(identities)
        pairs.append(((str(image), str(mask)), site, whole_frame_absence(review, mask)))
    return pairs


def independent_holdout(manifest, exposed_manifests):
    return [pair for pair, _, _ in reviewed_holdout(manifest, exposed_manifests)]


def merge(base_manifest,reviewed_manifest,output,max_real=128,max_fraction=.6,holdout_manifest=None):
    if type(max_real) is not int or not 1<=max_real<=1000 or not 0<max_fraction<=.6:
        raise ValueError("Invalid real-world budget")
    base_manifest=Path(base_manifest).resolve();reviewed_manifest=Path(reviewed_manifest).resolve()
    root=Path(output).resolve()
    if root.is_relative_to(base_manifest.parent) or root.is_relative_to(reviewed_manifest.parent):
        raise ValueError("Output must be outside source datasets")
    if root.exists():raise FileExistsError(root)
    validate(base_manifest)
    base=json.loads(base_manifest.read_text())
    reviewed=json.loads(reviewed_manifest.read_text())
    if reviewed.get("schema_version")!=1 or reviewed.get("status")!="reviewed_real_world_training_only":
        raise ValueError("Require explicit reviewed training inventory")
    originals=base["samples"]
    if any(not str(r.get("source_type","")).startswith("synthetic") for r in originals):
        raise ValueError("Base must be synthetic")
    train_count=sum(r["split"]=="train" for r in originals)
    cap=min(max_real,int(train_count*max_fraction/(1-max_fraction)))
    used_sites={r["site_group"] for r in originals}
    used_hashes={digest(local_path(base_manifest.parent,r["image"])) for r in originals}
    real_sources, real_pixels = set(), set()
    pending=[]
    for row in reviewed["samples"]:
        if row.get("split")!="train" or row.get("source_type")!="real_world_reviewed" or row.get("commercial_training_authorized") is not True or row.get("training_eligible") is not True:
            raise ValueError("Unreviewed or held-out real photo")
        if not isinstance(row.get("site_group"),str) or not row["site_group"].startswith("real_site_") or row["site_group"] in used_sites:
            raise ValueError("Invalid or conflicting site")
        image=local_path(reviewed_manifest.parent,row["image"])
        mask=local_path(reviewed_manifest.parent,row["mask"])
        validate_real_world(row,image,mask)
        pixels=check_annotation(image,mask)
        sha=digest(image)
        review = row["real_world_review"]
        source = review["source_page"], review.get("source_image_id")
        pixel_sha = review.get("source_pixel_sha256")
        if sha in used_hashes or source in real_sources or pixel_sha in real_pixels:
            raise ValueError("Duplicate real image or source")
        used_hashes.add(sha);real_sources.add(source)
        if pixel_sha is not None:
            real_pixels.add(pixel_sha)
        pending.append((row,image,mask,sha,pixels))
    chosen=pending[:cap]
    if not chosen:raise ValueError("No reviewed real photographs available")
    holdout_count = None
    if holdout_manifest is not None:
        holdout_manifest = Path(holdout_manifest).resolve()
        if root.is_relative_to(holdout_manifest.parent):
            raise ValueError("Output must be outside source datasets")
        holdout_count = len(independent_holdout(holdout_manifest, (base_manifest, reviewed_manifest)))
    root.mkdir(parents=True,exist_ok=False)
    try:
        for row in originals:
            for field in ("image","mask"):
                src=local_path(base_manifest.parent,row[field])
                dst=root/row[field]
                if not dst.resolve().is_relative_to(root):raise ValueError("Invalid base path")
                dst.parent.mkdir(parents=True,exist_ok=True)
                shutil.copyfile(src,dst)
        added=[]
        for row,image,mask,sha,pixels in chosen:
            ip="real/images/"+sha+image.suffix.lower()
            mp="real/masks/"+sha+".png"
            for src,dst in ((image,root/ip),(mask,root/mp)):
                dst.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(src,dst)
            added.append({**row,"image":ip,"mask":mp,"reviewed_pixels":pixels})
        result={**base,"samples":originals+added}
        manifest=root/"manifest.json"
        manifest.write_text(json.dumps(result,indent=2))
        validate(manifest)
        for row in originals:
            for key in ("image","mask"):
                if digest(root/row[key])!=digest(local_path(base_manifest.parent,row[key])):
                    raise RuntimeError("Base file changed")
        report={"status":"experimental_mixed_training_only","synthetic_train":train_count,
            "real_train":len(added),"real_fraction":len(added)/(train_count+len(added)),
            "deferred_reviewed":len(pending)-len(added),"held_out_unchanged":True,
            "production_approved":False}
        if holdout_count is not None:
            report["independent_real_holdout"] = {
                "count": holdout_count, "manifest_sha256": digest(holdout_manifest),
            }
        (root/"merge-report.json").write_text(json.dumps(report,indent=2))
        return report
    except Exception:
        if root.exists():shutil.rmtree(root)
        raise

def self_test():
    import tempfile
    with tempfile.TemporaryDirectory() as d:
        p=Path(d);b=p/"base";b.mkdir();r=p/"real";r.mkdir()
        rows=[]
        for i,split in enumerate(("train","train","val","test")):
            ip=f"{i}.jpg";mp=f"{i}.png"
            Image.new("RGB",(32,32),(i*40,50,80)).save(b/ip)
            Image.new("L",(32,32),12).save(b/mp)
            rows.append(dict(image=ip,mask=mp,split=split,site_group="synthetic_"+str(i),
                source_type="synthetic_fixture",commercial_training_authorized=True,rights_record="test fixture"))
        bm=b/"manifest.json";bm.write_text(json.dumps(dict(schema_version=1,samples=rows)))
        image=r/"image.png";mask=r/"mask.png"
        Image.new("RGB",(32,32),(250,50,20)).save(image)
        Image.new("L",(32,32),14).save(mask)
        review=dict(rights_status="reviewed_approved",privacy_status="reviewed_approved",
            label_status="independently_reviewed",rights_reviewer="test",label_reviewer="test",
            reviewed_at="2026-01-01",license="CC0-1.0",source_page="fixture",author="fixture",
            rights_evidence="test fixture",image_sha256=digest(image),mask_sha256=digest(mask),
            label_method="manual_independent")
        row=dict(image=image.name,mask=mask.name,split="train",site_group="real_site_fixture",
            source_type="real_world_reviewed",commercial_training_authorized=True,training_eligible=True,
            rights_record="fixture only",real_world_review=review)
        rm=r/"manifest.json"
        def write(row):rm.write_text(json.dumps(dict(schema_version=1,status="reviewed_real_world_training_only",samples=[row])))
        write(row)
        holdout_root = p / "held-out"
        holdout_root.mkdir()
        holdout_image = holdout_root / "image.png"
        holdout_mask = holdout_root / "mask.png"
        Image.new("RGB", (32, 32), (20, 50, 250)).save(holdout_image)
        shutil.copyfile(mask, holdout_mask)
        holdout_manifest = holdout_root / "manifest.json"
        held = {**row, "split": "test", "site_group": "real_site_separate",
                "training_eligible": False, "commercial_evaluation_authorized": True,
                "real_world_review": {**review, "image_sha256": digest(holdout_image)}}
        def write_holdout(sample):
            holdout_manifest.write_text(json.dumps({"schema_version": 1,
                "status": "reviewed_real_world_evaluation_only", "samples": [sample]}))
        write_holdout(held)
        result=merge(bm,rm,p/"mixed",holdout_manifest=holdout_manifest)
        assert result["real_train"]==1 and result["held_out_unchanged"]
        assert result["independent_real_holdout"]["count"] == 1
        assert len(json.loads((p/"mixed"/"manifest.json").read_text())["samples"]) == len(rows) + 1
        for bad, expected in (
            ({**held, "site_group": "real_site_FIXTURE"}, "overlaps"),
            ({**held, "training_eligible": True}, "evaluation only"),
            ({**held, "real_world_review": {**held["real_world_review"],
                "label_method": "model_assisted_human_corrected"}}, "evaluation only"),
        ):
            write_holdout(bad)
            try: independent_holdout(holdout_manifest, (rm,))
            except ValueError as error: assert expected in str(error)
            else: raise AssertionError("Invalid holdout accepted")
        negative = {**held, "real_world_review": {**held["real_world_review"],
                     "whole_frame_absent_class_ids": [12, 13]}}
        write_holdout(negative)
        assert reviewed_holdout(holdout_manifest, (rm,))[0][2] == (12, 13)
        for ids, expected in (([14], "contradicts"), ([23], "Invalid"),
                              ([12, 12], "Invalid"), ([], "Invalid"), (None, "Invalid")):
            write_holdout({**held, "real_world_review": {**held["real_world_review"],
                           "whole_frame_absent_class_ids": ids}})
            try: reviewed_holdout(holdout_manifest, (rm,))
            except ValueError as error: assert expected in str(error)
            else: raise AssertionError("Invalid absence record accepted")
        for value in (0, IGNORE, 23):
            Image.new("L", (32, 32), value).save(holdout_mask)
            write_holdout({**negative, "real_world_review": {**negative["real_world_review"],
                           "mask_sha256": digest(holdout_mask)}})
            try: reviewed_holdout(holdout_manifest, (rm,))
            except ValueError as error:
                assert ("Invalid reviewed label IDs" if value == 23 else "foreground") in str(error)
            else: raise AssertionError("Unreviewed mask accepted as a field negative")
        shutil.copyfile(mask, holdout_mask)
        # Byte identity of the uncropped real training file must match an exported
        # evaluation crop when the crop retains the original SHA as provenance.
        linked = {**held, "real_world_review": {**held["real_world_review"],
                  "source_image_id": digest(image), "source_pixel_sha256": "1" * 64,
                  "annotator": "separate fixture annotator"}}
        write_holdout(linked)
        try: independent_holdout(holdout_manifest, (rm,))
        except ValueError as error: assert "duplicated" in str(error)
        else: raise AssertionError("Training photo crop accepted into holdout")
        with Image.open(image) as same_pixels:
            same_pixels.save(holdout_image, compress_level=0)
        assert digest(holdout_image) != digest(image)
        write_holdout({**held, "real_world_review": {**held["real_world_review"],
                       "image_sha256": digest(holdout_image)}})
        try: merge(bm, rm, p/"leaky", holdout_manifest=holdout_manifest)
        except ValueError as error: assert "duplicated" in str(error)
        else: raise AssertionError("Re-encoded training photo accepted into holdout")
        assert not (p/"leaky").exists()
        for bad in ({**row,"training_eligible":False},{**row,"split":"test"},
                    {**row,"real_world_review":{**review,"mask_sha256":"0"*64}}):
            write(bad)
            try:merge(bm,rm,p/"bad")
            except ValueError:pass
            else:raise AssertionError("Invalid real sample accepted")
        assert not (p/"bad").exists()
    print("MIXED_TRAINING_SELF_TEST_OK")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--base",type=Path);p.add_argument("--reviewed",type=Path);p.add_argument("--output",type=Path)
    p.add_argument("--max-real",type=int,default=128);p.add_argument("--max-fraction",type=float,default=.6)
    p.add_argument("--holdout", type=Path, help="Validate a separate real evaluation inventory before copying data")
    p.add_argument("--self-test",action="store_true");a=p.parse_args()
    if a.self_test:self_test()
    else:
        if not all((a.base,a.reviewed,a.output)):p.error("all paths required")
        print(json.dumps(merge(a.base,a.reviewed,a.output,a.max_real,a.max_fraction,a.holdout)))
