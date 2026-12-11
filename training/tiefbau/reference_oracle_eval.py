"""Oracle correspondence diagnostic, never a production recovery method.

Known query pose generates idealized correspondences only to isolate the
metric geometry stage. Query occlusions and real feature detection are
intentionally bypassed. All actual pose fits use reference XYZ and query
pixels; the original acceptance gates stay unchanged.
"""
import argparse
import hashlib
import json
from pathlib import Path

import numpy as np
from reference_challenge_eval import load
from reference_metric_eval import DEPTH_PROFILES, fit, perturb_depth, project_truth
from reference_hybrid_eval import score


def oracle_pairs(xyz, valid, row, shape, seed, noise_px):
    """Stratified points on stable reference surfaces, projected by truth."""
    h,w=valid.shape
    # Match the interpolation support required by fit(), including its
    # discontinuity guard. The oracle uses the unperturbed reference.
    ys,xs=np.nonzero(valid[:-1,:-1].astype(bool)&valid[1:,:-1].astype(bool)
                     &valid[:-1,1:].astype(bool)&valid[1:,1:].astype(bool))
    pts=xyz[ys,xs]
    smooth=np.maximum.reduce([np.linalg.norm(xyz[ys+dy,xs+dx]-pts,axis=1)
                              for dy,dx in ((1,0),(0,1),(1,1))])<=.10
    uv,positive=project_truth(pts,row)
    qh,qw=shape
    keep=smooth&positive&(uv[:,0]>=2)&(uv[:,0]<qw-2)&(uv[:,1]>=2)&(uv[:,1]<qh-2)
    xs,ys,uv=xs[keep],ys[keep],uv[keep]
    rng=np.random.default_rng(seed)
    cells=(ys*4//h)*4+xs*4//w
    indices=[]
    for cell in range(16):
        group=np.flatnonzero(cells==cell)
        if len(group):
            indices.extend(rng.choice(group,min(32,len(group)),replace=False))
    indices=np.asarray(indices,dtype=int)
    a=np.column_stack([xs[indices],ys[indices]]).astype(np.float64)
    b=uv[indices]+rng.normal(0,noise_px,(len(indices),2))
    keep=(b[:,0]>=0)&(b[:,0]<qw)&(b[:,1]>=0)&(b[:,1]<qh)
    a,b=a[keep],b[keep]
    pairs=np.column_stack([np.arange(len(a)),np.arange(len(a))])
    return a,b,pairs


def evaluate(manifest,tolerance=.05):
    if not 0<tolerance<=.05:
        raise ValueError("Invalid spatial tolerance")
    root=Path(manifest).resolve().parent
    data=json.loads(Path(manifest).read_text())
    if data["status"]!="experimental_reference_challenges" or data["production_approved"] is not False:
        raise ValueError("Unexpected manifest")
    groups={}
    for row in data["images"]:
        group=groups.setdefault(row["case"],{})
        if row["variant"] in group:
            raise ValueError("Duplicate variant")
        group[row["variant"]]=row
    rows=[]
    for case,group in sorted(groups.items()):
        if set(group)!={"reference","revisit","decoy"}:
            raise ValueError("Unexpected variants")
        ref=group["reference"];a=load(root,ref)
        source=ref["reference_xyz"]
        path=(root/source["file"]).resolve()
        if not path.is_relative_to(root) or hashlib.sha256(path.read_bytes()).hexdigest()!=source["sha256"]:
            raise ValueError("Reference depth digest mismatch")
        with np.load(path,allow_pickle=False) as archive:
            xyz,valid=archive["xyz"],archive["valid"]
        if xyz.shape!=a.shape+(3,) or valid.shape!=a.shape or not np.isfinite(xyz).all() or int(valid.sum())!=source["stable_pixels"]:
            raise ValueError("Invalid reference depth")
        for variant in ("revisit","decoy"):
            row=group[variant];b=load(root,row)
            if row["site_id"]!=ref["site_id"] or row["stable_geometry_sha256"]!=ref["stable_geometry_sha256"]:
                raise ValueError("Stable geometry changed")
            K=np.asarray(row["intrinsics"],np.float64)
            if K.shape!=(3,3) or not np.isfinite(K).all() or min(K[0,0],K[1,1])<=0:
                raise ValueError("Invalid intrinsics")
            for noise in (0.,.5,1.):
                matches=oracle_pairs(xyz,valid,row,b.shape,int(ref["site_id"])+19,noise)
                for profile in DEPTH_PROFILES:
                    points,mask=perturb_depth(xyz,valid,ref["camera_location_m"],profile,int(ref["site_id"])+71)
                    report,pose=fit(a,b,points,mask,K,tolerance,lambda _a,_b:matches)
                    rows.append(dict(case=case,variant=variant,depth_profile=profile,
                                     query_noise_px=noise,**report,**score(pose,row,tolerance)))
    summary={}
    for noise in (0.,.5,1.):
        for profile in DEPTH_PROFILES:
            subset=[r for r in rows if r["depth_profile"]==profile and r["query_noise_px"]==noise]
            summary[f"{profile}:{noise}"]=dict(pairs=len(subset),
                fitted=sum(r["within_tolerance"] is not None for r in subset),
                accurate_fits=sum(r["within_tolerance"] is True for r in subset),
                accepted_accurate=sum(r["candidate"] and r["within_tolerance"] is True for r in subset),
                accepted_inaccurate=sum(r["candidate"] and r["within_tolerance"] is not True for r in subset),
                rejected_accurate=sum(not r["candidate"] and r["within_tolerance"] is True for r in subset),
                rejected=sum(not r["candidate"] for r in subset))
    return dict(status="experimental_oracle_geometry_control",production_approved=False,
                correspondence_source="known_query_pose_not_real_image_matching",
                query_occlusion_checked=False,tolerance_m=tolerance,summary=summary,pairs=rows)


if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest",type=Path);p.add_argument("output",type=Path)
    p.add_argument("--tolerance",type=float,default=.05)
    args=p.parse_args()
    result=evaluate(args.manifest,args.tolerance)
    args.output.write_text(json.dumps(result,indent=2))
    print(json.dumps(result["summary"],indent=2))
