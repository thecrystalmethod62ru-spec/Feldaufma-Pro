# Spatial AI Tiefbau, round 113

Warm-started the round 112 candidate on 22 real training crops. Eight additions contain manually traced trench geometry and contrasting surfaces such as asphalt and a manhole cover. The eight crops were screened for visible identifying details and checked for embedded metadata and address-related text. The four validation crops and seven test crops are byte-identical to round 112. The second use of the held-out source makes it a repeat benchmark.

The final decoder trained for eight epochs and 88 optimizer updates. The loss penalized wall predictions on pixels explicitly labeled as other classes. Validation chose epoch eight with wall false-positive pixels below the round 112 count. The epoch and penalty were fixed before testing. The initial weights reproduced the round 112 metrics exactly.

| Labeled test regions | Round 112 IoU | Round 113 IoU | Round 113 precision | Round 113 recall | Round 113 F1 | False positive pixels, 112 → 113 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Trench bottom | 0.00% | 0.23% | 0.49% | 0.42% | 0.45% | 4,644 → 8,961 |
| Trench wall | 14.97% | 8.84% | 9.94% | 44.27% | 16.24% | 45,362 → 51,930 |
| Generic pipe | 2.62% | 11.33% | 18.12% | 23.20% | 20.35% | 3,231 → 16,622 |
| Fitting | 0.05% | 0.11% | 100.00% | 0.11% | 0.23% | 48 → 0 |

Mean IoU across those classes rose from 4.41% to 5.13%. On validation, wall false positives fell from 17,923 to 14,942, while mean IoU rounded to 15.43% in both rounds. On the repeated test, 38,557 fitting pixels were predicted as wall, accounting for about 74% of wall false positives. Fitting precision reflects 80 predicted positive pixels across the scored regions. The candidate remains experimental. The Android model assets were not updated.

The next private review shortlist contains two clear trench views and pavement hard negatives from the existing training source. It also includes a possible house-connection view with identifying text that needs a privacy crop and object-level confirmation. Add new field scenes with both fitting and plain pipe marked on the same frame and hold a fresh site out of model selection.

The private checkpoint preserves the weights, masks, source pins, review plan and full confusion matrices. Run `expand_cohort.py` with the original round 112 local cohort and private source archives, then use `fit_pilot.py` with `--wall-fp-penalty 0.9 --max-wall-fp-ratio 1`.
