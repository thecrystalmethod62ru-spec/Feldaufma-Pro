"""Round76: bounded, independently seeded, target-aware synthetic closeups.
Existing generator and Android model remain unchanged. Camera uses known
geometry only to create training examples, not as an inference capability.
"""
import argparse
import hashlib
import json
from pathlib import Path
import random
import sys

import bpy
import numpy as np
from mathutils import Vector

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
import synthetic_3d as s

FAMILIES = {"tee": 4, "saddle": 7}
SPLITS = {"train": 850000, "val": 860000, "test": 870000}
ASSETS = ("image", "mask", "fitting_family_mask", "fitting_instance_mask")
MIN_VISIBLE = 128
MIN_SITES = 6
MAX_CANDIDATES = 60

def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

def inventory(scene):
    by_instance = {}
    objects = {}
    for ob in scene.objects:
        key = ob.get("fitting_instance_id")
        if key is None:
            continue
        entry = by_instance.setdefault(key, {"family_id": int(ob["fitting_family_id"]), "kind": None})
        assert entry["family_id"] == int(ob["fitting_family_id"])
        if ob.get("fitting_kind"):
            entry["kind"] = ob["fitting_kind"]
        objects.setdefault(key, []).append(ob)
    assert len(by_instance) < 255 and all(v["kind"] is not None for v in by_instance.values())
    lookup = {key: k for k, key in enumerate(sorted(by_instance), 1)}
    return lookup, {lookup[key]: value for key, value in by_instance.items()}, objects

def aim(scene, objects, seed, family):
    # A phone-height camera, aimed at the complete assembly plus surroundings.
    # No changes to the fitting dimensions. Vary camera position and focal length.
    corners = [ob.matrix_world @ Vector(corner) for ob in objects for corner in ob.bound_box]
    center = sum(corners, Vector((0,0,0))) / len(corners)
    rng = random.Random(seed + 753)
    original = scene.camera.location.copy() - center
    azimuth = np.arctan2(original.y, original.x) + rng.uniform(-.45, .45)
    elevation = rng.uniform(.50, 1.20)
    direction = Vector((np.cos(elevation)*np.cos(azimuth),
                        np.cos(elevation)*np.sin(azimuth), np.sin(elevation)))
    distance = max(rng.uniform(1.5, 2.8), (.35-center.z)/direction.z)
    cam = scene.camera
    cam.location = center + direction * distance
    cam.rotation_euler = (center-cam.location).to_track_quat("-Z","Y").to_euler()
    cam.data.lens = rng.uniform(55, 75) if family=="saddle" else rng.uniform(38, 58)
    bpy.context.view_layer.update()
    assert cam.location.z >= .34
    return {"camera_distance_m":float(distance), "camera_height_m":float(cam.location.z),
            "lens_mm":float(cam.data.lens), "target_aware_capture":True}

def run(root, family, split):
    root.mkdir(parents=True, exist_ok=False)
    for folder in ("images","masks","fitting_masks","fitting_instances"):
        (root/folder).mkdir()
    fid = FAMILIES[family]
    seed_base = SPLITS[split] + (1200 if family=="saddle" else 0)
    s.SIZE = 320
    s.uc.self_test()
    rows, attempts = [], []
    for idx in range(MAX_CANDIDATES):
        if len(rows) >= MIN_SITES:
            break
        seed = seed_base + idx
        weather = ("clear","overcast","wet")[idx%3]
        # Tee targeting already exists in the catalogue-aware generator.
        # Saddle targeting now selects compatible catalogue geometry without resizing.
        try:
            scene = s.build(seed, view="inspection", weather=weather,
                            target_form="T_Stueck" if family=="tee" else "Anbohrbruecke")
        except RuntimeError as err:
            if str(err)!="Fitting exceeds trench clearance":
                raise
            attempts.append({"seed":seed,"status":"catalog_clearance_rejected"})
            continue
        lookup, instances, objects = inventory(scene)
        keys = [key for key, iid in lookup.items() if instances[iid]["family_id"] == fid]
        if not keys:
            attempts.append({"seed":seed,"status":"target_absent"})
            print("ROUND76", attempts[-1], flush=True)
            continue
        # Try at most two camera angles per eligible scene; no rendering without
        # visible target support. The candidate seed is never reused across splits.
        accepted = False
        for key in keys[:2]:
            for angle in range(2):
                camera = aim(scene, objects[key], seed + angle*100003, family)
                f = np.full((s.SIZE,s.SIZE),255,np.uint8)
                ids = np.full_like(f,255)
                sem = np.asarray(s.mask_rows(scene,f,ids,lookup),dtype=np.uint8)
                visible = int((ids==lookup[key]).sum())
                if visible < MIN_VISIBLE:
                    continue
                assert np.array_equal(f!=255,ids!=255)
                assert np.all(np.isin(sem[f!=255],[12,13,14,15,16,17]))
                for iid,entry in instances.items():
                    mask = ids==iid
                    assert np.all(f[mask]==entry["family_id"])
                    entry["visible_pixels"] = int(mask.sum())
                assert len(np.unique(sem)) >= 3
                stem=f"{split}_{family}_{seed}.png"
                row={"image":"images/"+stem,"mask":"masks/"+stem,
                     "fitting_family_mask":"fitting_masks/"+stem,
                     "fitting_instance_mask":"fitting_instances/"+stem,
                     "split":split,"site_group":f"procedural_3d_{seed}","seed":seed,
                     "visit":0,"fitting_instances":instances,"source_type":"round76_targeted_3d",
                     "camera":camera,"weather":weather,"camera_effect":"clean",
                     "target_family":fid,"target_visible_pixels":visible,
                     "commercial_training_authorized":True,
                     "rights_record":"Original procedural geometry and materials; no external assets"}
                scene.cycles.samples=24
                scene.render.filepath=str((root/row["image"]).resolve())
                bpy.ops.render.render(write_still=True)
                for field,mask in (("mask",sem),("fitting_family_mask",f),("fitting_instance_mask",ids)):
                    s.grayscale_png(root/row[field],mask)
                row["sha256"]={field:sha(root/row[field]) for field in ASSETS}
                rows.append(row)
                attempts.append({"seed":seed,"status":"rendered","visible_pixels":visible})
                accepted=True
                print("ROUND76",attempts[-1],flush=True)
                break
            if accepted:
                break
        if not accepted:
            attempts.append({"seed":seed,"status":"insufficient_visible_target"})
            print("ROUND76",attempts[-1],flush=True)
    manifest={"schema_version":1,"fitting_family_ids":s.FITTING_FAMILIES,
              "fitting_family_ignore":255,"fitting_instance_ignore":255,"samples":rows}
    (root/"manifest.json").write_text(json.dumps(manifest,indent=2)+"\n")
    report={"family":family,"split":split,"min_visible_pixels":MIN_VISIBLE,
            "requested_independent_sites":MIN_SITES,"rendered_independent_sites":len(rows),
            "coverage_passed":len(rows)>=MIN_SITES,"max_candidates":MAX_CANDIDATES,
            "attempts":attempts,"production_approved":False,"training_completed":False,
            "scope":"Clean synthetic target-aware RGB and ray-cast masks; not real photos or a recognition result"}
    (root/"coverage.json").write_text(json.dumps(report,indent=2)+"\n")
    print(json.dumps(report),flush=True)

if __name__=="__main__":
    p=argparse.ArgumentParser()
    p.add_argument("root",type=Path)
    p.add_argument("family",choices=FAMILIES)
    p.add_argument("split",choices=SPLITS)
    run(**vars(p.parse_args(sys.argv[sys.argv.index("--")+1:])))
