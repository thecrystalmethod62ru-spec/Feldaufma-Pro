import json
from pathlib import Path
import unittest

from bbox_motion_policy import motion_box_manifest, VEHICLE_CLASSES, TARGET_CLASS_ID


class MotionPolicyTest(unittest.TestCase):
    def test_existing_spatial_class_contract(self):
        classes = json.loads(Path(__file__).with_name('classes.json').read_text())['classes']
        target = next(c for c in classes if c['id'] == TARGET_CLASS_ID)
        self.assertEqual(target['name'], 'fahrzeug_baumaschine')
        self.assertEqual(target['reference_policy'], 'potentially_movable')

    def test_known_classes_are_movable_not_segmentation(self):
        result = motion_box_manifest(1920, 1080,
            [(name, 10, 20, 100, 200) for name in sorted(VEHICLE_CLASSES)])
        self.assertEqual(len(result['mapped_boxes']), 7)
        self.assertEqual(result['unmapped_boxes'], [])
        self.assertTrue(all(b['class_id'] == TARGET_CLASS_ID for b in result['mapped_boxes']))
        self.assertEqual(result['outside_boxes'], 'unlabelled')
        self.assertEqual(result['label_type'], 'bounding_box')
        self.assertFalse(result['training_eligible'])

    def test_unmapped_classes_and_empty_frames(self):
        result = motion_box_manifest(10, 10, [('pipe', 0, 0, 10, 10)])
        self.assertEqual(result['mapped_boxes'], [])
        self.assertEqual(result['unmapped_boxes'][0]['source_class'], 'pipe')
        self.assertEqual(motion_box_manifest(10, 10, [])['mapped_boxes'], [])
        self.assertFalse(motion_box_manifest(10, 10, [])['training_eligible'])

    def test_invalid_boxes(self):
        for coords in ((-1, 0, 10, 10), (0, 0, 11, 10), (1, 1, 1, 5),
                       (0, 0, float('nan'), 10), (0, 0, 10, float('inf'))):
            with self.subTest(coords=coords), self.assertRaises(ValueError):
                motion_box_manifest(10, 10, [('car', *coords)])
        with self.assertRaises(ValueError):
            motion_box_manifest(0, 10, [])


if __name__ == '__main__':
    unittest.main()
