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
        assert report["split_counts"]=={"train":2,"val":2,"test":2}
        assert (root/"out/tiefbau.tflite").stat().st_size>0
        print("SYNTHETIC_PIPELINE_OK; no real-world recognition accuracy measured")
if __name__=="__main__":
    main()
