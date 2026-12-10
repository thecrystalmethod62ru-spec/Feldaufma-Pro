"""Offline AR training statistics importer. No source recordings are required.

Cumulative exports are deduplicated by random series ID, not summed blindly.
Search outcomes are observational, not independent ground truth or causal
evidence that a strategy is better. Reports never authorize a policy change.
"""
import argparse
import json
import pathlib
import uuid

METHODS = ("UNKNOWN", "NEARBY", "GLOBAL", "NEARBY_THEN_GLOBAL")
OUTCOMES = ("miss", "candidate", "visually_applied", "application_rejected")
METRICS = ("elapsed_ms_sum",) + OUTCOMES
TOP = {"schema", "series", "kind", "absolute_accuracy_verified", "rows"}
ROW = {"provisional", "method", *METRICS}
MAX_COUNT = 1_000_000_000
MAX_BYTES = 65536
KEYS = [(p, m) for p in (False, True) for m in METHODS]


def unique_object(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("duplicate JSON key")
        result[key] = value
    return result


def parse_export(document):
    if (not isinstance(document, dict) or set(document) != TOP
            or type(document["schema"]) is not int or document["schema"] != 1
            or document["kind"] != "cumulative_visual_search_statistics"
            or document["absolute_accuracy_verified"] is not False):
        raise ValueError("unsupported training export")
    series = document["series"]
    if not isinstance(series, str) or str(uuid.UUID(series)) != series:
        raise ValueError("invalid series ID")
    rows = document["rows"]
    if not isinstance(rows, list) or len(rows) > len(KEYS):
        raise ValueError("invalid rows")
    values = {key: (0,) * len(METRICS) for key in KEYS}
    seen = set()
    for row in rows:
        if not isinstance(row, dict) or set(row) != ROW:
            raise ValueError("unexpected row fields")
        key = (row["provisional"], row["method"])
        if type(key[0]) is not bool or not isinstance(key[1], str) or key not in values or key in seen:
            raise ValueError("invalid or duplicate strategy row")
        seen.add(key)
        nums = tuple(row[m] for m in METRICS)
        if any(type(n) is not int or n < 0 for n in nums):
            raise ValueError("invalid counters")
        attempts = sum(nums[1:])
        if any(n > MAX_COUNT for n in nums[1:]) or nums[0] > 60000 * attempts:
            raise ValueError("invalid cumulative time or count")
        values[key] = nums
    return series, values


def load_export(path):
    with open(path, "rb") as stream:
        raw = stream.read(MAX_BYTES + 1)
    if len(raw) > MAX_BYTES:
        raise ValueError("training export too large")
    return parse_export(json.loads(raw, object_pairs_hook=unique_object))


def dominates(a, b):
    """All cumulative counters must be monotone, including duration."""
    return all(x >= y for key in KEYS for x, y in zip(a[key], b[key]))


def aggregate(exports):
    # Check every pair within a series so a divergent intermediate snapshot
    # cannot be concealed by a larger snapshot or input ordering.
    series = {}
    for key, rows in exports:
        group = series.setdefault(key, [])
        for previous in group:
            if not (dominates(rows, previous) or dominates(previous, rows)):
                raise ValueError("conflicting cumulative snapshots in one series")
        if rows not in group:
            group.append(rows)
    totals = {key: [0] * len(METRICS) for key in KEYS}
    for group in series.values():
        latest = max(group, key=lambda x: sum(sum(row) for row in x.values()))
        for key in KEYS:
            totals[key] = [a + b for a, b in zip(totals[key], latest[key])]
    return len(series), totals


def report(exports):
    count, totals = aggregate(exports)
    rows = []
    for (provisional, method), nums in totals.items():
        elapsed, miss, candidate, applied, rejected = nums
        n = miss + candidate + applied + rejected
        if not n:
            continue
        rows.append(dict(provisional=provisional, method=method, attempts=n,
                         miss=miss, candidate=candidate, visually_applied=applied,
                         application_rejected=rejected, mean_ms=round(elapsed/n, 3),
                         candidate_rate=round((candidate+applied+rejected)/n, 6),
                         visually_applied_per_attempt=round(applied/n, 6)))
    return dict(schema=1, kind="ar_training_observational_report",
                unique_series=count, attempts=sum(r["attempts"] for r in rows),
                absolute_accuracy_verified=False, deployment_authorized=False,
                note="Observational statistics only; strategy selection and multi-frame confirmation bias these rates. Independent paired replay and ground truth are required before changing production.",
                rows=rows)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("exports", nargs="+", type=pathlib.Path)
    parser.add_argument("--output", type=pathlib.Path)
    args = parser.parse_args()
    try:
        result = report(load_export(path) for path in args.exports)
        output = json.dumps(result, indent=2, allow_nan=False) + "\n"
        if args.output:
            if any(args.output.resolve() == path.resolve() for path in args.exports):
                raise ValueError("output must not overwrite an input")
            # Refuse to overwrite any existing report.
            with args.output.open("x", encoding="utf-8") as file:
                file.write(output)
        else:
            print(output, end="")
    except (ValueError, OSError, TypeError) as error:
        parser.exit(2, f"Training import failed: {error}\n")


if __name__ == "__main__":
    main()
