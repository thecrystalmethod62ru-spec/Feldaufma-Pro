"""Synthetic replay checks with known geometry; never use private site recordings in CI."""
import base64
import unittest
import cv2
import numpy as np
from replay_opencv import replay, compare, reprojection_scale

def case(inliers=35, total=35, clustered=False):
    rng = np.random.default_rng(42)
    xyz = rng.uniform([-1.8, -1.3, 3.0], [1.8, 1.3, 6.0], (total, 3)).astype(np.float32)
    if clustered:
        xyz[:, :2] *= .005
    k = np.array([[800.,0.,640.],[0.,800.,480.],[0.,0.,1.]])
    uv, _ = cv2.projectPoints(xyz, np.array([.02,-.04,.01]), np.array([.15,-.08,.12]), k, None)
    uv = uv.reshape(-1,2)
    if inliers < total:
        uv[inliers:] = rng.uniform([0,0],[1280,960],(total-inliers,2))
    des = rng.integers(0,256,(total,32),dtype=np.uint8)
    encoded = base64.b64encode(des.tobytes()).decode("ascii")
    return {"schema":1,"landmarks":xyz.tolist(),"pixels":uv.tolist(),
            "reference_descriptors":encoded,"current_descriptors":encoded,"intrinsics":k.ravel().tolist()}

class ReplayTests(unittest.TestCase):
    def setUp(self):
        cv2.setRNGSeed(42)

    def test_focal_scaling_is_bounded(self):
        for focal, expected in [(438,1),(876,2),(1314,3),(2000,3)]:
            k = np.diag([float(focal),float(focal),1.])
            self.assertAlmostEqual(expected, reprojection_scale(k))

    def test_same_angular_scene_at_three_resolutions(self):
        original = case()
        rng = np.random.default_rng(99)
        uv = np.array(original["pixels"]) + rng.normal(0,.8,(35,2))
        for factor in (438/800,876/800,1314/800):
            d = dict(original)
            k = np.array(original["intrinsics"]).reshape(3,3)
            k[:2] *= factor
            d["intrinsics"] = k.ravel().tolist()
            d["pixels"] = (uv*factor).tolist()
            cv2.setRNGSeed(42)
            self.assertIn("candidate 35/35",replay(d))

    def test_compare_report_keeps_paired_inputs_and_negative_cases(self):
        records = [case(),case(inliers=6),case(clustered=True)]
        report = compare(records)
        self.assertEqual(3,report["summary"]["frames"])
        self.assertEqual(1,report["summary"]["angular_accepted"])
        self.assertEqual(1,report["summary"]["fixed_pixels_accepted"])
        self.assertEqual(0,report["summary"]["regressed"])

    def test_recorded_global_reverse_matches_are_used(self):
        d = case()
        d["schema"] = 2
        d["global_reverse"] = [-1]*35
        self.assertEqual("ORB 0/12",replay(d))
        d["global_reverse"] = list(range(35))
        self.assertIn("candidate 35/35",replay(d))

    def test_detector_shadow_is_paired_and_does_not_change_baseline(self):
        d = case(inliers=6)
        d["timestamp_ns"] = 123
        d["detector_shadow"] = dict(case(),timestamp_ns=123,fast_threshold=8)
        report = compare([d])["summary"]
        self.assertEqual(0,report["angular_accepted"])
        self.assertEqual(1,report["detector_pairs"])
        self.assertEqual(1,report["detector_shadow_accepted"])
        d["detector_shadow"]["timestamp_ns"] = 124
        with self.assertRaises(ValueError):
            compare([d])

    def test_exact_pose(self):
        result = replay(case())
        self.assertIn("candidate 35/35",result)
        self.assertIn("frames=3",result)

    def test_marginal_consensus(self):
        result = replay(case(inliers=15))
        self.assertIn("candidate 15/35",result)
        self.assertIn("frames=4",result)

    def test_insufficient_consensus(self):
        self.assertNotIn("candidate",replay(case(inliers=6)))

    def test_clustered_geometry(self):
        self.assertNotIn("candidate",replay(case(clustered=True)))

    def test_descriptor_count_mismatch(self):
        d=case()
        d["pixels"].pop()
        self.assertEqual("Invalid features",replay(d))

    def test_unknown_schema(self):
        d=case()
        d["schema"]=99
        with self.assertRaises(ValueError):
            replay(d)

if __name__ == "__main__":
    unittest.main()
