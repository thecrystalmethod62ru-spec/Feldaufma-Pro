"""Host-only experimental TFLite runtime benchmark. No phone performance claims."""
import argparse
import json
from pathlib import Path
import platform
import time
import numpy as np
import tensorflow as tf
from proposals import LocalProposer

def benchmark(model_path, images, warmup=3, repeats=10):
    if not images or warmup < 0 or repeats < 1:
        raise ValueError("Require local images and positive repetitions")
    model_path=Path(model_path)
    start=time.perf_counter()
    proposer=LocalProposer(model_path)
    init_ms=(time.perf_counter()-start)*1000
    frames=[tf.io.decode_image(tf.io.read_file(str(p)),channels=3,
                              expand_animations=False) for p in images]
    # Include resize, conversion, invocation and confidence-filtered labels.
    # Exclude disk I/O. Same two-thread runtime as the local annotation tool.
    for i in range(warmup):
        proposer.suggest(frames[i%len(frames)])
    times=[]
    for i in range(repeats):
        start=time.perf_counter()
        labels=proposer.suggest(frames[i%len(frames)])
        times.append((time.perf_counter()-start)*1000)
        if labels.shape!=(320,320):
            raise RuntimeError("Unexpected label shape")
    inp=proposer.inp
    out=proposer.out
    def tensor_bytes(t):
        return int(np.prod(t["shape"]))*np.dtype(t["dtype"]).itemsize
    return {"scope":"host CPU only; not Android FPS, thermal or memory evidence",
            "host":platform.platform(),"tensorflow":tf.__version__,
            "threads":2,"model_sha256":proposer.sha,
            "model_bytes":model_path.stat().st_size,
            "io_tensor_bytes":tensor_bytes(inp)+tensor_bytes(out),
            "initialization_ms":init_ms,"warmup":warmup,"samples":repeats,
            "mean_ms":float(np.mean(times)),"p50_ms":float(np.percentile(times,50)),
            "p95_ms":float(np.percentile(times,95)),"max_ms":max(times)}

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("model")
    p.add_argument("images",nargs="+")
    p.add_argument("--warmup",type=int,default=3)
    p.add_argument("--repeats",type=int,default=10)
    a=p.parse_args()
    print(json.dumps(benchmark(a.model,a.images,a.warmup,a.repeats),indent=2))
