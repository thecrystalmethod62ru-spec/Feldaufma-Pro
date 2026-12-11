"""Prepare experimental closeups as training-only additions to an existing dataset.
Never alter the original manifest or promote a model. Only original, known train
sites are eligible. Run with numpy and Pillow; no Blender or TensorFlow needed.
"""
import argparse
import hashlib
import json
from pathlib import Path
import tempfile
import numpy as np
from PIL import Image
from dataset import validate, local_path, digest

FAMILIES={"Schieber":1,"Muffe":2,"Bogen":3,"T_Stueck":4,"Reduktion":5,
          "Endkappe":6,"Anbohrbruecke":7,"Flanschverbindung":8}
KINDS={"Schieber":1,"Elektroschweissmuffe":2,"MV_Schrumpfmuffe":2,
       "Giessharz-Verbindungsmuffe":2,"Bogen_30":3,"Bogen_45":3,"Bogen_90":3,
       "T_Stueck_90":4,"Reduktion":5,"Endkappe":6,"Anbohrbruecke":7,
       "Flanschverbindung":8}
SIZE=320

def prepare_view(root,view,site):
    image=local_path(root,view["image"])
    if digest(image)!=view["sha256"]:raise ValueError("RGB digest mismatch")
    with Image.open(image) as im:
        if im.size!=(640,640):raise ValueError("Unexpected RGB size")
        rgb=im.convert("RGB").resize((SIZE,SIZE),Image.Resampling.LANCZOS)
    arrays=[]
    for suffix in ("labels","families","instances"):
        p=local_path(root,image.stem+"-"+suffix+".png")
        with Image.open(p) as im:
            if im.mode!="L" or im.size!=(640,640):raise ValueError("Invalid annotation image")
            arrays.append(np.array(im))
    sem,fam,ins=arrays
    known=ins!=255
    if not np.array_equal(known,fam!=255) or not np.all(np.isin(sem[known],[12,13,14,15,16,17])):
        raise ValueError("Misaligned annotation semantics")
    inventory={int(k):v for k,v in view["fitting_instances"].items()}
    reference={int(k):v for k,v in site["fitting_inventory"].items()}
    if set(inventory)!=set(reference) or not set(np.unique(ins[known]))<=set(inventory):
        raise ValueError("Unknown or missing instance identity")
    for iid,entry in inventory.items():
        pixels=ins==iid
        if not 1<=iid<255 or entry["family_id"]!=KINDS.get(entry["kind"]) or any(
                entry[k]!=reference[iid][k] for k in ("kind","family_id")):
            raise ValueError("Incorrect kind/family identity")
        if int(pixels.sum())!=entry["visible_pixels"] or np.any(fam[pixels]!=entry["family_id"]):
            raise ValueError("Incorrect source instance mask")
    if int(known.sum())!=view["fitting_pixels"]:raise ValueError("Incorrect source pixel count")
    # Use one common pixel-center sampling phase for all three masks.
    sem,fam,ins=(a[1::2,1::2].copy() for a in arrays)
    # A mixed 2x2 source block is ambiguous after image downsampling. Ignore
    # every such output pixel instead of teaching a contradictory edge label.
    ambiguous=np.zeros((SIZE,SIZE),bool)
    for a in arrays:
        center=a[1::2,1::2]
        for y,x in ((0,0),(0,1),(1,0)):
            ambiguous|=a[y::2,x::2]!=center
    sem[ambiguous]=255;fam[ambiguous]=255;ins[ambiguous]=255
    out={str(iid):{**entry,"visible_pixels":int((ins==iid).sum())}
         for iid,entry in inventory.items()}
    return rgb,(sem,fam,ins),out

def append_closeups(manifest,report_path):
    manifest=Path(manifest).resolve();report_path=Path(report_path).resolve()
    validate(manifest)
    base=json.loads(manifest.read_text())
    report=json.loads(report_path.read_text())
    if (report.get("annotation_schema_version")!=2 or report.get("native_resolution")!=640
        or report.get("production_approved") is not False or report.get("training_promoted") is not False
        or report.get("rights")!="original procedural assets only"):
        raise ValueError("Unverified closeup report")
    if base.get("fitting_family_ids")!=FAMILIES or base.get("fitting_instance_ignore")!=255:
        raise ValueError("Incompatible base annotation schema")
    root=manifest.parent
    split_by_site={r["site_group"]:r["split"] for r in base["samples"]}
    synthetic_train_sites={r["site_group"] for r in base["samples"]
        if r["split"]=="train" and str(r.get("source_type","")).startswith("synthetic_3d_")}
    existing={digest(local_path(root,r["image"])) for r in base["samples"]}
    # Keep outputs separate from original data and never overwrite an old run.
    output=root/"experimental_closeups"
    new_manifest=root/"manifest-closeups-experimental.json"
    if output.exists() or new_manifest.exists():raise FileExistsError("Output already exists")
    added=[];skipped=[]
    with tempfile.TemporaryDirectory(dir=root) as tmp:
        stage=Path(tmp)/output.name;stage.mkdir()
        for site in report["sites"]:
            key=site.get("site_group")
            if key not in synthetic_train_sites or split_by_site.get(key)!="train":
                skipped.append({"site":key,"reason":"not_existing_synthetic_train_site"});continue
            for view in site.get("renders",[]):
                if view["mode"]!="targeted":continue
                rgb,masks,inventory=prepare_view(report_path.parent,view,site)
                if not any(v["visible_pixels"] for v in inventory.values()):
                    skipped.append({"site":key,"reason":"no_retained_instance_pixels"});continue
                stem=f"site_{int(site['seed'])}_{len(added)}"
                names=[stem+suffix+".png" for suffix in ("","-labels","-families","-instances")]
                rgb.save(stage/names[0])
                h=digest(stage/names[0])
                if h in existing:
                    (stage/names[0]).unlink()
                    skipped.append({"site":key,"reason":"duplicate_rgb"});continue
                existing.add(h)
                for name,mask in zip(names[1:],masks):Image.fromarray(mask).save(stage/name)
                paths=[str(Path(output.name)/name) for name in names]
                added.append(dict(image=paths[0],mask=paths[1],fitting_family_mask=paths[2],
                    fitting_instance_mask=paths[3],fitting_instances=inventory,
                    split="train",site_group=key,source_type="synthetic_3d_closeup_experimental",
                    commercial_training_authorized=True,rights_record=report["rights"],
                    source_rgb_sha256=view["sha256"],source_report_sha256=digest(report_path)))
        if not added:
            return dict(added=0,skipped=skipped,production_approved=False)
        stage.rename(output)
        try:
            new_manifest.write_text(json.dumps({**base,"samples":base["samples"]+added},indent=2))
            validate(new_manifest)
        except Exception:
            import shutil
            new_manifest.unlink(missing_ok=True)
            shutil.rmtree(output)
            raise
    return dict(added=len(added),skipped=skipped,manifest=str(new_manifest),production_approved=False)

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("base_manifest",type=Path);p.add_argument("closeup_report",type=Path)
    a=p.parse_args()
    print(json.dumps(append_closeups(a.base_manifest,a.closeup_report),indent=2))
