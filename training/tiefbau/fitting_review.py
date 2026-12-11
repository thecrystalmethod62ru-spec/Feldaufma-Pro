"""Original close-up fitting review, never used as evaluation or training data."""
import argparse
import json
from pathlib import Path
import sys
import math
import subprocess
import tempfile
sys.path.insert(0,str(Path(__file__).resolve().parent))
from synthetic_3d import bpy,Vector,build,SIZE

KINDS={"Schieber","Anbohrbruecke","Flanschverbindung","Reduktion",
       "Bogen_30","Bogen_45","Bogen_90","Endkappe","T_Stueck_90",
       "Elektroschweissmuffe","Giessharz-Verbindungsmuffe","MV_Schrumpfmuffe"}

def assembly(scene,target):
    instance=target["fitting_instance_id"]
    parts=[obj for obj in scene.objects if obj.type=="MESH" and obj.get("fitting_instance_id")==instance]
    if not parts or any(p.get("fitting_family_id")!=target["fitting_family_id"] for p in parts):
        raise RuntimeError("Inconsistent fitting assembly labels")
    minimum={"Schieber":7,"Anbohrbruecke":4,"Flanschverbindung":3}.get(target.get("fitting_kind"),1)
    if len(parts)<minimum:raise RuntimeError("Missing characteristic fitting components")
    return parts

def bounds(parts):
    points=[obj.matrix_world@v.co for obj in parts for v in obj.data.vertices]
    lo=Vector(tuple(min(v[k] for v in points) for k in range(3)))
    hi=Vector(tuple(max(v[k] for v in points) for k in range(3)))
    return (lo+hi)/2,hi-lo

def visibility(scene,target):
    # Approximate visible fraction on a regular 48x48 camera-ray grid.
    cam=scene.camera
    corners=cam.data.view_frame(scene=scene)
    lo_x=min(v.x for v in corners);hi_x=max(v.x for v in corners)
    lo_y=min(v.y for v in corners);hi_y=max(v.y for v in corners)
    z=corners[0].z
    transform=cam.matrix_world;origin=transform.translation.copy()
    rotation=transform.to_3x3();deps=bpy.context.evaluated_depsgraph_get()
    hits=0;n=48
    for i in range(n):
        for j in range(n):
            x=lo_x+(j+.5)*(hi_x-lo_x)/n
            y=hi_y-(i+.5)*(hi_y-lo_y)/n
            hit,_,_,_,obj,_=scene.ray_cast(deps,origin,(rotation@Vector((x,y,z))).normalized())
            if hit and obj.get("fitting_instance_id")==target["fitting_instance_id"]:hits+=1
    return hits/(n*n)

def position_camera(scene,obj):
    center,extent=bounds(assembly(scene,obj))
    cam=scene.camera
    # In-trench close-up, not a reconstruction of normal phone use.
    # The camera stays above the fitting and is aimed at the real mesh.
    distance=max(.40,max(extent)*1.6)
    for dy in (-.20,.20,0.):
        cam.location=center+Vector((-center.x*.40,dy,distance))
        cam.rotation_euler=(center-cam.location).to_track_quat("-Z","Y").to_euler()
        cam.data.lens=40
        bpy.context.view_layer.update()
        coverage=visibility(scene,obj)
        if coverage>=.012:return coverage,center,extent
    return 0.,center,extent

def render_isolated(scene,destination):
    # Blender 4.0.2/Cycles has crashed rebuilding its BVH on a second
    # camera render in the same process (exit 139). Keep the review process
    # responsible only for scene construction, visibility and metadata.
    destination=Path(destination).resolve()
    scene.render.filepath=str(destination)
    with tempfile.TemporaryDirectory(prefix="fitting-render-") as directory:
        snapshot=Path(directory)/"scene.blend"
        bpy.ops.wm.save_as_mainfile(filepath=str(snapshot),copy=True)
        expr="import bpy; bpy.ops.render.render(write_still=True)"
        subprocess.run([bpy.app.binary_path,"-b",str(snapshot),"-t","2",
            "--python-exit-code","1","--python-expr",expr],check=True,timeout=240)
    if not destination.is_file() or destination.stat().st_size==0:
        raise RuntimeError(f"Missing review image: {destination}")

def review(root,max_scenes,max_images):
    root=Path(root);root.mkdir(parents=True,exist_ok=False)
    found=set();rows=[]
    for i in range(max_scenes):
        seed=810000+i
        scene=build(seed,closed=False,partial=False,view="inspection",weather="clear",visit=0)
        for obj in sorted(list(scene.objects),key=lambda ob:ob.name):
            kind=obj.get("fitting_kind")
            if kind not in KINDS or kind in found:continue
            coverage,center,extent=position_camera(scene,obj)
            if not coverage:continue
            # 640px review output is separate from the 320px training generator.
            scene.render.resolution_x=640;scene.render.resolution_y=640
            scene.cycles.samples=48
            filename=kind.replace("-","_")+"_"+str(seed)+".png"
            render_isolated(scene,root/filename)
            # Keep the object, lighting and viewpoint fixed. At a different
            # focal length its outline spans fewer pixels with the same label.
            scene.camera.data.lens=24
            bpy.context.view_layer.update()
            wide_coverage=visibility(scene,obj)
            if not 0 < wide_coverage < coverage:
                raise RuntimeError(f"Invalid scale pair for {kind}: {coverage}, {wide_coverage}")
            wide_filename=Path(filename).stem+"_wide.png"
            render_isolated(scene,root/wide_filename)
            rows.append(dict(kind=kind,seed=seed,image=filename,
                wide_image=wide_filename,wide_visible_fraction=wide_coverage,
                lens_mm=40,wide_lens_mm=24,
                tagged_mesh_extent_mm=[round(v*1000,2) for v in extent],
                target_center_m=list(center),sampled_visible_fraction=coverage,
                tagged_component_count=len(assembly(scene,obj)),
                scope="tagged fitting assembly; catalogue envelope approximation"))
            found.add(kind)
            print("FITTING_REVIEW",kind,coverage,flush=True)
            if len(rows)>=max_images:break
        if len(rows)>=max_images or found==KINDS:break
    report={"scope":"visual review only; not training data or certified product CAD",
            "images":rows,"not_captured":sorted(KINDS-found),"production_approved":False}
    (root/"review.json").write_text(json.dumps(report,indent=2))
    if not rows:raise RuntimeError("No visible fitting review frames")
    print(json.dumps(report),flush=True)

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("output");p.add_argument("--max-scenes",type=int,default=10)
    p.add_argument("--max-images",type=int,default=6)
    a=p.parse_args(sys.argv[sys.argv.index("--")+1:] if "--" in sys.argv else [])
    if not 1<=a.max_scenes<=40 or not 1<=a.max_images<=12:p.error("bounded review only")
    review(a.output,a.max_scenes,a.max_images)
