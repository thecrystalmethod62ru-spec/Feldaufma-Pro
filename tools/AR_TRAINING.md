# Offline AR Training Engine

Export cumulative statistics from Android: Mehr → AR-Lerndaten exportieren.
Keep exports outside the repository. No photos, coordinates or project names
are needed for this stage. The random series ID links overlapping exports.

Run locally (Python 3.11+, standard library only):

```sh
python tools/ar_training.py export1.json export2.json --output training_report.json
```

The importer retains the most complete compatible snapshot for each series.
Inconsistent snapshots are rejected, and original and provisional map
statistics remain separate. The result is a diagnostic report, not a trained
model or deployable parameter set. Visual applications do not establish
absolute accuracy. The rates are not randomized or paired comparisons.
A later stage must test proposed parameters on independent replay cases
and known control measurements before releasing any commercial profile.

## Experimental parameter selection

`python tools/ar_optimize.py labelled_cases.json --output experiment.json`

Install the same NumPy/OpenCV versions used by replay CI. Input is a list of
cases with split (train or holdout), group (disjoint site/session ID), positive
(boolean), trace (replay input), and for positive cases truth containing rvec,
tvec and control_points in metres from independent measurements. Both splits
need positives and negatives. Synthetic labels are regression evidence only.
Experiments test stricter pixel factors (0.9 and 0.8) against unchanged 1.0;
no deployment is authorized, even when a candidate passes. Do not select or
reuse holdout data for fitting; collect fresh independent validation before
release. The 5 cm check is an offline screening ceiling, not a field accuracy claim.
