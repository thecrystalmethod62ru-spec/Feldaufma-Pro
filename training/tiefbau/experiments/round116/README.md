# Spatial AI Tiefbau, round 116

Continued from the full-frame round 115 checkpoint with 28 training photographs and 17 additional native crop views. The build added four above-ground industrial utility views and one isolated electrofusion fitting to the original 23 owner-authorized images. Exact source, image digest, license, author and crop were recorded. The four validation and seven legacy test crops stayed byte-identical. An Oregon road repair showing a stainless clamp over a water pipe was independently annotated and held out from fitting and epoch selection.

The CPU run completed eight epochs and 184 optimizer updates. Epoch five was the best eligible epoch under the existing validation wall false-positive cap. Validation macro IoU fell from 16.02% to 13.66%. The repeated seven-photo benchmark improved from 5.42% to 11.64% macro IoU across its four focus classes.

| Class on the repeated seven-photo test | Round 115 IoU | Round 116 IoU |
| --- | ---: | ---: |
| Trench bottom | 3.04% | 13.12% |
| Trench wall | 3.75% | 2.05% |
| Generic pipe | 11.58% | 9.79% |
| Fitting | 3.31% | 21.60% |

Fitting recall on the repeated public field scenes rose from 3.50% to 18.11%, while precision fell from 76.29% to 36.96%. Both checkpoints recorded zero fitting recall on the fresh Oregon photo. Round 116 labeled 2,461 of 2,508 annotated clamp pixels as generic pipe. The existing public test and bench photos remained evaluation-only. This fresh check has one image and does not establish performance across water main repair sites.

Keep round 115 as the comparison checkpoint and round 116 as experimental. Preserve the Oregon photo as a held-out case. For future training, prioritize new sites with exposed repair clamps and plain pipe visible in the same frame. The four new above-ground views and one isolated component do not cover that field setting.

Stage the six licensed images with `add_open_photos.py`. Use the shared fitter with `--wall-fp-penalty 0.9 --max-wall-fp-ratio 1 --fitting-weight-multiplier 3 --native-utility-crops`. The held-out crop can be evaluated independently with `evaluate_checks.py`. Full-resolution photographs and private images are outside Git.
