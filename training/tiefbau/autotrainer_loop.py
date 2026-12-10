"""Bounded experimental AutoTrainer loop; selection on validation, final test once."""
import argparse
import json
from pathlib import Path
import shutil
import subprocess
import sys
import time
from autotrainer import plan
from validation_selection import choose,summarize
from dataset import validate,digest
from quality_gate import screen

HERE=Path(__file__).resolve().parent

class BudgetExpired(RuntimeError):pass

def run_command(args,deadline):
    remaining=deadline-time.monotonic()
    if remaining<=0:raise BudgetExpired("Time budget exhausted")
    print("AUTOTRAINER_STEP",args[0],args[1],flush=True)
    try:subprocess.run([str(x) for x in args],check=True,timeout=remaining)
    except subprocess.TimeoutExpired as exc:raise BudgetExpired("Step exceeded time budget") from exc

def load(path):return json.loads(Path(path).read_text())
def save(path,data):
    p=Path(path);tmp=p.with_suffix(p.suffix+".tmp")
    tmp.write_text(json.dumps(data,indent=2));tmp.replace(p)
def fingerprint(manifest,split):
    groups=validate(manifest)
    return sorted((digest(Path(i)),digest(Path(m))) for i,m in groups[split])

def loop(base,output,minutes=240,rounds=3,epochs=12,budget=24,runner=run_command,clock=time.monotonic):
    if not 10<=minutes<=300 or not 1<=rounds<=6 or not 1<=epochs<=40 or not 1<=budget<=64:
        raise ValueError("Invalid run limits")
    start=clock();deadline=start+minutes*60
    # Reserve time for final independent evaluation and artifact publication.
    reserve=max(120,min(900,minutes*60*.15))
    selection_deadline=deadline-reserve
    base=Path(base).resolve();root=Path(output).resolve()
    if root.is_relative_to(base.parent):raise ValueError("Output must be outside dataset")
    validate(base)
    heldout={s:fingerprint(base,s) for s in ("val","test")}
    root.mkdir(parents=True,exist_ok=False)
    report=dict(status="experimental_autotrainer_running",requested_rounds=rounds,
        budget_minutes=minutes,history=[],production_approved=False,final_test_completed=False)
    def checkpoint():save(root/"autotrainer-report.json",report)
    checkpoint()
    def train(manifest,directory):
        runner([sys.executable,HERE/"train.py",manifest,directory,"--epochs",epochs,
                "--batch",4,"--validation-only"],selection_deadline)
        runner([sys.executable,HERE/"reevaluate.py",directory/"tiefbau.tflite",manifest,
                directory/"validation.json","--split","val"],selection_deadline)
        result=load(directory/"validation.json")
        summarize(result)
        if result["model_sha256"]!=digest(directory/"tiefbau.tflite"):
            raise ValueError("Model fingerprint mismatch")
        return result
    def verify_heldout(manifest):
        if any(fingerprint(manifest,s)!=heldout[s] for s in heldout):
            raise ValueError("Held-out content changed")
    selected=None;selected_manifest=None;selected_report=None
    current=base
    try:
        verify_heldout(base)
        selected=root/"model_0"
        selected_report=train(base,selected)
        selected_manifest=base
        report["history"].append(dict(round=0,selected=True,validation=summarize(selected_report)))
        checkpoint()
        for index in range(1,rounds+1):
            if selection_deadline-clock()<120:raise BudgetExpired("Insufficient time for next round")
            plan_file=root/f"plan_{index}.json";save(plan_file,plan(selected_report,budget))
            dataset_dir=root/f"dataset_{index}"
            runner(["blender","-b","--factory-startup","-t","2","--python-exit-code","1",
                    "--python",HERE/"adaptive_3d.py","--",current,dataset_dir,plan_file,"--round",index],
                    selection_deadline)
            candidate_manifest=dataset_dir/current.name
            verify_heldout(candidate_manifest)
            adaptation=load(dataset_dir/"adaptive-report.json")
            if not adaptation["rendered"]:
                report["history"].append(dict(round=index,selected=False,reason="no usable additions",adaptation=adaptation))
                checkpoint();continue
            candidate_dir=root/f"model_{index}"
            candidate_report=train(candidate_manifest,candidate_dir)
            comparison=choose(selected_report,candidate_report)
            accepted=comparison["selected"]=="candidate"
            report["history"].append(dict(round=index,selected=accepted,adaptation=adaptation,comparison=comparison))
            if accepted:
                selected=candidate_dir;selected_report=candidate_report;selected_manifest=candidate_manifest
            # Keep all validated additions for subsequent rounds even when a model is rejected.
            current=candidate_manifest
            checkpoint()
        report["stop_reason"]="round_limit"
    except BudgetExpired as exc:
        report["stop_reason"]=str(exc)
    except subprocess.CalledProcessError as exc:
        report["stop_reason"]="step_failed"
        report["failed_step_returncode"]=exc.returncode
        checkpoint()
        if selected_report is None:raise
    if selected_report is None:
        report["status"]="no_completed_model";checkpoint()
        raise RuntimeError("Baseline model did not complete")
    verify_heldout(selected_manifest)
    best=root/"best";best.mkdir()
    for name in ("tiefbau.tflite","report.json","validation.json"):
        shutil.copyfile(selected/name,best/name)
    report["selected_model_sha256"]=digest(best/"tiefbau.tflite")
    report["selected_directory"]=selected.name
    report["status"]="experimental_selected_not_tested"
    checkpoint()
    try:
        runner([sys.executable,HERE/"reevaluate.py",best/"tiefbau.tflite",selected_manifest,
                best/"final-test.json","--split","test"],deadline)
        final=load(best/"final-test.json")
        if final.get("evaluation_split")!="test" or final.get("model_sha256")!=report["selected_model_sha256"]:
            raise ValueError("Final test identity mismatch")
        save(best/"quality-gate.json",screen(final))
        report["final_test_completed"]=True
        report["status"]="experimental_completed_not_release_approved"
    except BudgetExpired as exc:
        report["final_test_error"]=str(exc)
    except subprocess.CalledProcessError as exc:
        report["final_test_error"]="evaluation failed: "+str(exc.returncode)
    report["elapsed_seconds"]=round(clock()-start,2)
    checkpoint()
    return report

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest",type=Path);p.add_argument("output",type=Path)
    p.add_argument("--minutes",type=int,default=240);p.add_argument("--rounds",type=int,default=3)
    p.add_argument("--epochs",type=int,default=12);p.add_argument("--budget",type=int,default=24)
    a=p.parse_args()
    print(json.dumps(loop(a.manifest,a.output,a.minutes,a.rounds,a.epochs,a.budget)))
