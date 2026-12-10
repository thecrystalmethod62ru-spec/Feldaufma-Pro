"""Exercise the actual orchestration with deterministic subprocess fixtures.
No GPU, no network, no claims of trained model quality."""
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import tempfile
from PIL import Image
from autotrainer_loop import loop,BudgetExpired
from dataset import CLASSES
from quality_gate import STRESS

def write(path,obj):Path(path).write_text(json.dumps(obj))

def fixture(root):
    root.mkdir()
    rows=[]
    for i,split in enumerate(("train","train","val","test")):
        image=f"{i}.jpg";mask=f"{i}.png"
        Image.new("RGB",(32,32),(i*45,20,30)).save(root/image)
        Image.new("L",(32,32),12).save(root/mask)
        rows.append(dict(image=image,mask=mask,split=split,site_group="fixture_"+str(i),
            source_type="synthetic_fixture",commercial_training_authorized=True,rights_record="test fixture"))
    manifest=root/"manifest.json"
    write(manifest,dict(schema_version=1,samples=rows))
    return manifest

def run_fixture(mode):
    with tempfile.TemporaryDirectory() as d:
        root=Path(d);base=fixture(root/"base");calls=[]
        def runner(args,deadline):
            args=[str(a) for a in args]
            if args[0]=="blender":
                current,dst,plan=args[args.index("--")+1:args.index("--")+4]
                calls.append("adapt")
                if mode=="failure":raise subprocess.CalledProcessError(1,args)
                if mode=="timeout":raise BudgetExpired("fixture timeout")
                shutil.copytree(Path(current).parent,dst)
                write(Path(dst)/"adaptive-report.json",{"rendered":1})
                if mode=="tamper":Image.new("L",(32,32),14).save(Path(dst)/"3.png")
            elif args[1].endswith("train.py"):
                assert "--validation-only" in args
                calls.append("train")
                directory=Path(args[3]);directory.mkdir()
                (directory/"tiefbau.tflite").write_bytes(directory.name.encode())
                write(directory/"report.json",{})
            elif args[1].endswith("reevaluate.py"):
                split=args[args.index("--split")+1];calls.append(split)
                path=Path(args[2]);candidate=path.read_bytes()==b"model_1"
                p=dict(confidence_threshold=.95,movable_test_pixels=10000,stable_test_pixels=10000,
                    stable_candidate_pixels=6000,movable_false_candidate_rate=.0005,
                    semantic_stable_precision=.995,semantic_stable_recall=.55)
                if candidate and mode=="regression":p["movable_false_candidate_rate"]=.002
                report=dict(status="experimental_not_release_approved",evaluation_split=split,
                    runtime="tflite_float32_cpu_2_threads",validation_content_sha256="a"*64,
                    test_content_sha256="c"*64,evaluation_sha256="b"*64,
                    model_sha256=hashlib.sha256(path.read_bytes()).hexdigest(),split_counts={"val":1,"test":1},
                    class_metrics=[dict(id=c["id"],**{"class":c["name"]},test_pixels=100,
                                        iou=.4 if candidate else .3) for c in CLASSES["classes"]],
                    reference_policy_metrics=[p],stress_metrics={k:{"reference_policy_metrics":[p.copy()]} for k in STRESS})
                write(args[4],report)
            else:raise AssertionError(args)
        if mode=="tamper":
            try:loop(base,root/"out",minutes=10,rounds=1,budget=2,runner=runner)
            except ValueError as exc:assert "Held-out content changed" in str(exc)
            else:raise AssertionError("Tampered test accepted")
            assert "test" not in calls
            return
        result=loop(base,root/"out",minutes=10,rounds=1,budget=2,runner=runner)
        assert result["final_test_completed"] and result["production_approved"] is False
        assert calls.count("test")==1 and calls[-1]=="test"
        assert result["selected_directory"]==("model_1" if mode=="improved" else "model_0")
        assert (root/"out"/"best"/"tiefbau.tflite").read_bytes()==result["selected_directory"].encode()
        if mode=="failure":assert result["stop_reason"]=="step_failed"
        if mode=="timeout":assert result["stop_reason"]=="fixture timeout"
        if mode in ("failure","timeout"):assert calls==["train","val","adapt","test"]
        else:assert calls==["train","val","adapt","train","val","test"]

if __name__=="__main__":
    for mode in ("improved","regression","failure","timeout","tamper"):
        run_fixture(mode)
        print("AUTOTRAINER_LOOP_FIXTURE_OK",mode)
