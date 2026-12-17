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

The inventory contains 73 unique images. A visual sweep identified 3D illustrations at zero-based archive positions 44 and 73. The generator excludes their pixel hashes from the real review queue. The rest of the archive shows mostly large foundation pits. The four-image pilot produced false pipe and cable suggestions on structural supports.

The default batch is eight photos. Use `--offset` to resume at a queue position after exclusions and `--tiles` to search overlapping tiles for utilities on larger images. A score orders suggestions for review. Generic pipes and trenches can have several possible classes. A photo without suggestions still needs manual review. Facades, retaining walls, curbs and manhole covers can be proposed as reference candidates only. Their stability requires the existing AR geometry checks.

Open the report in the existing desktop editor with its TensorFlow and Tkinter dependencies.

```bash
python training/tiefbau/annotate.py /work/protected-review \
  --scene-proposals /work/scene-proposals.json --scene-images /work/extracted-scene
```

Trace the visible contours as polygons. Unmarked pixels are ignored. Use **Entwurf speichern** to save completed and in-progress contours in `scene/drafts/`. Reopening the same source image restores the draft. The reviewer can reopen the image with the same proposal report and draft in their protected workspace. Draft files contain pixel coordinates and the annotator's initials.

Use the mouse wheel to zoom around the pointer. Pan with the middle mouse button or Shift + left drag. **Ganzes Bild** restores the full frame. The editor uses original image pixels for the zoomed view, so narrow pipes and cables can be traced at a larger scale while the saved coordinates stay in the original image.

For straight sections with visible parallel edges, select the class and click **Gerader Abschnitt**. Mark the start and end on one edge and put the third point on the opposite edge between them. The editor creates a constant-width polygon for review. Use **Polygonmodus** for bends, changes in width and occlusions.

After confirming the contours and classes, the independent reviewer uses **Freigeben**. The editor requires the current saved draft, a reviewer different from the annotator, a construction site ID, documented commercial training rights and privacy review. It records the draft, image and mask hashes in `scene-reviewed.json`, which is compatible with `mixed_training.py --reviewed`. Keep photos from the same site under one site ID. Reserve independent real evaluation images from other sites and annotate them without model assistance.

For approved high-resolution training photos, `train.py` keeps the full frame and adds up to one distinct 320-pixel crop per present focus class, including pipes, cables and fittings. One additional window may cover missed utilities. The selector checks up to 17 candidate positions against the median window and preserves its coverage for each utility class. It locates these crops on the original mask before resizing and includes their labeled pixels in the training class weights. `--no-focus-crops` disables the additional views.

## Independent real evaluation

Keep the evaluation inventory in a separate directory. Its manifest has `schema_version: 1`, `status: "reviewed_real_world_evaluation_only"` and a nonempty `samples` array. Use the same reviewed-photo records as in the training inventory, with these fields for evaluation:

- `split: "test"`, `source_type: "real_world_reviewed"` and an anonymous `site_group` starting with `real_site_`.
- `training_eligible: false`, `commercial_evaluation_authorized: true`, and `real_world_review.label_method: "manual_independent"`.
- Normalized JPEG or PNG photographs and same-size grayscale PNG masks with recorded image and mask SHA-256 values. Record rights, privacy and label reviews as for training photos.

```bash
python training/tiefbau/mixed_training.py --base /work/blender/manifest.json \
  --reviewed /work/review/scene-reviewed.json --holdout /work/holdout/manifest.json \
  --output /work/mixed
python training/tiefbau/train.py /work/mixed/manifest.json /work/model --validation-only
python training/tiefbau/reevaluate.py /work/model/tiefbau.tflite \
  /work/holdout/manifest.json /work/real-evaluation.json \
  --training-manifest /work/mixed/manifest.json --training-report /work/model/report.json
```

For a whole-frame false-alarm check, optionally record `real_world_review.whole_frame_absent_class_ids` (distinct integer IDs 12–17) **before inference**, using the same manual label review. List only classes the reviewer can confidently rule out across the entire delivered frame. Omit uncertain classes, including objects hidden from view; do not infer absence from a sparse mask. The mask still needs verified canonical foreground (e.g. asphalt or paving for a road-only photo); unknown-only masks, all-ignore masks and draft aggregate IDs are rejected. Crop-only pictures do not certify absence outside the crop. Reports count frames with at least one winning pixel at 0.85 and 0.95 and give frame/site denominators separately by class. This is a whole-frame alarm check, not an object count or a field accuracy claim.

The merge keeps the evaluation files outside the training directory. The evaluator binds the exported model to the manifest and image/mask contents recorded during training. Both commands check for overlapping site IDs and exact decoded images, including photos stored with different lossless encoding. Assign related views and near-duplicates to the same site before splitting. Real evaluation reports cover the reviewed mask pixels at model input resolution and carry no production approval. Check `label_coverage` for photos where a class disappears completely at 320 × 320. The class metrics have fewer contributing photos in those cases. An image counted in `images_without_labels_at_input` contributes zero labeled pixels.

## Model provenance

The [exact Grounding DINO Tiny snapshot](https://huggingface.co/IDEA-Research/grounding-dino-tiny/tree/a2bb814dd30d776dcf7e30523b00659f4f141c71) declares Apache-2.0. The optional SafeTensors file is checked against SHA-256 `1a2412ef99bd74bcd3c2a246fa1e48581f8889a1300c9051974741314fc042f3`. Preserve the model card, [Apache-2.0 license](https://github.com/IDEA-Research/GroundingDINO/blob/main/LICENSE) and attribution if redistributing the checkpoint. The CPU tooling uses Transformers under Apache-2.0, PyTorch and TorchVision under BSD-3-Clause, and Pillow under HPND. The checkpoint and these review dependencies are outside the Android build. [SAM 2](https://github.com/facebookresearch/sam2) publishes its checkpoints under Apache-2.0 and could assist with contours after separately validating an exact checkpoint on thin utilities.

## Check local draft archives before review

Run from the repository root with Pillow and NumPy installed. Pass all candidate ZIPs together to detect repeated source or decoded pixel hashes across roles.

```bash
python training/tiefbau/audit_drafts.py --proposals scene-annotation-proposals.json \
  --originals /work/originals /work/drafts/*.zip
```

Omit `--proposals` for batches without scene drafts. Omit `--originals` for an archive-only check. In that case image hashes are compared as declared and the report marks originals unverified. The command reconstructs masks in memory, checks embedded utility and evaluation PNGs, and validates scene drafts against their proposal rows. It cannot confirm object identity, detect related views of a site, or grant training or evaluation approval. Keep the report local. Run `python -m unittest test_audit_drafts` from `training/tiefbau` to test the checks.

## Additional sources under review

| Candidate | Published license | Intended review |
| --- | --- | --- |
| [Urban Community Issues Object Detection Dataset v1](https://zenodo.org/records/18871460) | CC BY 4.0 | The publisher lists 152 open-manhole images with YOLO boxes. Check original image provenance and duplicates. Open manholes need a separate label from installed covers. |
| [Trench for drainage infrastructure](https://commons.wikimedia.org/wiki/File:Trench_for_drainage_infrastructure.jpg) | CC0 1.0 | Author-published photo for checking trench geometry and manual annotation. |
| [Pipe in a Trench, B](https://digitalcommons.usf.edu/gandy_environmental/514/) | CC BY 3.0 | University archive photo for visual review. Confirm the visible object before assigning a utility class. |
