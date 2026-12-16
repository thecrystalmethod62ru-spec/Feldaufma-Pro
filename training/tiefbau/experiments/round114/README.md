# Spatial AI Tiefbau, round 114

The CPU run continued from round 113 on 23 real training crops. Added one localized, visually reviewed crop of a private fitting and adjacent pipe. The cropped JPEG removed embedded metadata and the region containing the address. The repeated validation and test subsets were carried over byte for byte. The fitting class loss weight was tripled. Epoch seven passed the validation limit on wall false positives and had the best validation macro IoU over eight epochs and 96 optimizer updates.

| Check on the existing benchmark | Round 113 | Round 114 |
| --- | ---: | ---: |
| Validation macro IoU, four target classes | 15.43% | 15.70% |
| Repeated test macro IoU, four target classes | 5.13% | 4.84% |
| Repeated test wall false positive pixels | 51,930 | 46,510 |

A fresh public audit scored two field frames from separate locations and one bench photograph. All three stayed out of fitting and epoch selection. The lead service photo considered for this audit matched the historical diagnostic exclusion list by SHA-256 and was removed. The black repair band in the Wyoming image was ignored because the source description alone does not establish that it is a separate fitting. The field test measures partial masks and has only one verified fitting example.

| Field class | Round 113 IoU | Round 114 IoU | Round 114 precision | Round 114 recall | Round 114 F1 |
| --- | ---: | ---: | ---: | ---: | ---: |
| Trench wall | 50.96% | 48.89% | 82.78% | 54.43% | 65.68% |
| Water main | 5.33% | 7.89% | 20.48% | 11.36% | 14.62% |
| Generic pipe | 35.19% | 35.98% | 40.44% | 76.52% | 52.92% |
| Fitting | 0.00% | 1.29% | 61.71% | 1.30% | 2.54% |

The field result still confuses fittings with pipe. It labeled 7,526 of 10,557 fitting pixels as generic pipe. On the bench photo the candidate found 1.32% of fitting pixels. Keep the candidate experimental. Retain the entire Cabacú and PE saddle photo series in their held-out domains.

Source records pin the originals by SHA-256. The public audit used cropped, metadata-free copies and partial masks. No photos are included in Git. Credits and terms are in `public-sources.json`. To reproduce the run, stage the private owner crop and public audit with `stage_checks.py`, use the round 112 fitter with `--wall-fp-penalty 0.9 --max-wall-fp-ratio 1 --fitting-weight-multiplier 3`, then run `evaluate_checks.py` on the frozen checkpoints.
