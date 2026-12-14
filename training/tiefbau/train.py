"""Original mobile segmentation baseline; no downloaded pretrained weights.
Run locally on explicitly authorized datasets. Outputs are experimental, never
automatically copied into the Android APK."""
import argparse
import hashlib
import json
from pathlib import Path
import tensorflow as tf
from dataset import validate, CLASSES, NUM_CLASSES, IGNORE

SIZE = 320

def model():
    L = tf.keras.layers
    inputs = L.Input((SIZE, SIZE, 3), name="rgb_0_to_1")
    def block(x, channels, stride=1):
        x = L.SeparableConv2D(channels, 3, strides=stride, padding="same", use_bias=False)(x)
        return L.ReLU()(L.BatchNormalization()(x))
    a = block(inputs, 16, 2)
    b = block(a, 32, 2)
    c = block(b, 64, 2)
    x = block(c, 96, 2)
    x = block(x, 128)
    for skip, channels in ((c,64),(b,32),(a,16)):
        x = L.UpSampling2D(2, interpolation="nearest")(x)
        x = block(L.Concatenate()([x,skip]),channels)
    x = L.UpSampling2D(2, interpolation="nearest")(x)
    outputs = L.Conv2D(NUM_CLASSES, 1, activation="softmax", name="class_probabilities")(x)
    return tf.keras.Model(inputs, outputs, name="SpatialAI_Tiefbau_v1")

def decode(image, mask):
    rgb = tf.io.decode_image(tf.io.read_file(image), channels=3, expand_animations=False)
    label = tf.io.decode_png(tf.io.read_file(mask), channels=1, dtype=tf.uint8)
    tf.debugging.assert_equal(tf.shape(rgb)[:2], tf.shape(label)[:2])
    tf.debugging.assert_equal(tf.reduce_all((label < NUM_CLASSES) | (label == IGNORE)), True)
    tf.debugging.assert_equal(tf.reduce_any(label != IGNORE), True)
    rgb = tf.image.resize(tf.cast(rgb,tf.float32)/255, (SIZE,SIZE))
    label = tf.cast(tf.image.resize(label, (SIZE,SIZE), method="nearest"),tf.int32)
    return rgb, tf.squeeze(label, -1)

def class_weights(rows, native_examples=()):
    # Derive weights exclusively from training masks; rare thin objects must
    # not be drowned out by large regions such as facades and soil.
    import numpy as np
    counts = np.zeros(NUM_CLASSES, dtype=np.int64)
    def add_counts(mask):
        valid = mask[(mask >= 0) & (mask < NUM_CLASSES)]
        counts[:] += np.bincount(valid, minlength=NUM_CLASSES)

    for _, path in rows:
        mask = tf.io.decode_png(tf.io.read_file(path), channels=1, dtype=tf.uint8)
        mask = tf.cast(tf.image.resize(mask, (SIZE, SIZE), method="nearest"), tf.int32).numpy()
        add_counts(mask)
    for _, path, _, top, left, height, width in native_examples:
        mask = tf.io.decode_png(tf.io.read_file(path), channels=1, dtype=tf.uint8)
        crop = tf.image.crop_to_bounding_box(mask, top, left, height, width)
        add_counts(tf.image.resize(crop, (SIZE, SIZE), method="nearest").numpy())
    if not counts.sum():
        raise ValueError("No labeled training pixels")
    present = counts > 0
    freq = counts / counts.sum()
    weights = np.zeros(NUM_CLASSES, dtype=np.float32)
    weights[present] = np.clip(np.sqrt(1 / (NUM_CLASSES * freq[present])), .25, 12.)
    weights /= np.sum(weights * freq)
    return tf.constant(weights), counts.tolist()

FOCUS_CLASSES = (9,12,13,14,15,16,17,18,21)

def focus_mask(labels):
    return tf.reduce_any(labels[...,None] == tf.constant(FOCUS_CLASSES,labels.dtype), axis=-1)

def focused_crop(index, sample):
    rgb, labels = sample
    # Called only for training images with at least one target pixel.
    seed=tf.stack([tf.constant(137,tf.int32),tf.cast(index,tf.int32)])
    classes=tf.constant(FOCUS_CLASSES,labels.dtype)
    present=tf.boolean_mask(classes,tf.reduce_any(labels[...,None]==classes,axis=(0,1)))
    # Uniform over present target classes, not over their pixel areas:
    # a large trench bottom must not swamp small sleeves and tools.
    category=present[tf.random.stateless_uniform((),seed,maxval=tf.size(present),dtype=tf.int32)]
    points=tf.cast(tf.where(labels==category),tf.int32)
    selected=tf.random.stateless_uniform((),seed+tf.constant([2,0]),maxval=tf.shape(points)[0],dtype=tf.int32)
    center=points[selected]
    side=tf.random.stateless_uniform((),seed+tf.constant([1,0]),minval=160,maxval=257,dtype=tf.int32)
    origin=tf.clip_by_value(center-side//2,0,SIZE-side)
    image=tf.image.crop_to_bounding_box(rgb,origin[0],origin[1],side,side)
    mask=tf.image.crop_to_bounding_box(labels[...,None],origin[0],origin[1],side,side)
    image=tf.image.resize(image,(SIZE,SIZE))
    mask=tf.cast(tf.image.resize(mask,(SIZE,SIZE),method="nearest"),tf.int32)[...,0]
    return tf.ensure_shape(image,(SIZE,SIZE,3)),tf.ensure_shape(mask,(SIZE,SIZE))

def native_focus_boxes(labels):
    import numpy as np
    height, width = labels.shape
    crop_height, crop_width = min(height, SIZE), min(width, SIZE)
    boxes = {}
    def centered_box(point):
        y, x = divmod(int(point), width)
        top = min(max(0, y - crop_height // 2), height - crop_height)
        left = min(max(0, x - crop_width // 2), width - crop_width)
        return top, left, crop_height, crop_width

    utilities = {}
    for category in FOCUS_CLASSES:
        points = np.flatnonzero(labels == category)
        if len(points):
            boxes[centered_box(points[len(points) // 2])] = None
            if category in (12, 13, 14, 15, 16):
                utilities[category] = len(points)

    # Budget one extra decode per photo. Prioritize the utility with the
    # smallest fraction covered by the union of all existing native crops.
    if utilities:
        remaining = labels.copy()
        for top, left, h, w in boxes:
            remaining[top:top+h, left:left+w] = IGNORE
        counts = {k: np.count_nonzero(remaining == k) for k in utilities}
        target = max(utilities, key=lambda k: counts[k] / utilities[k])
        if counts[target]:
            # Compare a bounded set of candidate windows on the mask only.
            # Keep the median window unless the alternative preserves its
            # coverage for every utility and covers more of the target.
            points = np.flatnonzero(remaining == target)
            baseline = centered_box(points[len(points) // 2])
            def coverage(box):
                y, x, h, w = box
                window = remaining[y:y+h, x:x+w]
                return {k: np.count_nonzero(window == k) for k in utilities}

            minimum = coverage(baseline)
            best, score = baseline, minimum[target]
            candidates = dict.fromkeys(centered_box(points[i])
                                       for i in np.linspace(0, len(points)-1, 17, dtype=int))
            for box in candidates:
                if box == baseline:
                    continue
                actual = coverage(box)
                if actual[target] > score and all(actual[k] >= minimum[k] for k in utilities):
                    best, score = box, actual[target]
            boxes[best] = None
    return list(boxes)

def decode_native_crop(image, mask, box):
    rgb = tf.io.decode_image(tf.io.read_file(image), channels=3, expand_animations=False)
    labels = tf.io.decode_png(tf.io.read_file(mask), channels=1, dtype=tf.uint8)
    tf.debugging.assert_equal(tf.shape(rgb)[:2], tf.shape(labels)[:2])
    rgb = tf.image.crop_to_bounding_box(rgb, *box)
    labels = tf.image.crop_to_bounding_box(labels, *box)
    rgb = tf.image.resize(tf.cast(rgb, tf.float32) / 255, (SIZE, SIZE))
    labels = tf.image.resize(labels, (SIZE, SIZE), method="nearest")
    return rgb, tf.cast(labels[..., 0], tf.int32)

def training_examples(rows, focus_crops, real_training_masks=()):
    # Fix cardinality before building the dataset. Large reviewed photos use
    # original pixels to locate thin utilities that resizing may remove.
    no_box = (0, 0, 0, 0)
    examples = [(image, mask, False, *no_box) for image, mask in rows]
    if focus_crops:
        real_training_masks = set(real_training_masks)
        for image,mask in rows:
            labels=tf.io.decode_png(tf.io.read_file(mask),channels=1,dtype=tf.uint8)
            if mask in real_training_masks and max(labels.shape[:2]) > SIZE:
                boxes = native_focus_boxes(labels.numpy()[..., 0])
                examples.extend((image, mask, False, *box) for box in boxes)
            else:
                resized = tf.image.resize(labels, (SIZE, SIZE), method="nearest")[..., 0]
                if bool(tf.reduce_any(focus_mask(resized))):
                    examples.append((image, mask, True, *no_box))
    return examples

def augment_training(rgb, labels, seed):
    # Train-only stochastic corruptions with geometry-preserving masks.
    # Distributions differ from the fixed held-out stress transformations.
    seeds=tf.random.experimental.stateless_split(seed,9)
    choices=tf.random.stateless_uniform((3,),seeds[0])
    def dark():
        gain=tf.random.stateless_uniform((),seeds[1],minval=.22,maxval=.78)
        bias=tf.random.stateless_uniform((),seeds[2],minval=0.,maxval=.045)
        return tf.clip_by_value(rgb*gain+bias,0.,1.)
    image=tf.cond(choices[0]<.35,dark,lambda:rgb)
    def blur():
        return tf.cond(choices[1]<.14,
            lambda:tf.nn.avg_pool2d(image[None],(1,9),1,"SAME")[0],
            lambda:tf.nn.avg_pool2d(image[None],(7,1),1,"SAME")[0])
    image=tf.cond(choices[1]<.28,blur,lambda:image)
    def occlude():
        y=tf.random.stateless_uniform((),seeds[3],minval=0,maxval=SIZE,dtype=tf.int32)
        x=tf.random.stateless_uniform((),seeds[4],minval=0,maxval=SIZE,dtype=tf.int32)
        h=tf.random.stateless_uniform((),seeds[5],minval=20,maxval=100,dtype=tf.int32)
        w=tf.random.stateless_uniform((),seeds[6],minval=20,maxval=100,dtype=tf.int32)
        yy=tf.range(SIZE)[:,None]
        xx=tf.range(SIZE)[None,:]
        covered=(tf.abs(yy-y)<h//2)&(tf.abs(xx-x)<w//2)
        color=tf.random.stateless_uniform((1,1,3),seeds[7],minval=.05,maxval=.8)
        return (tf.where(covered[...,None],color,image),
                tf.where(covered&(labels!=IGNORE),tf.zeros_like(labels),labels))
    return tf.cond(choices[2]<.25,occlude,lambda:(image,labels))

def dataset(rows, batch, training=False, weights=None, focus_crops=True, camera_augmentation=True,
            examples=None):
    if examples is None:
        examples = training_examples(rows, training and focus_crops)
    images, masks, crops, *boxes = zip(*examples)
    ds = tf.data.Dataset.from_tensor_slices((list(images), list(masks), list(crops),
                                             tf.transpose(tf.constant(boxes, tf.int32)))).enumerate()
    # Shuffle lightweight paths before image decode, mixing full and crop
    # frames throughout each epoch instead of two sequential phases.
    if training:
        ds=ds.shuffle(len(examples),seed=42,reshuffle_each_iteration=True)
    def load(index, row):
        image, mask, crop, box = row
        def standard():
            rgb, labels = decode(image, mask)
            if training and focus_crops:
                return tf.cond(crop, lambda: focused_crop(index, (rgb, labels)), lambda: (rgb, labels))
            return rgb, labels
        if training and focus_crops:
            return tf.cond(box[2] > 0, lambda: decode_native_crop(image, mask, tf.unstack(box)), standard)
        return standard()
    ds=ds.map(load,num_parallel_calls=2)
    if training and camera_augmentation:
        # A fresh deterministic seed stream per epoch; parallel mapping does
        # not change the association between each image and its random seed.
        seeds=tf.data.Dataset.random(seed=729,rerandomize_each_iteration=True).batch(2)
        ds=tf.data.Dataset.zip((ds,seeds))
        ds=ds.map(lambda example,seed:augment_training(example[0],example[1],tf.cast(seed,tf.int32)),
                  num_parallel_calls=2)
    if weights is not None:
        def weighted(rgb, labels):
            valid = labels != IGNORE
            safe = tf.where(valid, labels, 0)
            pixel_weights = tf.where(valid, tf.gather(weights, safe), 0.)
            return rgb, labels, pixel_weights
        ds = ds.map(weighted, num_parallel_calls=2)
    return ds.batch(batch).prefetch(1)

def reference_metrics(c):
    # Rows: actual class. Columns: predicted class plus abstention.
    # This scores semantic suitability only, never physical permanence.
    import numpy as np
    stable = [v["id"] for v in CLASSES["classes"]
              if v["reference_policy"] == "potentially_stable_verify_geometry"]
    movable = [v["id"] for v in CLASSES["classes"]
               if v["reference_policy"] == "potentially_movable"]
    other = [i for i in range(NUM_CLASSES) if i not in stable]
    def ratio(a,b):
        return float(a/b) if b else None
    proposed = c[:,stable].sum()
    correct = c[np.ix_(stable,stable)].sum()
    false_stable = c[np.ix_(other,stable)].sum()
    movable_false = c[np.ix_(movable,stable)].sum()
    return {
        "semantic_stable_precision":ratio(correct,proposed),
        "semantic_stable_recall":ratio(correct,c[stable,:].sum()),
        "nonstable_false_candidate_rate":ratio(false_stable,c[other,:].sum()),
        "movable_false_candidate_rate":ratio(movable_false,c[movable,:].sum()),
        "movable_false_candidate_pixels":int(movable_false),
        "stable_candidate_pixels":int(proposed),
        "abstention_rate":ratio(c[:,-1].sum(),c.sum()),
        "movable_test_pixels":int(c[movable,:].sum()),
        "stable_test_pixels":int(c[stable,:].sum())
    }

STRESS_CASES = ("low_light", "motion_blur", "partial_occlusion", "combined")

def stress_frame(x, y, case):
    # Deterministic held-out perturbations; never used to fit weights.
    if case not in STRESS_CASES:
        raise ValueError("Unknown stress case")
    if case in ("low_light", "combined"):
        x = tf.clip_by_value(x * .30 + .015, 0., 1.)
    if case in ("motion_blur", "combined"):
        x = tf.nn.avg_pool2d(x, ksize=(1, 13), strides=1, padding="SAME")
    if case in ("partial_occlusion", "combined"):
        # Simulate a foreground obstruction, not a known permanent structure.
        yy = tf.range(SIZE)[:, None]
        xx = tf.range(SIZE)[None, :]
        covered = (yy >= SIZE//4) & (yy < SIZE*3//4) & (xx >= SIZE//3) & (xx < SIZE*2//3)
        x = tf.where(covered[None,:,:,None], tf.cast(.18, x.dtype), x)
        # Occluded pixels are now unknown; retain originally ignored labels.
        y = tf.where(covered[None,:,:] & (y != IGNORE), tf.zeros_like(y), y)
    return x, y

def evaluate(net, data, stress_case=None):
    counts=tf.zeros((NUM_CLASSES,NUM_CLASSES),tf.int64)
    # Fixed thresholds, not selected on the test set. Unknown is abstention.
    thresholds=(.85,.95)
    policy_counts={t:tf.zeros((NUM_CLASSES+1,NUM_CLASSES+1),tf.int64) for t in thresholds}
    for x,y in data:
        if stress_case is not None:
            x,y=stress_frame(x,y,stress_case)
        probs=net(x,training=False)
        pred=tf.argmax(probs,axis=-1,output_type=tf.int32)
        confidence=tf.reduce_max(probs,axis=-1)
        valid=y!=IGNORE
        actual=tf.boolean_mask(y,valid)
        counts+=tf.math.confusion_matrix(actual,tf.boolean_mask(pred,valid),NUM_CLASSES,dtype=tf.int64)
        for t in thresholds:
            accepted=tf.where((confidence>=t)&(pred!=0),pred,NUM_CLASSES)
            policy_counts[t]+=tf.math.confusion_matrix(
                actual,tf.boolean_mask(accepted,valid),NUM_CLASSES+1,dtype=tf.int64)
    c=counts.numpy()
    metrics=[]
    for i,category in enumerate(CLASSES["classes"]):
        tp=int(c[i,i]); actual=int(c[i,:].sum()); predicted=int(c[:,i].sum())
        union=actual+predicted-tp
        metrics.append({"id":i,"class":category["name"],"test_pixels":actual,
                        "iou":tp/union if union and actual else None,
                        "precision":tp/predicted if predicted else None,
                        "recall":tp/actual if actual else None})
    reference_report=[{"confidence_threshold":t,**reference_metrics(policy_counts[t].numpy()[:NUM_CLASSES,:])}
                      for t in thresholds]
    return metrics,reference_report

def test_content_fingerprint(rows):
    # Hash actual paired file contents, not merely manifest paths or counts.
    pairs=[]
    for image,mask in rows:
        pairs.append((hashlib.sha256(Path(image).read_bytes()).hexdigest(),
                      hashlib.sha256(Path(mask).read_bytes()).hexdigest()))
    return hashlib.sha256(json.dumps(sorted(pairs),separators=(",",":")).encode()).hexdigest()

def dataset_content_fingerprint(groups):
    splits = {split: test_content_fingerprint(rows) for split, rows in groups.items()}
    return hashlib.sha256(json.dumps(splits, sort_keys=True).encode()).hexdigest()

def evaluation_fingerprint():
    import inspect
    # Training changes alone must not alter this evaluation fingerprint.
    definitions=[inspect.getsource(fn) for fn in (decode,reference_metrics,stress_frame,evaluate)]
    payload={"definitions":definitions,"classes":CLASSES,"size":SIZE,
             "stress_cases":STRESS_CASES,"ignore":IGNORE,"tensorflow":tf.__version__}
    return hashlib.sha256(json.dumps(payload,sort_keys=True).encode()).hexdigest()

def main():
    p=argparse.ArgumentParser()
    p.add_argument("manifest")
    p.add_argument("output")
    p.add_argument("--epochs",type=int,default=30)
    p.add_argument("--batch",type=int,default=4)
    p.add_argument("--no-focus-crops",action="store_true",help="Disable additional training-only crops")
    p.add_argument("--no-camera-augmentation",action="store_true",help="Disable training-only camera corruptions")
    p.add_argument("--validation-only",action="store_true",help="Keep test images out of model selection and export parity")
    args=p.parse_args()
    if args.epochs<1 or args.batch<1: p.error("positive epochs and batch required")
    groups=validate(args.manifest)
    manifest_hash = hashlib.sha256(Path(args.manifest).read_bytes()).hexdigest()
    content_hash = dataset_content_fingerprint(groups)
    manifest_path = Path(args.manifest).resolve()
    real_masks = [str((manifest_path.parent / row["mask"]).resolve())
                  for row in json.loads(manifest_path.read_text(encoding="utf-8"))["samples"]
                  if row["split"] == "train" and row.get("source_type") == "real_world_reviewed"]
    examples = training_examples(groups["train"], not args.no_focus_crops, real_masks)
    native_examples = [example for example in examples if example[5] > 0]
    out=Path(args.output)
    out.mkdir(parents=True,exist_ok=False)
    tf.keras.utils.set_random_seed(42)
    weights, training_pixels = class_weights(groups["train"], native_examples)
    train = dataset(groups["train"], args.batch, True, weights, not args.no_focus_crops,
                    not args.no_camera_augmentation, examples=examples)
    val = dataset(groups["val"], args.batch, weights=weights)
    evaluation_split="val" if args.validation_only else "test"
    evaluation_data=dataset(groups[evaluation_split], args.batch)
    net=model()
    net.compile(optimizer=tf.keras.optimizers.Adam(1e-3),
                loss=tf.keras.losses.SparseCategoricalCrossentropy(ignore_class=IGNORE))
    train_batches=int(tf.data.experimental.cardinality(train).numpy())
    if train_batches<1: raise RuntimeError("Training dataset must have known positive cardinality")
    history=net.fit(train,validation_data=val,epochs=args.epochs,
            callbacks=[tf.keras.callbacks.EarlyStopping(monitor="val_loss",patience=5,restore_best_weights=True)])
    net.save(out/"tiefbau.keras")
    metrics,reference_report=evaluate(net,evaluation_data)
    stress_report={}
    for case in STRESS_CASES:
        case_metrics,case_policy=evaluate(net,evaluation_data,case)
        measured=[m["iou"] for m in case_metrics if m["iou"] is not None]
        stress_report[case]={"mean_iou":sum(measured)/len(measured) if measured else None,
                             "class_metrics":case_metrics,
                             "reference_policy_metrics":case_policy}
    converter=tf.lite.TFLiteConverter.from_keras_model(net)
    converter.target_spec.supported_ops=[tf.lite.OpsSet.TFLITE_BUILTINS]
    binary=converter.convert()
    interpreter=tf.lite.Interpreter(model_content=binary)
    interpreter.allocate_tensors()
    # Export parity uses only validation in an adaptive training round.
    import numpy as np
    sample=next(iter(evaluation_data))[0][:1].numpy()
    inp=interpreter.get_input_details()[0]; output=interpreter.get_output_details()[0]
    if list(inp["shape"])!=[1,SIZE,SIZE,3]: raise RuntimeError("Unexpected input tensor")
    interpreter.set_tensor(inp["index"],sample)
    interpreter.invoke()
    actual=interpreter.get_tensor(output["index"])
    expected=net(sample,training=False).numpy()
    if not np.all(np.isfinite(actual)) or not np.allclose(actual,expected,rtol=1e-3,atol=1e-4):
        raise RuntimeError("Export parity failed")
    if (hashlib.sha256(Path(args.manifest).read_bytes()).hexdigest() != manifest_hash
            or dataset_content_fingerprint(groups) != content_hash):
        raise RuntimeError("Dataset changed during training")
    (out/"tiefbau.tflite").write_bytes(binary)
    (out/"report.json").write_text(json.dumps({"status":"experimental_not_release_approved",
        "model_sha256":hashlib.sha256(binary).hexdigest(),"manifest_sha256":manifest_hash,
        "dataset_content_sha256":content_hash,
        "evaluation_split":evaluation_split,
        **({"validation_content_sha256":test_content_fingerprint(groups["val"])} if args.validation_only else
           {"test_content_sha256":test_content_fingerprint(groups["test"])}),
        "evaluation_sha256":evaluation_fingerprint(),
        "schema_version":CLASSES["schema_version"],"input":[1,SIZE,SIZE,3],"class_metrics":metrics,
        "reference_policy_metrics":reference_report,
        "stress_metrics":stress_report,
        "stress_scope":"deterministic corruptions of held-out scenes; not an independent field dataset",
        "reference_policy_scope":"semantic candidates only; metric geometry verification mandatory; not field accuracy",
        "training_camera_augmentation":{"enabled":not args.no_camera_augmentation,
            "dark_probability":.35,"blur_probability":.28,"occlusion_probability":.25,
            "source":"training only; independent from fixed stress transforms"},
        "training_batches_per_epoch":train_batches,
        "epochs_completed":len(history.epoch),
        "training_focus_crops":{"enabled":not args.no_focus_crops,"classes":list(FOCUS_CLASSES),
                                "source":"training only; original frames retained",
                                "extra_uncovered_utility_crops_per_photo_max": 0 if args.no_focus_crops else 1,
                                "native_real_photo_crops":len(native_examples)},
        "training_class_pixels":training_pixels,
        "training_class_weights":weights.numpy().tolist(),
        "split_counts":{k:len(v) for k,v in groups.items()}},indent=2),encoding="utf-8")
if __name__=="__main__":
    main()
