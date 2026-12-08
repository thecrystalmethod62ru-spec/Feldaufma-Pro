# OpenCV test workflow

## Reproduce a phone failure

1. Open the isolated OpenCV test screen.
2. Save the reference and a known test route.
3. Choose Menü → Testaufnahme starten, then Position.
4. Choose Menü → Testaufnahme teilen and explicitly share the JSONL file with the developer.
5. Run `python tools/replay_opencv.py opencv_test.jsonl` with OpenCV 4.10.

Trace files contain visual descriptors and local 3D geometry. They may describe a private site. Do not commit raw recordings or upload them automatically. Keep real recordings outside the repository unless explicitly approved and sanitized.

## Regression policy

Run synthetic replay tests before releasing a change to the solver. Record the observed failure, the exact commit, the reproduction case, the fix and remaining limitations. A previously rejected estimate is not necessarily a correct pose. Never tune for success rate alone: include negative cases, false positives and metric ground truth where available.

Known case: RANSAC 15/35 rejected by the former 50% threshold. Current experimental handling requires 15 inliers, at least 40%, stronger spread and reprojection checks, and four consistent frames. Synthetic replay checks only the single-frame solver; Android tracking and physical accuracy still require device verification.

## Alignment diagnostics
New traces also include the route in map coordinates, the maximum route displacement relative to the first candidate in a stable sequence, angular difference, required and observed stable frames, rejection reason and final route-restored flag. The single-frame accepted flag alone does not establish route restoration or absolute metric accuracy. Thresholds remain 5 cm and 3 degrees.
