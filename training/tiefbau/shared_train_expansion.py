"""Bounded train-only expansion. No model fitting or commercial approval."""
import argparse,json,sys
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parent))
import numpy as np
from shared_pair_3d import bpy,build,capture,choose_views,pairs,sha

SEEDS=range(810000,810010)
MIN_POINTS=512
TARGET_SITES=3

def main(root):
    root=Path(root);root.mkdir(parents=True,exist_ok=False)
    rows=[];pair_rows=[];attempts=[]
    for seed in SEEDS:
        site=str(seed);i=seed%2
        scene=build(seed,view="overview" if i==0 else "oblique",weather="clear")
        scene.render.resolution_x=640;scene.render.resolution_y=360
        scene.render.resolution_percentage=100
        scene.render.pixel_aspect_x=scene.render.pixel_aspect_y=1.
        scene.camera.data.sensor_fit="HORIZONTAL"
        scene.camera.data.sensor_width=1920*scene.camera.data.lens/1311
        scene.cycles.samples=16
        scene.render.image_settings.file_format="PNG"
        b_location,b_rotation,attempt,expected=choose_views(scene,root,i)
        selected=expected>=MIN_POINTS
        attempts.append(dict(site_group=site,preflight_correspondences=expected,selected=selected))
        print("TRAIN_EXPANSION_PREFLIGHT",site,expected,selected,flush=True)
        if not selected:continue
        a,xyz,mask=capture(scene,root,site+"_a")
        scene.camera.location=b_location
        scene.camera.rotation_euler=b_rotation
        scene.view_settings.exposure=-.65 if i==0 else .30
        b,_,_=capture(scene,root,site+"_b")
        assert a["stable_geometry_sha256"]==b["stable_geometry_sha256"]
        data=pairs(scene,a,b,xyz,mask)
        n=len(data["a_xy"])
        assert n==expected and n>=MIN_POINTS
        assert np.isfinite(data["b_xy"]).all()
        f=root/(site+"_pairs.npz");np.savez_compressed(f,**data)
        for visit,row in enumerate((a,b)):
            row.update(split="train",site_group=site,visit=visit,source_type="procedural_synthetic",
                       commercial_training_authorized=False,training_eligible=False,
                       rights_record="Procedural candidate; asset lineage review pending")
            rows.append(row)
        pair_rows.append(dict(split="train",site_group=site,a_image=a["image"],b_image=b["image"],
                file=f.name,sha256=sha(f),positive_correspondences=n,view_attempt=attempt,
                preflight_correspondences=expected,support_status="positive_pair_candidate",matcher_training_eligible=False))
        print("TRAIN_EXPANSION_SITE",site,n,flush=True)
        if len(pair_rows)>=TARGET_SITES:break
    report=dict(schema_version=1,status="quarantined_train_only_expansion",resolution=[640,360],
                base_pilot_run=48858503776,attempts=attempts,samples=rows,pairs=pair_rows,
                target_sites=TARGET_SITES,minimum_correspondences_per_site=MIN_POINTS,
                target_met=len(pair_rows)==TARGET_SITES,
                training_eligible=False,commercial_training_authorized=False,production_approved=False,
                scope="Geometry-selected procedural train sites only; no validation or test reuse; no learned keypoint labels, hard negatives or real-world accuracy claim.")
    (root/"manifest.json").write_text(json.dumps(report,indent=2))
    print("TRAIN_EXPANSION_SUMMARY",json.dumps(dict(attempted=len(attempts),sites=len(pair_rows),
          points=sum(r["positive_correspondences"] for r in pair_rows),target_met=report["target_met"])),flush=True)

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("output")
    main(p.parse_args(sys.argv[sys.argv.index("--")+1:]).output)
