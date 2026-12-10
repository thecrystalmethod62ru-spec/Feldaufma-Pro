#!/usr/bin/env python3
"""Measure a real local LLM on the phone while Feldaufmaß AR stays active.

Developer PC only. The model never receives project data and cannot execute
commands. No network inference, no APK runtime dependency, no automatic upload.
"""
import argparse
import json
import pathlib
import re
import shlex
import statistics
import subprocess
import threading
import time
from llm_intent_benchmark import CASES, prompt as intent_prompt, score as intent_score

TAG = "FeldaufmassAiProbe"
PACKAGE = "de.feldaufmass.pro"
FPS = re.compile(r"fps=(\d+(?:\.\d+)?) quality=([0-3]) blocked=([01])")


def adb_base(serial):
    return ["adb"] + (["-s", serial] if serial else [])


def run(args, timeout=20):
    return subprocess.run(args, stdin=subprocess.DEVNULL, capture_output=True,
                          encoding="utf-8", errors="replace", timeout=timeout, check=False)


def shell(base, command, timeout=20):
    return run(base + ["shell", command], timeout)


def memory(base):
    result = shell(base, "cat /proc/meminfo")
    m = re.search(r"(?m)^MemAvailable:\s+(\d+)\s+kB",result.stdout)
    return int(m.group(1)) if result.returncode == 0 and m else None


def ar_foreground(base):
    result = shell(base, "dumpsys activity activities")
    return result.returncode == 0 and any(
        ("topResumedActivity" in row or "mResumedActivity" in row)
        and PACKAGE in row and "ArMeasureActivity" in row
        for row in result.stdout.splitlines())


class Monitor:
    def __init__(self, base):
        self.rows = []
        self.mem = []
        self.stop = threading.Event()
        self.process = subprocess.Popen(base + ["logcat","-T","1","-v","brief","-s",TAG+":I","*:S"],
            stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True, encoding="utf-8", errors="replace")
        self.base = base
        self.reader = threading.Thread(target=self.read,daemon=True)
        self.sampler = threading.Thread(target=self.sample,daemon=True)
        self.reader.start()
        self.sampler.start()
    def read(self):
        for line in self.process.stdout:
            m = FPS.search(line)
            if m:
                self.rows.append((time.monotonic(),float(m.group(1)),int(m.group(2)),bool(int(m.group(3)))))
    def sample(self):
        while not self.stop.is_set():
            try:
                value = memory(self.base)
                if value is not None:
                    self.mem.append((time.monotonic(),value))
            except (OSError,subprocess.TimeoutExpired):
                pass
            self.stop.wait(3)
    def close(self):
        self.stop.set()
        self.process.terminate()
        try:
            self.process.wait(timeout=3)
        except subprocess.TimeoutExpired:
            self.process.kill()
            self.process.wait()
        self.reader.join(timeout=3)
        self.sampler.join(timeout=4)
    def summary(self, start, end):
        rows = [r for r in self.rows if start <= r[0] < end]
        values = [r[1] for r in rows]
        mem = [v for t,v in self.mem if start <= t < end]
        return dict(samples=len(rows),median_fps=statistics.median(values) if values else None,
                    min_fps=min(values) if values else None,
                    quality_levels=sorted({r[2] for r in rows}),
                    blocked_samples=sum(r[3] for r in rows),
                    min_system_available_kib=min(mem) if mem else None)


def valid_remote(path):
    if not re.fullmatch(r"/data/local/tmp/feldaufmass-llm/[A-Za-z0-9._/-]+",path):
        raise ValueError("Use a file below /data/local/tmp/feldaufmass-llm/")
    if ".." in pathlib.PurePosixPath(path).parts:
        raise ValueError("Invalid remote path")
    return path


def probe(args):
    base = adb_base(args.serial)
    exe = valid_remote(args.executable)
    model = valid_remote(args.model)
    if shell(base,"test -x "+shlex.quote(exe)+" && test -r "+shlex.quote(model)).returncode:
        raise RuntimeError("Runtime or model not installed on device")
    if not ar_foreground(base):
        raise RuntimeError("Open ArMeasureActivity first and keep it in the foreground")
    fingerprint = shell(base,'sha256sum '+shlex.quote(model),timeout=120)
    fields=fingerprint.stdout.split()
    if fingerprint.returncode or not fields or not re.fullmatch(r'[0-9a-f]{64}',fields[0]):
        raise RuntimeError('Cannot fingerprint installed model')
    model_sha256=fields[0]
    cases=CASES[:4] if args.suite=='smoke' else CASES
    monitor = Monitor(base)
    trials = []
    try:
        # The first second may contain one old logcat entry. Do not count it.
        time.sleep(2)
        baseline_start = time.monotonic()
        time.sleep(15)
        baseline_end = time.monotonic()
        baseline = monitor.summary(baseline_start,baseline_end)
        if baseline["samples"] < 4 or baseline["blocked_samples"] or not ar_foreground(base):
            raise RuntimeError("No stable AR baseline; do not launch the model")
        for case in cases:
            case_id=case[0]
            prompt=intent_prompt(case)
            if not ar_foreground(base):
                raise RuntimeError("AR left foreground")
            available = memory(base)
            if available is None or available < 1024*1024:
                raise RuntimeError("Less than 1 GiB available system memory or unreadable memory status")
            argv = [exe,"-m",model,"-t",str(args.threads),"-tb",str(args.threads),
                    "-ngl","0","-c","1024","-n","96","--temp","0",
                    "--single-turn","--no-display-prompt","-p",prompt]
            cmd = "export LD_LIBRARY_PATH="+shlex.quote(str(pathlib.PurePosixPath(exe).parent))+"; "
            cmd += "timeout 150 "+ " ".join(shlex.quote(x) for x in argv)
            start = time.monotonic()
            result = shell(base,cmd,timeout=165)
            end = time.monotonic()
            observed = monitor.summary(start,end)
            still_ar = ar_foreground(base)
            trials.append(dict(case_id=case_id,semantic_result=intent_score(result.stdout,case[2]) if result.returncode==0 else "runtime_error",elapsed_s=round(end-start,2),returncode=result.returncode,
                ar_foreground_after=still_ar,ar=observed,
                model_output=result.stdout[-12000:],runtime_log=result.stderr[-12000:]))
            if (result.returncode or not still_ar or observed["samples"]<2
                or observed["blocked_samples"] or observed["median_fps"]<20
                or (observed["min_system_available_kib"] is not None
                    and observed["min_system_available_kib"]<512*1024)):
                break
            time.sleep(5)
        recovery_start = time.monotonic()
        time.sleep(10)
        recovery = monitor.summary(recovery_start,time.monotonic())
    finally:
        monitor.close()
    return dict(schema=2,kind="local_llm_ar_concurrency_probe",threads=args.threads,model_sha256=model_sha256,suite=args.suite,
        cases_planned=len(cases),semantic_correct=sum(t["semantic_result"]=="correct" for t in trials),
        baseline=baseline,trials=trials,recovery=recovery,
        all_trials_completed=len(trials)==len(cases) and all(t["returncode"]==0 and t["ar_foreground_after"] for t in trials),
        deployment_authorized=False,
        note="External CPU CLI experiment, not integrated app inference. Review actual responses and FPS; heap, thermal and model RSS require further measurements. Semantic score is exact-match on fixed synthetic intents, not general intelligence or field accuracy.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial")
    parser.add_argument("--executable",default="/data/local/tmp/feldaufmass-llm/llama-cli")
    parser.add_argument("--model",default="/data/local/tmp/feldaufmass-llm/model.gguf")
    parser.add_argument("--threads",type=int,choices=[1,2,4],default=2)
    parser.add_argument("--suite",choices=["smoke","extended"],default="smoke")
    parser.add_argument("--output",type=pathlib.Path,required=True)
    args = parser.parse_args()
    if args.output.exists():
        parser.error("Output already exists")
    try:
        report = probe(args)
        with args.output.open("x",encoding="utf-8") as f:
            json.dump(report,f,indent=2,ensure_ascii=False,allow_nan=False)
            f.write("\n")
        print("Saved local experimental report:",args.output)
        return 0 if report["all_trials_completed"] else 1
    except (ValueError,RuntimeError,OSError,subprocess.TimeoutExpired) as e:
        parser.exit(2,"Probe stopped: "+str(e)+"\n")


if __name__=="__main__":
    raise SystemExit(main())
