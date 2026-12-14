# Spatial AI Tiefbau round 58

Recovery started from main at `fc2379bb`. The recovery inventory records the files retrieved and their SHA-256 digests. The saved round 8 Keras model matches the round 8 report. It is an experimental Spatial AI checkpoint trained on the project's synthetic scenes. The separate GitHub Actions model from run 48811675648 is also available as artifact 16536498087. Its TFLite digest matches the existing 25-photo diagnostic baseline. Neither model supplies the round 9 Keras bytes needed by the recovered round 54–57 scripts and classical classifiers.

The round 57 report records training fitting-vs-background heads. The recovered RGB and aligned mask contain the house connection scene. Its mask has IDs 2, 10, 14 and 16 and ignored pixels. Class 17 (Hausanschluss) has no pixels in this mask, and the reported binary fitting experiment gives no class 17 result.

The new workflow renders original procedural scenes with aligned semantic and fitting masks. Its 100-image configuration allocates 80 training, 10 validation and 10 test frames, with two visits to each site and disjoint sites across splits. The 500 and 1,000 configurations use the same generator and the same split assignment per site. Use earlier test sites for regression diagnostics when reviewing a later checkpoint and reserve newly sourced field data for an independent release evaluation.

The probe reuses a frozen round 8 decoder and fits two small binary heads on verified synthetic utility pixels. Hausanschluss gets its own target ID when the training masks contain it. The original model and its other class outputs remain separate from the candidates. Train, validation and test images are separately recorded, and metrics include recall and false-positive rates, pooled pixels and per-image results. Binary metrics apply to selected labeled utility pixels in the reference mask. These outcomes do not estimate whole-scene recognition or field accuracy.

The optional indoor diagnostic uses artifacts 16734999907 and [16736193125](https://github.com/thecrystalmethod62ru-spec/Feldaufma-Pro/actions/runs/49256658004). The latter records the Basement Scenes source revision `a02da96884b861691f3f851df57e4d1870fe7324` and the publisher's CC0 declaration. The archived photos belong to one source, 11 have partial draft masks, and seven contain a fitting label. Source archive hashes and image/mask identity checks make the diagnostic reproducible. These images are excluded from training and blind evaluation. The archive of six earlier real originals includes three evaluation-only images and three pending independent review. This run uses zero real training images.

Run the paired probe with the source archives as optional arguments.

```sh
python training/tiefbau/fitting_transfer_probe.py DATASET/manifest.json \
  training/tiefbau/experiments/round58/experimental_synthetic_head_round8.keras OUTPUT \
  --real-diagnostics github-actions-artifact-16734999907.zip github-actions-artifact-16736193125.zip
```

Training and reports are CPU-only. The Python dependencies are restricted to the experiment. No external weights, runtime services or model changes enter the Android app.
