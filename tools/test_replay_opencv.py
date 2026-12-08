"""Synthetic replay checks with known geometry; never use private site recordings in CI."""
import base64
import unittest
import cv2
import numpy as np
from replay_opencv import replay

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
