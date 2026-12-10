"""Re-evaluate our exported experimental model without training or downloads."""
import argparse
import hashlib
import json
from pathlib import Path
import numpy as np
import tensorflow as tf
from dataset import validate, CLASSES, NUM_CLASSES
from proposals import LocalProposer
from train import SIZE, evaluate, STRESS_CASES, dataset, test_content_fingerprint, evaluation_fingerprint

class ExportedModel:
    def __init__(self,path):
        self.model=LocalProposer(path)

    def __call__(self,frames,training=False):
        if training:raise ValueError("Evaluation only")
        p=self.model
        outputs=[]
        for frame in frames.numpy():
            p.runner.set_tensor(p.inp["index"],frame[None].astype(np.float32))
            p.runner.invoke()
            probs=p.runner.get_tensor(p.out["index"])
            if (probs.shape!=(1,SIZE,SIZE,NUM_CLASSES) or not np.isfinite(probs).all()
                    or np.any(probs<0) or np.any(probs>1)
                    or not np.allclose(probs.sum(axis=-1),1,atol=.02)):
                raise ValueError("Invalid exported probabilities")
            outputs.append(probs)
        return tf.convert_to_tensor(np.concatenate(outputs,axis=0))

def reevaluate(path,manifest,batch=4,split="test"):
    if batch<1:raise ValueError("Positive batch required")
    if split not in ("val","test"):raise ValueError("Require validation or test split")
    groups=validate(manifest)
    model=ExportedModel(path)
    data=dataset(groups[split],batch)
    metrics,policy=evaluate(model,data)
    stress={}
    for case in STRESS_CASES:
        cm,rp=evaluate(model,data,case)
        vals=[c["iou"] for c in cm if c["iou"] is not None]
        stress[case]={"mean_iou":sum(vals)/len(vals) if vals else None,
                      "class_metrics":cm,"reference_policy_metrics":rp}
    return {"status":"experimental_not_release_approved",
            "model_sha256":model.model.sha,
            "manifest_sha256":hashlib.sha256(Path(manifest).read_bytes()).hexdigest(),
            "evaluation_split":split,
            **({"test_content_sha256":test_content_fingerprint(groups["test"])} if split=="test" else
               {"validation_content_sha256":test_content_fingerprint(groups["val"])}),
            "evaluation_sha256":evaluation_fingerprint(),
            "runtime":"tflite_float32_cpu_2_threads",
            "schema_version":CLASSES["schema_version"],"input":[1,SIZE,SIZE,3],
            "split_counts":{k:len(v) for k,v in groups.items()},
            "class_metrics":metrics,"reference_policy_metrics":policy,"stress_metrics":stress,
            "stress_scope":"deterministic corruptions of held-out scenes; not an independent field dataset",
            "reference_policy_scope":"semantic candidates only; metric geometry verification mandatory; not field accuracy"}

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("model",type=Path)
    p.add_argument("manifest",type=Path)
    p.add_argument("output",type=Path)
    p.add_argument("--batch",type=int,default=4)
    p.add_argument("--split",choices=("val","test"),default="test")
    a=p.parse_args()
    result=reevaluate(a.model,a.manifest,a.batch,a.split)
    with a.output.open("x",encoding="utf-8") as f:json.dump(result,f,indent=2)
