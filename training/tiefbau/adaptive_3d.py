"""Render bounded, validation-directed additions to TRAIN only.
Run in Blender. Base dataset remains unchanged. No external assets.
"""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import random
import sys
sys.path.insert(0,str(Path(__file__).resolve().parent))
from dataset import validate
from autotrainer import FOCUS
from synthetic_3d import (build,mask_rows,geometry_fingerprint,grayscale_png,
                          apply_camera,capture_conditions,camera_effect,
                          EXPOSURE_MODES,FITTING_FAMILIES,SIZE,bpy,np)

MAX_ATTEMPTS=8
MIN_VISIBLE_PIXELS=96

def assignments(plan):
    if (plan.get("status")!="experimental_plan_only" or plan.get("source")!="validation_only"
            or plan.get("production_approved") is not False):
        raise ValueError("Require validation-only experimental plan")
    budget=plan.get("total_new_train_images")
    general=plan.get("general_train_images")
    def count(n):return type(n) is int and 0<=n<=64
    if not count(budget) or not budget or not count(general):
        raise ValueError("Invalid budget")
    result=[None]*general
    seen=set()
    for row in plan["focus"]:
        k=row["class_id"];n=row["additional_train_images"]
        if type(k) is not int or k not in FOCUS or k in seen or row.get("focus")!=FOCUS[k] or not count(n) or not n:
            raise ValueError("Invalid focus")
        seen.add(k);result.extend([k]*n)
    if len(result)!=budget or len(result)-general>budget//2:
        raise ValueError("Invalid focus allocation")
    return result

def extend(base_manifest,output,plan,round_id):
    if type(round_id) is not int or not 1<=round_id<=100:
        raise ValueError("Round must be 1..100")
    base_manifest=Path(base_manifest).resolve()
    validate(base_manifest)
    data=json.loads(base_manifest.read_text())
    root=Path(output).resolve()
    if root.is_relative_to(base_manifest.parent):raise ValueError("Output must be outside original dataset")
    targets=assignments(plan)
    shutil.copytree(base_manifest.parent,root)
    manifest=root/base_manifest.name
    original=[r.copy() for r in data["samples"]]
    annotated=data.get("fitting_family_ids")==FITTING_FAMILIES and data.get("fitting_instance_ignore")==255
    if annotated:
        if any(not all(k in r for k in ("fitting_family_mask","fitting_instance_mask","fitting_instances")) for r in original):
            raise ValueError("Incomplete original fitting annotations")
        (root/"fitting_masks").mkdir(exist_ok=True)
        (root/"fitting_instances").mkdir(exist_ok=True)
    existing={r["site_group"] for r in original}
    added=[];shortfalls=[]
    for i,target in enumerate(targets):
        accepted=False
        for attempt in range(MAX_ATTEMPTS):
            seed=250000+round_id*10000+i*MAX_ATTEMPTS+attempt
            site=f"procedural_3d_adaptive_{seed}"
            if site in existing:raise ValueError("Repeated adaptive round/site")
            # Seek visible target classes rather than assume that construction
            # geometry appears in the final frame. Rejected seeds are not saved.
            if target in range(7,18):
                closed=False;partial=(attempt%4==3);view="inspection" if attempt%3!=2 else "oblique"
            else:
                closed=(attempt%4==3);partial=False
                view=("overview","oblique","inspection")[attempt%3]
                if closed and view=="inspection":view="overview"
            weather,mode=capture_conditions(i+attempt,0)
            scene=build(seed,closed=closed,view=view,weather=weather,visit=0,partial=partial)
            instances={};lookup={}
            if annotated:
                by_instance={}
                for ob in scene.objects:
                    key=ob.get("fitting_instance_id")
                    if key is None:continue
                    entry=by_instance.setdefault(key,{"family_id":int(ob["fitting_family_id"]),"kind":None})
                    assert entry["family_id"]==int(ob["fitting_family_id"])
                    if ob.get("fitting_kind"):entry["kind"]=ob["fitting_kind"]
                assert len(by_instance)<255
                lookup={key:k for k,key in enumerate(sorted(by_instance),1)}
                instances={lookup[key]:value for key,value in by_instance.items()}
                assert all(v["kind"] is not None for v in instances.values())
                family_ids=np.full((SIZE,SIZE),255,dtype=np.uint8)
                instance_ids=family_ids.copy()
                rows=mask_rows(scene,family_ids,instance_ids,lookup)
            else:rows=mask_rows(scene)
            counts=np.bincount(np.asarray(rows,dtype=np.uint8).ravel(),minlength=256)
            if np.count_nonzero(counts[:23])<3:continue
            if target is not None and counts[target]<MIN_VISIBLE_PIXELS:continue
            img=f"images/adaptive_{seed}.png";mask=f"masks/adaptive_{seed}.png"
            scene.render.filepath=str(root/img)
            bpy.ops.render.render(write_still=True)
            exposure_mode=EXPOSURE_MODES[(i+attempt+round_id)%len(EXPOSURE_MODES)]
            lens_mode=random.Random(f"adaptive-lens:{seed}").choice(("clean","clean","clean","dust","mud","water_smear"))
            rows=apply_camera(root/img,rows,mode,seed,exposure_mode,lens_mode)
            counts=np.bincount(np.asarray(rows,dtype=np.uint8).ravel(),minlength=256)
            if np.count_nonzero(counts[:23])<3 or (target is not None and counts[target]<MIN_VISIBLE_PIXELS):
                (root/img).unlink()
                continue
            grayscale_png(root/mask,rows)
            row={"image":img,"mask":mask,"split":"train","site_group":site,
                 "seed":seed,"source_type":"synthetic_3d_adaptive",
                 "target_class_id":target,"adaptive_round":round_id,
                 "target_visible_pixels":None if target is None else int(counts[target]),
                 "visible_classes":[k for k in range(23) if counts[k]],
                 "weather":weather,"camera_effect":mode,"camera_view":view,
                 "exposure_mode":exposure_mode,"lens_mode":lens_mode,"partial_trench":partial,
                 "commercial_training_authorized":True,
                 "rights_record":"original procedural geometry and materials; no external assets"}
            if annotated:
                if mode in ("handheld","wide_angle"):
                    blank=np.zeros((SIZE,SIZE,3),dtype=np.uint8)
                    _,family_ids=camera_effect(blank,family_ids,mode,seed)
                    _,instance_ids=camera_effect(blank,instance_ids,mode,seed)
                family_ids[np.asarray(rows)==255]=255
                instance_ids[(np.asarray(rows)==255)|(family_ids==255)]=255
                for iid,entry in instances.items():
                    pixels=instance_ids==iid
                    assert np.all(family_ids[pixels]==entry["family_id"])
                    entry["visible_pixels"]=int(pixels.sum())
                assert set(np.unique(instance_ids))<=set(instances)|{255}
                family_path="fitting_masks/"+Path(mask).name
                instance_path="fitting_instances/"+Path(mask).name
                grayscale_png(root/family_path,family_ids)
                grayscale_png(root/instance_path,instance_ids)
                row.update(fitting_family_mask=family_path,fitting_instance_mask=instance_path,
                           fitting_instances=instances)
            added.append(row);existing.add(site);accepted=True
            print("ADAPTIVE_RENDERED",seed,target,row["target_visible_pixels"],flush=True)
            break
        if not accepted:shortfalls.append({"slot":i,"target_class_id":target,"attempts":MAX_ATTEMPTS})
    data["samples"]=original+added
    manifest.write_text(json.dumps(data,indent=2))
    validate(manifest)
    # Verify both untouched splits byte-for-byte, not only their names.
    for row in original:
        for key in ("image","mask","fitting_family_mask","fitting_instance_mask"):
            if key not in row:continue
            if hashlib.sha256((root/row[key]).read_bytes()).digest()!=hashlib.sha256((base_manifest.parent/row[key]).read_bytes()).digest():
                raise RuntimeError("Base dataset content changed")
    result={"requested":len(targets),"rendered":len(added),"shortfalls":shortfalls,
            "round":round_id,"fitting_annotations_preserved":annotated,
            "capture_modes":{key:sorted({r[key] for r in added}) for key in ("weather","camera_effect","exposure_mode","lens_mode")},
            "production_approved":False}
    (root/"adaptive-report.json").write_text(json.dumps(result,indent=2))
    print(json.dumps(result),flush=True)

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("base_manifest",type=Path);p.add_argument("output",type=Path)
    p.add_argument("plan",type=Path);p.add_argument("--round",type=int,required=True)
    a=p.parse_args(sys.argv[sys.argv.index("--")+1:] if "--" in sys.argv else [])
    extend(a.base_manifest,a.output,json.loads(a.plan.read_text()),a.round)
