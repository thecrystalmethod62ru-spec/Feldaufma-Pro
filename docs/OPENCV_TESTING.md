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


## Production AR replay (2026-12-10)

In the regular AR measurement screen (OpenCV mode), choose Mehr → Replay-Test → Aufnahme starten while the automatic position search is running or before the next search in the same activity. After reproducing the failure, choose Mehr → Replay-Test → Stoppen / Teilen. This exports `opencv_production.jsonl`, at most 120 solver attempts. Starting a new recording overwrites the previous production trace. Recording is not enabled automatically and does not continue across a destroyed Activity. No raw camera images, GPS or automatic upload. The file contains potentially sensitive site descriptors and local geometry; share only when authorized. Prefer a private test scene.

The production trace includes the actual candidate landmark subset and the global reverse-match decisions (schema 2), not only the isolated test map. Run:

```sh
python tools/replay_opencv.py opencv_production.jsonl --compare --output replay-report.json
python -m unittest discover -s tools -p test_replay_opencv.py -v
```

The paired report compares the former fixed pixel reprojection gate with the current focal-scaled gate on identical inputs, using a fixed random seed. It records frame-level acceptance, rejection reasons, normalized RMS and timing. Desktop timing is not phone timing. This is a Python mirror of the Java single-frame solver, not a byte-identical Android execution. It does not rerun ORB extraction, the global candidate selector, checkpoint linking, ARCore tracking or the multiframe workspace gate. A higher acceptance count alone is not evidence of accuracy. Synthetic fixtures test known geometry and rejected cases. Never commit private traces.

## Field baseline (not a controlled benchmark)

| APK | Resolution | Map | Confirmed recoveries | Mean total recovery | Last spread | Notes |
|---|---|---|---|---|---|---|
| 2530 | VGA | 158 | 2 | 0.86 s | 1.71 cm | Successful field run; different map from HD/FHD |
| 2532 | HD | 334 | 1 | 2.09 s | 3.17 cm | New HD map; visually on same spot |
| 2544 | FHD | 263 | 0 | — | — | 159/159 failed before angular PnP normalization |
| 2548 | FHD | 263 | 2 | 3.31 s | 4.47 cm | Angular normalization enabled |
| 2553 | FHD | 263 | 0 | — | — | Extra mandatory evidence frames; reverted |
| 2554 | FHD | 263 | 2 | 5.81 s | 3.14 cm | Original 3–4 frame gate restored |
| 2558 | FHD | 263 | 1 | 19.20 s | 4.28 cm | Anchor required re-registration again |
| 2560 | Adaptive ORB budget | — | — | — | — | Build succeeded; device result not yet recorded |

Field measurements were made in varying viewing conditions; do not rank algorithms solely by these numbers. Preserve immutable APK commit/run references and use identical replay cases for each experimental change. Reference Full HD working solver: [APK 2548](https://github.com/thecrystalmethod62ru-spec/Feldaufma-Pro/actions/runs/48527599277); [APK 2554](https://github.com/thecrystalmethod62ru-spec/Feldaufma-Pro/actions/runs/48530571699). No absolute surveyed ground truth is available.

## Release goals, not achieved guarantees

- Unchanged saved route geometry: zero unintended edits.
- No accepted incorrect registration on negative synthetic cases.
- Field goal: 95% of cold-start trials recover, median <= 2 s, pairwise spread <= 2 cm, sustained FPS >= 28; report sample size and failures.
- Use repeated starts in the same scene with independently measured checkpoints for absolute accuracy.
- One experimental change per comparison. Revert regressions instead of stacking speculative thresholds.


## Recorded failure R-001 (APK 2567, Full HD)

Aggregate results only; the private production trace is not committed.

- 19 recorded global solver calls over 37.37 seconds.
- Phone: 2 accepted single-frame candidates (frames 5 and 19), 11 ORB rejections and 6 RANSAC rejections. No restoration reported by the tester.
- Desktop replay (OpenCV 4.13.0, fixed RNG seed 42, mirror of production solver): same accept/reject decision on all 19 records, though some inlier counts differ. Fixed-pixel reprojection gates accepted 0/19.
- Actual extracted features: 328–1739, median 1076. Global candidate subset: 17–73 reference rows. The raised 4500-feature cap was not reached on any recorded frame.
- Forward descriptor ratio experiment using the original recorded global reverse decisions: ratio .75 accepted 2, .80 accepted 1, .85 accepted 3, .90 accepted 3. No independently surveyed ground truth; these variants did not provide convincing stable recovery evidence. Keep production ratio .75.
- Separate code audit found global matching still rejected queries with >1800 rows, inconsistent with the new detector budget. Unified cap with extraction. This latent bug did not explain R-001.
- Next controlled experiment: on explicit production Replay recording, for the first 12 records with HD/FHD global search and a map of 12–1000 landmarks, run FAST threshold 8 on the same detached image and map. Store the shadow solver inputs/result under `detector_shadow` in the same JSONL record. No shadow pose is applied. No raw image recording. The experiment adds processing time to the recorded session, so use ordinary non-recording sessions for production performance measurements. Compare the paired results with `--compare`, including both successful and rejected cases. Do not select a detector purely on acceptance rate.


## Recorded failure investigation R-002 (APK 2575)

Aggregate paired results from 11 Full HD frames spanning 3.30 s. No private descriptors or route coordinates committed.

| Metric | Adaptive FAST | FAST 8 shadow |
|---|---:|---:|
| Median extracted features | 862 | 4405 |
| Accepted single-frame poses | 4/11 | 4/11 |
| ORB rejections | 5 | 5 |
| RANSAC rejections | 2 | 2 |
| Max pairwise map-to-live translation difference, frames 9–11 | 6.28 cm | 4.22 cm |

The same frames (8–11) produced accepted poses in both variants. Their paired camera-center differences were 1.51–5.81 cm; angular differences 0.29–0.94 degrees. FAST 8 shadow extraction and solve added mean 60.7 ms on the device. More features did not improve single-frame acceptance in this small sample. The final three shadow transforms were more consistent at the project origin, not necessarily at all route points. Absolute accuracy cannot be inferred from this recording. Tester subsequently confirmed that the route was restored in R-002; the shadow detector was not applied. The tester also reported that the route appeared to be in the same place; this is a subjective visual observation, not an independently measured position error. The production detector therefore achieved a real recovery in this trial. Retain the current production detector.

Next trace captures the actual multiframe gate geometry, frame timestamp, generation, map revision, verified flag, applied flag and sequence counts. `--compare` additionally reports `recorded_gate` and `shadow_gate` from the saved poses and the same checked points. Missing geometry is not treated as an accepted gate result. The shadow gate is counterfactual on observed frames only; it does not simulate subsequent camera movement or search decisions. Android lifecycle and physical accuracy still require field verification.


## Recorded recovery / re-registration R-003 (APK 2585, Full HD)

- Tester reported the route disappeared and was recovered again. Trace contains 53 solver records with actual gate geometry and two applied confirmations. The four saved route points are identical throughout.
- 23 accepted single-frame candidates, 13 ORB rejections, 17 RANSAC rejections.
- First confirmation: frames 22–25, four consistent frames, 4.9906 cm maximum displacement. Frame 25 at 6.43 s after the first recorded solver frame. This is not a full startup duration.
- Second search generation starts at frame 26, 10.50 s after frame 25. Second confirmation: frames 51–53, three consistent frames, 1.9896 cm maximum displacement, 6.74 s after first recorded frame of that generation.
- Offline gate reconstruction using recorded phone PnP poses, camera pose and checked geometry reproduced sequence count and verified decision for all 53 records. This does not independently validate the physical position.
- FAST 8 shadow rejected all first 12 records, as did the primary detector. Median feature count increased from 322 to 2452; no evidence of improved recovery. Keep current production detector.
- The second registration trigger was not captured in this file. Do not infer the cause solely from the change of generation. Next trace includes recovery trigger and anchor diagnostics.
- The unconfirmed orange centerline preview is now enabled during pending visual-anchor checks and paused anchors, provided the same session and camera tracking remain available. It is still bounded to 15 seconds and never enables measurement, save or registration. No metric or matching thresholds changed. Actual preview behavior must be verified on device.


## Recorded anchor-triggered re-registration R-004 (APK 2590, Full HD)

- 64 solver records, 28 accepted single-frame candidates, 11 ORB rejections, 25 RANSAC rejections. All four saved route points remained identical.
- Initial recovery at frame 52: 3 confirmed frames, 3.5034 cm spread, 13.90 s after first recorded solver frame.
- Second generation (frames 53–64) explicitly reports `Ankerabweichung – OpenCV-Neuregistrierung`. Anchor report: one sustained jump, max translation 1.18 cm, max rotation 0.624 degrees. It did not return to its old position before re-registration.
- Repeat recovery at frame 64: 3 confirmed frames, 3.9403 cm spread, 2.90 s after first solver frame of second generation. All 12 single-frame estimates of the second generation were accepted, but geometric sequence resets delayed confirmation.
- The raw anchor transform was not recorded, so actual point displacement caused by the jump cannot be reconstructed from the scalar maxima. The four recorded points are at most 2.374 m from the project origin. Conservative combined bound from the rounded reported maxima is about 3.76 cm, not a measured error.
- The original gate used a universal 0.1-degree angular limit. New geometry-aware gate keeps the 2 cm translation limits relative to both the accepted transform and the independently confirmed OpenCV baseline, and also requires at most 2 cm displacement at every measured point (including manually corrected geometry). Up to 64 points checked exactly; larger sets use the eight bounding-box corners as a conservative bound. A newly observed angular step above 0.1 degrees, but no more than 0.75 degrees relative to both transforms, may be accepted only after the existing temporal corroboration (at least five fresh agreeing frames over 200 ms) and only if all metric checks pass. The 0.75-degree cap is an experimental engineering choice, not a surveyed accuracy guarantee. Larger or unverified corrections still request OpenCV re-registration. Invalid geometry fails closed. No change to PnP, matching or OpenCV confirmation thresholds.
- Added tests for short-route bounded rotation, long-route rejection below 0.1 degrees, cumulative drift prevention, conservative large-geometry bounds and invalid geometry. The actual R-004 event cannot yet be classified under the new gate because raw anchor transforms are absent; verify with a subsequent recording. Anchor diagnostics now also report maximum geometry displacement and bounded correction count.


## Working tolerance policy (5 cm, 2026-12-10)

Product target: visual documentation, field measurements and quantity calculation, not survey-grade staking or locating buried utilities before excavation. Five centimetres is a target for spatial registration, not a certified absolute measurement error. Narrow trench widths, depth, diameter and other critical dimensions need independent control measurements.

- For available geometry, anchor correction is governed by point displacement relative to both the accepted transform and the independently confirmed OpenCV baseline. Up to 5 cm may be accepted, with a coarse 3-degree orientation guard. Small steps up to 2 cm and 0.75 degrees may be followed directly; other in-band steps need five agreeing frames over 200 ms. The temporal geometry agreement limit is 1 cm with a 0.5-degree angular consistency guard. These are engineering choices, not absolute-accuracy guarantees. No geometry means the prior strict fallback; invalid geometry fails closed.
- The accepted baseline is not reset by ARCore-only changes. Greater than 5 cm still holds the old transform and can request independent re-registration. Existing unconfirmed orange preview and measurement blocking remain. The warning band up to 10 cm is a diagnostic distinction; a separate persistent warning UI is not implemented here.
- Added read-only independent OpenCV background checks while a confirmed visual workspace and saved reference are available. Compare the captured ARCore transform to the independent OpenCV estimate from the *same* image/camera frame, over the actual saved geometry. A common rigid change of world coordinates cannot change this metric. The check is scheduled at 5 s nominally or 1.5 s in the 2–5 cm band, only at >=28 FPS, thermal severity <=1, no power saver, with no overlapping capture or foreground recovery work. Stale results are discarded. No background pose is applied, no automatic rebase or map optimization yet. Diagnostics: `OpenCV · Hintergrundkontrolle`, accepted candidate count and last discrepancy. A single-frame PnP estimate is not a trusted reference; counts above 5 cm do not prove physical drift.
- Added regression checks for operating-band transitions, cumulative drift, common world-coordinate transform invariance and load limits. Existing PnP and multiframe registration checks remain unchanged. Validate on device before further changes.


## Independent in-session visual correction (experimental)

Build 2605 passed CI and is the rollback reference for the preceding read-only background monitor. The new stage compares the raw ARCore anchor transform A and independent OpenCV project transform V sampled in the same frame. The correction C = A^-1 * V is expressed in project coordinates. Applying a common rigid world-frame change to both A and V leaves C unchanged; no comparison of absolute transforms from different ARCore frames is used for this correction.

- During an anchor check or accepted 2–5 cm drift, run the monitor at a nominal 500 ms interval instead of 5 s; existing thermal, FPS, power and worker exclusion rules remain.
- Require 3 or 4 fresh independent PnP candidates, using existing inlier-count rules. Each relative correction must be within 5 cm at every checked point and within 3 degrees; every pair must agree within 2 cm and 1 degree. Missing, stale, contradictory evidence or changes of map revision, registration generation or anchor identity invalidate the sequence.
- Apply only the latest corroborated relative correction to the current raw anchor, while tracking is available, and recheck all current spatial geometry and independent secondary anchor agreement. Update only the anchor-to-project transform and confirmed baseline; do not reload the measurement, change its geometry, alter undo history or rewrite the landmark map. Invalidate unfinished capture data and reset aiming after a correction.
- Keep the existing five-second fallback and unconfirmed preview if tracking fails or no small consistent correction can be established. Large independent discrepancies during otherwise normal tracking remain diagnostic only in this stage. No automatic pose-graph optimization or neighboring-cell handover yet.
- Diagnostics include series length and applied background correction count. Background samples are not yet embedded in the production recovery JSONL trace; use the session diagnostic to inspect them. Phone load, real-world alignment, and actual reduction in full re-registrations require field testing.

Added five JVM tests for common coordinate rebase, 3/4-frame confirmation, duplicates, contradictions, oversized corrections, stale samples and changed identity. These tests validate the math and evidence policy, not physical accuracy or ARCore's actual world-rebase behavior.


## Neighbouring anchors / common coordinate updates

The existing in-session background OpenCV correction path now compares independently estimated poses relative to the ARCore anchor in the same captured frame and requires multiple consistent estimates before applying a small correction. This is separate from the new local anchor diagnostic.

For each tracked secondary anchor, compare its actual location expressed in the primary project frame with its previously recorded project location. Only secondary anchors within 8 m of the camera and at least 2 m away from the primary anchor's project location contribute to the new local diagnostic. A 5 cm residual is the working agreement threshold; two agreeing secondary anchors and no conflicting anchor are needed to report local consistency. Common rigid ARCore world-coordinate updates cancel in this comparison. An isolated 7 cm displacement remains visible even after a common rebase. These thresholds are heuristic, not surveyed accuracy.

New diagnostic: `ARCore · Lokale Anker` (nearby, agreeing, conflicting, maximum residual). Local disagreement prioritizes independent background OpenCV checks (when permitted by tracking and load guards), but does not itself authorize a correction or reset the independently confirmed baseline. The existing stricter global recovery and measurement safeguards remain in force. ARCore anchors share the same tracking system and may drift together; agreement does not prove absolute accuracy. This stage uses existing local ARCore control anchors, not yet independent OpenCV map-cell optimization.

Regression tests cover common coordinate changes, isolated drift, insufficient or distant controls, and the five-centimetre operating band. Verify on device with real camera movement and repeated re-registration; do not claim that common world changes are already always accepted by the primary gate.
