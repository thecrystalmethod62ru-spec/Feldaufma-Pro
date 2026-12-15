"""Standalone SD 1.5 pilot for Spatial AI Tiefbau. No training or auto-labels.

WSL, separate environment (do not change SpatialAI/.venv):
  cd ~/SpatialAI
  ~/.local/bin/uv venv --python 3.11 .venv-generator
  ~/.local/bin/uv pip install --python .venv-generator/bin/python torch==2.6.0 --index-url https://download.pytorch.org/whl/cu124
  ~/.local/bin/uv pip install --python .venv-generator/bin/python diffusers==0.32.2 transformers==4.49.0 accelerate==1.4.0 huggingface-hub==0.29.3 safetensors==0.5.3 Pillow
  .venv-generator/bin/python pilot.py --accept-model-license

Stop the GPU trainer before running this pilot. Review the license first:
https://huggingface.co/stable-diffusion-v1-5/stable-diffusion-v1-5
Outputs are synthetic, quarantined, unannotated, never counted as real photos.
"""
import argparse
import hashlib
import json
import shutil
import time
from pathlib import Path

MODEL = "stable-diffusion-v1-5/stable-diffusion-v1-5"
SCENES = [
    ("cable", "three black low voltage electrical distribution cables lying on flat fine sand bedding in an open street trench"),
    ("cable", "three single core medium voltage distribution cables laid parallel in a sandy trench"),
    ("cable", "black electrical cables entering orange protective ducts in a road excavation"),
    ("pipe", "one continuous black polyethylene water main with blue stripes lying on sand in a narrow trench"),
    ("pipe", "blue ductile iron water supply pipe installed along an open road trench"),
    ("pipe", "parallel black polyethylene water pipes laid on smooth sand bedding"),
    ("fitting", "close view of a black cylindrical electrofusion coupling connecting two aligned polyethylene water pipes in an excavation"),
    ("fitting", "close view of a single T-shaped water pipe branch fitting attached to a straight water main in an excavation"),
    ("fitting", "blue water gate valve with bolted flanges installed between two aligned pipes in an open trench"),
    ("empty", "empty narrow utility trench, flat fine sand bedding, no pipes and no cables"),
    ("empty", "empty road excavation with compacted gravel bottom and exposed asphalt cut edges, no pipes and no cables"),
    ("empty", "empty sandy soil trench beside a sidewalk, no pipes or cables"),
]
STYLE = ("documentary smartphone photograph of a German civil engineering construction site, "
         "natural daylight, realistic unretouched colors, physically plausible geometry, "
         "ground-level oblique camera view, detailed soil, no people, no text, no watermark")
NEGATIVE = ("illustration, cartoon, CGI, 3d render, distorted geometry, floating objects, "
            "impossible pipe connections, repeated objects, text, logo, watermark, blur")

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--accept-model-license", action="store_true")
    parser.add_argument("--count", type=int, default=12, choices=range(1, 13))
    parser.add_argument("--out", type=Path, default=Path("synthetic_quarantine"))
    args = parser.parse_args()
    if not args.accept_model_license:
        parser.error("Review the model license before passing --accept-model-license.")
    args.out.mkdir(parents=True, exist_ok=True)
    if shutil.disk_usage(args.out).free < 12 * 1024**3:
        raise SystemExit("Require at least 12 GiB free before starting model download.")
    import torch
    from diffusers import StableDiffusionPipeline, DPMSolverMultistepScheduler
    from huggingface_hub import model_info
    if not torch.cuda.is_available():
        raise SystemExit("CUDA unavailable. No CPU fallback.")
    props = torch.cuda.get_device_properties(0)
    free, total = torch.cuda.mem_get_info()
    if free < 4 * 1024**3:
        raise SystemExit("Less than 4 GiB free GPU memory. Stop GPU training first.")
    # Test the installed CUDA build on the actual device before downloading weights.
    test = torch.ones((32, 32), device="cuda", dtype=torch.float16)
    assert float((test @ test)[0, 0].item()) == 32.0
    del test
    torch.cuda.empty_cache()
    revision = model_info(MODEL).sha
    if not revision:
        raise SystemExit("Cannot resolve immutable model revision.")
    pipe = StableDiffusionPipeline.from_pretrained(
        MODEL, revision=revision, variant="fp16", torch_dtype=torch.float16,
        use_safetensors=True,
    )
    pipe.scheduler = DPMSolverMultistepScheduler.from_config(pipe.scheduler.config)
    pipe.enable_model_cpu_offload()
    pipe.enable_vae_slicing()
    run = args.out / ("pilot_" + time.strftime("%Y%m%d_%H%M%S"))
    run.mkdir(exist_ok=False)
    report = {
        "model": MODEL, "revision": revision, "license": "CreativeML OpenRAIL-M",
        "gpu": props.name, "gpu_bytes": total, "torch": torch.__version__,
        "source": "synthetic_diffusion", "training_eligible": False,
        "review_required": True, "width": 768, "height": 512, "images": [],
    }
    def save_report():
        tmp = run / "manifest.tmp"
        tmp.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
        tmp.replace(run / "manifest.json")
    save_report()
    for i, (category, scene) in enumerate(SCENES[:args.count]):
        prompt = scene + ", " + STYLE
        seed = 26121500 + i
        torch.cuda.reset_peak_memory_stats()
        start = time.monotonic()
        result = pipe(
            prompt=prompt, negative_prompt=NEGATIVE, width=768, height=512,
            num_inference_steps=25, guidance_scale=7.0,
            generator=torch.Generator(device="cpu").manual_seed(seed),
        )
        torch.cuda.synchronize()
        elapsed = round(time.monotonic() - start, 2)
        flagged = getattr(result, "nsfw_content_detected", None)
        entry = {
            "seed": seed, "prompt": prompt, "negative_prompt": NEGATIVE,
            "requested_category": category, "seconds": elapsed,
            "peak_allocated_bytes": torch.cuda.max_memory_allocated(),
            "steps": 25, "guidance_scale": 7.0, "label_status": "unverified",
            "training_eligible": False,
        }
        if flagged is None or any(flagged):
            entry["status"] = "filtered_or_safety_status_unknown"
        else:
            image = result.images[0].convert("RGB")
            if max(channel[1] for channel in image.getextrema()) == 0:
                entry["status"] = "blank_rejected"
            else:
                file = run / f"{i+1:02d}_{category}.png"
                image.save(file)
                entry.update(file=file.name, sha256=hashlib.sha256(file.read_bytes()).hexdigest(),
                             status="quarantine_pending_review")
        report["images"].append(entry)
        save_report()
        print(i+1, category, entry["status"], elapsed, "s", flush=True)
    print("Review only:", run, flush=True)

if __name__ == "__main__":
    main()
