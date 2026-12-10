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
