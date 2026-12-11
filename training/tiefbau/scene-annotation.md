# Review real construction photos

Use the diagnostic queue from [GitHub Actions](https://github.com/thecrystalmethod62ru-spec/Feldaufma-Pro/actions/runs/48897805544) and extract `scene.rar` from [Weiwei Ye, A Comprehensive Image Dataset for Computer Vision-Based Safety Monitoring in Foundation Pit Construction, v1, CC BY 4.0](https://data.mendeley.com/datasets/xjm2czccx9/1). The publisher lists SHA-256 `048f123dc9e42176038af95c3e52441ee51d4bd42a7b022edd1a9b57118f3c22` for the archive. Keep image bytes intact. The proposal generator checks both the original file and the EXIF-oriented RGB pixels against the queue.

Use Python 3.11 or 3.12. Download the optional review model once, then run inference without network access.

```bash
python -m pip install Pillow==12.1.1 transformers==4.57.6
python -m pip install --index-url https://download.pytorch.org/whl/cpu torch==2.8.0+cpu torchvision==0.23.0+cpu
hf download IDEA-Research/grounding-dino-tiny \
  --revision a2bb814dd30d776dcf7e30523b00659f4f141c71 --local-dir /work/dino \
  --include '*.json' vocab.txt model.safetensors README.md
HF_HUB_OFFLINE=1 python training/tiefbau/scene_annotation.py \
  --queue /work/scene-annotation-queue.json --images /work/extracted-scene \
  --model /work/dino --output /work/scene-proposals.json --limit 73
```

The default batch is eight photos. Use `--offset` to resume at a queue position and `--tiles` to search overlapping tiles for utilities on larger images. A score orders suggestions for review. Generic pipes and trenches can have several possible classes. A photo without suggestions still needs manual review. Facades, retaining walls, curbs and manhole covers can be proposed as reference candidates only. Their stability requires the existing AR geometry checks.

Open the report in the existing desktop editor with its TensorFlow and Tkinter dependencies.

```bash
python training/tiefbau/annotate.py /work/protected-review \
  --scene-proposals /work/scene-proposals.json --scene-images /work/extracted-scene
```

Trace the visible contours as polygons. Unmarked pixels are ignored. Record the construction site, documented commercial training rights, privacy review and the second person's independent review of contours and classes. The editor records image and mask hashes in `scene-reviewed.json`, which is compatible with `mixed_training.py --reviewed`. Keep photos from the same site under one site ID. Reserve independent real evaluation images from other sites and annotate them without model assistance.

## Model provenance

The [exact Grounding DINO Tiny snapshot](https://huggingface.co/IDEA-Research/grounding-dino-tiny/tree/a2bb814dd30d776dcf7e30523b00659f4f141c71) declares Apache-2.0. The optional SafeTensors file is checked against SHA-256 `1a2412ef99bd74bcd3c2a246fa1e48581f8889a1300c9051974741314fc042f3`. Preserve the model card, [Apache-2.0 license](https://github.com/IDEA-Research/GroundingDINO/blob/main/LICENSE) and attribution if redistributing the checkpoint. The CPU tooling uses Transformers under Apache-2.0, PyTorch and TorchVision under BSD-3-Clause, and Pillow under HPND. The checkpoint and these review dependencies are outside the Android build. [SAM 2](https://github.com/facebookresearch/sam2) publishes its checkpoints under Apache-2.0 and could assist with contours after separately validating an exact checkpoint on thin utilities.
