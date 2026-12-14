"""Site-balanced diagnostic proposals from the verified CC0 image inventory."""
import argparse
import collections
import json
import re
import zipfile
from pathlib import Path
from research_utility_zip import DATASET, RangeFile
from research_utility_images import metadata, MAX_PNG
from research_photo_panels import propose_regions
from scene_annotation import GroundingDino, decode_verified, suggest, UTILITY_PROMPTS, TRENCH_PROMPTS

MAX_PANEL_INFERENCES = 6

def inspect_panels(image, detector, remaining):
    regions = propose_regions(image)
    used = 0
    for region in regions:
        region['suggestions'] = []
        region['inference_status'] = 'not_run'
        if used >= min(1, remaining) or region['layout_hint'] != 'textured_panel_candidate':
            continue
        x0,y0,x1,y1 = region['box_xyxy']
        boxes, unknown = suggest(image.crop((x0,y0,x1,y1)), detector, tiles=False)
        for box in boxes:
            a,b,c,d = box['box_xyxy']
            box['box_xyxy'] = [a+x0,b+y0,c+x0,d+y0]
        region.update(suggestions=boxes, unmapped_phrases=unknown,
                      inference_status='unreviewed', box_coordinates='parent_image_xyxy')
        used += 1
    return regions, used


def choose(report, per_site=2, ground_truth_only=False, batch_index=0):
    if (report["source_doi"]!="10.4121/"+DATASET+".v1"
        or report["license"]!="CC0-1.0" or report["status"]!="technical_review_only"
        or report["production_approved"] is not False
        or report["commercial_training_authorized"] is not False):
        raise ValueError("Unexpected review report")
    if not 1<=per_site<=2 or type(batch_index) is not int or batch_index<0:
        raise ValueError("Pilot budget or batch index")
    selected=[]
    seen=set()
    grouped=collections.defaultdict(list)
    for archive in report["archives"]:
        rows=[r for r in archive["images"] if r["status"]=="decoded_unreviewed"
              and not r["duplicate_pixels"] and r["training_eligible"] is False]
        if ground_truth_only:
            rows=[r for r in rows if re.sub(r"[^a-z0-9]+"," ",Path(r["member"]).stem.lower()).strip()=="ground truth"]
        rows.sort(key=lambda r:(not r["full_hd"],r["member"]))
        for r in rows:
            if r["pixel_sha256"] in seen:continue
            seen.add(r["pixel_sha256"])
            grouped[archive["site_group"]].append((archive["archive"],archive["site_group"],r))
    start=batch_index*per_site
    for rows in grouped.values():
        rows.sort(key=lambda item:(not item[2]["full_hd"],item[0],item[2]["member"]))
        selected.extend(rows[start:start+per_site])
    if not selected or len(selected)>26:
        raise ValueError("Empty or excessive pilot")
    return selected

def run(report_path, model, output, ground_truth_only=False, batch_index=0):
    report=json.loads(report_path.read_text())
    selected=choose(report,ground_truth_only=ground_truth_only,batch_index=batch_index)
    files={f["name"]:f for f in metadata()["files"] if f["name"].lower().endswith(".zip")}
    detector=GroundingDino(model)
    results, errors=[], []
    panel_inferences = 0
    for archive,site,row in selected:
        try:
            f=files[archive]
            link=f.get("downloadUrl") or f.get("download_url")
            with zipfile.ZipFile(RangeFile(link,int(f["size"]))) as z:
                info=z.getinfo(row["member"])
                if info.CRC!=row["crc32"] or not 0<info.file_size<=MAX_PNG:
                    raise ValueError("Member changed or too large")
                image=decode_verified(z.read(info),row)
            boxes,unknown=suggest(image,detector,tiles=False)
            panels, used = inspect_panels(image, detector, MAX_PANEL_INFERENCES-panel_inferences)
            panel_inferences += used
            counts=collections.Counter(b["prompt"] for b in boxes)
            utilities=sum(counts[p] for p in UTILITY_PROMPTS)
            trenches=sum(counts[p] for p in TRENCH_PROMPTS)
            results.append(dict(site_group=site,archive=archive,member=row["member"],
                source_sha256=row["source_sha256"],pixel_sha256=row["pixel_sha256"],
                width=image.width,height=image.height,suggestions=boxes,unmapped_phrases=unknown,
                utility_proposals=utilities,trench_proposals=trenches, panel_candidates=panels,
                annotation_status="unreviewed",photo_type="unreviewed",training_eligible=False))
            print("RESEARCH_VISUAL_PILOT_IMAGE",json.dumps(dict(site_group=site,
                  utility_proposals=utilities,trench_proposals=trenches)),flush=True)
        except (OSError,ValueError,TypeError,KeyError,RuntimeError,zipfile.BadZipFile) as exc:
            errors.append(dict(site_group=site,member=row["member"],error=str(exc)[:180]))
    summary=dict(batch_index=batch_index,selected=len(selected),processed=len(results),errors=len(errors),
        site_groups=len({r["site_group"] for r in results}),
        utility_proposals=sum(r["utility_proposals"] for r in results),
        trench_proposals=sum(r["trench_proposals"] for r in results),
        panel_candidates=sum(len(r['panel_candidates']) for r in results),
        panel_inferences=panel_inferences,
        panel_utility_proposals=sum(b['prompt'] in UTILITY_PROMPTS for r in results for p in r['panel_candidates'] for b in p['suggestions']),
        panel_trench_proposals=sum(b['prompt'] in TRENCH_PROMPTS for r in results for p in r['panel_candidates'] for b in p['suggestions']),
        photos_visually_confirmed=0,training_eligible=0)
    output.write_text(json.dumps(dict(status="unreviewed_research_visual_pilot",
        summary=summary,rows=results,errors=errors,production_approved=False,
        commercial_training_authorized=False),indent=2))
    print("RESEARCH_VISUAL_PILOT",json.dumps(summary),flush=True)
    if not results:raise RuntimeError("No images processed")

def self_test():
    def row(member,sha,hd=True):
        return dict(member=member,pixel_sha256=sha,full_hd=hd,status="decoded_unreviewed",
            duplicate_pixels=False,training_eligible=False)
    report=dict(source_doi="10.4121/"+DATASET+".v1",license="CC0-1.0",status="technical_review_only",
        production_approved=False,commercial_training_authorized=False,archives=[
            dict(archive="1.zip",site_group="one",images=[row("a","a",False),row("b","b"),row("c","c")]),
            dict(archive="2.zip",site_group="two",images=[row("b","b"),row("d","d")])])
    assert [r["pixel_sha256"] for _,_,r in choose(report)]==["b","c","d"]
    assert [r["pixel_sha256"] for _,_,r in choose(report,batch_index=1)]==["a"]
    for invalid in (-1,2):
        try:
            choose(report,batch_index=invalid)
        except ValueError:
            pass
        else:
            raise AssertionError("Invalid or exhausted batch accepted")
    shared_site=dict(report,archives=report["archives"]+[dict(archive="3.zip",site_group="one",images=[row("e","e")])])
    first=choose(shared_site)
    second=choose(shared_site,batch_index=1)
    assert len([r for _,site,r in first if site=="one"])==2
    assert {r["pixel_sha256"] for _,_,r in first}.isdisjoint(r["pixel_sha256"] for _,_,r in second)
    assert {r["pixel_sha256"] for _,_,r in first+second}=={"a","b","c","d","e"}
    assert not any("survey_map" in r["member"] for _,_,r in choose(dict(report,archives=[dict(archive="1.zip",site_group="one",images=[row("site/ground-truth.png","gt"),row("site/survey_map.png","map")])]),ground_truth_only=True))
    from PIL import Image
    assert inspect_panels(Image.new("RGB",(640,360),"white"), None, 6)==([],0)
    from unittest.mock import patch
    # Nonzero crop origin; one textured panel must not consume the entire
    # per-run budget or silently become an approved training annotation.
    def fixture_regions(_):
        return [dict(box_xyxy=[20,20,120,120], layout_hint="other_panel_candidate",
                     training_eligible=False, annotation_status="unreviewed"),
                dict(box_xyxy=[150,40,350,240], layout_hint="textured_panel_candidate",
                     training_eligible=False, annotation_status="unreviewed"),
                dict(box_xyxy=[370,40,570,240], layout_hint="textured_panel_candidate",
                     training_eligible=False, annotation_status="unreviewed")]
    sample=Image.new("RGB",(640,360),"gray")
    def fake_suggest(crop, detector, tiles):
        assert crop.size==(200,200) and tiles is False
        return [dict(prompt="pipe", box_xyxy=[5,10,195,190], score=.8)], 1
    with patch(__name__+".propose_regions", side_effect=fixture_regions), \
         patch(__name__+".suggest", side_effect=fake_suggest) as inference:
        panels, used=inspect_panels(sample, None, 6)
        assert used==1 and inference.call_count==1
        assert panels[0]["inference_status"]=="not_run"
        assert panels[1]["suggestions"][0]["box_xyxy"]==[155,50,345,230]
        assert panels[1]["box_coordinates"]=="parent_image_xyxy"
        assert panels[1]["unmapped_phrases"]==1
        assert panels[2]["inference_status"]=="not_run"
        assert all(p["training_eligible"] is False and
                   p["annotation_status"]=="unreviewed" for p in panels)
        exhausted, used=inspect_panels(sample, None, 0)
        assert used==0 and inference.call_count==1
        assert all(p["inference_status"]=="not_run" and not p["suggestions"]
                   for p in exhausted)
    print("RESEARCH_VISUAL_SELECTION_SELF_TEST_OK")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--self-test",action="store_true")
    for arg in ("report","model","output"):p.add_argument("--"+arg,type=Path)
    p.add_argument("--ground-truth-only",action="store_true")
    p.add_argument("--batch-index",type=int,default=0,help="Zero-based, non-overlapping site-balanced pilot batch")
    a=p.parse_args()
    if a.self_test:self_test()
    elif a.report and a.model and a.output:run(a.report,a.model,a.output,a.ground_truth_only,a.batch_index)
    else:p.error("report, model and output required")
