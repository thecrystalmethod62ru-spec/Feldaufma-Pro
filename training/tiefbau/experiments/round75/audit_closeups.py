"""Verify new site isolation, all asset hashes, and visible fitting labels."""
import argparse
import hashlib
import json
from pathlib import Path
from collections import defaultdict
import numpy as np
from PIL import Image

def main():
    p=argparse.ArgumentParser()
    p.add_argument("root",type=Path)
    p.add_argument("output",type=Path)
    a=p.parse_args()
    seen=set()
    counts=defaultdict(set)
    summaries=[]
    expected={(f,s) for f in ("tee","saddle") for s in ("train","val","test")}
    fields=("image","mask","fitting_family_mask","fitting_instance_mask")
    for path in sorted(a.root.rglob("manifest.json")):
        report=json.loads((path.parent/"coverage.json").read_text())
        key=(report["family"],report["split"])
        assert key in expected
        expected.remove(key)
        manifest=json.loads(path.read_text())
        assert len(manifest["samples"])==report["rendered_independent_sites"]
        for row in manifest["samples"]:
            site=row["site_group"]
            assert site not in seen and row["split"]==key[1]
            seen.add(site)
            assert row["seed"]>=750000 and row["seed"]<772000
            fid={"tee":4,"saddle":7}[key[0]]
            assert row["target_family"]==fid
            arrays={}
            for field in fields:
                source=(path.parent/row[field]).resolve()
                assert source.is_relative_to(path.parent.resolve())
                assert hashlib.sha256(source.read_bytes()).hexdigest()==row["sha256"][field]
                with Image.open(source) as im:
                    assert im.size==(320,320)
                    arrays[field]=np.asarray(im)
            sem,f,ids=[arrays[k] for k in fields[1:]]
            assert sem.shape==f.shape==ids.shape==(320,320)
            assert np.array_equal(f!=255,ids!=255)
            assert np.all(np.isin(sem[f!=255],[12,13,14,15,16,17]))
            assert set(np.unique(ids))<={int(k) for k in row["fitting_instances"]}|{255}
            visible=[]
            for k,entry in row["fitting_instances"].items():
                m=ids==int(k)
                assert int(m.sum())==entry["visible_pixels"]
                assert np.all(f[m]==entry["family_id"])
                if entry["family_id"]==fid:
                    visible.append(int(m.sum()))
            assert max(visible,default=0)>=128
            counts[key].add(site)
        summaries.append(report)
    assert not expected, f"Missing coverage shards: {expected}"
    result={"scope":"New synthetic independent-site closeups; not real-world validation",
            "production_approved":False,"training_completed":False,"total_unique_sites":len(seen),
            "coverage":{f"{f}/{s}":len(counts[f,s]) for f in ("tee","saddle") for s in ("train","val","test")},
            "coverage_passed":all(len(counts[f,s])>=2 for f in ("tee","saddle") for s in ("train","val","test")),
            "shards":summaries}
    a.output.write_text(json.dumps(result,indent=2)+"\n")
    print(json.dumps(result,indent=2))
    if not result["coverage_passed"]:
        raise SystemExit("Insufficient independent visible target sites; no training promotion")

if __name__=="__main__":
    main()
