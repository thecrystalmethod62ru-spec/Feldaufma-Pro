# Unified Feldaufmaß Pro development state

All four workstreams use main under one coordinated development plan.
The former ar-dev and spatial-ai-dev branches were merged through PRs #5 and #6.
Do not resume work on those branches. Independent jobs may run concurrently;
serialize edits to shared files, preserve existing gates, and check the latest
main before committing. Do not launch redundant rendering or builds.

- AR + Neural Vision: Java ARCore/OpenCV recovery, ORB, experimental DISK/LightGlue.
- Spatial AI: offline recognition, training and validated model promotion.
- Blender: original procedural scenes and exact semantic/family/instance masks.
- Diagnostic AI: regression, replay and metric safety evidence.

Dependencies: validate Blender data before training promotion; validate models
and device resources before Android integration. Failed checks block dependent
changes, not independent workstreams.

## Verified baseline

- Java neural scheduling control (23 assertions): Actions run 48764759069, success.
- Android JVM regressions: runs 48765092019 and 48765383966, success.
- Multi-surface synthetic control: run 48764525682, success as a diagnostic.
  16 evaluations, 0 accepted, 0 false accepts, 16 abstentions.
  Four revisits had errors within 5 cm (max probe errors approximately
  1.14, 3.28, 3.45, 2.45 cm); all were rejected by existing geometry gates.
- Stable-view coverage control: run 48762714117, success.
  Trench-directed view: 4 depth-supported matches, 0 inliers.
  Stable-directed view: 377 depth-supported matches, 346 inliers;
  1.52 cm max virtual probe error, rejected due to dominant surface.
- Earlier neural comparison with robust dominant-plane rejection:
  run 48762411462, 0 accepted and 0 false accepts out of 64 evaluations.
- Native Full HD comparison: run 48761254698 completed. Ordinary trench
  depth-supported ORB matches at 320x180 / 640x360 / 1920x1080: 1 / 4 / 8.
  No accepted poses at Full HD.
- Merged Android regression and APK: 48768437072 success; replay 48768437117
  and autonomous self-tests 48768437007 success.
- Spatial AI training smoke 48767728000 success as a pipeline test only.
  Fitting fixture detection: 0 true positives, 2 false negatives; no model promotion.
- Corrected fitting mask review 48767728297 pending at review: distinguish
  material semantics from fitting family and instance identity.
- Independent controls: 48765158251 (shared map bias), 48765338653 (checkpoint
  uncertainty), 48765622226 (long-route drift), 48765870617 (adaptive corrections).
  Synthetic evidence, not calibrated field accuracy or an available independent
  checkpoint sensor. Adaptive scheduling: 448/450 runs within 5 cm in the model.

## Integrated AR changes

- 38b5ee4: oblique reference-view diagnostic.
- a243bda: Java counterfactual neural scheduling policy, no model execution.
- 7fd6d1d: existing AR diagnostics record hypothetical scheduling choices;
  future availability assumed, Java heap headroom only a proxy.
- 5bdfa5e: camera guidance ranks spatially diverse saved views.
  Advisory only; covariance volume is not metric validation.

No new neural inference in APK. No production geometric threshold relaxation.
The 5 cm working tolerance remains unchanged (3 cm is a future goal).
Synthetic probe errors are not field accuracy measurements.

## Next engineering tasks

1. Keep the merged main regression baseline green; resolve failing dependent checks before promotion.
2. Investigate independently supported multi-view recovery: distinct reliable
   landmarks and physical baseline, frame/map freshness, route-probe agreement.
   Repeatedly agreeing estimates from the same biased map are not independent.
3. Compare against existing single-view rejection, report correct accepts,
   false accepts and abstentions on held-out scenes and noise profiles.
4. Only after metric safety and field testing: implement actual offline neural
   runtime and a versioned compatible 3D feature map; measure phone resources.

Do not claim accuracy or restoration success from a green diagnostic workflow
alone. Do not auto-merge unverified production changes or cancel other work.
