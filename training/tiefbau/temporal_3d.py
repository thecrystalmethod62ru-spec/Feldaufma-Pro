"""V30 temporal construction scenes. Keep the underlying site and utilities
identical; add physically opaque backfill/restoration over the original cut.
Experimental synthetic dataset only. Run using Blender's Python."""
import argparse
import json
import math
from pathlib import Path
import sys
sys.path.insert(0,str(Path(__file__).resolve().parent))
from synthetic_3d import (bpy,Vector,build,geometry_fingerprint,mask_rows,apply_camera,
                          grayscale_png,capture_conditions)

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

def generate(root,counts):
    root=Path(root);root.mkdir(parents=True,exist_ok=False)
    (root/"images").mkdir();(root/"masks").mkdir()
    samples=[]
    for split_idx,(split,count,base) in enumerate(zip(("train","val","test"),counts,(310000,350000,390000))):
        for i in range(count):
            seed=base+i
            stable=None;original=None;movable=set()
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
                rows=apply_camera(root/img,mask_rows(scene),mode,seed+visit*100043)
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
                    "camera_effect":mode,"camera_view":view,"commercial_training_authorized":True,
                    "rights_record":"original procedural geometry and materials; no external assets"})
                print("TEMPORAL_RENDERED",split,seed,stage,visible,flush=True)
    (root/"manifest.json").write_text(json.dumps({"schema_version":1,"samples":samples},indent=2))

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("output");p.add_argument("--train-sites",type=int,default=2)
    p.add_argument("--val-sites",type=int,default=1);p.add_argument("--test-sites",type=int,default=1)
    a=p.parse_args(sys.argv[sys.argv.index("--")+1:] if "--" in sys.argv else [])
    counts=(a.train_sites,a.val_sites,a.test_sites)
    if min(counts)<1 or max(counts)>1000:p.error("sites must be 1..1000")
    generate(a.output,counts)
