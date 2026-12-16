# Spatial AI Tiefbau, round 111

Round 111 recovered the 59 draft masks from rounds 104–110 and added partial masks for three more photographs. All 62 masks are quarantined. No weights were updated and no train, validation or independent test split was published.

| Check | Result |
| --- | ---: |
| Older masks with the original anonymized bytes recovered | 0 / 46 |
| Older masks visually aligned with matching-size source photographs | 46 / 46 |
| Round 106–110 pairs verified against the archive records or ZIP contents | 13 / 13 |
| Round 106 source photographs verified by SHA-256 | 30 / 30 |
| Round 111 new masks | 3 |
| Images cleared for training | 0 |

The 46 source photographs have different bytes from the anonymized registry. The original source file hash, archive position and actual overlay support their recovery for manual review. Keep these records separate from the anonymized derivatives. Some contain workers or identifying text in the image itself. The three new masks cover visible trench walls, trench bottom and cable. Their optional tightly cropped photos strip embedded metadata. Keep the crops private and review their pixels before training. During review, an image tentatively queued for a new cable-duct mask was matched to an existing mask and excluded from the new count.

Three round 107 masks may label another kind of pipe as cable conduit. Keep these masks quarantined until the utility type can be verified. Treat related photos of the same exposed pipes, trench or fitting as a single scene even when the file contents differ. The class list currently represents gas under generic pipelines. Confirm the utility type in the field records before assigning water, gas or house-connection semantics.

## Frozen checkpoint diagnostics

Each compatible checkpoint was run against the same ten partial drafts from rounds 106–110. The three ambiguous conduit masks were excluded. The figures below are IoU on annotated pixels. The run can identify confusion inside labeled regions. It cannot measure whole-photo false positives or generalization to independent sites.

| Checkpoint | Trench wall | Trench bottom | Generic pipe | Fitting |
| --- | ---: | ---: | ---: | ---: |
| Round 8 | 30.89% | 0.38% | 1.78% | 0.24% |
| Round 59 | 30.11% | 0.16% | 0.76% | 4.57% |
| Rebuilt round 9 | 32.66% | 0.13% | 1.11% | 0.11% |

Keep rebuilt round 9 available as the historical backbone and round 59 as a fitting comparator. This diagnostic is too narrow to select a production model. Prioritize trench bottoms under varied lighting, plain pipes versus fittings within the same frame, and verified cable and conduit alongside water, gas and house-connection examples from distinct sites. Include fully labeled negatives such as empty trenches and construction clutter to measure false alarms.

Run recovery and diagnostics locally. The source and polygon arguments refer to private inputs. Move a scene to a split only after its identity, rights, privacy and masks are verified. Preserve established diagnostic exclusions.

```sh
python recover_drafts.py PRIVATE_ARCHIVES PRIVATE_OUTPUT --photo-archive PRIVATE_PHOTOS.zip
python annotate_sources.py PRIVATE_POLYGONS.json ROUND106.zip PRIVATE_ORIGINAL_ZIPS PRIVATE_NEW_DRAFTS
python diagnose_drafts.py PRIVATE_ARCHIVES PRIVATE_DIAGNOSTICS.json ROUND8.keras ROUND59.keras REBUILT9.keras
```
