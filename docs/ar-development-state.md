# AR development state — chat 1

Scope: Android Java ARCore/OpenCV recovery, ORB, experimental DISK/LightGlue,
metric accuracy and camera guidance. Spatial AI training and Blender generator
changes belong to the separate Spatial AI workstream. Keep main as the shared
integration branch; AR work uses ar-dev. Do not overwrite another branch's work.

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
- Native Full HD comparison: run 48761254698 was still in progress at review.

## Current AR branch changes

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

1. Confirm integration of AR changes with latest main through a pull request.
2. Investigate independently supported multi-view recovery: distinct reliable
   landmarks and physical baseline, frame/map freshness, route-probe agreement.
   Repeatedly agreeing estimates from the same biased map are not independent.
3. Compare against existing single-view rejection, report correct accepts,
   false accepts and abstentions on held-out scenes and noise profiles.
4. Only after metric safety and field testing: implement actual offline neural
   runtime and a versioned compatible 3D feature map; measure phone resources.

Do not claim accuracy or restoration success from a green diagnostic workflow
alone. Do not auto-merge unverified production changes or cancel other work.
