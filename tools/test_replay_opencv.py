"""Synthetic replay checks with known geometry; never use private site recordings in CI."""
import base64
import unittest
import cv2
import numpy as np
from replay_opencv import replay, compare, reprojection_scale, replay_gate, recorded_transform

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

    def test_recorded_gate_geometry_and_confirmation(self):
        def frame(i, shift=0.):
            return dict(frame=i, frame_timestamp_ns=i*200_000_000,
                        registration_generation=1, map_revision=1,
                        route=[[0.,0.,0.],[2.,0.,0.]], gate_verified=False,
                        accepted=True, inliers=20, matches=30,
                        rvec=[0.,0.,0.], tvec=[0.,0.,0.],
                        camera_translation=[shift,0.,0.],
                        camera_quaternion=[0.,0.,0.,1.])
        good = replay_gate([frame(1),frame(2,.01),frame(3,.02)])
        self.assertEqual(1,good["verified"])
        bad = replay_gate([frame(1),frame(2,.06),frame(3,.01)])
        self.assertEqual(0,bad["verified"])
        self.assertEqual("geometry",bad["details"][1]["decision"])
        missing = frame(2)
        del missing["route"]
        self.assertEqual(0,replay_gate([frame(1),missing,frame(3)])["verified"])
        changed = frame(3)
        changed["map_revision"] = 2
        self.assertEqual(0,replay_gate([frame(1),frame(2),changed])["verified"])

    def test_recorded_transform_inverts_opencv_camera_convention(self):
        d = dict(rvec=[0.,0.,0.],tvec=[1.,2.,3.],
                 camera_quaternion=[0.,0.,0.,1.],camera_translation=[4.,5.,6.])
        t,r = recorded_transform(d)
        np.testing.assert_allclose(r,np.diag([1.,-1.,-1.]))
        np.testing.assert_allclose(t,[5.,3.,3.])

    def test_workspace_replay_tracks_cumulative_error_across_missing_observations(self):
        def row(i, drift, yaw=0, anchor=1):
            t = [20.,1.,-3.]
            q = [0.,np.sin(yaw/2),0.,np.cos(yaw/2)]
            d = dict(event="workspace",frame_timestamp_ns=i,registration_generation=1,
                     map_revision=1,anchor=anchor,route=[[0,0,0],[1000,1,0]],
                     raw_translation=t,raw_quaternion=q)
            if drift is not None:
                d.update(visual_translation=[20+drift*np.cos(yaw),1,-3-drift*np.sin(yaw)],
                         visual_quaternion=q)
            return d
        report = compare([row(1,0),row(2,.02),row(3,None),row(4,.04,1),
                          row(4,.9),row(5,.06,2),row(6,.03,2,2)])
        observations = report["workspace"]["details"]
        self.assertEqual(0,report["summary"]["frames"])
        self.assertEqual(1,report["workspace"]["over_target"])
        self.assertAlmostEqual(4,observations[3]["baseline_change_cm"])
        self.assertAlmostEqual(6,observations[4]["baseline_change_cm"])
        self.assertEqual(0,observations[5]["baseline_change_cm"])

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
