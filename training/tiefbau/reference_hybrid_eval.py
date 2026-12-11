"""Experimental ORB-first neural fallback. No Android or map writes.

Only the existing, independent metric gates may nominate a pose. Ground truth
is read after selection for scoring, never to choose which backend to invoke.
"""
import argparse
import hashlib
import json
from pathlib import Path
import time
import unittest

import numpy as np
from reference_challenge_eval import load
from reference_metric_eval import (
    DiskLightGlue, DEPTH_PROFILES, fit, perturb_depth, calibration_audit, match_audit,
)


class LazyNeural:
    def __init__(self):
        self.model = None

    def __call__(self, a, b):
        if self.model is None:
            self.model = DiskLightGlue()
        return self.model(a, b)


def recover(orb, neural):
    """Call the second backend only if the first produced no verified candidate.

    The return values remain experimental candidates, not an AR registration.
    A rejected pose is deliberately never returned as the selected pose.
    """
    attempts = {}
    report, pose = orb()
    attempts["orb"] = report
    if report["candidate"] and pose is not None:
        return "orb", pose, attempts
    report, pose = neural()
    attempts["disk_lightglue"] = report
    if report["candidate"] and pose is not None:
        return "disk_lightglue", pose, attempts
    return "abstain", None, attempts



def consensus(orb, neural, tolerance=.05):
    """Experimental cross-backend agreement, not absolute accuracy proof."""
    if not 0<tolerance<=.05:
        raise ValueError("Invalid spatial tolerance")
    reports={}
    poses={}
    for name, run in (("orb",orb),("disk_lightglue",neural)):
        report,pose=run()
        reports[name]=report
        if not report["candidate"] or pose is None:
            continue
        center,rotation=map(np.asarray,pose)
        if (center.shape!=(3,) or rotation.shape!=(3,3)
                or not np.isfinite(center).all() or not np.isfinite(rotation).all()
                or not np.allclose(rotation.T@rotation,np.eye(3),atol=1e-5)
                or abs(np.linalg.det(rotation)-1)>1e-5):
            continue
        poses[name]=(center,rotation)
    result=dict(passed=False,reason="backend_support_missing",max_probe_disagreement_m=None)
    if len(poses)!=2:
        return "abstain",None,reports,result
    probes=np.array([[0.,0.,0.]]+[[x*d,0.,d] for d in (1.,5.,10.) for x in (-.5,0.,.5)])
    a,A=poses["orb"];b,B=poses["disk_lightglue"]
    delta=float(np.max(np.linalg.norm(a+probes@A.T-b-probes@B.T,axis=1)))
    result.update(max_probe_disagreement_m=delta,passed=delta<=tolerance,
                  reason="agreement" if delta<=tolerance else "backend_disagreement")
    return ("orb",poses["orb"],reports,result) if result["passed"] else ("abstain",None,reports,result)


def score(pose, row, tolerance):
    if pose is None:
        return dict(translation_error_m=None, max_probe_error_m=None, within_tolerance=None)
    center, rotation = pose
    truth = np.asarray(row["camera_location_m"])
    truth_rotation = np.asarray(row["camera_to_world_cv"])
    translation = float(np.linalg.norm(center-truth))
    errors = [float(np.linalg.norm(center+rotation@p-truth-truth_rotation@p))
              for distance in (1., 5., 10.)
              for p in (np.array([0.,0.,distance]),
                        np.array([-.5*distance,0.,distance]),
                        np.array([.5*distance,0.,distance]))]
    maximum = max(errors)
    return dict(translation_error_m=translation, max_probe_error_m=maximum,
                within_tolerance=bool(np.isfinite(translation) and np.isfinite(maximum)
                                      and max(translation, maximum)<=tolerance))


def evaluate(manifest, tolerance=.05, require_consensus=False):
    if not 0<tolerance<=.05:
        raise ValueError("Invalid spatial tolerance")
    root=Path(manifest).resolve().parent
    data=json.loads(Path(manifest).read_text())
    if data["status"]!="experimental_reference_challenges" or data["production_approved"] is not False:
        raise ValueError("Unexpected manifest")
    groups={}
    for row in data["images"]:
        group=groups.setdefault(row["case"],{})
        if row["variant"] in group:
            raise ValueError("Duplicate variant")
        group[row["variant"]]=row
    model=LazyNeural()
    results=[]
    for case,group in sorted(groups.items()):
        if set(group)!={"reference","revisit","decoy"}:
            raise ValueError("Missing variants")
        ref=group["reference"]
        a=load(root,ref)
        source=ref["reference_xyz"]
        path=(root/source["file"]).resolve()
        if not path.is_relative_to(root) or hashlib.sha256(path.read_bytes()).hexdigest()!=source["sha256"]:
            raise ValueError("Reference depth digest mismatch")
        with np.load(path,allow_pickle=False) as archive:
            xyz,valid=archive["xyz"],archive["valid"]
        if xyz.shape!=a.shape+(3,) or valid.shape!=a.shape or not np.isfinite(xyz).all() or int(valid.sum())!=source["stable_pixels"]:
            raise ValueError("Invalid reference depth")
        calibration=calibration_audit(xyz,valid,ref)
        for profile in DEPTH_PROFILES:
            points,mask=perturb_depth(xyz,valid,ref["camera_location_m"],profile,int(ref["site_id"])+71)
            for variant in ("revisit","decoy"):
                row=group[variant]
                if row["site_id"]!=ref["site_id"] or row["stable_geometry_sha256"]!=ref["stable_geometry_sha256"]:
                    raise ValueError("Site geometry changed")
                b=load(root,row)
                K=np.asarray(row["intrinsics"],np.float64)
                if K.shape!=(3,3) or not np.isfinite(K).all() or min(K[0,0],K[1,1])<=0:
                    raise ValueError("Invalid intrinsics")
                audits={}
                def attempt(name,backend):
                    audit={}
                    start=time.perf_counter()
                    report,pose=fit(a,b,points,mask,K,tolerance,backend,audit)
                    report["total_backend_ms"]=(time.perf_counter()-start)*1000
                    audits[name]=audit
                    return report,pose
                orb=lambda:attempt("orb",None)
                neural=lambda:attempt("disk_lightglue",model)
                agreement=None
                if require_consensus:
                    selected,pose,attempts,agreement=consensus(orb,neural,tolerance)
                else:
                    selected,pose,attempts=recover(orb,neural)
                # Ground-truth diagnostics only after candidate selection.
                for name,report in attempts.items():
                    report["match_audit"]=match_audit(a,b,audits[name],ref,row)
                results.append(dict(case=case,variant=variant,depth_profile=profile,
                    selected_backend=selected,attempts=attempts,backend_agreement=agreement,calibration_audit=calibration,
                    **score(pose,row,tolerance)))
    summary={}
    for profile in DEPTH_PROFILES:
        rows=[r for r in results if r["depth_profile"]==profile]
        selected=[r for r in rows if r["selected_backend"]!="abstain"]
        summary[profile]=dict(pairs=len(rows),
            orb_selected=sum(r["selected_backend"]=="orb" for r in rows),
            neural_attempted=sum("disk_lightglue" in r["attempts"] for r in rows),
            neural_selected=sum(r["selected_backend"]=="disk_lightglue" for r in rows),
            correct=sum(r["within_tolerance"] is True for r in selected),
            false_accepts=sum(r["within_tolerance"] is not True for r in selected),
            abstentions=len(rows)-len(selected))
    return dict(status="experimental_cross_backend_consensus" if require_consensus else "experimental_orb_first_fallback",production_approved=False,
                tolerance_m=tolerance,profiles=summary,pairs=results)


class PolicyTest(unittest.TestCase):
    def test_consensus_rejects_missing_backend(self):
        pose=(np.zeros(3),np.eye(3))
        route,selected,reports,agreement=consensus(lambda:({"candidate":True},pose),
                                                  lambda:({"candidate":False},pose))
        self.assertEqual(route,"abstain")
        self.assertIsNone(selected)
        self.assertFalse(agreement["passed"])
        self.assertEqual(len(reports),2)

    def test_consensus_rejects_small_angle_at_distance(self):
        theta=.01
        rot=np.array([[np.cos(theta),0,np.sin(theta)],[0,1,0],[-np.sin(theta),0,np.cos(theta)]])
        a=(np.zeros(3),np.eye(3));b=(np.zeros(3),rot)
        route,selected,_,agreement=consensus(lambda:({"candidate":True},a),
                                            lambda:({"candidate":True},b))
        self.assertEqual(route,"abstain")
        self.assertIsNone(selected)
        self.assertGreater(agreement["max_probe_disagreement_m"],.05)

    def test_consensus_accepts_close_valid_poses(self):
        a=(np.zeros(3),np.eye(3));b=(np.array([.02,0,0]),np.eye(3))
        route,selected,_,agreement=consensus(lambda:({"candidate":True},a),
                                            lambda:({"candidate":True},b))
        self.assertEqual(route,"orb")
        self.assertTrue(agreement["passed"])
        self.assertTrue(np.array_equal(selected[0],a[0]))

    def test_orb_success_skips_neural(self):
        def forbidden():
            self.fail("Neural backend must not run")
        route,pose,attempts=recover(lambda:({"candidate":True},object()),forbidden)
        self.assertEqual(route,"orb")
        self.assertEqual(set(attempts),{"orb"})
        self.assertIsNotNone(pose)

    def test_fallback_only_after_rejection(self):
        route,pose,attempts=recover(lambda:({"candidate":False},object()),
                                    lambda:({"candidate":True},object()))
        self.assertEqual(route,"disk_lightglue")
        self.assertEqual(list(attempts),["orb","disk_lightglue"])
        self.assertIsNotNone(pose)

    def test_two_rejections_never_return_pose(self):
        route,pose,attempts=recover(lambda:({"candidate":False},object()),
                                    lambda:({"candidate":False},object()))
        self.assertEqual(route,"abstain")
        self.assertIsNone(pose)

    def test_missing_pose_cannot_be_selected(self):
        route,pose,_=recover(lambda:({"candidate":True},None),
                             lambda:({"candidate":True},None))
        self.assertEqual(route,"abstain")
        self.assertIsNone(pose)


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("manifest",type=Path,nargs="?")
    parser.add_argument("output",type=Path,nargs="?")
    parser.add_argument("--self-test",action="store_true")
    parser.add_argument("--require-consensus",action="store_true")
    args=parser.parse_args()
    if args.self_test:
        suite=unittest.defaultTestLoader.loadTestsFromTestCase(PolicyTest)
        if not unittest.TextTestRunner(verbosity=2).run(suite).wasSuccessful():
            raise SystemExit(1)
    else:
        if args.manifest is None or args.output is None:
            parser.error("manifest and output required")
        report=evaluate(args.manifest,require_consensus=args.require_consensus)
        args.output.write_text(json.dumps(report,indent=2))
        print(json.dumps(report["profiles"],indent=2))
