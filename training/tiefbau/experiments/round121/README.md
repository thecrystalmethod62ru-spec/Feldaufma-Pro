# Round 121 — held-out reproduction

Inherited round119 cumulative registry and round120 checkpoint. Both original model SHA-256 values match the round116 report. All 4 validation and 7 test image/mask pairs match the approved cohort hashes. Inference actually executed for both models with Keras torch backend, 320x320 bilinear RGB and nearest labels, ignore 255; temporary compatibility copy removed only null GlorotUniform input_axes/output_axes configuration fields, with model.weights.h5 unchanged. No optimizer or training. Original archives unchanged.

| Model | Validation macro IoU | Test macro IoU |
|---|---:|---:|
| 115 | 0.16016812695184587 | 0.05419165248442105 |
| 116 | 0.13663745008597358 | 0.11636104096001278 |

Three confusion matrices exactly reproduce historical reports. Round116 test differs by L1=8 confusion counts; original reported IoU 0.11636527983497126. Test IoU by class (115 -> 116): trench bottom 0.0303924 -> 0.1311516; trench wall 0.0375294 -> 0.0204526; other pipe 0.1157932 -> 0.0978805; fittings 0.0330517 -> 0.2159595. Test wall false-positive pixels 47081 -> 34377; fittings FP 1193 -> 6856. Mixed performance, no production approval. Metrics are on labeled pixels of a tiny partial-mask pilot, not general recognition accuracy. Do not select next model on the test set. Improve wall/pipe discrimination and fitting precision using training/validation only. Missing five public train images remain unresolved; repeat download attempt failed DNS. Preserve 116 weights; no new accuracy gain claimed this round. Next: restore missing exact images or document and authorize revised training cohort, then use previously recovered draft masks to enlarge training without repeating archive review.