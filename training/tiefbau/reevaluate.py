"""Re-evaluate our exported experimental model without training or downloads."""
import argparse
import hashlib
import json
from pathlib import Path
import numpy as np
import tensorflow as tf
from dataset import validate, digest, CLASSES, NUM_CLASSES
from proposals import LocalProposer
from negative_frames import false_alarm_report
from train import (
    SIZE, evaluate, STRESS_CASES, dataset, test_content_fingerprint,
    evaluation_fingerprint, dataset_content_fingerprint,
)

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

def label_coverage(rows):
    """Track where a native class loses all ground truth in the model input."""
    native_images = np.zeros(NUM_CLASSES, dtype=np.int64)
    input_images = np.zeros(NUM_CLASSES, dtype=np.int64)
    native_pixels = np.zeros(NUM_CLASSES, dtype=np.int64)
    input_pixels = np.zeros(NUM_CLASSES, dtype=np.int64)
    expected_pixels = np.zeros(NUM_CLASSES, dtype=np.float64)
    deficits = []
    empty_input_images = 0
    for row_index, (_, mask) in enumerate(rows):
        labels = tf.io.decode_png(tf.io.read_file(mask), channels=1, dtype=tf.uint8)
        input_labels = tf.image.resize(labels, (SIZE, SIZE), method="nearest")
        original = np.bincount(labels.numpy().ravel(), minlength=NUM_CLASSES)[:NUM_CLASSES]
        resized = np.bincount(input_labels.numpy().ravel(), minlength=NUM_CLASSES)[:NUM_CLASSES]
        # Compare with the area fraction of each class in this specific frame.
        # Pooling native counts first would overweight high-resolution photos.
        expected = original * (SIZE * SIZE / int(tf.size(labels).numpy()))
        expected_pixels += expected
        input_pixels += resized
        for index in np.flatnonzero((original > 0) & (2 * resized <= expected)):
            deficits.append({"row_index": row_index, "id": int(index),
                             "expected_input_pixels": float(expected[index]),
                             "input_pixels": int(resized[index])})
        native_pixels += original
        native_images += original > 0
        input_images += resized > 0
        empty_input_images += not resized.any()
    return {
        "input_size": [SIZE, SIZE],
        "at_most_half_expected_area": deficits,
        "images_without_labels_at_input": int(empty_input_images),
        "classes": [
            {"id": category["id"], "class": category["name"],
             "input_pixels": int(input_pixels[index]),
             "expected_input_pixels": float(expected_pixels[index]),
             "native_pixels": int(native_pixels[index]),
             "native_images": int(native_images[index]),
             "input_images": int(input_images[index]),
             "images_lost_at_input": int(native_images[index] - input_images[index])}
            for index, category in enumerate(CLASSES["classes"]) if native_images[index]
        ],
    }

def reevaluate(path,manifest,batch=4,split="test",training_manifest=None,training_report=None):
    if batch<1:raise ValueError("Positive batch required")
    if split not in ("val","test"):raise ValueError("Require validation or test split")
    training = {}
    negative_records = []
    if training_manifest is None and training_report is None:
        groups = validate(manifest)
    else:
        if training_manifest is None or training_report is None or split != "test":
            raise ValueError("Independent real evaluation requires the training manifest and report and the test split")
        report = json.loads(Path(training_report).read_text())
        training_hash = digest(training_manifest)
        used = validate(training_manifest)
        if (report.get("model_sha256") != digest(path) or report.get("manifest_sha256") != training_hash
                or report.get("dataset_content_sha256") != dataset_content_fingerprint(used)):
            raise ValueError("Training report does not match the model and dataset content")
        from mixed_training import reviewed_holdout
        records = reviewed_holdout(manifest, (training_manifest,))
        groups = {"test": [pair for pair, _, _ in records]}
        negative_records = [record for record in records if record[2]]
        training = {"evaluation_dataset_scope": "independent_reviewed_real_photos",
                    "training_manifest_sha256": training_hash,
                    "label_coverage": label_coverage(groups["test"])}
    model=ExportedModel(path)
    if negative_records:
        negative_data = dataset([pair for pair, _, _ in negative_records], batch)
        predictions = (frame for rgb, _ in negative_data for frame in model(rgb).numpy())
        training["whole_frame_utility_false_alarms"] = {
            "scope": "A frame counts once per absent class and threshold when any pixel wins that class. Not object counts.",
            "protocol_sha256": digest(Path(__file__).with_name("negative_frames.py")),
            "classes": false_alarm_report(negative_records, predictions),
        }
    data=dataset(groups[split],batch)
    metrics,policy=evaluate(model,data)
    stress={}
    for case in STRESS_CASES:
        cm,rp=evaluate(model,data,case)
        vals=[c["iou"] for c in cm if c["iou"] is not None]
        stress[case]={"mean_iou":sum(vals)/len(vals) if vals else None,
                      "class_metrics":cm,"reference_policy_metrics":rp}
    return {"status":"experimental_not_release_approved",
            **training,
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
    p.add_argument("--training-manifest", type=Path)
    p.add_argument("--training-report", type=Path)
    a=p.parse_args()
    result=reevaluate(a.model,a.manifest,a.batch,a.split,a.training_manifest,a.training_report)
    with a.output.open("x",encoding="utf-8") as f:json.dump(result,f,indent=2)
