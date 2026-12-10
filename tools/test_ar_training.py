"""Training import tests: synthetic statistics only."""
import unittest
from ar_training import parse_export, report, unique_object
import json

A = "12345678-0000-0000-0000-000000000001"
B = "12345678-0000-0000-0000-000000000002"


def row(miss=1, applied=0, provisional=False, method="GLOBAL"):
    return dict(provisional=provisional, method=method, miss=miss,
                candidate=0, visually_applied=applied,
                application_rejected=0, elapsed_ms_sum=20*(miss+applied))


def export(series=A, rows=None):
    return dict(schema=1, series=series, kind="cumulative_visual_search_statistics",
                absolute_accuracy_verified=False, rows=[row()] if rows is None else rows)


class TrainingTests(unittest.TestCase):
    def test_overlap_and_duplicates_are_not_counted_twice(self):
        old = parse_export(export(rows=[row(2)]))
        new = parse_export(export(rows=[row(5, 1)]))
        other = parse_export(export(B, [row(3)]))
        for order in ([old, new, old, other], [other, new, old]):
            r = report(order)
            self.assertEqual(9, r["attempts"])
            self.assertEqual(2, r["unique_series"])
            self.assertFalse(r["deployment_authorized"])

    def test_conflicting_snapshots_fail_even_with_larger_snapshot(self):
        docs = [parse_export(export(rows=[row(5, 0)])),
                parse_export(export(rows=[row(2, 1)])),
                parse_export(export(rows=[row(8, 3)]))]
        with self.assertRaises(ValueError):
            report(reversed(docs))

    def test_provisional_is_separate(self):
        r = report([parse_export(export(rows=[row(3), row(2, 1, True)]))])
        self.assertEqual(2, len(r["rows"]))
        self.assertEqual(0, r["rows"][0]["visually_applied"])
        self.assertEqual(1, r["rows"][1]["visually_applied"])
        self.assertFalse(r["absolute_accuracy_verified"])

    def test_unknown_fields_and_duplicate_rows_are_rejected(self):
        d = export()
        d["gps"] = [1, 2]
        with self.assertRaises(ValueError):
            parse_export(d)
        with self.assertRaises(ValueError):
            parse_export(export(rows=[row(), row()]))

    def test_invalid_counters_and_verified_claims_are_rejected(self):
        for v in (-1, True, 1.5, 1_000_000_001):
            r = row()
            r["miss"] = v
            with self.assertRaises(ValueError):
                parse_export(export(rows=[r]))
        d = export()
        d["absolute_accuracy_verified"] = True
        with self.assertRaises(ValueError):
            parse_export(d)

    def test_duplicate_json_keys_are_rejected(self):
        with self.assertRaises(ValueError):
            json.loads('{"schema":1,"schema":2}', object_pairs_hook=unique_object)


if __name__ == "__main__":
    unittest.main()
