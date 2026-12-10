"""V31 original procedural stress cases for reference matching.
Known camera transforms and site identity are ground truth. These rendered
pairs are diagnostics, not training labels or measured Android performance."""
import argparse
import hashlib
import json
import math
from pathlib import Path
import random
import sys
sys.path.insert(0,str(Path(__file__).resolve().parent))
from synthetic_3d import bpy,Vector,build,geometry_fingerprint

CASES=("repeat_facade","low_texture","occluded","low_light")
def configure(scene,case,seed,variant):
    # A deliberately hard reference wall outside the work corridor, with
    # either repeated indistinguishable bays or almost featureless concrete.
    x=4.8;span=18.;height=3.0
    def material(name,color):
        mat=bpy.data.materials.new(name);mat.use_nodes=True
        p=mat.node_tree.nodes.get("Principled BSDF")
        p.inputs["Base Color"].default_value=(*color,1);p.inputs["Roughness"].default_value=.84
        return mat
    concrete=material("challenge_concrete",(.38,.37,.35))
    frame=material("challenge_frame",(.15,.16,.17))
    dark=material("challenge_window",(.047,.06,.073))
    def box(name,loc,dimensions,label,mat):
        bpy.ops.mesh.primitive_cube_add(size=1,location=loc)
        ob=bpy.context.object;ob.name=name;ob.dimensions=dimensions
        bpy.ops.object.transform_apply(location=False,rotation=False,scale=True)
        ob["semantic_id"]=label;ob.data.materials.append(mat)
        return ob
    if case in ("repeat_facade","low_texture"):
        box("challenge_wall",(x,0,height/2),(.18,span,height),1,concrete)
        if case=="repeat_facade":
            for j in range(9):
                y=-8+2*j
                box("repeating_window_frame",(x-.115,y,1.8),(.10,.95,1.25),2,frame)
                box("repeating_window_glass",(x-.177,y,1.8),(.035,.78,1.06),2,dark)
                box("repeating_sill",(x-.20,y,1.14),(.23,1.06,.08),2,frame)
        else:
            # Remove distinct geometry behind the wall from this view.
            pass
    if case=="occluded" and variant!="reference":
        # Screen appears only at revisit, directly in the camera's line of sight.
        y={"revisit":-1.80,"decoy":0.0}[variant]
        ob=box("temporary_occlusion",(1.20,y+.75,1.15),(1.60,.14,2.30),21,dark)
        ob.rotation_euler.z=math.atan2(-1.80,3.0)
    if case=="low_light" and variant!="reference":
        scene.view_settings.exposure=-2.2
        for ob in scene.objects:
            if ob.type=="LIGHT":ob.data.energy*=.12
        scene.world.node_tree.nodes.get("Background").inputs[1].default_value=.13
    bpy.context.view_layer.update()

def calibration(scene):
    cam=scene.camera
    corners=cam.data.view_frame(scene=scene)
    lo_x=min(v.x for v in corners);hi_x=max(v.x for v in corners)
    lo_y=min(v.y for v in corners);hi_y=max(v.y for v in corners)
    w=scene.render.resolution_x;h=scene.render.resolution_y
    z=-corners[0].z
    K=[[w*z/(hi_x-lo_x),0.,-lo_x*w/(hi_x-lo_x)-.5],
       [0.,h*z/(hi_y-lo_y),hi_y*h/(hi_y-lo_y)-.5],[0.,0.,1.]]
    # Blender camera looks down -Z; OpenCV looks down +Z, with +Y down.
    rotation=cam.matrix_world.to_3x3()
    R=[[float(rotation[i][j])*(1 if j==0 else -1) for j in range(3)] for i in range(3)]
    return K,R,(lo_x,hi_x,lo_y,hi_y,-z)

def reference_map(scene,path,frame):
    import numpy as np
    cam=scene.camera;w=scene.render.resolution_x;h=scene.render.resolution_y
    xyz=np.zeros((h,w,3),dtype=np.float32);valid=np.zeros((h,w),dtype=np.uint8)
    lo_x,hi_x,lo_y,hi_y,z=frame
    origin=cam.matrix_world.translation.copy();rot=cam.matrix_world.to_3x3()
    deps=bpy.context.evaluated_depsgraph_get()
    for iy in range(h):
        for ix in range(w):
            u=lo_x+(ix+.5)*(hi_x-lo_x)/w;v=hi_y-(iy+.5)*(hi_y-lo_y)/h
            hit,p,_,_,obj,_=scene.ray_cast(deps,origin,(rot@Vector((u,v,z))).normalized())
            if hit and int(obj.get("semantic_id",0)) in (1,2,3,18):
                xyz[iy,ix]=tuple(p);valid[iy,ix]=1
    np.savez_compressed(path,xyz=xyz,valid=valid)
    return {"file":path.name,"sha256":hashlib.sha256(path.read_bytes()).hexdigest(),
            "stable_pixels":int(valid.sum())}

def render(root,case,seed,variant):
    scene=build(seed,closed=False,view="overview",weather="clear",visit=0,partial=False)
    configure(scene,case,seed,variant)
    cam=scene.camera
    # Fixed geometric baseline: one true revisit with a small camera shift,
    # and a deliberately misleading repeated-bay view shifted by two metres.
    x=2.8 if case in ("repeat_facade","low_texture") else 1.65
    y={"reference":-2.0,"revisit":-1.80,"decoy":0.0}[variant]
    z=1.55
    cam.location=(x,y,z)
    target=Vector((4.8,y,1.7)) if case in ("repeat_facade","low_texture") else Vector((-.15,y+3,-.05))
    cam.rotation_euler=(target-cam.location).to_track_quat("-Z","Y").to_euler()
    cam.data.lens=25
    bpy.context.view_layer.update()
    name=f"{case}_{variant}.png"
    scene.render.filepath=str((root/name).resolve())
    bpy.ops.render.render(write_still=True)
    K,R,frame=calibration(scene)
    depth=reference_map(scene,root/f"{case}_reference_xyz.npz",frame) if variant=="reference" else None
    return dict(intrinsics=K,camera_to_world_cv=R,reference_xyz=depth,image=name,sha256=hashlib.sha256((root/name).read_bytes()).hexdigest(),
        case=case,variant=variant,site_id=str(seed),camera_location_m=list(cam.location),
        camera_rotation_rad=list(cam.rotation_euler),
        screen_present=case=="occluded" and variant!="reference",
        low_light_applied=case=="low_light" and variant!="reference",
        stable_geometry_sha256=geometry_fingerprint(scene,{1,2,3,18}))

def generate(root):
    root=Path(root);root.mkdir(parents=True,exist_ok=False)
    images=[]
    for i,case in enumerate(CASES):
        seed=410000+i
        for variant in ("reference","revisit","decoy"):
            images.append(render(root,case,seed,variant))
    (root/"manifest.json").write_text(json.dumps(dict(status="experimental_reference_challenges",
        production_approved=False,images=images),indent=2))
    print("REFERENCE_CHALLENGE_RENDERED",len(images),flush=True)

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("output")
    a=p.parse_args(sys.argv[sys.argv.index("--")+1:] if "--" in sys.argv else [])
    generate(a.output)
