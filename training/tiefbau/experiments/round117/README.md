# Round 117 — owner-photo recovery and inventory

Baseline: 06d04826183fc6aa0659e053aa4616140794a87c. Internet sourcing paused for this round in favor of owner-provided images.

Five original archives restored from the user's library (787,448,619 bytes). No original imagery, filenames of archive members, EXIF values or personal data are included in this repository report.

| Source | Photo entries | Readable image headers |
|---|---:|---:|
| ELT | 8 | 8 |
| Gas | 8 | 8 |
| Unbekannt | 14 | 14 |
| Bilder | 74 | 71 |
| Mixed documentation | 71 | 71 |
| Total | 175 | 172 |

Additional entries: 2 videos, 5 PDFs (not counted as photographs). Three image header errors in Bilder; 142 readable images have both dimensions at least 1920 and 1080 in either orientation. All 172 readable headers carry EXIF; one carries a GPS tag. No exact byte duplicates among readable entries; perceptual duplicate review is pending. Full-resolution decode audit did not finish, so header checks are not a claim of full decoding.

Exact SHA-256 comparison to round 116 training-cohort source identities and image hashes: 34 original photo entries match. This does not establish that the remaining photos are new or that all matches were used for training. Corrected-index processed-image hashes do not match raw hashes. Reconcile image identity before split assignment.

Thumbnail visual review completed for 16 ELT/Gas photos: trench walls, excavated soil, exposed utilities, conduits, measurement rods, utility fittings and barriers observed; utility type not inferred from archive name alone. No segmentation labels approved in this round. Full-resolution privacy review, metadata stripping, near-duplicate/site grouping, remaining visual review and training eligibility remain pending. Keep raw images local; do not train on unapproved images. No weights modified, no new training run, no Android code changes.
