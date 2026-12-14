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
    from train import STRESS_CASES, stress_frame, SIZE
    from dataset import IGNORE
    frames=tf.ones((2,SIZE,SIZE,3),tf.float32)
    truth=np.full((2,SIZE,SIZE),1,np.int32)
    truth[:,SIZE//2,SIZE//2]=IGNORE
    truth=tf.constant(truth)
    for case in STRESS_CASES:
        image,labels=stress_frame(frames,truth,case)
        assert image.shape==frames.shape and labels.shape==truth.shape
        assert np.isfinite(image.numpy()).all()
        assert float(tf.reduce_min(image))>=0 and float(tf.reduce_max(image))<=1
        assert np.all(labels[:,SIZE//2,SIZE//2].numpy()==IGNORE)
        if case in ("partial_occlusion","combined"):
            assert np.all(labels[:,SIZE//2,SIZE//2+1].numpy()==0)
            assert np.all(labels[:,0,0].numpy()==1)
            assert np.allclose(image[:,SIZE//2,SIZE//2+1,:].numpy(),.18)
        else:
            assert np.array_equal(labels.numpy(),truth.numpy())
        if case in ("low_light","combined"):
            assert float(tf.reduce_max(image))<=.316
    # A horizontal motion kernel must spread a vertical edge.
    edge=tf.cast(tf.range(SIZE)[None,None,:,None]>=SIZE//2,tf.float32)
    edge=tf.broadcast_to(edge,(2,SIZE,SIZE,3))
    blurred,_=stress_frame(edge,truth,"motion_blur")
    assert 0<float(blurred[0,SIZE//2,SIZE//2-1,0])<1
    print("STRESS_TRANSFORMS_OK")
    from train import augment_training
    base=tf.ones((SIZE,SIZE,3),tf.float32)
    base_labels=np.ones((SIZE,SIZE),np.int32)
    base_labels[100:120,100:120]=IGNORE
    base_labels=tf.constant(base_labels)
    dark_seen=blur_seen=occlusion_seen=False
    for i in range(32):
        seed=tf.constant([98,i],tf.int32)
        image,labels=augment_training(base,base_labels,seed)
        repeat,repeat_labels=augment_training(base,base_labels,seed)
        assert np.array_equal(image.numpy(),repeat.numpy())
        assert np.array_equal(labels.numpy(),repeat_labels.numpy())
        assert image.shape==base.shape and labels.shape==base_labels.shape
        assert np.isfinite(image.numpy()).all()
        assert float(tf.reduce_min(image))>=0 and float(tf.reduce_max(image))<=1
        assert np.all(labels[100:120,100:120].numpy()==IGNORE)
        assert set(np.unique(labels.numpy())).issubset({0,1,IGNORE})
        if np.any(labels.numpy()==0): occlusion_seen=True
        if float(tf.reduce_max(image))<.85: dark_seen=True
    # Use a nonuniform image to verify that motion kernels change content.
    edge=tf.cast(tf.range(SIZE)[None,:,None]>=SIZE//2,tf.float32)
    edge=tf.broadcast_to(edge,(SIZE,SIZE,3))
    for i in range(32):
        image,labels=augment_training(edge,base_labels,tf.constant([98,i],tf.int32))
        if not np.any(labels.numpy()==0):
            boundary=image[SIZE//2,SIZE//2-1:SIZE//2+2,0].numpy()
            if np.any((boundary>0)&(boundary<.95)) and float(tf.reduce_max(image))>.95:
                blur_seen=True
    assert dark_seen and occlusion_seen and blur_seen
    print("CAMERA_AUGMENTATION_OK")
    from train import focused_crop, focus_mask
    crop_truth=np.full((SIZE,SIZE),1,np.int32)
    crop_truth[3:12,4:15]=12
    crop_truth[20:40,20:40]=IGNORE
    crop_rgb=tf.cast(tf.repeat(tf.constant(crop_truth)[...,None],3,axis=-1),tf.float32)/255
    assert bool(tf.reduce_any(focus_mask(tf.constant(crop_truth))))
    assert not bool(tf.reduce_any(focus_mask(tf.ones((SIZE,SIZE),tf.int32))))
    zoom,zoom_labels=focused_crop(tf.constant(0),(crop_rgb,tf.constant(crop_truth)))
    assert zoom.shape==(SIZE,SIZE,3) and zoom_labels.shape==(SIZE,SIZE)
    assert np.count_nonzero(zoom_labels.numpy()==12)>np.count_nonzero(crop_truth==12)
    assert set(np.unique(zoom_labels.numpy())).issubset({1,12,IGNORE})
    print("FOCUSED_CROP_OK")
    from train import class_weights, dataset, training_examples
    with tempfile.TemporaryDirectory() as work:
        image, mask = (str(Path(work) / name) for name in ("photo.png", "mask.png"))
        labels = np.full((SIZE * 2, SIZE * 3, 1), IGNORE, np.uint8)
        labels[:80, 0, 0] = 15
        rgb = np.zeros((*labels.shape[:2], 3), np.uint8)
        rgb[labels[..., 0] == 15] = (255, 0, 0)
        tf.io.write_file(image, tf.io.encode_png(rgb))
        tf.io.write_file(mask, tf.io.encode_png(labels))
        rows = [(image, mask)]
        assert len(training_examples(rows, True)) == 1
        assert len(training_examples(rows, False, [mask])) == 1
        examples = training_examples(rows, True, [mask])
        assert len(examples) == 2
        weights, counts = class_weights(rows, examples[1:])
        assert counts[15] == 80 and weights[15] > 0
        batches = list(dataset(rows, 1, training=True, weights=weights,
                               camera_augmentation=False, examples=examples))
        frame, target, weighted = next(batch for batch in batches if np.any(batch[1].numpy() == 15))
        pipe = target.numpy() == 15
        assert np.count_nonzero(pipe) == 80
        assert np.all(frame.numpy()[pipe] == (1, 0, 0))
        assert np.all(weighted.numpy()[pipe] > 0)
        assert np.all(weighted.numpy()[target.numpy() == IGNORE] == 0)
        # Two separated cables vanish in a full-frame nearest resize.
        labels[-80:, -1, 0] = 12
        labels[:80, 0, 0] = 12
        rgb[labels[..., 0] == 12] = (255, 0, 0)
        tf.io.write_file(image, tf.io.encode_png(rgb))
        tf.io.write_file(mask, tf.io.encode_png(labels))
        separated = training_examples(rows, True, [mask])
        assert len(separated) == 3
        assert {row[3:] for row in separated[1:]} == {
            (0, 0, SIZE, SIZE), (SIZE, 2 * SIZE, SIZE, SIZE)}
        _, counts = class_weights(rows, separated[1:])
        assert counts[12] == 160
        assert len(training_examples(rows, True)) == 1
        assert len(training_examples(rows, False, [mask])) == 1
    from train import native_focus_boxes
    # The median remaining cable pixel is isolated between two dense groups.
    sparse = np.full((1600, 640), IGNORE, np.uint8)
    sparse[0:100, 0] = 12
    sparse[400, 0] = 12
    sparse[700:800, 0] = 12
    sparse[1200:1400, :2] = 12
    boxes = native_focus_boxes(sparse)
    assert len(boxes) == 2 and boxes == native_focus_boxes(sparse)
    y, x, h, w = boxes[-1]
    assert np.count_nonzero(sparse[y:y+h, x:x+w] == 12) == 100
    # Preserve the median window when moving it would lose a fitting.
    sparse[401, 1] = 16
    sparse[1200:1400, 2:4] = 16
    boxes = native_focus_boxes(sparse)
    y, x, h, w = boxes[-1]
    assert y <= 400 < y+h and y <= 401 < y+h and x == 0
    print("UTILITY_WINDOW_COVERAGE_OK")
    print("NATIVE_REAL_PHOTO_CROP_OK")
    from synthetic import scene, generate
    from dataset import validate
    # Exercise the actual generator, including rasterization and PNG roundtrip.
    first,first_mask=scene(10000,"train")
    again,again_mask=scene(10000,"train")
    other,_=scene(10001,"train")
    assert np.array_equal(first,again) and np.array_equal(first_mask,again_mask)
    assert not np.array_equal(first,other)
    assert first.dtype==np.uint8 and first_mask.dtype==np.uint8
    with tempfile.TemporaryDirectory() as synthetic_temp:
        generated=Path(synthetic_temp)/"scenes"
        generate(generated,(24,24,24))
        splits=validate(generated/"manifest.json")
        assert {k:len(v) for k,v in splits.items()}=={"train":24,"val":24,"test":24}
        totals=np.zeros(NUM_CLASSES,np.int64)
        for split,paths in splits.items():
            present=np.zeros(NUM_CLASSES,np.int64)
            for image_path,mask_path in paths:
                img=tf.io.decode_png(tf.io.read_file(image_path),channels=3).numpy()
                lab=tf.io.decode_png(tf.io.read_file(mask_path),channels=1).numpy()[...,0]
                assert img.shape==(SIZE,SIZE,3) and lab.shape==(SIZE,SIZE)
                assert int(lab.max())<NUM_CLASSES
                present+=np.bincount(lab.ravel(),minlength=NUM_CLASSES)
            totals+=present
            print("GENERATOR_SPLIT_COVERAGE",split,np.flatnonzero(present).tolist())
        assert np.all(totals>0),f"Missing synthetic classes: {np.flatnonzero(totals==0)}"
        manifest_data=json.loads((generated/"manifest.json").read_text())
        seeds=[row["seed"] for row in manifest_data["samples"]]
        assert len(set(seeds))==72
        assert all(row["source_type"]=="synthetic_2d_v3" for row in manifest_data["samples"])
    print("SYNTHETIC_GENERATOR_V3_OK")
    with tempfile.TemporaryDirectory() as temp:
        root=Path(temp)
        rows=[]
        for i,split in enumerate(("train","train","val","val","test","test")):
            # Distinct geometric color patterns, not construction imagery.
            x=tf.tile(tf.range(64)[None,:],[64,1])
            y=tf.tile(tf.range(64)[:,None],[1,64])
            rgb=tf.cast(tf.stack([(x*3+i*11)%256,(y*3+i*7)%256,((x+y)*2+i)%256],-1),tf.uint8)
            mask=tf.cast(tf.where(x<24+i,1,tf.where(y<32,4,19)),tf.uint8)
            if split=="train":
                mask=tf.where((x>25)&(x<30)&(y>40),tf.cast(12,tf.uint8),mask)
            mask=mask[...,None]
            image=root/f"image{i}.png"; label=root/f"mask{i}.png"
            tf.io.write_file(str(image),tf.io.encode_png(rgb))
            tf.io.write_file(str(label),tf.io.encode_png(mask))
            rows.append({"image":image.name,"mask":label.name,"split":split,"site_group":"synthetic_"+split,
                         "commercial_training_authorized":True,"rights_record":"procedural smoke fixture only"})
        manifest=root/"manifest.json"
        manifest.write_text(json.dumps({"schema_version":1,"samples":rows}))
        script=Path(__file__).with_name("train.py")
        from dataset import validate
        groups=validate(manifest)
        assert len(training_examples(groups["train"],True))==4
        assert len(training_examples(groups["train"],False))==2
        assert int(tf.data.experimental.cardinality(dataset(groups["train"],1,True)).numpy())==4
        assert int(tf.data.experimental.cardinality(dataset(groups["test"],1)).numpy())==2
        subprocess.run([sys.executable,str(script),str(manifest),str(root/"out"),"--epochs","2","--batch","1"],check=True)
        report=json.loads((root/"out/report.json").read_text())
        assert report["status"]=="experimental_not_release_approved"
        assert report["training_batches_per_epoch"]==4
        assert report["epochs_completed"]==2
        assert report["training_camera_augmentation"]["enabled"] is True
        assert report["training_camera_augmentation"]["source"].startswith("training only")
        assert len(report["class_metrics"])==23
        policy=report["reference_policy_metrics"]
        assert [p["confidence_threshold"] for p in policy]==[.85,.95]
        assert policy[1]["stable_candidate_pixels"]<=policy[0]["stable_candidate_pixels"]
        assert policy[1]["abstention_rate"]>=policy[0]["abstention_rate"]
        assert policy[1]["movable_false_candidate_pixels"]<=policy[0]["movable_false_candidate_pixels"]
        assert set(report["stress_metrics"])==set(STRESS_CASES)
        for condition in report["stress_metrics"].values():
            assert len(condition["class_metrics"])==NUM_CLASSES
            p,q=condition["reference_policy_metrics"]
            assert p["confidence_threshold"]==.85 and q["confidence_threshold"]==.95
            assert q["stable_candidate_pixels"]<=p["stable_candidate_pixels"]
            assert q["abstention_rate"]>=p["abstention_rate"]
            assert q["movable_false_candidate_pixels"]<=p["movable_false_candidate_pixels"]
        assert report["split_counts"]=={"train":2,"val":2,"test":2}
        from compare_reports import compare
        import copy
        identical=compare(report,copy.deepcopy(report))
        assert identical["clean"]["mean_iou_delta"]==0
        assert all(v["mean_iou_delta"]==0 for v in identical["stress"].values())
        for key in ("test_content_sha256","evaluation_sha256","schema_version"):
            changed=copy.deepcopy(report);changed[key]=None
            try:
                compare(report,changed)
            except ValueError:pass
            else:raise AssertionError("Mismatched reports accepted: "+key)
        changed=copy.deepcopy(report)
        changed["class_metrics"][1]["test_pixels"]+=1
        try:
            compare(report,changed)
        except ValueError:pass
        else:raise AssertionError("Mismatched labels accepted")
        from train import test_content_fingerprint
        assert report["test_content_sha256"]==test_content_fingerprint(groups["test"])
        assert report["test_content_sha256"]==test_content_fingerprint(list(reversed(groups["test"])))
        image_path=Path(groups["test"][0][0])
        original=image_path.read_bytes()
        try:
            image_path.write_bytes(original+b"changed")
            assert report["test_content_sha256"]!=test_content_fingerprint(groups["test"])
        finally:
            image_path.write_bytes(original)
        changed=copy.deepcopy(report)
        changed["manifest_sha256"]="different training manifest"
        assert compare(report,changed)["clean"]["mean_iou_delta"]==0
        changed["split_counts"]["test"]+=1
        try:
            compare(report,changed)
        except ValueError:pass
        else:raise AssertionError("Mismatched test size accepted")
        print("REPORT_COMPARISON_OK")
        from reevaluate import label_coverage, reevaluate
        exported=reevaluate(root/"out/tiefbau.tflite",manifest,1)
        assert exported["model_sha256"]==report["model_sha256"]
        assert exported["test_content_sha256"]==report["test_content_sha256"]
        assert exported["evaluation_sha256"]==report["evaluation_sha256"]
        assert exported["runtime"]=="tflite_float32_cpu_2_threads"
        assert compare(exported,copy.deepcopy(exported))["clean"]["mean_iou_delta"]==0
        try:
            compare(report,exported)
        except ValueError:pass
        else:raise AssertionError("Mixed runtime comparison accepted")
        print("EXPORTED_MODEL_REEVALUATION_OK")
        from dataset import digest
        holdout = root / "holdout"
        holdout.mkdir()
        holdout_image, holdout_mask = holdout / "image.png", holdout / "mask.png"
        tf.io.write_file(str(holdout_image), tf.io.encode_png(tf.reverse(rgb, axis=[1])))
        tf.io.write_file(str(holdout_mask), tf.io.encode_png(tf.reverse(mask, axis=[1])))
        holdout_manifest = holdout / "manifest.json"
        holdout_manifest.write_text(json.dumps({"schema_version": 1,
            "status": "reviewed_real_world_evaluation_only", "samples": [{
                "image": holdout_image.name, "mask": holdout_mask.name, "split": "test",
                "site_group": "real_site_test_fixture", "source_type": "real_world_reviewed",
                "training_eligible": False, "commercial_evaluation_authorized": True,
                "real_world_review": {
                    "rights_status": "reviewed_approved", "privacy_status": "reviewed_approved",
                    "label_status": "independently_reviewed", "rights_reviewer": "fixture",
                    "label_reviewer": "fixture", "reviewed_at": "2026-01-01", "license": "CC0-1.0",
                    "source_page": "fixture", "author": "fixture", "rights_evidence": "fixture only",
                    "image_sha256": digest(holdout_image), "mask_sha256": digest(holdout_mask),
                    "label_method": "manual_independent",
                },
            }]}))
        model_path, model_report = root/"out/tiefbau.tflite", root/"out/report.json"
        independent = reevaluate(model_path, holdout_manifest, 1, training_manifest=manifest,
                                 training_report=model_report)
        assert independent["evaluation_dataset_scope"] == "independent_reviewed_real_photos"
        assert independent["split_counts"] == {"test": 1}
        assert independent["training_manifest_sha256"] == digest(manifest)
        coverage = independent["label_coverage"]
        assert coverage["images_without_labels_at_input"] == 0
        assert coverage["classes"]
        thin_mask = holdout / "thin_fixture.png"
        thin_labels = tf.concat([tf.fill((640, 1, 1), 15), tf.fill((640, 639, 1), 255)], axis=1)
        tf.io.write_file(str(thin_mask), tf.io.encode_png(tf.cast(thin_labels, tf.uint8)))
        thin_coverage = label_coverage([(None, str(thin_mask))])
        assert thin_coverage["images_without_labels_at_input"] == 1
        assert thin_coverage["classes"][0]["id"] == 15
        assert thin_coverage["classes"][0]["images_lost_at_input"] == 1
        assert thin_coverage["classes"][0]["input_pixels"] == 0
        # Three columns shrink to one, with just half of that column labelled.
        partial = tf.concat([tf.fill((320, 3, 1), 15), tf.fill((320, 637, 1), 255)], axis=1)
        partial = tf.concat([partial, thin_labels[:320]], axis=0)
        partial_mask = holdout / "partial_fixture.png"
        tf.io.write_file(str(partial_mask), tf.io.encode_png(tf.cast(partial, tf.uint8)))
        pair = label_coverage([(None, str(thin_mask)), (None, str(partial_mask))])
        assert pair["classes"][0]["input_pixels"] == 160
        assert pair["classes"][0]["expected_input_pixels"] == 480
        assert pair["classes"][0]["images_lost_at_input"] == 1
        assert pair["at_most_half_expected_area"] == [
            {"row_index": 0, "id": 15, "expected_input_pixels": 160, "input_pixels": 0},
            {"row_index": 1, "id": 15, "expected_input_pixels": 320, "input_pixels": 160}]
        training_image = Path(groups["train"][0][0])
        original_training_image = training_image.read_bytes()
        try:
            training_image.write_bytes(original_training_image + b"changed")
            try:
                reevaluate(model_path, holdout_manifest, 1, training_manifest=manifest, training_report=model_report)
            except ValueError as error:
                assert "dataset content" in str(error)
            else:
                raise AssertionError("Changed training content accepted for independent evaluation")
        finally:
            training_image.write_bytes(original_training_image)
        print("INDEPENDENT_REAL_EVALUATION_PATH_FIXTURE_OK")
        from quality_gate import screen
        assert screen(exported)["decision"]=="blocked"
        simulated=copy.deepcopy(exported)
        simulated["split_counts"]["test"]=64
        for case in [simulated,*simulated["stress_metrics"].values()]:
            case["reference_policy_metrics"]=[{
                "confidence_threshold":.95,"movable_test_pixels":10000,
                "stable_test_pixels":10000,"stable_candidate_pixels":5000,
                "semantic_stable_precision":.999,"semantic_stable_recall":.50,
                "movable_false_candidate_rate":.0005}]
        accepted=screen(simulated)
        assert accepted["decision"]=="eligible_for_isolated_field_validation_only"
        assert accepted["production_approved"] is False
        for key,value in (("movable_false_candidate_rate",.002),
                          ("semantic_stable_recall",0.0),
                          ("semantic_stable_precision",None),
                          ("movable_test_pixels",0)):
            bad=copy.deepcopy(simulated)
            bad["stress_metrics"]["combined"]["reference_policy_metrics"][0][key]=value
            assert screen(bad)["decision"]=="blocked"
        print("EXPERIMENTAL_QUALITY_GATE_OK")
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
        # Benchmark uses the actual exported model and local images, not mocks.
        from benchmark import benchmark
        perf=benchmark(root/"out/tiefbau.tflite",[root/"image4.png",root/"image5.png"],1,3)
        assert perf["model_sha256"]==proposer.sha
        assert perf["model_bytes"]==(root/"out/tiefbau.tflite").stat().st_size
        assert perf["io_tensor_bytes"]==320*320*(3+NUM_CLASSES)*4
        assert perf["samples"]==3 and 0<=perf["p50_ms"]<=perf["p95_ms"]<=perf["max_ms"]
        print("HOST_BENCHMARK_OK",json.dumps(perf))
        print("MODEL_PROPOSAL_SMOKE_OK")
        print("SYNTHETIC_PIPELINE_OK; no real-world recognition accuracy measured")
if __name__=="__main__":
    main()
