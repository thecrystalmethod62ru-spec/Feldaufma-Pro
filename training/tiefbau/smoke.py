"""Synthetic pipeline smoke test. Never use these images as real training data."""
import json
from pathlib import Path
import tempfile
import subprocess
import sys
import tensorflow as tf

def main():
    import numpy as np
    from rasterize import rasterize
    mask=np.full((10,10),255,np.uint8)
    rasterize(mask,[(1,1),(8,1),(8,8),(1,8)],4)
    assert np.count_nonzero(mask==4)==49
    rasterize(mask,[(3,3),(5,3),(5,5),(3,5)],12)
    assert np.count_nonzero(mask==12)==4
    assert mask[0,0]==255 and mask[2,2]==4
    rasterize(mask,[(3,3),(5,3),(5,5),(3,5)],255)
    assert np.count_nonzero(mask==255)==55
    print("ANNOTATION_RASTER_OK")
    from proposals import proposal_labels, component, expand_labels, LocalProposer
    from dataset import NUM_CLASSES
    probs=np.zeros((320,320,NUM_CLASSES),np.float32)
    probs[:,:,0]=1
    probs[10:20,10:20,0]=0
    probs[10:20,10:20,4]=1
    probs[25:30,25:30,0]=0
    probs[25:30,25:30,4]=1
    probs[5,5,0]=.4;probs[5,5,4]=.6
    labels=proposal_labels(probs)
    assert labels[0,0]==255 and labels[5,5]==255
    assert component(labels,15,15).sum()==100
    assert component(labels,27,27).sum()==25
    assert not component(labels,0,0).any()
    assert expand_labels(labels,640,640)[30,30]==4
    try:
        proposal_labels(probs*2)
        raise AssertionError("Invalid probabilities accepted")
    except ValueError:pass
    print("ANNOTATION_PROPOSALS_OK")
    from train import reference_metrics
    c=np.zeros((NUM_CLASSES,NUM_CLASSES+1),np.int64)
    c[1,1]=70; c[1,NUM_CLASSES]=30
    c[19,1]=5; c[19,19]=10; c[19,NUM_CLASSES]=5
    c[0,1]=5; c[0,NUM_CLASSES]=5
    risk=reference_metrics(c)
    assert risk["movable_false_candidate_rate"]==.25
    assert risk["semantic_stable_precision"]==.875
    assert risk["semantic_stable_recall"]==.7
    assert risk["nonstable_false_candidate_rate"]==10/30
    assert risk["abstention_rate"]==40/130
    assert reference_metrics(np.zeros_like(c))["semantic_stable_precision"] is None
    print("REFERENCE_POLICY_METRICS_OK")
    with tempfile.TemporaryDirectory() as temp:
        root=Path(temp)
        rows=[]
        for i,split in enumerate(("train","train","val","val","test","test")):
            # Distinct geometric color patterns, not construction imagery.
            x=tf.tile(tf.range(64)[None,:],[64,1])
            y=tf.tile(tf.range(64)[:,None],[1,64])
            rgb=tf.cast(tf.stack([(x*3+i*11)%256,(y*3+i*7)%256,((x+y)*2+i)%256],-1),tf.uint8)
            mask=tf.cast(tf.where(x<24+i,1,tf.where(y<32,4,19)),tf.uint8)[...,None]
            image=root/f"image{i}.png"; label=root/f"mask{i}.png"
            tf.io.write_file(str(image),tf.io.encode_png(rgb))
            tf.io.write_file(str(label),tf.io.encode_png(mask))
            rows.append({"image":image.name,"mask":label.name,"split":split,"site_group":"synthetic_"+split,
                         "commercial_training_authorized":True,"rights_record":"procedural smoke fixture only"})
        manifest=root/"manifest.json"
        manifest.write_text(json.dumps({"schema_version":1,"samples":rows}))
        script=Path(__file__).with_name("train.py")
        subprocess.run([sys.executable,str(script),str(manifest),str(root/"out"),"--epochs","1","--batch","1"],check=True)
        report=json.loads((root/"out/report.json").read_text())
        assert report["status"]=="experimental_not_release_approved"
        assert len(report["class_metrics"])==23
        policy=report["reference_policy_metrics"]
        assert [p["confidence_threshold"] for p in policy]==[.85,.95]
        assert policy[1]["stable_candidate_pixels"]<=policy[0]["stable_candidate_pixels"]
        assert policy[1]["abstention_rate"]>=policy[0]["abstention_rate"]
        assert policy[1]["movable_false_candidate_pixels"]<=policy[0]["movable_false_candidate_pixels"]
        assert report["split_counts"]=={"train":2,"val":2,"test":2}
        assert (root/"out/tiefbau.tflite").stat().st_size>0
        proposer=LocalProposer(root/"out/tiefbau.tflite")
        predicted=proposer.suggest(tf.io.decode_png(tf.io.read_file(str(root/"image4.png")),channels=3))
        assert predicted.shape==(320,320)
        from dataset import validate
        rows[-1]["reviewed_model_sha256"]=proposer.sha
        manifest.write_text(json.dumps({"schema_version":1,"samples":rows}))
        try:
            validate(manifest)
            raise AssertionError("Assisted test annotation accepted")
        except ValueError:pass
        print("MODEL_PROPOSAL_SMOKE_OK")
        print("SYNTHETIC_PIPELINE_OK; no real-world recognition accuracy measured")
if __name__=="__main__":
    main()
