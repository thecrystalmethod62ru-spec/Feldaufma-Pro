import unittest
from ar_selftest import generate,run,SCENARIOS
from ar_optimize import evaluate

class SelfTests(unittest.TestCase):
    def test_seed_reproducibility(self):
        self.assertEqual(generate(11,"noise"),generate(11,"noise"))
        self.assertNotEqual(generate(11,"noise"),generate(12,"noise"))
    def test_exact_poses_and_occlusion(self):
        for seed in range(1000,1004):
            for scenario in ("clean","occlusion"):
                self.assertTrue(evaluate(generate(seed,scenario),1.)["correct"])
    def test_degenerate_cases_are_rejected(self):
        for scenario in ("unrelated","clustered","few_features","repeated_descriptors"):
            self.assertTrue(evaluate(generate(1000,scenario),1.)["correct"],scenario)
    def test_report_and_safety_boundary(self):
        r=run(2)
        self.assertEqual(2*len(SCENARIOS),r["cases"])
        self.assertEqual(0,r["regressions"])
        self.assertFalse(r["deployment_authorized"])
        self.assertFalse(r["optimization"]["deployment_authorized"])
        self.assertEqual(2,r["scenarios"]["coherent_wrong_place"]["unsafe"])
    def test_realistic_degradation_reduces_available_correspondences(self):
        d=generate(1000,"mixed_degradation")
        self.assertEqual(28,len(d["trace"]["pixels"]))
        self.assertEqual(64,len(d["trace"]["landmarks"]))
    def test_invalid_budget(self):
        for n in (0,1,101):
            with self.assertRaises(ValueError):run(n)

if __name__=="__main__":unittest.main()
