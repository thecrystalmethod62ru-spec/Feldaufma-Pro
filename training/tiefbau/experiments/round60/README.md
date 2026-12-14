# Spatial AI Tiefbau round 60

Paired fitting-class ablation on the round 58 mixed manifest. The same 86 synthetic training, 10 validation and 10 test frames, original decoder, sampled pixels, scaler, logistic hyperparameters and threshold were used. Only the fitting head's negative classes changed. The new head was trained against water and other pipes (IDs 14 and 15). The original mixed fitting head additionally used cables, conduits and service branches. No real photo was used to fit either head.

| Split | Original mixed fitting head | Restricted-negative head |
| --- | ---: | ---: |
| Synthetic validation, balanced accuracy | 45.9% | 77.5% |
| Synthetic regression test, balanced accuracy | 38.8% | 33.9% |
| Previously inspected real photos, balanced accuracy | 70.0% | 61.7% |
| Previously inspected real photos, false-positive rate on marked pipe | 30.7% | 60.4% |

Validation had only 20 positive pixels. Its improvement did not generalize to the test or real diagnostic. The restricted-negative head remains an experimental artifact. The broader negative sampling remains the round 58 comparison baseline.

```sh
python training/tiefbau/fitting_transfer_probe.py expanded-dataset/manifest-mixed.json \
  training/tiefbau/experiments/round58/experimental_synthetic_head_round8.keras OUTPUT \
  --fitting-pipe-only --real-diagnostics github-actions-artifact-16734999907.zip \
  github-actions-artifact-16736193125.zip
```
