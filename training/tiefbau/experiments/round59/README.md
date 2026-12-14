# Spatial AI Tiefbau round 59

Warm start from the original round 8 project checkpoint. This is a separate neural candidate after the round 58 frozen-feature heads. The run reused the round 58 mixed manifest with 86 synthetic training, 10 validation and 10 test images. The final separable decoder convolution, group normalization and multiclass head were optimized for up to three epochs. Validation loss selected the checkpoint. An exact array comparison confirmed that only those three layers changed. No real images were used for fitting.

| Evaluation | Original checkpoint | Warm-start candidate |
| --- | ---: | ---: |
| Synthetic test macro IoU, all represented classes | 9.07% | 11.30% |
| Synthetic test Grabensohle recall | 0.0% | 0.0% |
| Synthetic test Grabenwand recall | 52.3% | 71.3% |
| Synthetic test water-pipe recall | 60.4% | 20.1% |
| Synthetic test fitting recall, conditional utility comparison | 0.0% | 0.0% |
| Synthetic test house-connection recall, conditional utility comparison | 0.0% | 0.0% |
| Previously inspected real photos, fitting balanced accuracy | 47.5% | 45.5% |

The aggregate segmentation improved while the water-pipe recall and the indoor fitting diagnostic declined. The warm-start weights are archived as an experimental candidate. The earlier isolated mixed fitting head remains the strongest of these runs on the indoor diagnostic at 70.0%. The broader synthetic test and independent field readiness remain open.

```sh
python training/tiefbau/finetune_transfer.py expanded-dataset/manifest-mixed.json \
  training/tiefbau/experiments/round58/experimental_synthetic_head_round8.keras OUTPUT \
  --real-diagnostics github-actions-artifact-16734999907.zip github-actions-artifact-16736193125.zip
```
