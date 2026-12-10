"""Bounded next-round recommendations using validation only, never held-out test feedback."""
import argparse
import json
import math
from pathlib import Path
from dataset import CLASSES

FOCUS={1:"facades",2:"fixed_structures",3:"curbs",4:"asphalt",5:"paving",
       6:"gravel",7:"bedding",8:"soil",9:"trench_floor",10:"trench_walls",11:"cut_edges",
       12:"cables",13:"conduits",14:"water_pipes",15:"other_pipes",16:"fittings",
       17:"connections",18:"covers",19:"workers",20:"machines",21:"tools",22:"vegetation"}
RISK={1,2,3,18,19,20,21}
MIN_PIXELS=1000

def plan(report, budget=24):
    if not isinstance(budget,int) or isinstance(budget,bool) or not 1<=budget<=64:
        raise ValueError("Round budget must be 1..64")
    if report.get("evaluation_split")!="val":
        raise ValueError("Adaptive training requires validation-only feedback")
    if report.get("status")!="experimental_not_release_approved":
        raise ValueError("Unexpected report status")
    rows=report.get("class_metrics",[])
    expected=[(c["id"],c["name"]) for c in CLASSES["classes"]]
    if [(r.get("id"),r.get("class")) for r in rows]!=expected:
        raise ValueError("Unexpected class schema")
    ranked=[]
    for r in rows:
        k=r["id"]
        if k not in FOCUS:continue
        n=r.get("test_pixels")
        iou=r.get("iou")
        if not isinstance(n,int) or isinstance(n,bool) or n<0:
            raise ValueError("Invalid pixel support")
        if iou is not None and (not isinstance(iou,(float,int)) or not math.isfinite(iou) or not 0<=iou<=1):
            raise ValueError("Invalid IoU")
        scarce=n<MIN_PIXELS or iou is None
        weight=(1.5 if k in RISK else 1.)*(1. if scarce else 1-iou)
        ranked.append({"class_id":k,"class":r["class"],"focus":FOCUS[k],
                       "priority":round(weight,6),"reason":"insufficient_validation_support" if scarce else "validation_iou_gap",
                       "validation_pixels":n,"validation_iou":iou,"additional_train_images":0})
    ranked.sort(key=lambda x:(-x["priority"],x["class_id"]))
    # Retain general diversity: focus only half of the new images.
    focused=budget//2
    active=[r for r in ranked if r["priority"]>0][:min(6,focused)]
    for i in range(focused):
        if active:active[i%len(active)]["additional_train_images"]+=1
    chosen=[r for r in active if r["additional_train_images"]]
    return {"status":"experimental_plan_only","source":"validation_only",
            "total_new_train_images":budget,
            "general_train_images":budget-sum(r["additional_train_images"] for r in chosen),
            "focus":chosen,"production_approved":False,
            "scope":"recommendations only; independent test set must remain sealed from adaptation"}

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("report",type=Path);p.add_argument("--budget",type=int,default=24)
    a=p.parse_args()
    print(json.dumps(plan(json.loads(a.report.read_text()),a.budget),indent=2))
