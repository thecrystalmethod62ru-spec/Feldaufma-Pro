# Spatial AI Tiefbau, round 115

The round 114 checkpoint continued training on the same 23 real photos. The trainer added 12 closer crop views from those training photos, centered on verified pipe or fitting masks. No photo moved between splits. The final decoder ran eight epochs and 144 optimizer updates. Epoch two had the best permitted validation macro IoU. With matching resized frames, the round 114 checkpoint reproduced its previous validation and repeated-test scores exactly.

Full-frame inference and a five-pass blend of the full frame and four overlapping native crops were compared for both checkpoints. The crop blend ran at 65% spatial coverage per crop and used tapered overlap weights. The validation wall false-positive ceiling and minimum fitting IoU were both set to the round 114 full-frame result. Both crop blends exceeded the wall ceiling. The highest eligible validation macro IoU came from the round 115 full-frame mode. Evaluate the held-out results as repeat comparisons, since those frames were already scored in earlier cycles.

| Selected mode versus round 114 full frame | Previous | New |
| --- | ---: | ---: |
| Validation macro IoU, four focus classes | 15.70% | 16.02% |
| Repeated seven-frame macro IoU | 4.84% | 5.42% |
| Repeated seven-frame fitting recall | 1.75% | 3.36% |
| Repeated seven-frame wall false positive pixels | 46,510 | 47,081 |
| Public field fitting recall, two scenes | 1.30% | 3.50% |
| Public bench fitting recall, one frame | 1.32% | 4.03% |

The field result still rests on a single labeled fitting scene. On the repeated test, fitting precision dropped from 79.59% to 66.22% and wall IoU fell from 4.93% to 3.75%. Keep the weights experimental. This run combines more updates with additional crop views and does not isolate those effects. A new field fitting cohort is needed for the next acceptance check.

Reproduce with the unchanged round 114 cohort and the shared fitter using `--wall-fp-penalty 0.9 --max-wall-fp-ratio 1 --fitting-weight-multiplier 3 --native-utility-crops`. Then run `evaluate_scales.py` against the previous and candidate checkpoints with the original public check manifest. Photos and crops stay in local reviewed storage.
