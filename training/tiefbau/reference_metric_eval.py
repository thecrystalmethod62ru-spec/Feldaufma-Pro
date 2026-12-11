"""V32 offline metric pose diagnostic with ideal reference depth.
Uses only reference 3D points, image matches and query intrinsics for PnP.
Known query pose is used strictly for scoring, never for fitting or acceptance.
Not a test of Android ARCore, actual depth accuracy or field performance."""
import argparse
import hashlib
import json
from pathlib import Path
import cv2
import numpy as np
from reference_challenge_eval import load

def robust_surface_support(points, pixels, shape, tolerance):
    """Reject single-surface consensus even when noisy depth inflates SVD.
    The band is an experimental engineering allowance for reference depth
    uncertainty, not a measured accuracy guarantee. No query truth is used.
    """
    P=np.asarray(points,np.float64);src=np.asarray(pixels,np.float64)
    if len(P)<20 or P.shape!=(len(P),3) or src.shape!=(len(P),2):
        return dict(passed=False,reason="insufficient_surface_support")
    if not np.isfinite(P).all() or not np.isfinite(src).all():
        return dict(passed=False,reason="nonfinite_surface_support")
    band=max(.08,2*tolerance)
    rng=np.random.default_rng(42)
    best=None;count=0
    def consider(origin,normal):
        nonlocal best,count
        norm=np.linalg.norm(normal)
        if norm<1e-8:return
        mask=np.abs((P-origin)@(normal/norm))<=band
        n=int(mask.sum())
        if n>count:best,count=mask,n
    center=P.mean(axis=0)
    _,_,vectors=np.linalg.svd(P-center,full_matrices=False)
    consider(center,vectors[-1])
    for _ in range(128):
        a,b,c=P[rng.choice(len(P),3,replace=False)]
        consider(a,np.cross(b-a,c-a))
    if best is None:return dict(passed=False,reason="degenerate_surface_support")
    if count>=3:
        center=P[best].mean(axis=0)
        _,_,vectors=np.linalg.svd(P[best]-center,full_matrices=False)
        consider(center,vectors[-1])
    outside=~best
    h,w=shape
    grid=np.clip(np.floor(src[outside]*np.array([4/w,4/h])).astype(int),0,3)
    cells=len({tuple(v) for v in grid})
    fraction=count/len(P)
    passed=fraction<.80 and int(outside.sum())>=12 and cells>=3
    return dict(passed=passed,reason="surface_support" if passed else "dominant_surface",
                plane_fraction=fraction,plane_band_m=band,
                off_plane_points=int(outside.sum()),off_plane_grid_cells=cells)


def spatial_agreement(P,q,src,K,shape,full_pose,tolerance):
    """Two disjoint groups of matches, split by reference image grid.
    Independent fitting and cross-validation; never use query ground truth.
    Agreement is not a guarantee of absolute pose accuracy."""
    C,R=full_pose
    h,w=shape
    grid=np.clip(np.floor(src*np.array([4/w,4/h])).astype(int),0,3)
    probes=np.array([[0,0,0],[0,0,1],[0,0,5],[0,0,10],[-5,0,10],[5,0,10]],dtype=np.float64)
    def displacement(a,b):
        ca,ra=a;cb,rb=b
        return float(np.max(np.linalg.norm((ca+probes@ra.T)-(cb+probes@rb.T),axis=1)))
    def subset(indices,heldout):
        item=dict(points=len(indices),heldout_points=len(heldout),inliers=0,grid_cells=0,
                  heldout_inlier_ratio=None,heldout_p95_px=None,reason="insufficient_group_support")
        if min(len(indices),len(heldout))<12:return item,None
        p=P[indices];u=q[indices]
        singular=np.linalg.svd(p-p.mean(axis=0),compute_uv=False)
        if singular[-1]/max(singular[0],1e-9)<.025:
            item["reason"]="nearly_planar_group";return item,None
        try:
            ok,r,t,ids=cv2.solvePnPRansac(p,u,K,None,iterationsCount=300,reprojectionError=2.5,
                                           confidence=.999,flags=cv2.SOLVEPNP_EPNP)
            if not ok or ids is None or len(ids)<12:
                item["reason"]="group_pnp_failed";return item,None
            ids=ids.ravel()
            r,t=cv2.solvePnPRefineLM(p[ids],u[ids],K,None,r,t)
            rot,_=cv2.Rodrigues(r);center=(-rot.T@t).ravel()
            if not np.isfinite(center).all() or not np.isfinite(rot).all():return item,None
            cells=len({tuple(v) for v in grid[indices[ids]]})
            proj,_=cv2.projectPoints(P[heldout],r,t,K,None)
            errors=np.linalg.norm(proj.reshape(-1,2)-q[heldout],axis=1)
            depths=(rot@P[heldout].T+t)[2]
            good=(errors<=2.5)&(depths>0)
            item.update(inliers=len(ids),grid_cells=cells,heldout_inlier_ratio=float(good.mean()),
                        heldout_p95_px=float(np.percentile(errors,95)))
            if len(ids)/len(indices)<.65 or cells<3 or good.mean()<.65:
                item["reason"]="heldout_disagreement";return item,None
            item["reason"]="group_fit_supported"
            return item,(center,rot.T)
        except cv2.error:
            item["reason"]="group_pnp_exception";return item,None
    # Fixed checkerboard partition; no cherry-picking a passing split.
    membership=(grid[:,0]+grid[:,1])%2
    a=np.flatnonzero(membership==0);b=np.flatnonzero(membership==1)
    ga,pa=subset(a,b);gb,pb=subset(b,a)
    result=dict(passed=False,groups=[ga,gb],max_probe_disagreement_m=None,
                limit_m=tolerance,reason="independent_support_missing")
    if pa is None or pb is None:return result
    delta=max(displacement(pa,pb),displacement(pa,(C,R)),displacement(pb,(C,R)))
    result.update(max_probe_disagreement_m=delta,passed=delta<=tolerance,
                  reason="agreement" if delta<=tolerance else "spatial_disagreement")
    return result

class DiskLightGlue:
    """Optional CPU reference matcher; never used by Android production.
    Install upstream LightGlue and its dependencies explicitly before use.
    DISK and LightGlue use Apache-2.0; do not substitute SuperPoint weights.
    """
    def __init__(self):
        import torch
        from lightglue import DISK, LightGlue
        self.torch=torch
        self.extractor=DISK(max_num_keypoints=1600).eval().cpu()
        self.matcher=LightGlue(features="disk").eval().cpu()

    def __call__(self,a,b):
        torch=self.torch
        def tensor(image):
            rgb=cv2.cvtColor(image,cv2.COLOR_GRAY2RGB)
            return torch.from_numpy(rgb).permute(2,0,1).float()/255.
        with torch.inference_mode():
            fa=self.extractor.extract(tensor(a),resize=None)
            fb=self.extractor.extract(tensor(b),resize=None)
            out=self.matcher({"image0":fa,"image1":fb})
            ka=fa["keypoints"][0].cpu().numpy()
            kb=fb["keypoints"][0].cpu().numpy()
            pairs=out["matches"][0].cpu().numpy().reshape(-1,2)
        return ka,kb,pairs

def orb_matches(a,b):
    cv2.setRNGSeed(42)
    orb=cv2.ORB_create(nfeatures=1600)
    ka,da=orb.detectAndCompute(a,None);kb,db=orb.detectAndCompute(b,None)
    if da is None or db is None or min(len(da),len(db))<2:return [],[],[]
    matcher=cv2.BFMatcher(cv2.NORM_HAMMING)
    def ratio(x,y):
        return {m.queryIdx:m.trainIdx for pair in matcher.knnMatch(x,y,k=2)
                if len(pair)==2 for m,n in [pair] if m.distance<.75*n.distance}
    forward=ratio(da,db);backward=ratio(db,da)
    pairs=[(i,j) for i,j in forward.items() if backward.get(j)==i]
    return [k.pt for k in ka],[k.pt for k in kb],pairs

def fit(a,b,xyz,valid,K,tolerance=.05,match_fn=None,audit=None):
    import time
    cv2.setRNGSeed(42)
    report=dict(matches=0,depth_matches=0,inliers=0,reprojection_p95_px=None,
                grid_cells=0,candidate=False,baseline_candidate=False,independent_agreement=None,reason="insufficient_matches")
    start=time.perf_counter()
    ka,kb,pairs=(orb_matches if match_fn is None else match_fn)(a,b)
    report["matching_ms"]=1000*(time.perf_counter()-start)
    # Both matchers must pass identical metric checks; appearance alone cannot authorize recovery.
    pairs=[(int(i),int(j)) for i,j in pairs if 0<=i<len(ka) and 0<=j<len(kb)
           and np.isfinite(ka[i]).all() and np.isfinite(kb[j]).all()]
    if len({i for i,j in pairs})!=len(pairs) or len({j for i,j in pairs})!=len(pairs):
        report["reason"]="ambiguous_match_indices";return report,None
    report["matches"]=len(pairs)
    points=[];pixels=[];reference_pixels=[];h,w=valid.shape
    for i,j in pairs:
        u,v=ka[i];x,y=int(np.floor(u)),int(np.floor(v))
        if not (0<=x<w-1 and 0<=y<h-1):continue
        region=xyz[y:y+2,x:x+2]
        if not valid[y:y+2,x:x+2].all():continue
        if np.max(np.linalg.norm(region-region[0,0],axis=2))>.10:continue
        dx,dy=u-x,v-y
        p=(1-dy)*((1-dx)*region[0,0]+dx*region[0,1])+dy*((1-dx)*region[1,0]+dx*region[1,1])
        points.append(p);pixels.append(kb[j]);reference_pixels.append(ka[i])
    if audit is not None:
        audit.update(points=np.asarray(points,dtype=np.float64).reshape(-1,3),
                     query=np.asarray(pixels,dtype=np.float64).reshape(-1,2),
                     reference=np.asarray(reference_pixels,dtype=np.float64).reshape(-1,2))
    report["depth_matches"]=len(points)
    if len(points)<12:return report,None
    P=np.asarray(points,np.float64);q=np.asarray(pixels,np.float64)
    ok,r,t,ids=cv2.solvePnPRansac(P,q,K,None,iterationsCount=300,reprojectionError=2.5,
                                    confidence=.999,flags=cv2.SOLVEPNP_EPNP)
    if not ok or ids is None or len(ids)<8:
        report["reason"]="pnp_failed";return report,None
    ids=ids.ravel();p=P[ids];u=q[ids]
    r,t=cv2.solvePnPRefineLM(p,u,K,None,r,t)
    R,_=cv2.Rodrigues(r);C=(-R.T@t).ravel()
    projections,_=cv2.projectPoints(p,r,t,K,None)
    errors=np.linalg.norm(projections.reshape(-1,2)-u,axis=1)
    singular=np.linalg.svd(p-p.mean(axis=0),compute_uv=False)
    depth=(R@p.T+t)[2]
    grid=len({(min(3,int(x*4/b.shape[1])),min(3,int(y*4/b.shape[0]))) for x,y in u})
    p95=float(np.percentile(errors,95))
    report.update(inliers=len(ids),inlier_ratio=len(ids)/len(P),reprojection_p95_px=p95,
                  grid_cells=grid,nonplanarity=float(singular[-1]/max(singular[0],1e-9)),
                  reason="metric_candidate_unverified")
    # Conservative guard: planar/repetitive walls alone cannot authorize recovery.
    if len(ids)<20 or len(ids)/len(P)<.65 or grid<5 or p95>2. or np.any(depth<=0):
        report["reason"]="weak_geometry";return report,(C,R.T)
    if report["nonplanarity"]<.035:
        report["reason"]="nearly_planar_support";return report,(C,R.T)
    report["baseline_candidate"]=True
    surface=robust_surface_support(p,np.asarray(reference_pixels)[ids],a.shape,tolerance)
    report["surface_support"]=surface
    if not surface["passed"]:
        report["reason"]=surface["reason"];return report,(C,R.T)
    agreement=spatial_agreement(P,q,np.asarray(reference_pixels),K,a.shape,(C,R.T),tolerance)
    report["independent_agreement"]=agreement
    report["candidate"]=agreement["passed"]
    report["reason"]="independent_candidate_unverified" if agreement["passed"] else agreement["reason"]
    return report,(C,R.T)

DEPTH_PROFILES={
    "ideal":(0.,0.,0.,0.,0.),
    "moderate":(.006,.004,.008,.15,.015),
    "difficult":(.015,.012,.025,.35,.04),
    "severe":(.030,.025,.050,.55,.08),
}

def perturb_depth(xyz,valid,origin,profile,seed):
    """Synthetic engineering stress profiles, not calibrated ARCore errors.
    Bias and noise apply along reference rays; correlated holes simulate
    missing depth. No query truth is used."""
    if profile not in DEPTH_PROFILES:raise ValueError("Invalid depth profile")
    if profile=="ideal":return xyz.copy(),valid.copy()
    sigma0,range_factor,bias_max,dropout,outliers=DEPTH_PROFILES[profile]
    rng=np.random.default_rng(seed)
    h,w=valid.shape
    vec=xyz.astype(np.float64)-np.asarray(origin,dtype=np.float64)
    dist=np.linalg.norm(vec,axis=2)
    unit=vec/np.maximum(dist[...,None],1e-8)
    # Spatially correlated bias over 8x8 patches, plus per-pixel noise.
    coarse=rng.normal(0,sigma0*.55,size=(8,8))
    field=cv2.resize(coarse,(w,h),interpolation=cv2.INTER_LINEAR)
    bias=rng.uniform(-bias_max,bias_max)
    delta=bias+field+rng.normal(0,sigma0+range_factor*dist,size=(h,w))
    bad=rng.random((h,w))<outliers
    delta[bad]+=rng.choice([-1.,1.],size=int(bad.sum()))*rng.uniform(.08,.30,size=int(bad.sum()))
    new_xyz=(np.asarray(origin)+unit*np.maximum(.04,dist+delta)[...,None]).astype(np.float32)
    # Coarse spatial holes keep adjacent valid pixels together for interpolation.
    holes=cv2.resize((rng.random((16,16))<dropout).astype(np.uint8),(w,h),interpolation=cv2.INTER_NEAREST)
    mask=((valid!=0)&(holes==0)).astype(np.uint8)
    new_xyz[mask==0]=0
    return new_xyz,mask

def project_truth(points,row):
    """Known pose projection, exclusively for post-fit scoring."""
    C=np.asarray(row["camera_location_m"],np.float64)
    R=np.asarray(row["camera_to_world_cv"],np.float64)
    K=np.asarray(row["intrinsics"],np.float64)
    if C.shape!=(3,) or R.shape!=(3,3) or K.shape!=(3,3):
        raise ValueError("Invalid truth dimensions")
    if not np.isfinite(C).all() or not np.isfinite(R).all() or not np.isfinite(K).all():
        raise ValueError("Nonfinite truth")
    if not np.allclose(R.T@R,np.eye(3),atol=1e-5) or abs(np.linalg.det(R)-1)>1e-5:
        raise ValueError("Invalid truth rotation")
    camera=(points-C)@R
    p=camera@K.T
    valid=(camera[:,2]>1e-6)&np.isfinite(p).all(axis=1)
    uv=np.full((len(points),2),np.nan)
    uv[valid]=p[valid,:2]/p[valid,2,None]
    return uv,valid

def error_summary(pred,actual,valid):
    if not valid.any():return dict(count=0,median_px=None,p95_px=None,within_2_5_px=None)
    d=np.linalg.norm(pred[valid]-actual[valid],axis=1)
    return dict(count=len(d),median_px=float(np.median(d)),
                p95_px=float(np.percentile(d,95)),within_2_5_px=float(np.mean(d<=2.5)))

def calibration_audit(xyz,valid,ref):
    # Ray map should reproject onto its own pixels before synthetic depth noise.
    y,x=np.nonzero(valid)
    if not len(x):return dict(count=0,median_px=None,p95_px=None,within_2_5_px=None)
    step=max(1,len(x)//4096);x=x[::step];y=y[::step]
    projected,positive=project_truth(xyz[y,x],ref)
    return error_summary(projected,np.column_stack([x,y]),positive)

def match_audit(a,b,audit,ref,row):
    # These diagnostics never participate in pose fitting or acceptance.
    out=dict(identical_rgb_grayscale=bool(np.array_equal(a,b)),
             mean_absolute_gray_difference=float(np.mean(np.abs(a.astype(np.float32)-b))),
             known_camera_displacement_m=float(np.linalg.norm(np.asarray(row["camera_location_m"])-np.asarray(ref["camera_location_m"]))))
    if "points" not in audit or not len(audit["points"]):return out
    points=audit["points"];q=audit["query"];source=audit["reference"]
    expected,valid=project_truth(points,row)
    previous,prev_valid=project_truth(points,ref)
    out.update(reference_reprojection=error_summary(previous,source,prev_valid),
               query_truth_reprojection=error_summary(expected,q,valid),
               query_vs_old_pose_reprojection=error_summary(previous,q,prev_valid),
               observed_image_motion=error_summary(q,source,np.ones(len(q),dtype=bool)),
               expected_image_motion=error_summary(expected,previous,valid&prev_valid))
    return out

def evaluate(manifest,tolerance=.05,depth_profile="ideal",matcher="orb"):
    if matcher not in ("orb","disk_lightglue"):raise ValueError("Unknown matcher")
    match_fn=DiskLightGlue() if matcher=="disk_lightglue" else None
    if depth_profile not in DEPTH_PROFILES:raise ValueError("Unknown depth profile")
    if not 0<tolerance<=.05:raise ValueError("Tolerance must be positive and no greater than 5 cm")
    root=Path(manifest).resolve().parent
    data=json.loads(Path(manifest).read_text())
    if data["status"]!="experimental_reference_challenges" or data["production_approved"] is not False:
        raise ValueError("Unexpected manifest")
    groups={}
    for row in data["images"]:groups.setdefault(row["case"],{})[row["variant"]]=row
    reports=[]
    for case,group in sorted(groups.items()):
        if set(group)!={"reference","revisit","decoy"}:raise ValueError("Missing variants")
        ref=group["reference"];a=load(root,ref)
        source=ref["reference_xyz"];path=(root/source["file"]).resolve()
        if not path.is_relative_to(root) or hashlib.sha256(path.read_bytes()).hexdigest()!=source["sha256"]:
            raise ValueError("Reference depth digest mismatch")
        with np.load(path,allow_pickle=False) as archive:xyz=archive["xyz"];valid=archive["valid"]
        if xyz.shape!=a.shape+(3,) or valid.shape!=a.shape or not np.isfinite(xyz).all() or int(valid.sum())!=source["stable_pixels"]:
            raise ValueError("Reference depth dimensions or support mismatch")
        calibration=calibration_audit(xyz,valid,ref)
        xyz,valid=perturb_depth(xyz,valid,ref["camera_location_m"],depth_profile, int(ref["site_id"])+71)
        for variant in ("revisit","decoy"):
            row=group[variant]
            if row["stable_geometry_sha256"]!=ref["stable_geometry_sha256"]:raise ValueError("Stable geometry changed")
            K=np.asarray(row["intrinsics"],np.float64)
            if K.shape!=(3,3) or not np.isfinite(K).all() or min(K[0,0],K[1,1])<=0:raise ValueError("Invalid intrinsics")
            b=load(root,row);audit={}
            report,pose=fit(a,b,xyz,valid,K,tolerance,match_fn,audit)
            report["calibration_audit"]=calibration
            report["match_audit"]=match_audit(a,b,audit,ref,row)
            result=dict(case=case,variant=variant,depth_profile=depth_profile,reference_valid_pixels=int(valid.sum()),**report,translation_error_m=None,
                        rotation_error_deg=None,probe_errors_m=None,within_tolerance=None)
            if pose is not None:
                C,R=pose
                truth=np.asarray(row["camera_location_m"]);true_R=np.asarray(row["camera_to_world_cv"])
                ang=np.arccos(np.clip((np.trace(R.T@true_R)-1)/2,-1,1))
                error=float(np.linalg.norm(C-truth))
                # Virtual 3D probes at several distances along and across camera
                # axes, not measured route points. Rotation affects distant probes.
                probes={str(d):max(float(np.linalg.norm(C+R@v-truth-true_R@v))
                    for v in (np.array([0.,0.,d]),np.array([d*.5,0.,d]),np.array([-d*.5,0.,d]))) for d in (1,5,10)}
                result.update(translation_error_m=error,rotation_error_deg=float(np.degrees(ang)),
                              probe_errors_m=probes,within_tolerance=error<=tolerance and max(probes.values())<=tolerance)
            reports.append(result)
    candidates=[r for r in reports if r["candidate"]]
    baseline=[r for r in reports if r["baseline_candidate"]]
    return dict(status="experimental_depth_metric_diagnostics",production_approved=False,
                matcher=matcher,tolerance_m=tolerance,reference_depth="exact_blender_rays" if depth_profile=="ideal" else "synthetically_perturbed_blender_rays",
                depth_profile=depth_profile,
                baseline_candidate_count=len(baseline),baseline_outside_tolerance=sum(r["within_tolerance"] is not True for r in baseline),
                candidate_count=len(candidates),candidate_outside_tolerance=sum(r["within_tolerance"] is not True for r in candidates),
                pairs=reports)

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("manifest",type=Path);p.add_argument("output",type=Path)
    p.add_argument("--tolerance",type=float,default=.05)
    p.add_argument("--depth-profile",choices=DEPTH_PROFILES,default="ideal")
    p.add_argument("--matcher",choices=("orb","disk_lightglue"),default="orb")
    a=p.parse_args();result=evaluate(a.manifest,a.tolerance,a.depth_profile,a.matcher)
    a.output.write_text(json.dumps(result,indent=2));print(json.dumps(result,indent=2))
