"""Frame-level false alarms only on explicitly reviewed utility absence."""
import numpy as np
from dataset import CLASSES

THRESHOLDS = (.85, .95)


def false_alarm_report(records, predictions):
    """Match predictions to validated (pair, site, absent IDs) records in order."""
    counts = {}
    for (_, site, absent), probs in zip(records, predictions, strict=True):
        winner = probs.argmax(axis=-1)
        confidence = probs.max(axis=-1)
        for cid in absent:
            sites, frames = counts.setdefault(cid, (set(), []))
            sites.add(site)
            support = confidence[winner == cid]
            frames.append(support.max() if support.size else probs.dtype.type(0))
    return [
        {"id": cid, "class": CLASSES["classes"][cid]["name"],
         "reviewed_absent_frames": len(frames), "reviewed_absent_sites": len(sites),
         "thresholds": [{"confidence_threshold": t,
                         "frames_with_false_alarm": sum(int(f >= type(f)(t)) for f in frames)}
                        for t in THRESHOLDS]}
        for cid, (sites, frames) in sorted(counts.items())
    ]
