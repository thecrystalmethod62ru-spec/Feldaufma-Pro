"""V30 temporal construction scenes. Keep the underlying site and utilities
identical; add physically opaque backfill/restoration over the original cut.
Experimental synthetic dataset only. Run using Blender's Python."""
import argparse
import json
import math
import itertools
from pathlib import Path
import sys
sys.path.insert(0,str(Path(__file__).resolve().parent))
from synthetic_3d import (bpy,Vector,build,geometry_fingerprint,mask_rows,apply_camera,
                          grayscale_png,capture_conditions,reference_inventory,camera_effect,SIZE,np)

STAGES=("open","partial","closed")

def cover(scene,stage):
    if stage not in STAGES:raise ValueError("Invalid stage")
    if stage=="open":return []
    meta=json.loads(scene["trench_metadata"])
    route=json.loads(scene["route_geometry"])
    context=json.loads(scene["context_detail"])["kind"]
    depth=meta["depth_m"];width=meta["width_m"]
    k=route["curvature_per_m"];start=route["curve_start_y_m"]
    radius=width/2+.40
    begin=0. if stage=="partial" else -12.
    end=12.
    surface=7 if stage=="partial" else 8 if context=="open_field" else 5 if scene["street_layout"]=="paved_residential" and context not in ("rural_road","industrial") else 4
    def point(x,y,z):
        if not k or y>=start:return (x,y,z)
        t=y-start;a=k*t
        cx=(1-math.cos(a))/k;cy=start+math.sin(a)/k
        inner=width/2+.85
        w=max(0.,min(1.,(4.5-abs(x))/(4.5-inner)));w=w*w*(3-2*w)
        return tuple(Vector((x,y,z)).lerp(Vector((cx+x*math.cos(a),cy-x*math.sin(a),z)),w))
    def volume(name,x0,x1,y0,y1,label,curved):
        n=max(1,math.ceil((y1-y0)/.15));verts=[];faces=[]
        for i in range(n+1):
            y=y0+(y1-y0)*i/n
            for x,z in ((x0,-depth-.04),(x1,-depth-.04),(x1,.025),(x0,.025)):
                verts.append(point(x,y,z) if curved else (x,y,z))
        for i in range(n):
            for j in range(4):
                q=(j+1)%4;faces.append((4*i+j,4*i+q,4*(i+1)+q,4*(i+1)+j))
        faces.extend([(3,2,1,0),tuple(4*n+i for i in range(4))])
        data=bpy.data.meshes.new(name);data.from_pydata(verts,[],faces);data.update()
        ob=bpy.data.objects.new(name,data);bpy.context.collection.objects.link(ob)
        ob["semantic_id"]=label
        # The base scene already owns a world-space material for each class.
        mat=bpy.data.materials.get("class_"+str(label))
        if mat is None:raise RuntimeError("Missing surface material")
        # Blender may retain a same-named material between visits: use the
        # most recently created matching material actually used by this scene.
        candidates=[m for m in bpy.data.materials if m.name=="class_"+str(label) or m.name.startswith("class_"+str(label)+".")]
        used={m.name for o in scene.objects if o.type=="MESH" for m in o.data.materials if m}
        mat=next((m for m in reversed(candidates) if m.name in used),candidates[-1])
        ob.data.materials.append(mat)
        return {"name":name,"x0_m":x0,"x1_m":x1,"y0_m":y0,"y1_m":y1,"surface_class":label}
    volumes=[volume("restored_main_cut",-radius,radius,begin,end,surface,True)]
    j=meta.get("junction")
    if j:
        # Branch lies in the filled half (positive y) for both restoration stages.
        edge=j["outer_end_x_m"];sign=1 if edge>0 else -1
        a,b=sorted((sign*(radius-.08),edge+sign*.09))
        volumes.append(volume("restored_side_cut",a,b,j["start_y_m"]-.09,j["end_y_m"]+.09,surface,False))
    bpy.context.view_layer.update()
    return volumes

def visible_objects(inventory,visible_components):
    groups={}
    for iid,entry in inventory.items():
        key=entry["object_id"]
        obj=groups.setdefault(key,dict(object_id=key,assembly_key=entry["assembly_key"],
            component_ids=[],semantic_ids=set(),bounds_m=[list(v) for v in entry["bounds_m"]],
            visible_pixels=0,visible_components=0))
        obj["component_ids"].append(iid)
        obj["semantic_ids"].add(entry["semantic_id"])
        for axis in range(3):
            obj["bounds_m"][0][axis]=min(obj["bounds_m"][0][axis],entry["bounds_m"][0][axis])
            obj["bounds_m"][1][axis]=max(obj["bounds_m"][1][axis],entry["bounds_m"][1][axis])
        if iid in visible_components:
            obj["visible_pixels"]+=visible_components[iid]["visible_pixels"]
            obj["visible_components"]+=1
    for obj in groups.values():
        obj["semantic_ids"]=sorted(obj["semantic_ids"])
        obj["component_ids"].sort()
    # Entire identity includes hidden components; visibility counts only
    # actual valid pixels. Invisible objects are not positive detections.
    visible={key:obj for key,obj in groups.items() if obj["visible_pixels"]>0}
    assert sum(o["visible_pixels"] for o in visible.values())==sum(c["visible_pixels"] for c in visible_components.values())
    return visible

def reference_group_self_test():
    def entry(key,group,lo,hi,label):
        return dict(object_id=key,assembly_key=group,bounds_m=[lo,hi],semantic_id=label)
    inventory={1:entry("A","building:0",[0,0,0],[1,1,1],1),
               2:entry("A","building:0",[1,0,0],[2,1,1],2),
               3:entry("B","building:1",[2,0,0],[3,1,1],1)}
    first=visible_objects(inventory,{1:dict(visible_pixels=20)})
    second=visible_objects(inventory,{2:dict(visible_pixels=13),3:dict(visible_pixels=8)})
    assert set(first)=={"A"} and set(second)=={"A","B"}
    assert first["A"]["component_ids"]==second["A"]["component_ids"]==[1,2]
    assert first["A"]["bounds_m"]==second["A"]["bounds_m"]==[[0,0,0],[2,1,1]]
    assert first["A"]["visible_pixels"]==20 and second["A"]["visible_pixels"]==13
    assert second["A"]["semantic_ids"]==[1,2]
    print("REFERENCE_ASSEMBLY_SELF_TEST_OK",flush=True)

MIN_REFERENCE_PIXELS=64
MAX_PAIRS_PER_SITE=240

def reference_pairs(samples):
    """Object re-identification labels from known geometry only.
    Same site, different visits. No class, coordinate or identity metadata
    should be supplied as model features; they are ground truth for sampling.
    """
    sites={}
    for row in samples:
        sites.setdefault(row["site_group"],[]).append(row)
    result=[]
    for site,visits in sorted(sites.items()):
        if len({r["split"] for r in visits})!=1:raise ValueError("Reference site split leakage")
        if len({r["visit"] for r in visits})!=len(visits):raise ValueError("Duplicate visit")
        positive=[];negative=[]
        for a,b in itertools.combinations(sorted(visits,key=lambda r:r["visit"]),2):
            def candidates(row):
                return [(k,v) for k,v in sorted(row["visible_reference_objects"].items())
                        if v["visible_pixels"]>=MIN_REFERENCE_PIXELS]
            left,right=candidates(a),candidates(b)
            for aid,av in left:
                for bid,bv in right:
                    same=aid==bid
                    # Hard negatives: matching authored object category, or
                    # matching semantic set for ungrouped components.
                    ak=av["assembly_key"];bk=bv["assembly_key"]
                    category_match=(ak is not None and bk is not None and ak.split(":")[0]==bk.split(":")[0]) or (
                        ak is None and bk is None and av["semantic_ids"]==bv["semantic_ids"])
                    if not same and not category_match:continue
                    if same and (av["component_ids"]!=bv["component_ids"] or av["bounds_m"]!=bv["bounds_m"]):
                        raise ValueError("Object identity inconsistent")
                    row=dict(site_group=site,split=a["split"],same_object=same,
                        a_image=a["image"],b_image=b["image"],
                        a_mask=a["reference_object_mask"],b_mask=b["reference_object_mask"],
                        a_component_ids=av["component_ids"],b_component_ids=bv["component_ids"],
                        a_object_id=aid,b_object_id=bid,
                        a_visible_pixels=av["visible_pixels"],b_visible_pixels=bv["visible_pixels"])
                    (positive if same else negative).append(row)
        # Reproducible bounded sampling across visits and identities. Preserve
        # positives when negatives are scarce; never invent missing examples.
        import random
        rng=random.Random("reference-pairs:"+site)
        rng.shuffle(positive);rng.shuffle(negative)
        positives=positive[:MAX_PAIRS_PER_SITE//2]
        negatives=negative[:min(len(positives),MAX_PAIRS_PER_SITE-len(positives))]
        result.extend(positives+negatives)
    return result

def reference_pair_self_test():
    def ob(key,group,visible):
        return dict(assembly_key=group,visible_pixels=visible,component_ids=[key],
                    bounds_m=[[key,0,0],[key+1,1,1]],semantic_ids=[18])
    def row(visit,objects,split="train"):
        return dict(site_group="fixture",split=split,visit=visit,image=f"{visit}.png",
                    reference_object_mask=f"{visit}.npz",visible_reference_objects=objects)
    a=row(0,{"a":ob(1,"cover:0",120),"b":ob(2,"cover:1",100),"c":ob(3,"cover:2",2)})
    b=row(1,{"a":ob(1,"cover:0",90),"b":ob(2,"cover:1",75),"c":ob(3,"cover:2",100)})
    pairs=reference_pairs([a,b])
    assert len(pairs)==4 and sum(p["same_object"] for p in pairs)==2
    assert all(p["a_object_id"]!="c" for p in pairs)
    assert all(p["same_object"]==(p["a_object_id"]==p["b_object_id"]) for p in pairs)
    assert pairs==reference_pairs([b,a])
    try:reference_pairs([a,{**b,"split":"test"}])
    except ValueError:pass
    else:raise AssertionError("Site split leakage accepted")
    print("REFERENCE_PAIR_SELF_TEST_OK",flush=True)

def generate(root,counts):
    reference_group_self_test()
    reference_pair_self_test()
    root=Path(root);root.mkdir(parents=True,exist_ok=False)
    (root/"images").mkdir();(root/"masks").mkdir();(root/"reference_objects").mkdir()
    samples=[]
    for split_idx,(split,count,base) in enumerate(zip(("train","val","test"),counts,(310000,350000,390000))):
        for i in range(count):
            seed=base+i
            stable=None;original=None;movable=set();reference_baseline=None;site_id=f"procedural_temporal_{seed}"
            for visit,stage in enumerate(STAGES):
                weather,mode=capture_conditions(i*3+visit,split_idx)
                view=("overview","oblique","inspection")[visit]
                # Always build the identical installed trench; stage changes
                # only through opaque covers, never through regenerating pipes.
                scene=build(seed,closed=False,partial=False,view=view,weather=weather,visit=visit)
                meta=json.loads(scene["trench_metadata"])
                route=json.loads(scene["route_geometry"])
                identity=geometry_fingerprint(scene,{1,2,3,18})
                utilities=geometry_fingerprint(scene,set(range(12,18)))
                if stable is None:stable=identity;original=(meta,route,utilities)
                if stable!=identity or original!=(meta,route,utilities):raise RuntimeError("Site geometry changed")
                volumes=cover(scene,stage)
                if geometry_fingerprint(scene,{1,2,3,18})!=stable:raise RuntimeError("Restoration changed stable geometry")
                motion=geometry_fingerprint(scene,{19,20,21})
                if motion in movable:raise RuntimeError("Repeated movable geometry")
                movable.add(motion)
                img=f"images/{split}_{seed}_{stage}.png";mask=f"masks/{split}_{seed}_{stage}.png"
                scene.render.filepath=str((root/img).resolve())
                bpy.ops.render.render(write_still=True)
                lookup,inventory=reference_inventory(scene,site_id)
                if reference_baseline is None:reference_baseline=inventory
                if inventory!=reference_baseline:raise RuntimeError("Reference mesh identities changed")
                refs=np.zeros((SIZE,SIZE),dtype=np.int32)
                raw=mask_rows(scene,reference_ids=refs,reference_lookup=lookup)
                capture_seed=seed+visit*100043
                rows=apply_camera(root/img,raw,mode,capture_seed)
                if mode in ("handheld","wide_angle"):
                    # Replay warp on integer IDs with the same ignore sentinel.
                    # IDs exceed 254; never cast to an 8-bit semantic mask.
                    _,refs=camera_effect(np.zeros((SIZE,SIZE,3),dtype=np.uint8),refs,mode,capture_seed)
                sem=np.asarray(rows)
                refs[sem==255]=255
                if not set(np.unique(refs))<=set(inventory)|{0,255}:
                    raise RuntimeError("Unknown reference identity")
                visible_refs={}
                for iid in np.unique(refs):
                    iid=int(iid)
                    if iid in (0,255):continue
                    p=refs==iid
                    if not np.all(sem[p]==inventory[iid]["semantic_id"]):
                        raise RuntimeError("Reference label mismatch")
                    visible_refs[iid]={**inventory[iid],"visible_pixels":int(p.sum())}
                objects=visible_objects(inventory,visible_refs)
                ref_path=f"reference_objects/{split}_{seed}_{stage}.npz"
                np.savez_compressed(root/ref_path,ids=refs.astype(np.int32))

                grayscale_png(root/mask,rows)
                visible=sorted({v for row in rows for v in row if v!=255})
                if stage=="closed" and set(visible)&set(range(9,18)):
                    raise RuntimeError("Buried geometry visible through restoration")
                samples.append({"image":img,"mask":mask,"split":split,
                    "site_group":f"procedural_temporal_{seed}","seed":seed,"visit":visit,"trench_stage":stage,
                    "source_type":"synthetic_3d_temporal_v30","stable_geometry_sha256":stable,
                    "installed_utility_geometry_sha256":utilities,"movable_geometry_sha256":motion,
                    "trench_metadata":meta,"route_geometry":route,"restoration_volumes":volumes,
                    "context":json.loads(scene["context_detail"]),"visible_classes":visible,"weather":weather,
                    "reference_object_mask":ref_path,"visible_reference_components":visible_refs,
                    "reference_component_count":len(inventory),"visible_reference_objects":objects,
                    "camera_effect":mode,"camera_view":view,"commercial_training_authorized":True,
                    "rights_record":"original procedural geometry and materials; no external assets"})
                print("TEMPORAL_RENDERED",split,seed,stage,visible,flush=True)
    pairs=reference_pairs(samples)
    (root/"reference-pairs.json").write_text(json.dumps({"schema_version":1,
        "scope":"synthetic oracle object proposals; not learned detection or field accuracy",
        "min_visible_pixels":MIN_REFERENCE_PIXELS,"pairs":pairs,
        "counts":{s:{"same":sum(p["split"]==s and p["same_object"] for p in pairs),
                     "different":sum(p["split"]==s and not p["same_object"] for p in pairs)}
                  for s in ("train","val","test")}},indent=2))
    print("REFERENCE_PAIRS_EXPORTED",len(pairs),flush=True)
    (root/"manifest.json").write_text(json.dumps({"schema_version":1,"reference_object_schema":{"version":2,"non_reference":0,"ignore":255,"scope":"site-local mesh component IDs with authored assembly membership; not inferred stability"},"samples":samples},indent=2))

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("output");p.add_argument("--train-sites",type=int,default=2)
    p.add_argument("--val-sites",type=int,default=1);p.add_argument("--test-sites",type=int,default=1)
    a=p.parse_args(sys.argv[sys.argv.index("--")+1:] if "--" in sys.argv else [])
    counts=(a.train_sites,a.val_sites,a.test_sites)
    if min(counts)<1 or max(counts)>1000:p.error("sites must be 1..1000")
    generate(a.output,counts)
