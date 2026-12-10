import unittest
from ar_optimize import optimize, evaluate
from test_replay_opencv import case
import cv2

def labels():
    return [dict(group=split+"-site",split=split,positive=p)
            for split in ("train","holdout") for p in (True,False)]

def mock(c,factor,regress=False):
    if c["positive"]:
        good=not(regress and c["split"]=="holdout" and factor!=1)
        return dict(accepted=good,correct=good,unsafe=False,error_m=.01 if good else None)
    unsafe=factor==1
    return dict(accepted=unsafe,correct=not unsafe,unsafe=unsafe,error_m=None)

class OptimizeTests(unittest.TestCase):
    def test_selects_only_on_train_and_requires_holdout(self):
        r=optimize(labels(),mock)
        self.assertEqual(.9,r["experimental_pixel_factor"])
        self.assertFalse(r["deployment_authorized"])
    def test_holdout_regression_keeps_baseline(self):
        r=optimize(labels(),lambda c,f:mock(c,f,True))
        self.assertEqual(1.,r["experimental_pixel_factor"])
        self.assertGreater(r["holdout"]["regressions"],0)
    def test_group_leakage_rejected(self):
        rows=labels()
        rows[-1]["group"]=rows[0]["group"]
        with self.assertRaises(ValueError):optimize(rows,mock)
    def test_real_synthetic_pose_checked(self):
        d=dict(group="synthetic",positive=True,trace=case(),
               truth=dict(rvec=[.02,-.04,.01],tvec=[.15,-.08,.12],control_points=[[0,0,3],[2,0,4]]))
        r=evaluate(d,1.)
        self.assertTrue(r["correct"])
        self.assertLess(r["error_m"],.05)
        d["truth"]["tvec"]=[1.,-.08,.12]
        self.assertTrue(evaluate(d,1.)["unsafe"])
    def test_real_negative_case(self):
        d=dict(group="synthetic",positive=False,trace=case(inliers=6))
        self.assertTrue(evaluate(d,.9)["correct"])
    def test_no_gain_keeps_baseline(self):
        self.assertEqual(1.,optimize(labels(),lambda c,f:mock(c,1.))["experimental_pixel_factor"])

if __name__=="__main__":unittest.main()
