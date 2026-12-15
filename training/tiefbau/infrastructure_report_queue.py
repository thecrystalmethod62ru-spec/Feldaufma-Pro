"""Persistent bounded discovery queue. Does not download or approve media."""
import argparse
import json
import os
from pathlib import Path

ROOT = Path(__file__).resolve().parent

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--state", type=Path, required=True)
    p.add_argument("--complete", nargs="*", default=[])
    a = p.parse_args()
    plan = json.loads((ROOT / "infrastructure_report_search_plan.json").read_text(encoding="utf-8"))
    queries = list(dict.fromkeys(q + " " + suffix for topics in plan["topics"].values()
                                 for q in topics for suffix in plan["search_suffixes"]))
    state = json.loads(a.state.read_text(encoding="utf-8")) if a.state.exists() else {"completed": []}
    done = set(state["completed"])
    pending = [q for q in queries if q not in done]
    batch = pending[:min(12, plan["limits"]["max_queries_per_run"])]
    if not set(a.complete).issubset(batch):
        p.error("Only queries in the current batch can be completed")
    done.update(a.complete)
    if a.complete:
        tmp = a.state.with_suffix(a.state.suffix + ".tmp")
        tmp.write_text(json.dumps({"completed": sorted(done)}, ensure_ascii=False, indent=2), encoding="utf-8")
        os.replace(tmp, a.state)
    print(json.dumps({"queries": [q for q in queries if q not in done][:12],
                      "completed": len(done), "total": len(queries),
                      "images_downloaded": 0, "training_eligible_count": 0}, ensure_ascii=False))

if __name__ == "__main__":
    main()
