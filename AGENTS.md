# Development requirements — Feldaufmaß Pro

## Commercial distribution (mandatory)

Feldaufmaß Pro is intended for proprietary commercial distribution, including paid licenses and subscriptions. For every newly introduced third-party library, model, model weight file, dataset, asset or service:

- Verify the license and any separate terms for the exact artifact and version before integration. A source-code license alone does not establish redistribution rights for model weights.
- Require permission for closed-source commercial use and distribution, with no mandatory royalties, per-inference charges or paid API dependency.
- Prefer Apache-2.0, MIT, BSD-2-Clause and BSD-3-Clause artifacts after checking the actual terms. Do not introduce unknown, non-commercial, research-only, or incompatible copyleft terms without explicit review. Check transitive dependencies as well.
- Record the exact source, version/revision, license, required notices and (for bundled model files) SHA-256. Include required license texts and attribution in the distributed application.
- Do not upload customer/project images or training data to external services without authorization. Check rights to training data before training or redistributing derived models.
- Keep optional Spatial AI inference local/offline, with a safe fallback when models are absent, unavailable or too expensive to run.
- Existing dependencies (including ARCore and ML Kit) require a separate release compliance review; this policy does not certify their terms or the entire product.

## AR stability

Use Java for application code. Preserve approved UI and measurement geometry. Semantic classifications are optional advisory evidence; unknown labels are neutral. Do not classify background as a permanently stationary structure. Never relax the existing spatial confirmation tolerance or substitute a model prediction for metric validation. Test regressions, missing models, false classifications and resource pressure.

## Initial segmentation candidate (not integrated)

MediaPipe Image Segmenter DeepLab V3:
https://huggingface.co/litert-community/MediaPipe-ImageSegmenter-DeepLab-V3
Model listing declares Apache-2.0 for the 257 x 257 FP32 Pascal VOC model. Official task documentation:
https://developers.google.com/edge/mediapipe/solutions/vision/image_segmenter

Before bundling: pin an immutable artifact revision, verify exact file provenance and license/notice requirements, record checksum, verify compatible Java runtime and minimum SDK, and measure device performance. Pascal VOC does not independently label buildings, excavators or trenches. Use supported person/vehicle classes as optional potentially movable cues; treat other classes conservatively. Do not claim a construction-specific classifier until validated.
