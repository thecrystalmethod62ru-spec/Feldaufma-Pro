# Spatial AI Tiefbau, round 112

This CPU run warm-started the rebuilt round 9 Keras checkpoint on authorized real photographs. It updated the final separable decoder layer, its normalization layer and the classifier. The optimizer made 56 updates in eight epochs. Validation IoU selected epoch eight before evaluation on the test photographs.

The pilot used 14 training crops, 4 validation crops and 7 test crops. Related photos remained together. The test came from a separate source archive held out from fitting and epoch selection. Byte-level identity checks excluded duplicates and the historical diagnostic cohort. Visual review and thumbnail matching checked for similar frames across source splits. Ground-level crops excluded visible people and site identifiers, with metadata dropped and an additional local text scan. All photos stayed local.

## Test results

| Class | Baseline IoU | Candidate IoU | Candidate precision | Candidate recall | Candidate F1 | False positive pixels, baseline → candidate |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Trench bottom | 0.00% | 0.00% | 0.00% | 0.00% | 0.00% | 1,818 → 4,644 |
| Trench wall | 14.87% | 14.97% | 16.14% | 67.39% | 26.04% | 14,473 → 45,362 |
| Generic pipe | 0.20% | 2.62% | 13.40% | 3.15% | 5.11% | 283 → 3,231 |
| Fitting | 0.24% | 0.05% | 44.19% | 0.05% | 0.11% | 528 → 48 |

The four-class mean IoU rose from 11.92% to 15.43% on validation and from 3.82% to 4.41% on the test. The scope is a small partial-mask pilot with one held-out source archive. False positives are measured on other labeled pixels. There are no whole-scene false-positive estimates or validated results for specific utility types.

Keep the candidate experimental. Predictions labeled 8,218 of 10,489 annotated bottom pixels as wall, and 29,553 of 69,575 annotated fitting pixels as wall. The next dataset should contain paired bottom and wall regions on the same scenes, explicit negatives on pavement and spoil, and more examples with pipe and fitting both outlined. Keep the test archive reserved for subsequent evaluation.

The companion private checkpoint includes the crop plan, masked outputs, cohort approval and candidate weights. Apply the crop plan with the original private archives and round 111 checkpoint to reproduce the training inputs. The Android app and its model assets are unaffected.
