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
    result=np.zeros((*family.shape,3),np.float32)
    # Unknown fitting labels on utility surfaces are not reliable negatives.
    result[...,0]=np.where((semantic==IGNORE)|np.isin(semantic,[12,13,14,15,16,17]),IGNORE,0)
    result[...,0][known]=family[known]
    for iid,entry in inventory.items():
        pixels=instances==iid
        if entry["family_id"] not in FAMILIES.values() or np.any(family[pixels]!=entry["family_id"]):
            raise ValueError("Inconsistent family/instance")
        if int(pixels.sum())!=entry["visible_pixels"]:
            raise ValueError("Instance pixel count changed")
        if pixels.any():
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
    return tf.keras.Model(base.input,L.Concatenate(name="fitting_predictions")([logits,offsets]),
                          name="SpatialAI_FittingInstances_experimental")

def loss(target,prediction):
    labels=tf.cast(target[...,0],tf.int32)
    valid=labels!=IGNORE
    positive=valid&(labels>0)
    safe=tf.where(valid,labels,0)
    ce=tf.nn.sparse_softmax_cross_entropy_with_logits(labels=safe,logits=prediction[...,:N])
    weights=tf.where(positive,8.,tf.where(valid,1.,0.))
    family_loss=tf.math.divide_no_nan(tf.reduce_sum(ce*weights),tf.reduce_sum(weights))
    delta=tf.abs(target[...,1:]-prediction[...,N:])
    huber=tf.where(delta<.05,.5*tf.square(delta)/.05,delta-.025)
    offset_loss=tf.math.divide_no_nan(tf.reduce_sum(huber*tf.cast(positive[...,None],tf.float32)),
                                     2*tf.reduce_sum(tf.cast(positive,tf.float32)))
    return family_loss+8*offset_loss

def batches(rows,batch,shuffle=False):
    def records():
        for rgb,target,_ in rows:yield rgb.astype(np.float32)/255.,target
    ds=tf.data.Dataset.from_generator(records,output_signature=(
        tf.TensorSpec((SIZE,SIZE,3),tf.float32),tf.TensorSpec((SIZE,SIZE,3),tf.float32)))
    if shuffle:ds=ds.shuffle(min(len(rows),32),seed=921,reshuffle_each_iteration=True)
    return ds.apply(tf.data.experimental.assert_cardinality(len(rows))).batch(batch).prefetch(1)

def detect_instances(prediction,confidence=.70,min_pixels=12,radius=16.):
    """Decode model output only. Frame-local IDs, never persistent AR anchors."""
    if prediction.shape!=(SIZE,SIZE,N+2) or not np.isfinite(prediction).all():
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
            objects.append(dict(id=iid,family_id=k,center_px=center.tolist(),
                mean_pixel_confidence=float(score[yy[near],xx[near]].mean()),
                support_pixels=int(near.sum())))
    return result,objects

def match_instances(prediction,objects,truth,ids,min_iou=.5):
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
    return len(used_p),scored-len(used_p),len(actual)-len(used_g),len(objects)-scored

def evaluate(net,rows):
    correct=total=fp=neg=0;errors=[];pair_hits=pair_total=0
    detection={c:np.zeros(4,dtype=np.int64) for c in (.70,.90)}
    y,x=np.indices((SIZE,SIZE),dtype=np.float32)
    for rgb,t,ids in rows:
        pred=net(rgb[None].astype(np.float32)/255.,training=False).numpy()[0]
        cls=pred[...,:N].argmax(axis=-1);truth=t[...,0]
        for confidence,counts in detection.items():
            decoded,objects=detect_instances(pred,confidence)
            counts+=match_instances(decoded,objects,truth,ids)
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
    for threshold,(tp,fp_det,fn,unknown) in detection.items():
        metrics.append(dict(confidence_threshold=threshold,true_positives=int(tp),false_positives=int(fp_det),
            false_negatives=int(fn),unscored_predictions=int(unknown),
            precision=float(tp/(tp+fp_det)) if tp+fp_det else None,
            recall=float(tp/(tp+fn)) if tp+fn else None,mask_iou_threshold=.5))
    return dict(instance_detection=metrics,visible_fitting_pixels=total,family_pixel_accuracy=correct/total if total else None,
                known_background_pixels=neg,background_false_positive_rate=fp/neg if neg else None,
                visible_instances=len(errors),mean_centroid_error_px=float(np.mean(errors)) if errors else None,
                same_family_pairs=pair_total,oracle_mask_pair_separation=pair_hits/pair_total if pair_total else None,
                scope="centroid metric uses truth masks; instance detection uses predictions alone, scored on annotated pixels")

def self_test():
    sem=np.zeros((SIZE,SIZE),np.uint8);fam=np.full_like(sem,255);ids=fam.copy()
    for iid,x in ((3,40),(7,180)):
        sem[100:120,x:x+20]=16;fam[100:120,x:x+20]=2;ids[100:120,x:x+20]=iid
    inventory={i:{"family_id":2,"visible_pixels":400} for i in (3,7)}
    t=targets(sem,fam,ids,inventory)
    perm=ids.copy();perm[ids==3]=7;perm[ids==7]=3
    assert np.array_equal(t,targets(sem,fam,perm,inventory))
    assert np.isclose(t[100,40,1],9.5/SIZE) and np.isclose(t[100,180,1],9.5/SIZE)
    # Decoder fixture: two identical families, distinct visible centroids.
    pred=np.full((SIZE,SIZE,N+2),-8.,np.float32)
    pred[...,0]=8.;pred[...,N:]=t[...,1:]
    fg=ids!=255;pred[...,0][fg]=-8.;pred[...,2][fg]=8.
    decoded,objects=detect_instances(pred)
    assert len(objects)==2 and len(set(decoded[fg]))==2
    assert match_instances(decoded,objects,t[...,0],ids)==(2,0,0,0)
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

def run(manifest,output,epochs,batch):
    groups=load(manifest)
    tf.keras.utils.set_random_seed(921)
    net=network();net.compile(optimizer="adam",loss=loss)
    net.fit(batches(groups["train"],batch,True),validation_data=batches(groups["val"],batch),
            epochs=epochs,callbacks=[tf.keras.callbacks.EarlyStopping(monitor="val_loss",patience=4,restore_best_weights=True)])
    root=Path(output);root.mkdir(parents=True,exist_ok=False)
    net.save(root/"fitting_instances.keras")
    report={"status":"experimental_not_release_approved","production_approved":False,
            "split_counts":{k:len(v) for k,v in groups.items()},
            "validation":evaluate(net,groups["val"]),"test":evaluate(net,groups["test"]),
            "scope":"synthetic fitting family and visible centroid training; no field accuracy"}
    (root/"fitting-report.json").write_text(json.dumps(report,indent=2))
    print(json.dumps(report))

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest",nargs="?");p.add_argument("output",nargs="?")
    p.add_argument("--epochs",type=int,default=8);p.add_argument("--batch",type=int,default=2)
    p.add_argument("--self-test",action="store_true");a=p.parse_args()
    if a.self_test:self_test()
    else:
        if not a.manifest or not a.output or not 1<=a.epochs<=40 or not 1<=a.batch<=8:p.error("Require manifest/output and bounded epochs/batch")
        run(a.manifest,a.output,a.epochs,a.batch)
