"""Local, review-only suggestions from our own exported Tiefbau model.
Unreviewed predictions are never labels. No model or image downloads."""
import hashlib
import json
from pathlib import Path
from collections import deque
import numpy as np
from dataset import CLASSES, NUM_CLASSES, IGNORE

SIZE=320
MIN_CONFIDENCE=.85

def proposal_labels(probabilities, threshold=MIN_CONFIDENCE):
    p=np.asarray(probabilities)
    if p.shape!=(SIZE,SIZE,NUM_CLASSES) or not np.isfinite(p).all():
        raise ValueError("Invalid prediction tensor")
    if np.any(p<0) or np.any(p>1) or not np.allclose(p.sum(axis=-1),1,atol=.02):
        raise ValueError("Expected normalized class probabilities")
    labels=p.argmax(axis=-1).astype(np.uint8)
    labels[(p.max(axis=-1)<threshold)|(labels==0)]=IGNORE
    return labels

def component(labels,x,y):
    if labels.shape!=(SIZE,SIZE) or not (0<=x<SIZE and 0<=y<SIZE):
        raise ValueError("Invalid proposal position")
    category=int(labels[y,x])
    mask=np.zeros(labels.shape,dtype=bool)
    if category==IGNORE or not 0<category<NUM_CLASSES:return mask
    queue=deque([(x,y)]);mask[y,x]=True
    while queue:
        a,b=queue.popleft()
        for u,v in ((a-1,b),(a+1,b),(a,b-1),(a,b+1)):
            if 0<=u<SIZE and 0<=v<SIZE and not mask[v,u] and labels[v,u]==category:
                mask[v,u]=True;queue.append((u,v))
    return mask

def expand_labels(labels,height,width):
    # Nearest-neighbor pixel-center mapping; never interpolate class IDs.
    ys=np.minimum(SIZE-1,((np.arange(height,dtype=np.int64)*2+1)*SIZE)//(2*height))
    xs=np.minimum(SIZE-1,((np.arange(width,dtype=np.int64)*2+1)*SIZE)//(2*width))
    return labels[ys[:,None],xs[None,:]]

class LocalProposer:
    def __init__(self, path):
        import tensorflow as tf
        path=Path(path).resolve()
        report=json.loads(path.with_name("report.json").read_text(encoding="utf-8"))
        raw=path.read_bytes()
        self.sha=hashlib.sha256(raw).hexdigest()
        if (report.get("model_sha256")!=self.sha or report.get("schema_version")!=CLASSES["schema_version"]
                or report.get("status")!="experimental_not_release_approved"):
            raise ValueError("Model/report hash or schema mismatch")
        if [v.get("class") for v in report.get("class_metrics",[])]!=[v["name"] for v in CLASSES["classes"]]:
            raise ValueError("Unexpected class order")
        self.runner=tf.lite.Interpreter(model_content=raw,num_threads=2)
        self.runner.allocate_tensors()
        self.inp=self.runner.get_input_details()[0]
        self.out=self.runner.get_output_details()[0]
        if (list(self.inp["shape"])!=[1,SIZE,SIZE,3] or list(self.out["shape"])!=[1,SIZE,SIZE,NUM_CLASSES]
                or self.inp["dtype"]!=np.float32 or self.out["dtype"]!=np.float32):
            raise ValueError("Unexpected model input/output")

    def suggest(self,rgb):
        import tensorflow as tf
        image=tf.image.resize(tf.cast(rgb,tf.float32)/255,(SIZE,SIZE)).numpy()[None,...]
        self.runner.set_tensor(self.inp["index"],image)
        self.runner.invoke()
        return proposal_labels(self.runner.get_tensor(self.out["index"])[0])
