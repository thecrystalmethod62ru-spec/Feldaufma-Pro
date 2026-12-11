"""Experimental target-aware native fitting close-ups; no training promotion.
Use only original procedural geometry and exact visible-instance masks.
"""
import argparse
import json
from pathlib import Path
import math
import sys
import hashlib
sys.path.insert(0,str(Path(__file__).resolve().parent))
import synthetic_3d as s

def run(root):
    root.mkdir(parents=True,exist_ok=False)
    reports=[]
    # V58 pilot: coverage-aware selection, with a native visibility floor.
    # This is an experimental quality screen, not proof of recognition.
    minimum_native_pixels=256
    selected_families={int(v):0 for v in s.FITTING_FAMILIES.values()}
    for seed in (110003,150000,190000):
        s.SIZE=640
        scene=s.build(seed,closed=False,partial=False,view="inspection",weather="overcast",visit=1)
        cam=scene.camera
        baseline=(cam.location.copy(),cam.rotation_euler.copy(),cam.data.lens)
        stable=s.geometry_fingerprint(scene,{1,2,3,18})
        utility=s.geometry_fingerprint(scene,{12,13,14,15,16,17})
        groups={}
        for ob in scene.objects:
            key=ob.get("fitting_instance_id")
            if key is not None and ob.type=="MESH":
                groups.setdefault(key,[]).append(ob)
        lookup={key:i for i,key in enumerate(sorted(groups),1)}
        if len(lookup)>=255:raise ValueError("Too many fitting instances")
        allowed_labels={}
        expected_families={}
        inventory={}
        for key,parts in groups.items():
            iid=lookup[key]
            allowed_labels[iid]={int(ob["semantic_id"]) for ob in parts}
            families={int(ob["fitting_family_id"]) for ob in parts}
            if len(families)!=1 or not families<=set(s.FITTING_FAMILIES.values()):
                raise ValueError(f"Inconsistent fitting family for {key}: {families}")
            expected_families[iid]=next(iter(families))
            kinds={str(ob["fitting_kind"]) for ob in parts if ob.get("fitting_kind")}
            if len(kinds)!=1:
                raise ValueError(f"Missing or ambiguous fitting kind for {key}: {kinds}")
            kind=next(iter(kinds))
            if s.FITTING_FAMILIES[s.FITTING_FAMILY_BY_KIND[kind]]!=expected_families[iid]:
                raise ValueError(f"Fitting kind/family mismatch for {key}")
            inventory[iid]={"kind":kind,"family_id":expected_families[iid]}
        if not lookup:
            reports.append(dict(seed=seed,status="no_fittings_in_scene"))
            continue
        def set_camera(candidate,size):
            loc,rot,lens=candidate
            cam.location=loc;cam.rotation_euler=rot;cam.data.lens=lens
            s.SIZE=size
            scene.render.resolution_x=size;scene.render.resolution_y=size
            scene.render.resolution_percentage=100
            s.bpy.context.view_layer.update()
        def masks(candidate,size):
            set_camera(candidate,size)
            fam=s.np.full((size,size),255,dtype=s.np.uint8)
            inst=fam.copy()
            labels=s.np.asarray(s.mask_rows(scene,fam,inst,lookup),dtype=s.np.uint8)
            # The semantic mask retains utility material classes, while
            # family and instance masks identify fittings independently.
            # Validate each visible instance against its actual mesh labels.
            visible=inst!=255
            assert set(s.np.unique(inst))<=set(expected_families)|{255}
            assert s.np.array_equal(visible,fam!=255)
            for iid in s.np.unique(inst[visible]):
                pixels=inst==iid
                assert s.np.all(fam[pixels]==expected_families[int(iid)])
                assert set(s.np.unique(labels[pixels]))<=allowed_labels[int(iid)]
            return labels,fam,inst
        def count(inst):
            vals=s.np.bincount(inst.ravel(),minlength=256)
            vals[255]=0;vals[0]=0
            return int(vals.argmax()),int(vals.max())
        _,_,base_inst=masks(baseline,96)
        base_id,base_count=count(base_inst)
        best=(base_count,baseline,base_id)
        candidates_by_family={}
        tested=0
        profile_counts={"standing":0,"crouched":0,"optical_closeup":0}
        selected_profile="baseline"
        meta=json.loads(scene["trench_metadata"])
        width=float(meta["width_m"])
        route=json.loads(scene["route_geometry"])["centreline_m"]
        # Limit the bounded exploration to actual assemblies, and place the
        # phone above grade and conservatively outside the local corridor.
        for key in sorted(groups)[:8]:
            corners=[ob.matrix_world@s.Vector(v) for ob in groups[key] for v in ob.bound_box]
            target=sum(corners,s.Vector((0,0,0)))/len(corners)
            if not all(math.isfinite(v) for v in target):continue
            local=min(route,key=lambda q:math.hypot(q[0]-target.x,q[1]-target.y))
            for side in (-1,1):
                for offset in (-.35,.35):
                    # Realistic phone positions: standing, crouched outside
                    # the excavation, and a moderate optical close-up. Never
                    # move the utility or change its dimensions for a larger mask.
                    for profile,clearance,height,lens in (
                            ("standing",.70,1.20,34.),
                            ("crouched",.45,.75,34.),
                            ("optical_closeup",.70,1.20,50.)):
                        location=s.Vector((local[0]+side*(width/2+clearance),target.y+offset,height))
                        if min(math.hypot(location.x-q[0],location.y-q[1]) for q in route)<width/2+.30:continue
                        rotation=(target-location).to_track_quat("-Z","Y").to_euler()
                        candidate=(location,rotation,lens)
                        set_camera(candidate,96)
                        # Reject positions close to scene objects. Check axis
                        # rays and the central viewing ray, not just camera height.
                        deps=s.bpy.context.evaluated_depsgraph_get()
                        near=False
                        directions=(s.Vector((0,0,-1)),s.Vector((1,0,0)),s.Vector((-1,0,0)),
                            s.Vector((0,1,0)),s.Vector((0,-1,0)),s.Vector((0,0,1)),
                            (target-location).normalized())
                        for direction in directions:
                            hit,point,*_=scene.ray_cast(deps,location,direction)
                            if hit and (point-location).length<.22:
                                near=True;break
                        if near:continue
                        tested+=1
                        profile_counts[profile]+=1
                        _,_,inst=masks(candidate,96)
                        n=int((inst==lookup[key]).sum())
                        # Avoid accepting crops which cut through the chosen
                        # fitting at the image boundary.
                        p=inst==lookup[key]
                        if p[:2,:].any() or p[-2:,:].any() or p[:,:2].any() or p[:,-2:].any():continue
                        family=expected_families[lookup[key]]
                        if n>0 and n>=base_count:
                            previous=candidates_by_family.get(family)
                            if previous is None or n>previous[0]:
                                candidates_by_family[family]=(n,candidate,lookup[key],profile)
        # Exact native masks arbitrate the three most promising family
        # candidates. Reuse masks for the final renders to bound ray cost.
        native_base_masks=masks(baseline,640)
        native_id,native_count=count(native_base_masks[2])
        best=(base_count,baseline,native_id)
        selected_masks=native_base_masks
        selected_profile="baseline"
        verified=[]
        shortlist=sorted(candidates_by_family.items(),
                         key=lambda item:(selected_families[item[0]],-item[1][0],item[0]))[:3]
        for family,(n,candidate,iid,profile) in shortlist:
            data=masks(candidate,640)
            pixels=data[2]==iid
            visible=int(pixels.sum())
            edge_clipped=bool(pixels[:4,:].any() or pixels[-4:,:].any()
                              or pixels[:,:4].any() or pixels[:,-4:].any())
            eligible=visible>=minimum_native_pixels and visible>native_count and not edge_clipped
            verified.append(dict(family_id=family,instance_id=iid,coarse_pixels=n,
                                 native_pixels=visible,edge_clipped=edge_clipped,
                                 eligible=eligible,profile=profile))
            if eligible:
                best=(n,candidate,iid)
                selected_masks=data
                selected_profile=profile
                break
        chosen_family=expected_families.get(best[2])
        accepted=selected_profile!="baseline" and chosen_family is not None
        if accepted:selected_families[chosen_family]+=1
        row=dict(seed=seed,candidates_tested=tested,coarse_baseline_pixels=base_count,
                 coarse_selected_pixels=best[0],target_instance=best[2],
                 candidate_profiles=profile_counts,selected_profile=selected_profile,
                 native_candidate_checks=verified,minimum_native_pixels=minimum_native_pixels,
                 target_quality_gate_passed=accepted,
                 target_family_id=chosen_family,
                 site_group=f"procedural_3d_{seed}",fitting_inventory=inventory,renders=[])
        # Retain general views; target close-ups are additional examples.
        for name,candidate in (("baseline",baseline),("targeted",best[1])):
            labels,fam,inst=native_base_masks if name=="baseline" else selected_masks
            set_camera(candidate,640)
            stem=f"{seed}_{name}"
            scene.render.filepath=str(root/(stem+".png"))
            s.bpy.ops.render.render(write_still=True)
            for suffix,data in (("labels",labels),("families",fam),("instances",inst)):
                s.grayscale_png(root/(stem+"-"+suffix+".png"),data)
            assert s.geometry_fingerprint(scene,{1,2,3,18})==stable
            assert s.geometry_fingerprint(scene,{12,13,14,15,16,17})==utility
            iid,pixels=count(inst)
            row["renders"].append(dict(mode=name,image=stem+".png",fitting_pixels=int((inst!=255).sum()),
                semantic_joint_pixels=int((labels==16).sum()),
                fitting_instances={iid:{**entry,"visible_pixels":int((inst==iid).sum())}
                                   for iid,entry in inventory.items()},
                largest_instance_pixels=pixels,target_instance_pixels=int((inst==best[2]).sum()) if best[2] else 0,
                camera_position_m=list(cam.location),lens_mm=float(cam.data.lens),
                sha256=hashlib.sha256((root/(stem+".png")).read_bytes()).hexdigest()))
        a,b=row["renders"]
        assert b["target_instance_pixels"]>=a["largest_instance_pixels"]
        row["native_gain_pixels"]=b["target_instance_pixels"]-a["largest_instance_pixels"]
        row["native_improved"]=row["native_gain_pixels"]>0
        if accepted:
            assert b["target_instance_pixels"]>=minimum_native_pixels and row["native_improved"]
            assert chosen_family in expected_families.values()
        reports.append(row)
    result=dict(status="experimental_closeup_review",production_approved=False,training_promoted=False,
                native_resolution=640,annotation_schema_version=2,camera_search_version=3,
                minimum_native_pixels=minimum_native_pixels,
                selected_family_counts=selected_families,
                accepted_target_frames=sum(selected_families.values()),
                unrepresented_families=[name for name,fid in s.FITTING_FAMILIES.items() if not selected_families[int(fid)]],
                scope="Three-site diagnostic; baseline/fallback frames remain audit evidence, only target_quality_gate_passed identifies eligible closeups, no automatic training promotion.",
                rights="original procedural assets only",sites=reports)
    (root/"closeup-report.json").write_text(json.dumps(result,indent=2))
    print(json.dumps(result,indent=2),flush=True)

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("output",type=Path)
    a=p.parse_args(sys.argv[sys.argv.index("--")+1:])
    run(a.output.resolve())
