"""Offline ORB matching diagnostics on original synthetic challenges.
Homography support is NOT a metric pose estimate. No matches authorize AR recovery."""
import argparse
import hashlib
import json
from pathlib import Path
import cv2
import numpy as np

def load(root,row):
    path=(root/row["image"]).resolve()
    if not path.is_relative_to(root) or hashlib.sha256(path.read_bytes()).hexdigest()!=row["sha256"]:
        raise ValueError("Invalid image provenance")
    image=cv2.imread(str(path),cv2.IMREAD_GRAYSCALE)
    if image is None:raise ValueError("Unreadable image")
    return image

def compare(a,b):
    cv2.setRNGSeed(42)
    orb=cv2.ORB_create(nfeatures=1200)
    ka,da=orb.detectAndCompute(a,None);kb,db=orb.detectAndCompute(b,None)
    result=dict(reference_features=len(ka),query_features=len(kb),mutual_matches=0,inliers=0,
                inlier_ratio=None,reference_grid_cells=0,query_grid_cells=0,
                disposition="insufficient_support")
    if da is None or db is None or min(len(da),len(db))<2:return result
    matcher=cv2.BFMatcher(cv2.NORM_HAMMING)
    def ratio(x,y):
        return {m.queryIdx:m.trainIdx for pair in matcher.knnMatch(x,y,k=2)
                if len(pair)==2 for m,n in [pair] if m.distance<.75*n.distance}
    forward=ratio(da,db);backward=ratio(db,da)
    pairs=[(i,j) for i,j in forward.items() if backward.get(j)==i]
    result["mutual_matches"]=len(pairs)
    if len(pairs)<8:return result
    src=np.float32([ka[i].pt for i,j in pairs]);dst=np.float32([kb[j].pt for i,j in pairs])
    H,mask=cv2.findHomography(src,dst,cv2.RANSAC,3.)
    if H is None or mask is None or not np.isfinite(H).all():return result
    valid=mask.ravel().astype(bool)
    result["inliers"]=int(valid.sum())
    result["inlier_ratio"]=float(valid.mean())
    def grid(points,shape):
        h,w=shape
        return len({(min(3,int(x*4/w)),min(3,int(y*4/h))) for x,y in points})
    result["reference_grid_cells"]=grid(src[valid],a.shape)
    result["query_grid_cells"]=grid(dst[valid],b.shape)
    if result["inliers"]>=20 and result["inlier_ratio"]>=.65 and min(result["reference_grid_cells"],result["query_grid_cells"])>=5:
        result["disposition"]="appearance_match_requires_metric_verification"
    return result

def evaluate(manifest):
    root=Path(manifest).resolve().parent
    data=json.loads(Path(manifest).read_text())
    if data["status"]!="experimental_reference_challenges" or data["production_approved"] is not False:
        raise ValueError("Unexpected challenge inventory")
    groups={}
    for row in data["images"]:
        group=groups.setdefault(row["case"],{})
        if row["variant"] in group:raise ValueError("Duplicate variant")
        group[row["variant"]]=row
    reports=[]
    for case,group in sorted(groups.items()):
        if set(group)!={"reference","revisit","decoy"}:raise ValueError("Missing challenge variants")
        ref=group["reference"];a=load(root,ref)
        for variant in ("revisit","decoy"):
            row=group[variant]
            if row["site_id"]!=ref["site_id"] or row["stable_geometry_sha256"]!=ref["stable_geometry_sha256"]:
                raise ValueError("Site geometry changed")
            distance=float(np.linalg.norm(np.array(row["camera_location_m"])-np.array(ref["camera_location_m"])))
            reports.append(dict(case=case,variant=variant,known_camera_displacement_m=distance,
                **compare(a,load(root,row))))
    return dict(status="experimental_appearance_diagnostics_only",production_approved=False,
                metric_pose_validated=False,pairs=reports)

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("manifest",type=Path);p.add_argument("output",type=Path)
    a=p.parse_args()
    result=evaluate(a.manifest)
    a.output.write_text(json.dumps(result,indent=2))
    print(json.dumps(result,indent=2))
