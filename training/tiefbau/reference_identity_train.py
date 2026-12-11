"""Experimental appearance-only reference re-identification on synthetic oracle crops.
Object IDs, metric coordinates and semantic names are never model inputs.
No field accuracy, automatic reference detection or release approval.
"""
import argparse
import json
from pathlib import Path
import numpy as np
from PIL import Image
from dataset import validate,local_path

SIZE=64
MIN_PIXELS=64

def crop(rgb,ids,components):
    mask=np.isin(ids,components)
    yy,xx=np.where(mask)
    if len(xx)<MIN_PIXELS:raise ValueError("Insufficient visible pixels")
    # Isolate the oracle proposal; neutral background prevents the network
    # from simply memorizing the surrounding street. Keep aspect ratio.
    x0,x1=int(xx.min()),int(xx.max())+1
    y0,y1=int(yy.min()),int(yy.max())+1
    patch=rgb[y0:y1,x0:x1].copy()
    patch[~mask[y0:y1,x0:x1]]=127
    h,w=patch.shape[:2];side=max(h,w)
    canvas=np.full((side,side,3),127,np.uint8)
    oy=(side-h)//2;ox=(side-w)//2
    canvas[oy:oy+h,ox:ox+w]=patch
    return np.asarray(Image.fromarray(canvas).resize((SIZE,SIZE),Image.Resampling.BILINEAR),dtype=np.float32)/255.

def load(manifest):
    manifest=Path(manifest).resolve();validate(manifest)
    root=manifest.parent
    data=json.loads(manifest.read_text())
    if data.get("reference_object_schema",{}).get("version")!=2:raise ValueError("Unsupported reference schema")
    rows={r["image"]:r for r in data["samples"]}
    pairs=json.loads((root/"reference-pairs.json").read_text())
    if pairs.get("schema_version")!=1:raise ValueError("Unsupported pair schema")
    groups={s:[] for s in ("train","val","test")}
    cache={};seen=set()
    for pair in pairs["pairs"]:
        split=pair["split"]
        a,b=(rows[pair[k+"_image"]] for k in ("a","b"))
        if a["split"]!=split or b["split"]!=split or a["site_group"]!=b["site_group"] or a["site_group"]!=pair["site_group"] or a["visit"]==b["visit"]:
            raise ValueError("Invalid pair split or visit")
        if type(pair["same_object"]) is not bool or pair["same_object"]!=(pair["a_object_id"]==pair["b_object_id"]):
            raise ValueError("Invalid pair target")
        key=tuple(sorted((pair[k+"_image"],pair[k+"_object_id"]) for k in ("a","b")))
        if key in seen:raise ValueError("Duplicate pair")
        seen.add(key)
        for k,r in (("a",a),("b",b)):
            oid=pair[k+"_object_id"];ob=r["visible_reference_objects"][oid]
            components=pair[k+"_component_ids"]
            if components!=ob["component_ids"] or pair[k+"_mask"]!=r["reference_object_mask"] or not components or set(components)&{0,255}:
                raise ValueError("Invalid reference proposal")
            cache_key=(r["image"],oid)
            if cache_key not in cache:
                rgb=np.asarray(Image.open(local_path(root,r["image"])).convert("RGB"))
                with np.load(local_path(root,r["reference_object_mask"]),allow_pickle=False) as archive:ids=archive["ids"]
                if ids.shape!=rgb.shape[:2] or np.count_nonzero(np.isin(ids,components))!=ob["visible_pixels"]:
                    raise ValueError("Invalid reference mask")
                cache[cache_key]=crop(rgb,ids,components)
        groups[split].append((cache[(a["image"],pair["a_object_id"])],cache[(b["image"],pair["b_object_id"])],int(pair["same_object"])))
    return groups

def scores_at(scores,labels,threshold):
    scores=np.asarray(scores);labels=np.asarray(labels)
    pred=scores>=threshold
    tp=int(np.sum(pred&(labels==1)));fp=int(np.sum(pred&(labels==0)))
    pos=int(np.sum(labels==1));neg=int(np.sum(labels==0))
    return dict(threshold=float(threshold),positive_pairs=pos,negative_pairs=neg,
        true_accepts=tp,false_accepts=fp,false_rejects=pos-tp,
        recall=tp/pos if pos else None,false_accept_rate=fp/neg if neg else None)

def select_threshold(scores,labels):
    # Validation only. Zero observed false accepts is not a calibrated bound,
    # particularly with a tiny synthetic dataset or correlated pairs.
    scores=np.asarray(scores);labels=np.asarray(labels)
    if not np.any(labels==0) or not np.any(labels==1):
        raise ValueError("Both validation labels required")
    options=[scores_at(scores,labels,t) for t in [1.01,*np.linspace(-1,1,201)]]
    return max((m for m in options if m["false_accepts"]==0),key=lambda m:(m["true_accepts"],m["threshold"]))

NEUTRAL=127/255.
def appearance_variant(image,mode,seed):
    """Bounded image-space perturbations; no claim of calibrated camera optics."""
    rng=np.random.default_rng(seed)
    out=np.asarray(image,dtype=np.float32).copy()
    if out.shape!=(SIZE,SIZE,3):raise ValueError("Invalid crop")
    if mode=="lighting":
        # Preserve neutral canvas; vary illumination within the visible crop.
        support=np.max(np.abs(out-NEUTRAL),axis=-1)>.005
        gain=float(rng.uniform(.65,1.35))
        yy,xx=np.indices((SIZE,SIZE),dtype=np.float32)
        gradient=.72+.28*((xx if seed%2 else yy)/(SIZE-1))
        adjusted=np.clip(out*gain*gradient[...,None]+rng.uniform(-.03,.03),0.,1.)
        out[support]=adjusted[support]
    elif mode=="scale":
        side=int(round(SIZE*rng.uniform(.70,.90)))
        scaled=np.asarray(Image.fromarray(np.rint(out*255).astype(np.uint8)).resize(
            (side,side),Image.Resampling.BILINEAR),dtype=np.float32)/255.
        out.fill(NEUTRAL)
        x=int(rng.integers(0,SIZE-side+1));y=int(rng.integers(0,SIZE-side+1))
        out[y:y+side,x:x+side]=scaled
    elif mode=="occlusion":
        # Synthetic occlusion of one side of the apparent object. Reject
        # variants that would remove more than half of non-neutral pixels.
        # This is an appearance proxy, not an actual visibility mask.
        support=np.max(np.abs(out-NEUTRAL),axis=-1)>.005
        yy,xx=np.where(support)
        if not len(xx):return out
        axis=int(rng.integers(0,2));coord=xx if axis else yy
        lo,hi=int(coord.min()),int(coord.max())+1
        length=max(1,int((hi-lo)*rng.uniform(.20,.40)))
        grid=np.indices((SIZE,SIZE))[1 if axis else 0]
        block=(grid<lo+length) if seed%2 else (grid>=hi-length)
        removed=int(np.count_nonzero(support&block))
        if 0<removed<=len(xx)//2:out[block]=NEUTRAL
    else:raise ValueError("Unknown appearance variant")
    return out.astype(np.float32)

AUGMENTATION_MODES=("lighting","scale","occlusion")
def augmented_rows(rows):
    # Independent transformations on both sides, identical policies for
    # positive and negative pairs. Original samples are always retained.
    extra=[]
    for i,(a,b,y) in enumerate(rows):
        extra.append((appearance_variant(a,AUGMENTATION_MODES[i%3],20000+2*i),
                      appearance_variant(b,AUGMENTATION_MODES[(i+1)%3],20001+2*i),y))
    return list(rows)+extra

def stress_rows(rows,mode):
    # Different seeds from training, perturb only the revisit image.
    return [(a,appearance_variant(b,mode,90000+i),y) for i,(a,b,y) in enumerate(rows)]

def arrays(rows):
    a,b,y=zip(*rows)
    return [np.stack(a),np.stack(b)],np.asarray(y,dtype=np.float32)

def network():
    import tensorflow as tf
    L=tf.keras.layers
    x=L.Input((SIZE,SIZE,3))
    z=x
    for filters in (16,32,48):
        z=L.Conv2D(filters,3,padding="same",activation="relu")(z)
        z=L.MaxPooling2D()(z)
    z=L.Flatten()(z);z=L.Dense(48,activation=None)(z)
    encoder=tf.keras.Model(x,L.UnitNormalization(axis=-1)(z),name="reference_encoder")
    a,b=L.Input((SIZE,SIZE,3)),L.Input((SIZE,SIZE,3))
    score=L.Dot(axes=1)([encoder(a),encoder(b)])
    model=tf.keras.Model([a,b],score)
    def loss(y,p):
        y=tf.reshape(y,tf.shape(p))
        return tf.reduce_mean(y*tf.square(1-p)+(1-y)*tf.square(tf.nn.relu(p-.2)))
    model.compile(optimizer="adam",loss=loss)
    return model,encoder

def run(manifest,output,epochs):
    groups=load(manifest)
    root=Path(output);root.mkdir(parents=True,exist_ok=False)
    report=dict(status="insufficient_pair_support",production_approved=False,
        counts={s:dict(same=sum(r[2] for r in rows),different=sum(1-r[2] for r in rows)) for s,rows in groups.items()},
        scope="appearance comparison on synthetic oracle proposals only; no field accuracy")
    if all(min(c.values())>=2 for c in report["counts"].values()):
        import tensorflow as tf
        tf.keras.utils.set_random_seed(882)
        model,encoder=network()
        x,y=arrays(augmented_rows(groups["train"]));vx,vy=arrays(groups["val"])
        model.fit(x,y,validation_data=(vx,vy),epochs=epochs,batch_size=8,verbose=2,
                  callbacks=[tf.keras.callbacks.EarlyStopping(monitor="val_loss",patience=3,restore_best_weights=True)])
        val_scores=model.predict(vx,verbose=0).reshape(-1)
        validation=select_threshold(val_scores,vy)
        tx,ty=arrays(groups["test"])
        test_scores=model.predict(tx,verbose=0).reshape(-1)
        report.update(status="experimental_not_release_approved",validation=validation,
                      test=scores_at(test_scores,ty,validation["threshold"]))
        report["augmentation"]={"modes":list(AUGMENTATION_MODES),"original_pairs_retained":True,
                                "effective_train_pairs":len(y)}
        report["test_stress"]={}
        for mode in AUGMENTATION_MODES:
            sx,sy=arrays(stress_rows(groups["test"],mode))
            stress_scores=model.predict(sx,verbose=0).reshape(-1)
            report["test_stress"][mode]=scores_at(stress_scores,sy,validation["threshold"])
        report["stress_scope"]="same held-out pairs with one altered crop; not independent samples or 3D viewpoint simulation"
        encoder.save(root/"reference_encoder.keras")
    (root/"reference-learning-report.json").write_text(json.dumps(report,indent=2))
    print(json.dumps(report),flush=True)

def self_test():
    rgb=np.zeros((32,32,3),np.uint8);ids=np.zeros((32,32),np.int32)
    ids[5:15,5:15]=301;ids[5:15,15:25]=302
    rgb[ids==301]=(200,40,20);rgb[ids==302]=(10,220,40)
    a=crop(rgb,ids,[301]);b=crop(rgb,ids,[302])
    assert a.shape==(SIZE,SIZE,3) and not np.array_equal(a,b)
    changed=ids.copy();changed[ids==301]=909
    assert np.array_equal(a,crop(rgb,changed,[909]))
    for mode in AUGMENTATION_MODES:
        changed_a=appearance_variant(a,mode,22)
        assert np.array_equal(changed_a,appearance_variant(a,mode,22))
        assert changed_a.shape==a.shape and np.isfinite(changed_a).all()
        assert changed_a.min()>=0 and changed_a.max()<=1
        assert not np.array_equal(changed_a,a)
    original=[(a,b,0),(a,a,1)]
    augmented=augmented_rows(original)
    assert len(augmented)==4 and [r[2] for r in augmented]==[0,1,0,1]
    assert np.array_equal(original[0][0],a)
    m=select_threshold([.9,.85,.7,.1],[1,1,0,0])
    assert m["false_accepts"]==0 and m["true_accepts"]==2
    assert scores_at([.95,.99],[1,0],m["threshold"])["false_accepts"]==1
    import tensorflow as tf
    tf.keras.utils.set_random_seed(882)
    net,enc=network()
    value=net.train_on_batch([np.stack([a,a]),np.stack([a,b])],np.array([1.,0.]))
    assert np.isfinite(value)
    e=enc(np.stack([a,b]),training=False).numpy()
    assert e.shape==(2,48) and np.allclose(np.linalg.norm(e,axis=1),1.,atol=1e-4)
    print("REFERENCE_IDENTITY_LEARNER_SMOKE_OK",flush=True)

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest",nargs="?");p.add_argument("output",nargs="?")
    p.add_argument("--epochs",type=int,default=8);p.add_argument("--self-test",action="store_true")
    a=p.parse_args()
    if a.self_test:self_test()
    elif not a.manifest or not a.output or not 1<=a.epochs<=40:p.error("Require manifest/output and bounded epochs")
    else:run(a.manifest,a.output,a.epochs)
