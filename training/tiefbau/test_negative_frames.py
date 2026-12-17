import unittest
import numpy as np
from dataset import NUM_CLASSES
from negative_frames import false_alarm_report


class NegativeFramesTest(unittest.TestCase):
    def test_per_class_threshold_and_site_denominators(self):
        pair = ("image", "mask")
        records = [(pair, "site_1", (12,)), (pair, "site_1", (12, 13)),
                   (pair, "site_2", (13,))]
        probs = np.zeros((3, 1, 2, NUM_CLASSES), dtype=np.float32)
        probs[0, 0, :, 12] = .90
        probs[1, 0, 0, 12] = .96
        probs[1, 0, 1, 13] = .84
        probs[2, 0, 0, 12] = .97  # Not a reviewed negative for class 12.
        probs[2, 0, 1, 13] = .95
        cable, duct = false_alarm_report(records, probs)
        self.assertEqual((cable["reviewed_absent_frames"], cable["reviewed_absent_sites"]), (2, 1))
        self.assertEqual((duct["reviewed_absent_frames"], duct["reviewed_absent_sites"]), (2, 2))
        self.assertEqual([x["frames_with_false_alarm"] for x in cable["thresholds"]], [2, 1])
        self.assertEqual([x["frames_with_false_alarm"] for x in duct["thresholds"]], [1, 1])

    def test_rejects_prediction_count_mismatch(self):
        with self.assertRaises(ValueError):
            false_alarm_report([(("image", "mask"), "site_1", (12,))], ())
