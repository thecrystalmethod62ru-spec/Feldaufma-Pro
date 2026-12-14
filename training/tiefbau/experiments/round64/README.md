# Round 64 — reviewed photorealistic training data

Three original AI-generated scenes from rounds 61 and 63 were visually reviewed using partial semantic overlays. Original bytes and mask histograms were independently checked against the previously committed hashes. These are training-only candidates, not an independent benchmark.

| Scene | Pipe class | Pipe pixels | Fitting pixels |
|---|---:|---:|---:|
| r61_001 | 15 | 250841 | 106731 |
| r63_001 | 15 | 258725 | 158654 |
| r63_002 | 14 | 228322 | 115578 |
| Total | | 737888 | 380963 |

All three images are 1672 × 941 RGB, with aligned grayscale masks. Unmarked pixels are ignored (255). The r61_002 image remains quarantined for questionable geometry.

The chat-generated archive `spatial_ai_round64_reviewed.zip` contains the original three image/mask pairs and `round64_import.py`. Binary assets and importer are not present in this repository yet. Do not mark the training run complete until the archive has been transferred to the execution environment.

Local Python/Pillow tests passed: verified original hashes and histograms, appended three training-only rows to a synthetic fixture baseline while preserving original train/val/test rows and manifest bytes, rejected repeated import, duplicate scene/image and altered mask bytes. The actual round 58 dataset and checkpoint were unavailable to the local execution environment; no model training was performed.

After transferring the archive, extract the importer and run:

```sh
python round64_import.py spatial_ai_round64_reviewed.zip expanded-dataset/manifest-mixed.json
python training/tiefbau/fitting_transfer_probe.py expanded-dataset/manifest-round64.json training/tiefbau/experiments/round58/experimental_synthetic_head_round8.keras round64-output --real-diagnostics MASK_ZIP PHOTO_ZIP
```

Replace the diagnostic ZIP placeholders with the original frozen diagnostic archives. Keep broad negatives. Compare against round 58; do not promote to Android or claim general accuracy from this regression diagnostic. A new source-disjoint real holdout is needed for generalization claims.
