"""Shared procedural RGB, semantic masks and verified static 3D correspondences.
Small pilot only; no external model weights, no release authorization."""
import argparse,hashlib,json,math,sys
from pathlib import Path
# Blender --python does not add the script directory to sys.path.
sys.path.insert(0,str(Path(__file__).resolve().parent))
import numpy as np
from synthetic_3d import bpy,Vector,build,geometry_fingerprint
from reference_challenge_3d import calibration

STABLE=(1,2,3,18)
def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

def project(world,K,R,C):
    cam=(world-C)@R
    z=cam[:,2]
    uv=cam@K.T
    return uv[:,:2]/np.where(z>0,z,1.)[:,None],z

def capture(scene,root,name,*,stride=1,render=True):
    bpy.context.view_layer.update()
    K,R,frame=calibration(scene)
    cam=scene.camera
    C=np.asarray(cam.matrix_world.translation,dtype=np.float64)
    w,h=scene.render.resolution_x,scene.render.resolution_y
    lo_x,hi_x,lo_y,hi_y,z=frame
    origin=cam.matrix_world.translation.copy()
    rot=cam.matrix_world.to_3x3()
    deps=bpy.context.evaluated_depsgraph_get()
    mask=np.full((h,w),255,np.uint8)
    xyz=np.zeros((h,w,3),np.float32)
    for y in range(0,h,stride):
        v=hi_y-(y+.5)*(hi_y-lo_y)/h
        for x in range(0,w,stride):
            u=lo_x+(x+.5)*(hi_x-lo_x)/w
            hit,p,_,_,obj,_=scene.ray_cast(deps,origin,(rot@Vector((u,v,z))).normalized())
            if hit:
                label=int(obj.get("semantic_id",255))
                if 0<=label<23:mask[y,x]=label
                if label in STABLE:xyz[y,x]=tuple(p)
    if not render:
        return dict(intrinsics=K,camera_to_world_cv=R,camera_location_m=C.tolist()),xyz,mask
    # Blender image API writes RGBA; use PIL for an exact 8-bit label mask.
    from PIL import Image
    image=root/(name+".png");labels=root/(name+"_mask.png")
    scene.render.filepath=str(image.resolve())
    bpy.ops.render.render(write_still=True)
    Image.fromarray(mask).save(labels)
    with Image.open(image) as im:assert im.size==(w,h)
    row=dict(image=image.name,mask=labels.name,image_sha256=sha(image),mask_sha256=sha(labels),
             intrinsics=K,camera_to_world_cv=R,camera_location_m=C.tolist(),
             stable_pixels=int(np.isin(mask,STABLE).sum()),
             stable_geometry_sha256=geometry_fingerprint(scene,set(STABLE)))
    return row,xyz,mask

def pairs(scene,a,b,xyz,mask):
    K,R,C=(np.asarray(b[k],np.float64) for k in ("intrinsics","camera_to_world_cv","camera_location_m"))
    h,w=mask.shape
    yy,xx=np.where(np.isin(mask,STABLE))
    keep=(xx%4==0)&(yy%4==0);yy,xx=yy[keep],xx[keep]
    world=xyz[yy,xx].astype(np.float64)
    uv,z=project(world,K,R,C)
    good=(z>0)&(uv[:,0]>=1)&(uv[:,0]<w-2)&(uv[:,1]>=1)&(uv[:,1]<h-2)
    src=[];dst=[];points=[];classes=[]
    deps=bpy.context.evaluated_depsgraph_get()
    origin=Vector(C.tolist())
    for i in np.flatnonzero(good):
        target=Vector(world[i].tolist());direction=target-origin
        hit,p,_,_,obj,_=scene.ray_cast(deps,origin,direction.normalized(),distance=direction.length+.03)
        label=int(mask[yy[i],xx[i]])
        # Reject occluded or inconsistent points; exact query ray, no nearest
        # pixel depth proxy. Both labels and world coordinates are supervision.
        if hit and (p-target).length<=.02 and int(obj.get("semantic_id",255))==label:
            src.append((xx[i],yy[i]));dst.append(uv[i]);points.append(world[i]);classes.append(label)
    return dict(a_xy=np.asarray(src,np.float32).reshape(-1,2),b_xy=np.asarray(dst,np.float32).reshape(-1,2),
                world_xyz=np.asarray(points,np.float32).reshape(-1,3),semantic_id=np.asarray(classes,np.uint8))

def choose_views(scene,root,i):
    """Cheap exact-grid ray preflight; never use learned predictions.
    All views retain the same physical phone FOV and fixed site identity.
    """
    cam=scene.camera
    origin=cam.location.copy()
    original=cam.rotation_euler.copy()
    forward=original.to_matrix()@Vector((0,0,-1))
    azimuth=math.atan2(forward.y,forward.x)
    rotations=[original]
    # Preserve the original viewing position; sweep the direction toward
    # roadside objects while retaining some view of the street.
    for tilt in (-.18,-.34):
        for yaw in (0.,.55,-.55,1.10,-1.10,1.65,-1.65):
            angle=azimuth+yaw
            direction=Vector((math.cos(angle),math.sin(angle),tilt))
            rotations.append(direction.to_track_quat("-Z","Y").to_euler())
    best=None; best_low=None
    for attempt,rotation in enumerate(rotations):
        cam.location=origin;cam.rotation_euler=rotation
        a,xyz,mask=capture(scene,root,"preflight",stride=4,render=False)
        # Sparse samples are on precisely the same reference pixel grid
        # used by pairs(), so no estimated coverage threshold is needed.
        cam.location=origin+rotation.to_matrix()@Vector((.22,.04,-.10))
        cam.rotation_euler=rotation.copy()
        cam.rotation_euler.rotate_axis("Y",.045 if i==0 else -.06)
        b,_,_=capture(scene,root,"preflight",stride=8,render=False)
        data=pairs(scene,a,b,xyz,mask)
        n=len(data["a_xy"])
        occupied=len({(int(x)//160,int(y)//90) for x,y in data["a_xy"]})
        # Prefer spread over a single narrow edge. Preserve insufficient
        # support separately; it is not a verified negative match label.
        score=(min(occupied,6),n)
        print("PAIR_PREFLIGHT",attempt,n,occupied,flush=True)
        candidate=(score,rotation.copy(),cam.location.copy(),cam.rotation_euler.copy(),attempt,n)
        if best_low is None or score>best_low[0]:best_low=candidate
        if n>=64 and (best is None or score>best[0]):best=candidate
        if n>=128 and occupied>=3:break
    if best is None:
        best=best_low
        print("LOW_STATIC_SUPPORT_DIAGNOSTIC",best[-1],flush=True)
    _,rotation,b_location,b_rotation,attempt,n=best
    print("PAIR_VIEW_SELECTED",attempt,n,flush=True)
    cam.location=origin;cam.rotation_euler=rotation
    bpy.context.view_layer.update()
    return b_location,b_rotation,attempt,n

def main(root):
    root=Path(root);root.mkdir(parents=True,exist_ok=False)
    rows=[];pair_rows=[]
    for split,base in (("train",710000),("val",730000),("test",750000)):
        for i in range(2):
            seed=base+i;site=str(seed)
            scene=build(seed,view="overview" if i==0 else "oblique",weather="clear")
            scene.render.resolution_x=640;scene.render.resolution_y=360
            scene.render.resolution_percentage=100
            scene.render.pixel_aspect_x=scene.render.pixel_aspect_y=1.
            scene.camera.data.sensor_fit="HORIZONTAL"
            scene.camera.data.sensor_width=1920*scene.camera.data.lens/1311
            scene.cycles.samples=16
            scene.render.image_settings.file_format="PNG"
            b_location,b_rotation,attempt,expected=choose_views(scene,root,i)
            a,xyz,mask=capture(scene,root,site+"_a")
            cam=scene.camera
            cam.location=b_location
            cam.rotation_euler=b_rotation
            scene.view_settings.exposure=-.65 if i==0 else .30
            b,_,_=capture(scene,root,site+"_b")
            assert a["stable_geometry_sha256"]==b["stable_geometry_sha256"]
            data=pairs(scene,a,b,xyz,mask)
            n=len(data["a_xy"])
            if n!=expected:raise ValueError(f"Static correspondence preflight mismatch {site}: expected {expected}, got {n}")
            support="positive_pair_candidate" if n>=64 else "insufficient_static_support"
            assert np.isfinite(data["b_xy"]).all()
            pp=root/(site+"_pairs.npz");np.savez_compressed(pp,**data)
            for view,row in enumerate((a,b)):
                row.update(split=split,site_group=site,visit=view,source_type="procedural_synthetic",
                           commercial_training_authorized=False,training_eligible=False,
                           rights_record="Original procedural pilot; asset-lineage review pending")
                rows.append(row)
            pair_rows.append(dict(split=split,site_group=site,a_image=a["image"],b_image=b["image"],
                file=pp.name,sha256=sha(pp),positive_correspondences=n,view_attempt=attempt,preflight_correspondences=expected,
                support_status=support,matcher_training_eligible=False))
            print("PAIR_SITE",split,site,n,flush=True)
    assert len({r["site_group"] for r in pair_rows})==6
    support_counts={s:{"positive_pair_candidates":sum(r["split"]==s and r["support_status"]=="positive_pair_candidate" for r in pair_rows),
        "insufficient_static_support":sum(r["split"]==s and r["support_status"]=="insufficient_static_support" for r in pair_rows)} for s in ("train","val","test")}
    report=dict(schema_version=1,support_counts=support_counts,positive_pair_support_each_split=all(v["positive_pair_candidates"]>=1 for v in support_counts.values()),status="quarantined_shared_pair_pilot",resolution=[640,360],
                samples=rows,pairs=pair_rows,training_eligible=False,commercial_training_authorized=False,
                production_approved=False,scope="Procedural RGB and exact static ray labels; visibility-selected viewpoints, not representative field sampling; no hard-negative labels or real-world accuracy claim.")
    (root/"manifest.json").write_text(json.dumps(report,indent=2))
    print("SHARED_PAIR_SUPPORT",json.dumps(support_counts),flush=True)
    print("SHARED_PAIR_SUMMARY",json.dumps({s:sum(r["positive_correspondences"] for r in pair_rows if r["split"]==s) for s in ("train","val","test")}),flush=True)

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("output")
    a=p.parse_args(sys.argv[sys.argv.index("--")+1:])
    main(a.output)
