"""Experimental fitting-family and instance-centre learner; never shipped automatically."""
import argparse
import json
from pathlib import Path
import numpy as np
import tensorflow as tf
from dataset import validate,local_path
from train import model,SIZE

FAMILIES={"Schieber":1,"Muffe":2,"Bogen":3,"T_Stueck":4,"Reduktion":5,
          "Endkappe":6,"Anbohrbruecke":7,"Flanschverbindung":8}
N=9
IGNORE=255
# Only kinds actually annotated by the generator. No manufacturer or DN
# inference; Schieber has one documented label, not fictitious subtypes.
KINDS=("Schieber","Elektroschweissmuffe","MV_Schrumpfmuffe",
       "Giessharz-Verbindungsmuffe","Bogen_30","Bogen_45","Bogen_90",
       "T_Stueck_90","Reduktion","Endkappe","Anbohrbruecke","Flanschverbindung")
KIND_FAMILY=(1,2,2,2,3,3,3,4,5,6,7,8)
K=len(KINDS)
OUTPUT=N+2+K

def kind_options(family):
    return [i for i,f in enumerate(KIND_FAMILY) if f==family]

def targets(semantic,family,instances,inventory):
    if semantic.shape!=family.shape or family.shape!=instances.shape:
        raise ValueError("Mismatched annotation dimensions")
    if not np.all(np.isin(family,[*FAMILIES.values(),IGNORE])):
        raise ValueError("Unknown fitting family")
    known=instances!=IGNORE
    if not np.all(np.isin(semantic[known],[12,13,14,15,16,17])):
        raise ValueError("Instance outside visible utilities")
    if np.any(known & (family==IGNORE)):
        raise ValueError("Instance without family")
    if set(np.unique(instances[known]))-set(inventory):
        raise ValueError("Unknown fitting instance")
    y,x=np.indices(family.shape,dtype=np.float32)
    result=np.zeros((*family.shape,4),np.float32)
    result[...,3]=IGNORE
    # Unknown fitting labels on utility surfaces are not reliable negatives.
    result[...,0]=np.where((semantic==IGNORE)|np.isin(semantic,[12,13,14,15,16,17]),IGNORE,0)
    result[...,0][known]=family[known]
    for iid,entry in inventory.items():
        pixels=instances==iid
        if entry["family_id"] not in FAMILIES.values() or np.any(family[pixels]!=entry["family_id"]):
            raise ValueError("Inconsistent family/instance")
        if int(pixels.sum())!=entry["visible_pixels"]:
            raise ValueError("Instance pixel count changed")
        kind=entry.get("kind")
        if kind not in KINDS or KIND_FAMILY[KINDS.index(kind)]!=entry["family_id"]:
            raise ValueError("Invalid fitting kind/family")
        if pixels.any():
            result[...,3][pixels]=KINDS.index(kind)
            # Predict a shared visible centroid, not the arbitrary instance ID.
            result[...,1][pixels]=(x[pixels].mean()-x[pixels])/family.shape[1]
            result[...,2][pixels]=(y[pixels].mean()-y[pixels])/family.shape[0]
    return result

def png(path,channels):
    return tf.io.decode_png(tf.io.read_file(str(path)),channels=channels).numpy()

def load(manifest):
    manifest=Path(manifest).resolve();validate(manifest)
    data=json.loads(manifest.read_text())
    if data.get("fitting_family_ids")!=FAMILIES or data.get("fitting_instance_ignore")!=IGNORE:
        raise ValueError("Missing supported fitting annotations")
    groups={k:[] for k in ("train","val","test")}
    for row in data["samples"]:
        def path(key):return local_path(manifest.parent,row[key])
        rgb=png(path("image"),3)
        sem=png(path("mask"),1)[...,0]
        fam=png(path("fitting_family_mask"),1)[...,0]
        ins=png(path("fitting_instance_mask"),1)[...,0]
        inventory={int(k):v for k,v in row["fitting_instances"].items()}
        if rgb.shape!=(SIZE,SIZE,3) or sem.shape!=(SIZE,SIZE):
            raise ValueError("Unexpected fitting input dimensions")
        t=targets(sem,fam,ins,inventory)
        groups[row["split"]].append((rgb,t,ins))
    if not any(np.any((t[...,0]>0)&(t[...,0]<N)) for _,t,_ in groups["train"]):
        raise ValueError("No visible training fittings; generate more diverse scenes")
    return groups

def network():
    base=model()
    # Reuse the mobile architecture, not its trained weights or output contract.
    features=base.layers[-2].output
    L=tf.keras.layers
    logits=L.Conv2D(N,1,name="fitting_family_logits")(features)
    offsets=L.Conv2D(2,1,activation="tanh",name="visible_centroid_offsets")(features)
    kinds=L.Conv2D(K,1,name="fitting_kind_logits")(features)
    return tf.keras.Model(base.input,L.Concatenate(name="fitting_predictions")([logits,offsets,kinds]),
                          name="SpatialAI_FittingInstances_experimental")

def balanced_family_loss(ce,positive,valid):
    """Average foreground/background separately; ignore unknown pixels.

    Experimental: a tiny fitting must not lose nearly all gradient to the
    surrounding background. Empty strata have zero weight, not NaN.
    """
    negative=valid&~positive
    p=tf.cast(positive,ce.dtype);n=tf.cast(negative,ce.dtype)
    pc=tf.reduce_sum(p);nc=tf.reduce_sum(n)
    pm=tf.math.divide_no_nan(tf.reduce_sum(tf.where(positive,ce,0.)),pc)
    nm=tf.math.divide_no_nan(tf.reduce_sum(tf.where(negative,ce,0.)),nc)
    strata=tf.cast(pc>0,ce.dtype)+tf.cast(nc>0,ce.dtype)
    return tf.math.divide_no_nan(pm+nm,strata)


def loss(target,prediction,balanced=False):
    labels=tf.cast(target[...,0],tf.int32)
    valid=labels!=IGNORE
    positive=valid&(labels>0)
    safe=tf.where(valid,labels,0)
    ce=tf.nn.sparse_softmax_cross_entropy_with_logits(labels=safe,logits=prediction[...,:N])
    weights=tf.where(positive,8.,tf.where(valid,1.,0.))
    family_loss=(balanced_family_loss(ce,positive,valid) if balanced else
                 tf.math.divide_no_nan(tf.reduce_sum(ce*weights),tf.reduce_sum(weights)))
    delta=tf.abs(target[...,1:3]-prediction[...,N:N+2])
    huber=tf.where(delta<.05,.5*tf.square(delta)/.05,delta-.025)
    offset_loss=tf.math.divide_no_nan(tf.reduce_sum(huber*tf.cast(positive[...,None],tf.float32)),
                                     2*tf.reduce_sum(tf.cast(positive,tf.float32)))
    kind_labels=tf.cast(target[...,3],tf.int32)
    known=positive&(kind_labels!=IGNORE)
    safe_kind=tf.where(known,kind_labels,0)
    # Compete within the annotated family, not against unrelated shapes.
    allowed=tf.equal(labels[...,None],tf.constant(KIND_FAMILY,dtype=tf.int32))
    kind_logits=tf.where(allowed,prediction[...,N+2:],tf.constant(-1e4,tf.float32))
    kind_ce=tf.nn.sparse_softmax_cross_entropy_with_logits(labels=safe_kind,logits=kind_logits)
    kind_loss=tf.math.divide_no_nan(tf.reduce_sum(tf.where(known,kind_ce,0.)),
                                   tf.reduce_sum(tf.cast(known,tf.float32)))
    return family_loss+8*offset_loss+kind_loss

def balanced_loss(target,prediction):
    return loss(target,prediction,balanced=True)

# Image-scale variation is not physical DN variation. Preserve family/kind
# labels and recompute visible centroids after every crop or resize.
def scale_view(rgb,target,ids,factor):
    if not .5<=factor<=1.5:raise ValueError("Invalid image scale")
    if factor==1:return rgb,target,ids
    side=max(1,int(round(SIZE*factor)))
    resized_rgb=tf.image.resize(rgb,(side,side),method="bilinear").numpy()
    resized_target=tf.image.resize(target,(side,side),method="nearest").numpy()
    resized_ids=tf.image.resize(ids[...,None],(side,side),method="nearest").numpy()[...,0]
    # Central crop for zoom-in; unobserved padding is ignored, not a negative.
    src=max(0,(side-SIZE)//2);dst=max(0,(SIZE-side)//2);n=min(side,SIZE)
    s=np.s_[src:src+n,src:src+n];d=np.s_[dst:dst+n,dst:dst+n]
    out_rgb=np.full(rgb.shape,127,dtype=rgb.dtype)
    out_rgb[d]=np.clip(np.rint(resized_rgb[s]),0,255).astype(rgb.dtype)
    out_target=np.zeros_like(target);out_target[...,0]=IGNORE;out_target[...,3]=IGNORE
    out_target[d]=resized_target[s]
    out_ids=np.full_like(ids,IGNORE);out_ids[d]=resized_ids[s]
    out_target[...,1:3]=0
    y,x=np.indices((SIZE,SIZE),dtype=np.float32)
    for iid in np.unique(out_ids[out_ids!=IGNORE]):
        p=out_ids==iid
        out_target[...,1][p]=(x[p].mean()-x[p])/SIZE
        out_target[...,2][p]=(y[p].mean()-y[p])/SIZE
    return out_rgb,out_target,out_ids

def occlude_view(rgb,target,ids,fraction,side=0,color=(111,91,72)):
    """Synthetic image obstruction; not a Blender soil render.
    Hide a spatial strip of one visible fitting; ignore the covered labels.
    The actual pixel fraction can differ from the requested bbox fraction.
    """
    if not 0<fraction<1 or side not in (0,1,2,3):raise ValueError("Invalid occlusion")
    unique,counts=np.unique(ids[ids!=IGNORE],return_counts=True)
    if not len(unique):return rgb,target,ids
    iid=unique[int(counts.argmax())]
    yy,xx=np.where(ids==iid)
    x0,x1=int(xx.min()),int(xx.max())+1
    y0,y1=int(yy.min()),int(yy.max())+1
    if side in (0,1):
        cut=max(1,int(round((x1-x0)*fraction)))
        if side==0:x1=x0+cut
        else:x0=x1-cut
    else:
        cut=max(1,int(round((y1-y0)*fraction)))
        if side==2:y1=y0+cut
        else:y0=y1-cut
    area=np.s_[y0:y1,x0:x1]
    out_rgb=rgb.copy();out_rgb[area]=color
    out_target=target.copy();out_target[area]=0
    out_target[area+(0,)]=IGNORE;out_target[area+(3,)]=IGNORE
    out_ids=ids.copy();out_ids[area]=IGNORE
    out_target[...,1:3]=0
    y,x=np.indices(ids.shape,dtype=np.float32)
    for remaining in np.unique(out_ids[out_ids!=IGNORE]):
        p=out_ids==remaining
        out_target[...,1][p]=(x[p].mean()-x[p])/SIZE
        out_target[...,2][p]=(y[p].mean()-y[p])/SIZE
    return out_rgb,out_target,out_ids

def batches(rows,batch,shuffle=False):
    rng=np.random.default_rng(921)
    def records():
        for rgb,target,ids in rows:
            if shuffle:
                rgb,target,ids=scale_view(rgb,target,ids,float(rng.choice([.65,.80,1.,1.,1.20,1.35])))
                if rng.random()<.30:
                    rgb,target,ids=occlude_view(rgb,target,ids,float(rng.choice([.25,.45,.65])),
                        int(rng.integers(0,4)),tuple(int(v) for v in rng.integers(45,180,3)))
            yield rgb.astype(np.float32)/255.,target
    ds=tf.data.Dataset.from_generator(records,output_signature=(
        tf.TensorSpec((SIZE,SIZE,3),tf.float32),tf.TensorSpec((SIZE,SIZE,4),tf.float32)))
    if shuffle:ds=ds.shuffle(min(len(rows),32),seed=921,reshuffle_each_iteration=True)
    return ds.apply(tf.data.experimental.assert_cardinality(len(rows))).batch(batch).prefetch(1)

def classify_kind(logits,family,threshold=.80):
    options=kind_options(family)
    if not options:raise ValueError("Unknown family")
    if len(options)==1:
        return KINDS[options[0]],None,"family_label_only"
    values=logits[:,options]
    probs=np.exp(values-values.max(axis=1,keepdims=True))
    probs/=probs.sum(axis=1,keepdims=True)
    mean=probs.mean(axis=0);best=int(mean.argmax())
    agreement=float(np.mean(probs.argmax(axis=1)==best))
    confidence=float(mean[best])
    if confidence<threshold or agreement<.75:return None,confidence,"ambiguous"
    return KINDS[options[best]],confidence,"conditional_kind_candidate"

def detect_instances(prediction,confidence=.70,min_pixels=12,radius=16.):
    """Decode model output only. Frame-local IDs, never persistent AR anchors."""
    if prediction.shape!=(SIZE,SIZE,OUTPUT) or not np.isfinite(prediction).all():
        raise ValueError("Invalid prediction")
    if not .5<=confidence<=1 or not 1<=min_pixels<=SIZE*SIZE or not 4<=radius<=64:
        raise ValueError("Invalid decoder thresholds")
    logits=prediction[...,:N]
    exp=np.exp(logits-logits.max(axis=-1,keepdims=True))
    probs=exp/exp.sum(axis=-1,keepdims=True)
    family=probs.argmax(axis=-1);score=probs.max(axis=-1)
    result=np.zeros((SIZE,SIZE),np.int32)
    objects=[]
    # Confidence and spatial coherence must both be sufficient. Different
    # families never share vote clusters. No diameter prior is applied.
    for k in range(1,N):
        yy,xx=np.where((family==k)&(score>=confidence))
        if len(xx)<min_pixels:continue
        votes=np.stack((xx+prediction[yy,xx,N]*SIZE,yy+prediction[yy,xx,N+1]*SIZE),axis=-1)
        valid=np.all((votes>=0)&(votes<SIZE),axis=1)
        yy,xx,votes=yy[valid],xx[valid],votes[valid]
        if len(xx)<min_pixels:continue
        remaining=np.ones(len(xx),bool)
        # Sparse vote histogram bounds the number of candidate peaks.
        cell=8
        bins=np.floor(votes/cell).astype(int)
        width=(SIZE+cell-1)//cell
        flat=bins[:,1]*width+bins[:,0]
        for _ in range(64):
            hist=np.bincount(flat[remaining],minlength=width*width).reshape(width,width)
            padded=np.pad(hist,1)
            smooth=sum(padded[dy:dy+width,dx:dx+width] for dy in range(3) for dx in range(3))
            peak=int(smooth.argmax())
            if smooth.flat[peak]<min_pixels:break
            center=np.array([(peak%width+.5)*cell,(peak//width+.5)*cell])
            near=remaining&(np.linalg.norm(votes-center,axis=1)<=radius)
            if near.sum()<min_pixels:
                remaining &= flat!=peak
                if not np.any(flat==peak):remaining &= np.linalg.norm(votes-center,axis=1)>radius/2
                continue
            center=np.average(votes[near],axis=0,weights=score[yy[near],xx[near]])
            near=remaining&(np.linalg.norm(votes-center,axis=1)<=radius)
            remaining[near]=False
            if near.sum()<min_pixels:continue
            # IDs are allocated only to accepted groups; other pixels abstain.
            center=np.average(votes[near],axis=0,weights=score[yy[near],xx[near]])
            iid=len(objects)+1
            result[yy[near],xx[near]]=iid
            kind,kind_confidence,kind_status=classify_kind(prediction[yy[near],xx[near],N+2:],k)
            objects.append(dict(id=iid,family_id=k,center_px=center.tolist(),
                kind=kind,kind_confidence=kind_confidence,kind_status=kind_status,
                mean_pixel_confidence=float(score[yy[near],xx[near]].mean()),
                support_pixels=int(near.sum())))
    return result,objects

def local_image_quality(rgb,support):
    """Image-only diagnostic; no ground truth or catalogue dimensions.
    Thresholds are experimental, not calibrated field confidence.
    """
    if rgb.shape!=(SIZE,SIZE,3) or support.shape!=(SIZE,SIZE):
        raise ValueError("Invalid quality input")
    yy,xx=np.where(support)
    if not len(xx):raise ValueError("Empty detection support")
    # Inspect the candidate plus a small surrounding context. A well-lit
    # sky elsewhere must not make an unreadable fitting appear reliable.
    pad=4
    crop=rgb[max(0,yy.min()-pad):min(SIZE,yy.max()+pad+1),
             max(0,xx.min()-pad):min(SIZE,xx.max()+pad+1)].astype(np.float32)
    pixels=rgb[support]
    dark=float(np.mean(pixels.max(axis=-1)<=12))
    bright=float(np.mean(pixels.min(axis=-1)>=245))
    luma=crop@np.array([.2126,.7152,.0722],dtype=np.float32)
    contrast=float(np.percentile(luma,95)-np.percentile(luma,5))
    # Texture strength is diagnostic only: a smooth PE surface is not
    # necessarily out of focus, and sensor noise can mimic sharpness.
    gradient=float((np.abs(np.diff(luma,axis=0)).mean()+np.abs(np.diff(luma,axis=1)).mean())/2)
    reasons=[]
    if dark>=.80:reasons.append("local_underexposure")
    if bright>=.80:reasons.append("local_overexposure")
    if contrast<12. and gradient<2.:reasons.append("insufficient_local_detail")
    return dict(dark_fraction=dark,bright_fraction=bright,contrast_90=contrast,
        mean_gradient=gradient,status="insufficient_evidence" if reasons else "candidate_only",
        reasons=reasons)

def quality_gate(rgb,decoded,objects):
    accepted=[];rejected=[];output=decoded.copy()
    for ob in objects:
        support=decoded==ob["id"]
        quality=local_image_quality(rgb,support)
        result={**ob,"image_quality":quality}
        if quality["reasons"]:
            rejected.append(result);output[support]=0
        else:accepted.append(result)
    return output,accepted,rejected

def fuse_associated_views(observations,track_id,min_angle_deg=15.):
    """Conservative fusion of externally associated observations.
    A track ID must come from verified geometric association, never the
    frame-local decoder ID. Direction is camera-to-object in a shared frame.
    No calibrated probability or production tracking claim is made.
    """
    if not track_id or not 5.<=min_angle_deg<=90.:
        raise ValueError("Invalid fusion request")
    frames={};rejected=0;duplicate_frames=set()
    for row in observations:
        if row.get("track_id")!=track_id:
            raise ValueError("Cannot fuse different spatial tracks")
        frame=row.get("frame_id")
        if not isinstance(frame,str) or not frame:
            raise ValueError("Missing frame identity")
        if frame in frames:
            duplicate_frames.add(frame)
            continue
        ob=row["candidate"]
        direction=np.asarray(row["view_direction"],dtype=np.float64)
        if direction.shape!=(3,) or not np.isfinite(direction).all():
            raise ValueError("Invalid view direction")
        length=float(np.linalg.norm(direction))
        if length<1e-8:raise ValueError("Zero view direction")
        k=ob["family_id"];score=float(ob["mean_pixel_confidence"])
        kind=ob.get("kind")
        if k not in FAMILIES.values() or not np.isfinite(score) or not 0<=score<=1:
            raise ValueError("Invalid candidate")
        if kind is not None and (kind not in KINDS or KIND_FAMILY[KINDS.index(kind)]!=k):
            raise ValueError("Inconsistent family and kind")
        quality=ob.get("image_quality",{})
        usable=(quality.get("status")=="candidate_only" and not quality.get("reasons")
                and score>=.70)
        frames[frame]=(ob,direction/length) if usable else None
    # More than one detection associated to one track in a frame is
    # ambiguous; discard that frame entirely, even if the labels match.
    good=[value for frame,value in frames.items()
          if value is not None and frame not in duplicate_frames]
    rejected=len(frames)-len(good)
    result=dict(track_id=track_id,status="need_more_views",family_id=None,kind=None,
        usable_views=len(good),rejected_frames=rejected,independent_pair=False,
        kind_status="unresolved",scope="associated synthetic candidates; not field verified")
    if not good:return result
    families={ob["family_id"] for ob,_ in good}
    if len(families)!=1:
        result["status"]="family_conflict"
        return result
    def independent(a,b):
        return float(np.clip(np.dot(a,b),-1.,1.))<=np.cos(np.deg2rad(min_angle_deg))+1e-9
    pair=any(independent(a,b) for i,(_,a) in enumerate(good) for _,b in good[i+1:])
    result["independent_pair"]=pair
    if not pair:return result
    family=next(iter(families))
    result.update(status="corroborated_family_candidate",family_id=family)
    if len(kind_options(family))==1:
        result.update(kind=KINDS[kind_options(family)[0]],kind_status="family_label_only")
        return result
    specific=[(ob["kind"],direction) for ob,direction in good
              if ob.get("kind") is not None and ob.get("kind_status")=="conditional_kind_candidate"
              and ob.get("kind_confidence") is not None and .80<=float(ob["kind_confidence"])<=1.]
    kinds={kind for kind,_ in specific}
    if len(kinds)>1:
        result["kind_status"]="kind_conflict"
    elif kinds and any(independent(a,b) for i,(_,a) in enumerate(specific) for _,b in specific[i+1:]):
        result.update(kind=next(iter(kinds)),kind_status="corroborated_kind_candidate")
    else:result["kind_status"]="need_more_views"
    return result

def match_instances(prediction,objects,truth,ids,min_iou=.5,kind_truth=None):
    """Score only annotated pixels; unknown utility surfaces are unscored."""
    valid=truth!=IGNORE
    actual=[]
    for iid in np.unique(ids[valid & (ids!=IGNORE)]):
        p=(ids==iid)&valid
        actual.append((int(iid),int(truth[p][0]),p))
    candidates=[];scored=0
    for ob in objects:
        p=(prediction==ob["id"])&valid
        if not p.any():continue
        scored+=1
        for iid,k,g in actual:
            if k!=ob["family_id"]:continue
            intersection=np.count_nonzero(p&g)
            union=np.count_nonzero(p|g)
            iou=intersection/union if union else 0.
            if iou>=min_iou:candidates.append((iou,ob["id"],iid))
    used_p=set();used_g=set()
    for iou,p,g in sorted(candidates,reverse=True):
        if p in used_p or g in used_g:continue
        used_p.add(p);used_g.add(g)
    counts=(len(used_p),scored-len(used_p),len(actual)-len(used_g),len(objects)-scored)
    if kind_truth is None:return counts
    # Subtype metrics only on matched objects with genuinely multiple kinds.
    used_p.clear();used_g.clear()
    by_id={o["id"]:o for o in objects}
    correct=wrong=abstained=0
    for _,p,g in sorted(candidates,reverse=True):
        if p in used_p or g in used_g:continue
        used_p.add(p);used_g.add(g)
        ob=by_id[p]
        if len(kind_options(ob["family_id"]))==1:continue
        labels=kind_truth[(ids==g)&valid]
        labels=labels[labels!=IGNORE]
        if not len(labels):continue
        expected=KINDS[int(labels[0])]
        if ob["kind"] is None:abstained+=1
        elif ob["kind"]==expected:correct+=1
        else:wrong+=1
    return counts+(correct,wrong,abstained)

def evaluate(net,rows):
    correct=total=fp=neg=0;errors=[];pair_hits=pair_total=0
    detection={c:np.zeros(7,dtype=np.int64) for c in (.70,.90)}
    gated=np.zeros(7,dtype=np.int64);quality_rejected=0;quality_candidates=0;quality_reasons={}
    y,x=np.indices((SIZE,SIZE),dtype=np.float32)
    for rgb,t,ids in rows:
        pred=net(rgb[None].astype(np.float32)/255.,training=False).numpy()[0]
        cls=pred[...,:N].argmax(axis=-1);truth=t[...,0]
        for confidence,counts in detection.items():
            decoded,objects=detect_instances(pred,confidence)
            counts+=match_instances(decoded,objects,truth,ids,kind_truth=t[...,3])
            if confidence==.70:
                filtered,accepted,rejected=quality_gate(rgb,decoded,objects)
                gated+=match_instances(filtered,accepted,truth,ids,kind_truth=t[...,3])
                quality_candidates+=len(objects);quality_rejected+=len(rejected)
                for ob in rejected:
                    for reason in ob["image_quality"]["reasons"]:
                        quality_reasons[reason]=quality_reasons.get(reason,0)+1
        fg=(truth>0)&(truth<N);bg=truth==0
        correct+=int(np.sum((cls==truth)&fg));total+=int(fg.sum())
        fp+=int(np.sum((cls!=0)&bg));neg+=int(bg.sum())
        predicted=np.stack((x+pred[...,N]*SIZE,y+pred[...,N+1]*SIZE),axis=-1)
        actual=np.stack((x+t[...,1]*SIZE,y+t[...,2]*SIZE),axis=-1)
        estimates=[]
        for iid in np.unique(ids[fg]):
            p=(ids==iid)&fg
            if not p.any():continue
            center=actual[p].mean(axis=0)
            estimate=predicted[p].mean(axis=0)
            errors.append(float(np.linalg.norm(estimate-center)))
            estimates.append((int(truth[p][0]),center,estimate))
        for i,(family,a,pa) in enumerate(estimates):
            for other,b,pb in estimates[i+1:]:
                if family!=other:continue
                pair_total+=1
                pair_hits+=int(np.linalg.norm(pa-a)<np.linalg.norm(pa-b) and
                               np.linalg.norm(pb-b)<np.linalg.norm(pb-a))
    metrics=[]
    for threshold,(tp,fp_det,fn,unknown,kind_correct,kind_wrong,kind_abstained) in detection.items():
        metrics.append(dict(confidence_threshold=threshold,true_positives=int(tp),false_positives=int(fp_det),
            false_negatives=int(fn),unscored_predictions=int(unknown),
            precision=float(tp/(tp+fp_det)) if tp+fp_det else None,
            recall=float(tp/(tp+fn)) if tp+fn else None,mask_iou_threshold=.5,
            matched_multikind_correct=int(kind_correct),matched_multikind_wrong=int(kind_wrong),
            matched_multikind_abstained=int(kind_abstained),
            conditional_kind_precision=float(kind_correct/(kind_correct+kind_wrong)) if kind_correct+kind_wrong else None))
    return dict(instance_detection=metrics,experimental_quality_gate={
        "confidence_threshold":.70,"candidates":quality_candidates,"rejected":quality_rejected,
        "rejection_reasons":quality_reasons,"true_positives":int(gated[0]),"false_positives":int(gated[1]),
        "false_negatives":int(gated[2]),"unscored_predictions":int(gated[3]),
        "precision":float(gated[0]/(gated[0]+gated[1])) if gated[0]+gated[1] else None,
        "recall":float(gated[0]/(gated[0]+gated[2])) if gated[0]+gated[2] else None,
        "scope":"uncalibrated local image quality filter; not AR tracking confidence"},visible_fitting_pixels=total,family_pixel_accuracy=correct/total if total else None,
                known_background_pixels=neg,background_false_positive_rate=fp/neg if neg else None,
                visible_instances=len(errors),mean_centroid_error_px=float(np.mean(errors)) if errors else None,
                same_family_pairs=pair_total,oracle_mask_pair_separation=pair_hits/pair_total if pair_total else None,
                scope="centroid metric uses truth masks; instance detection uses predictions alone, scored on annotated pixels")

def self_test():
    # Foreground loss is independent of the number of background pixels.
    # Ignore pixels contribute neither loss nor gradient; empty strata stay finite.
    ce=tf.Variable([2.,4.,1000.]+[4.]*997)
    positive=tf.constant([True]+[False]*999)
    valid=tf.constant([True,True,False]+[True]*997)
    with tf.GradientTape() as tape:
        v=balanced_family_loss(ce,positive,valid)
    grad=tape.gradient(v,ce).numpy()
    assert np.isclose(v.numpy(),3.) and np.isclose(grad[0],.5)
    assert grad[2]==0 and np.isclose(grad[1:].sum(),.5)
    for p,v,expected in (([True,False],[True,False],2.),
                         ([False,False],[True,True],3.),
                         ([False,False],[False,False],0.)):
        assert np.isclose(balanced_family_loss(tf.constant([2.,4.]),tf.constant(p),tf.constant(v)).numpy(),expected)
    print("FITTING_BALANCED_FAMILY_LOSS_FIXTURES_OK",flush=True)
    sem=np.zeros((SIZE,SIZE),np.uint8);fam=np.full_like(sem,255);ids=fam.copy()
    for iid,x in ((3,40),(7,180)):
        sem[100:120,x:x+20]=16;fam[100:120,x:x+20]=2;ids[100:120,x:x+20]=iid
    inventory={3:{"family_id":2,"visible_pixels":400,"kind":"Elektroschweissmuffe"},
               7:{"family_id":2,"visible_pixels":400,"kind":"MV_Schrumpfmuffe"}}
    t=targets(sem,fam,ids,inventory)
    perm=ids.copy();perm[ids==3]=7;perm[ids==7]=3
    assert np.array_equal(t,targets(sem,fam,perm,{3:inventory[7],7:inventory[3]}))
    assert np.isclose(t[100,40,1],9.5/SIZE) and np.isclose(t[100,180,1],9.5/SIZE)
    # Zoom stress: same labels, different apparent size; centroids stay valid.
    rgb=np.zeros((SIZE,SIZE,3),np.uint8)
    for factor in (.65,1.35):
        rr,tt,ii=scale_view(rgb,t,ids,factor)
        assert rr.shape==rgb.shape and tt.shape==t.shape
        y,x=np.indices(ii.shape)
        for iid in np.unique(ii[ii!=IGNORE]):
            p=ii==iid
            assert np.all(tt[...,0][p]==inventory[int(iid)]["family_id"])
            assert np.all(tt[...,3][p]==KINDS.index(inventory[int(iid)]["kind"]))
            assert np.allclose(x[p]+tt[...,1][p]*SIZE,x[p].mean(),atol=1e-4)
            assert np.allclose(y[p]+tt[...,2][p]*SIZE,y[p].mean(),atol=1e-4)
        if factor<1:
            assert tt[0,0,0]==IGNORE and ii[0,0]==IGNORE
            assert 0<np.sum(ii!=IGNORE)<np.sum(ids!=IGNORE)
    # Synthetic obstruction: hidden pixels must not supervise any class or
    # centroid, and the remaining visible centroid must be recomputed.
    for side in range(4):
        rr,tt,ii=occlude_view(rgb,t,ids,.45,side)
        removed=(ids!=IGNORE)&(ii==IGNORE)
        assert removed.sum()==180
        assert np.all(tt[...,0][removed]==IGNORE) and np.all(tt[...,3][removed]==IGNORE)
        assert np.all(tt[...,1:3][removed]==0)
        y,x=np.indices(ii.shape)
        for iid in np.unique(ii[ii!=IGNORE]):
            p=ii==iid
            assert np.all(tt[...,0][p]==t[...,0][p])
            assert np.all(tt[...,3][p]==t[...,3][p])
            assert np.allclose(x[p]+tt[...,1][p]*SIZE,x[p].mean(),atol=1e-4)
            assert np.allclose(y[p]+tt[...,2][p]*SIZE,y[p].mean(),atol=1e-4)
    # Decoder fixture: two identical families, distinct visible centroids.
    pred=np.full((SIZE,SIZE,OUTPUT),-8.,np.float32)
    pred[...,0]=8.;pred[...,N:N+2]=t[...,1:3]
    for i in (3,7):pred[...,N+2+KINDS.index(inventory[i]["kind"])][ids==i]=8.
    fg=ids!=255;pred[...,0][fg]=-8.;pred[...,2][fg]=8.
    decoded,objects=detect_instances(pred)
    assert len(objects)==2 and len(set(decoded[fg]))==2
    assert match_instances(decoded,objects,t[...,0],ids)==(2,0,0,0)
    # Confident model logits alone cannot authorize an unreadable candidate.
    for value,reason in ((0,"local_underexposure"),(255,"local_overexposure"),(120,"insufficient_local_detail")):
        flat=np.full((SIZE,SIZE,3),value,np.uint8)
        out,accepted,rejected=quality_gate(flat,decoded,objects)
        assert not accepted and len(rejected)==2 and not out.any()
        assert all(reason in ob["image_quality"]["reasons"] for ob in rejected)
    # A distant dark object is rejected without suppressing a good neighbour.
    mixed=np.full((SIZE,SIZE,3),0,np.uint8)
    pattern=np.tile(np.array([70,160],np.uint8),SIZE//2)
    mixed[:,160:,:]=pattern[160:][None,:,None]
    out,accepted,rejected=quality_gate(mixed,decoded,objects)
    assert len(accepted)==len(rejected)==1
    assert match_instances(out,accepted,t[...,0],ids)==(1,0,1,0)
    # Fusion consumes real decoder candidates with quality diagnostics.
    # Known associations and directions are fixtures, not a tracker.
    base=accepted[0];other=rejected[0]
    def observation(frame,direction,candidate,track="fixture_track"):
        return dict(track_id=track,frame_id=frame,view_direction=direction,candidate=candidate)
    a=observation("a",[1,0,0],base)
    b=observation("b",[0,1,0],base)
    same=observation("same",[1,.01,0],base)
    bad=observation("bad",[0,0,1],other)
    def fusion(*rows):return fuse_associated_views(rows,"fixture_track")
    assert fusion(a)["status"]=="need_more_views"
    assert fusion(a,same)["status"]=="need_more_views"
    assert fusion(a,a,b)["status"]=="need_more_views"
    assert fusion(a,b,bad)["kind"]==base["kind"]
    assert fusion(a,b,bad)["rejected_frames"]==1
    assert fusion(a,b)["kind_status"]=="corroborated_kind_candidate"
    conflict={**base,"kind":"Elektroschweissmuffe" if base["kind"]!="Elektroschweissmuffe" else "MV_Schrumpfmuffe"}
    assert fusion(a,observation("b",[0,1,0],conflict))["kind_status"]=="kind_conflict"
    family_conflict={**base,"family_id":1,"kind":"Schieber","kind_status":"family_label_only"}
    assert fusion(a,observation("b",[0,1,0],family_conflict))["status"]=="family_conflict"
    ambiguous_kind={**base,"kind":None,"kind_confidence":.5,"kind_status":"ambiguous"}
    assert fusion(a,observation("b",[0,1,0],ambiguous_kind))["kind"] is None
    try:
        fusion(a,observation("b",[0,1,0],base,"another_track"))
    except ValueError:pass
    else:raise AssertionError("Cross-track evidence accepted")
    print("FITTING_MULTIVIEW_FUSION_FIXTURES_OK",flush=True)
    assert {o["kind"] for o in objects}=={"Elektroschweissmuffe","MV_Schrumpfmuffe"}
    assert match_instances(decoded,objects,t[...,0],ids,kind_truth=t[...,3])==(2,0,0,0,2,0,0)
    ambiguous=pred.copy();ambiguous[...,N+2:]=0
    d,o=detect_instances(ambiguous)
    assert len(o)==2 and all(v["kind"] is None for v in o)
    assert match_instances(d,o,t[...,0],ids,kind_truth=t[...,3])==(2,0,0,0,0,0,2)
    uncertain=pred.copy();uncertain[fg,:N]=0
    assert not detect_instances(uncertain)[1]
    # An additional confident false positive on known background must count.
    false=pred.copy();false[10:30,10:30,0]=-8.;false[10:30,10:30,2]=8.
    yy,xx=np.indices((20,20))
    false[10:30,10:30,N]=(9.5-xx)/SIZE
    false[10:30,10:30,N+1]=(9.5-yy)/SIZE
    d,o=detect_instances(false)
    assert match_instances(d,o,t[...,0],ids)==(2,1,0,0)
    rgb=np.zeros((SIZE,SIZE,3),np.uint8);rgb[ids!=255]=150
    tf.keras.utils.set_random_seed(921)
    net=network();net.compile(optimizer="adam",loss=loss)
    value=net.train_on_batch(rgb[None].astype(np.float32)/255.,t[None])
    assert np.isfinite(value)
    report=evaluate(net,[(rgb,t,ids)])
    assert report["same_family_pairs"]==1 and report["visible_instances"]==2
    print("FITTING_INSTANCE_LEARNER_SMOKE_OK",json.dumps(report))

def run(manifest,output,epochs,batch,family_loss_mode="weighted"):
    if family_loss_mode not in ("weighted","balanced"):
        raise ValueError("Invalid family loss mode")
    groups=load(manifest)
    tf.keras.utils.set_random_seed(921)
    net=network();net.compile(optimizer="adam",loss=balanced_loss if family_loss_mode=="balanced" else loss)
    net.fit(batches(groups["train"],batch,True),validation_data=batches(groups["val"],batch),
            epochs=epochs,callbacks=[tf.keras.callbacks.EarlyStopping(monitor="val_loss",patience=4,restore_best_weights=True)])
    root=Path(output);root.mkdir(parents=True,exist_ok=False)
    net.save(root/"fitting_instances.keras")
    (root/"output-schema.json").write_text(json.dumps({"schema_version":2,"families":FAMILIES,
        "kind_order":KINDS,"kind_family":KIND_FAMILY,"output_channels":OUTPUT,
        "layout":["family_logits","xy_centroid_offsets","conditional_kind_logits"]},indent=2))
    report={"status":"experimental_not_release_approved","production_approved":False,
            "family_loss_mode":family_loss_mode,
            "split_counts":{k:len(v) for k,v in groups.items()},
            "validation":evaluate(net,groups["val"]),"test":evaluate(net,groups["test"]),
            "image_scale_augmentation":[.65,.80,1.,1.20,1.35],
            "scale_stress_test":{str(factor):evaluate(net,[scale_view(*row,factor) for row in groups["test"]])
                                 for factor in (.65,1.35)},
            "occlusion_augmentation":{"probability":.30,"bbox_fractions":[.25,.45,.65]},
            "occlusion_stress_test":{str(fraction):evaluate(net,[occlude_view(*row,fraction,i%4)
                for i,row in enumerate(groups["test"])]) for fraction in (.25,.45,.65)},
            "occlusion_scope":"synthetic rectangular obstruction, not calibrated visible fraction or field accuracy",
            "scope":"synthetic fitting family and visible centroid training; no field accuracy"}
    (root/"fitting-report.json").write_text(json.dumps(report,indent=2))
    print(json.dumps(report))

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest",nargs="?");p.add_argument("output",nargs="?")
    p.add_argument("--epochs",type=int,default=8);p.add_argument("--batch",type=int,default=2)
    p.add_argument("--family-loss",choices=("weighted","balanced"),default="weighted")
    p.add_argument("--self-test",action="store_true");a=p.parse_args()
    if a.self_test:self_test()
    else:
        if not a.manifest or not a.output or not 1<=a.epochs<=40 or not 1<=a.batch<=8:p.error("Require manifest/output and bounded epochs/batch")
        run(a.manifest,a.output,a.epochs,a.batch,a.family_loss)
