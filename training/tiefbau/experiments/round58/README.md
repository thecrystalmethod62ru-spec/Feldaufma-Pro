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

## Pilot results

The pilot uses 13 training images, four validation images and four test images. Eight training frames came from four new procedural sites. Five recovered generated images contributed previous cable, root, trench, sleeve and utility examples. A hash-bound mask correction assigned class 17 to 18,050 visible pixels on the round 57 house service branch and retained the original class 16 fitting labels. Two auxiliary heads were fitted from the saved round 8 neural decoder.

| Evaluation | Checkpoint balanced accuracy | Candidate balanced accuracy | Candidate false-positive rate |
| --- | ---: | ---: | ---: |
| Synthetic test, fittings | 50.0% | 25.5% | 75.8% |
| Synthetic test, house connection | 50.0% | 57.6% | 16.5% |
| Previously inspected real indoor photos, fittings | 47.5% | 68.7% | 41.0% |

The real score is pooled over labeled pipe and fitting pixels from full images. The 62.5% archived in round 55 was computed on selected crop regions, so its score has a different denominator. Synthetic house connection positives appear in one test image. Averaging the two class recalls on that image gives 49.6% for the candidate. House connection recall on new real sites remains unmeasured.

On the indoor archive, the fitting candidate labeled all marked straight-pipe pixels as fittings in image 30, and also scored poorly on the adjacent straight pipes in images 59 and 178. The candidate reaches 78.3% fitting recall overall, with 41.0% false positives on labeled pipe pixels. Similar pipes with couplings, plain sections at the same scale, bends without adjoining assemblies, and crowded pipe runs need explicit negative coverage. Use more than one independently labeled site when testing housing branches, and preserve the original utility categories during subsequent tuning.

The pilot is experimental and did not pass the synthetic fitting comparison. It did not trigger an Android model change. The two heads and full report are archived as a reproducible diagnostic.

Render the procedural pilot with Blender 4.3.2 and use the exact five recovered pairs expected by `prepare_pilot_data.py`.

```sh
blender -b --factory-startup -t 4 --python-exit-code 1 \
  --python training/tiefbau/synthetic_3d.py -- procedural-pilot --train 8 --val 4 --test 4
python training/tiefbau/experiments/round58/prepare_pilot_data.py \
  procedural-pilot procedural-pilot RECOVERED_RGB_AND_MASKS pilot-dataset
```

The two recovered historical review archives contain 32 and 19 readable JPEGs with distinct original identities. Both archives and the indoor fitting cohort are diagnostic material. The exclusion inventory tracks 66 originals, including three earlier evaluation-only originals. The source and polygon audit records three existing candidates and one new valve close-up with CC BY 2.0 declarations. Independent mask and privacy review is pending for these four candidates.

## 100-image expansion

[GitHub Actions run 49300234696](https://github.com/thecrystalmethod62ru-spec/Feldaufma-Pro/actions/runs/49300234696) rendered and validated all 100 procedural images. The procedural and mixed comparators use the same 10 validation and 10 test images and the same frozen checkpoint. The mixed training set adds the five recovered training pairs and one new targeted training-only image. The marked sleeve contributes 33,275 native pixels, and the adjacent ordinary pipe contributes 243,200 pixels. These are native mask counts before sampling at model resolution.

| Evaluation | Checkpoint | Procedural candidate | Mixed candidate |
| --- | ---: | ---: | ---: |
| Synthetic test, fitting balanced accuracy | 49.2% | 42.4% | 38.8% |
| Synthetic test, house connection balanced accuracy | 50.0% | 33.2% | 44.9% |
| Previously inspected real photos, fitting balanced accuracy | 47.5% | 58.0% | 70.0% |
| Previously inspected real photos, fitting recall | 70.2% | 16.6% | 70.8% |
| Previously inspected real photos, false positives on marked pipe | 75.2% | 0.7% | 30.7% |

The real archive gains do not meet the synthetic test guard. The mixed model remains a research checkpoint. The validation split has only 20 fitting pixels at model resolution across two scenes and cannot establish a dependable deployment threshold. The next dataset expansion keeps the original procedural images and increases close-range coverage of both fitted and ordinary pipe sections.

Reconstruct the expanded datasets by downloading the ten original synthetic shard archives from the workflow run as `original-synthetic-shard-0.zip` through `original-synthetic-shard-9.zip`. Use the pilot dataset prepared above and the generated source image whose digest is in `targeted-fitting-annotation.json`.

```sh
python training/tiefbau/experiments/round58/prepare_expanded_data.py \
  SHARD_ARCHIVES pilot-dataset expanded-dataset --target-image TARGET_IMAGE.png
```

The two inputs to the probe are `expanded-dataset/manifest.json` and `expanded-dataset/manifest-mixed.json`. Both reports include exact input hashes. The local experiments used TensorFlow CPU 2.20.0, NumPy 2.2.6, scikit-learn 1.8.0 and Pillow 13.0.0. The optional real diagnostic archives remain separate from both manifests.

## Incremental stages

The 500-image stage retrieves the ten published shards from the successful run 49300234696. It renders new indices only and preserves earlier images, fitting masks and split membership. Some new training sites use inspection camera views and explicitly request tees or reducers to improve fitting coverage. A successful 500-image push run dispatches the 1,000-image stage using its own shard artifacts. Each stage trains and archives experimental heads and reports. The workflow never publishes a model into the Android build.

Run [49303291670](https://github.com/thecrystalmethod62ru-spec/Feldaufma-Pro/actions/runs/49303291670) hit a Blender 4.0.2 segmentation fault inside Cycles scene BVH construction in shard 7. The recovery run copies any completed shard archives from that run and renders missing shards one frame per Blender process. A failing frame is retried once with a fresh process and one render thread. A frame's image and three masks are copied into the assembled data only after its process succeeds and its split, seed and visit have been checked.
