"""Conservative bridge from externally audited object boxes to Spatial AI policy.

Bounding boxes are detection labels, not segmentation masks. Never authorize
training, infer background labels, or approve image privacy here.
"""
import math

VEHICLE_CLASSES = frozenset({
    'car', 'excavator', 'dumptruck', 'bull_dozer', 'crane',
    'crawler_drill', 'fork_lift_truck',
})
TARGET_CLASS_ID = 20  # fahrzeug_baumaschine in classes.json


def motion_box_manifest(width, height, boxes):
    """Preserve exact geometry and known taxonomy; quarantine unknown classes."""
    if type(width) is not int or type(height) is not int or min(width, height) <= 0:
        raise ValueError('Invalid image dimensions')
    mapped, review = [], []
    for name, x1, y1, x2, y2 in boxes:
        coords = tuple(map(float, (x1, y1, x2, y2)))
        x1, y1, x2, y2 = coords
        if not all(map(math.isfinite, coords)) or not (0 <= x1 < x2 <= width and 0 <= y1 < y2 <= height):
            raise ValueError('Invalid bounding box')
        entry = {'source_class': name, 'xyxy': list(coords)}
        if name in VEHICLE_CLASSES:
            entry.update(class_id=TARGET_CLASS_ID, reference_policy='potentially_movable')
            mapped.append(entry)
        else:
            review.append(entry)
    return {
        'schema_version': 1,
        'label_type': 'bounding_box',
        'width': width, 'height': height,
        'mapped_boxes': mapped, 'unmapped_boxes': review,
        'outside_boxes': 'unlabelled',
        'training_eligible': False,
        'review_required': ['source_version', 'privacy', 'visual_label_accuracy'],
    }
