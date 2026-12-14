"""Render review-only contact sheets from a completed research pilot.

No detector run, no automatic labels and no export to training.
"""
import argparse
import hashlib
import io
import json
import zipfile
from pathlib import Path
from PIL import Image, ImageDraw, ImageOps
from research_utility_zip import RangeFile
from research_utility_images import metadata, MAX_PNG

def panel(image, row):
    canvas = Image.new("RGB", (640, 450), "#f4f4f4")
    view = ImageOps.contain(image, (640, 360))
    left, top = (640-view.width)//2, (360-view.height)//2
    canvas.paste(view, (left, top))
    draw = ImageDraw.Draw(canvas)
    sx, sy = view.width/image.width, view.height/image.height
    def mark(box, color, label):
        x0,y0,x1,y1=box
        if not (0<=x0<x1<=image.width and 0<=y0<y1<=image.height):
            raise ValueError("Invalid parent image coordinates")
        xy=(left+round(x0*sx),top+round(y0*sy),
            left+round(x1*sx),top+round(y1*sy))
        draw.rectangle(xy,outline=color,width=2)
        draw.text((xy[0]+2,xy[1]+2),label,fill=color,stroke_width=1,stroke_fill="black")
    for item in row["suggestions"]:
        mark(item["box_xyxy"],"#fbbf24",item["prompt"][:30])
    for region in row.get("panel_candidates",[]):
        for item in region["suggestions"]:
            mark(item["box_xyxy"],"#22d3ee",item["prompt"][:30])
    draw.text((8,367),row["site_group"]+" | "+row["pixel_sha256"][:12],fill="black")
    draw.text((8,386),row["member"][-95:],fill="black")
    draw.text((8,410),"Yellow: full image | Cyan: crop | UNREVIEWED",fill="black")
    return canvas

def run(report_path, output):
    report=json.loads(report_path.read_text())
    if (report["status"]!="unreviewed_research_visual_pilot"
        or report["production_approved"] is not False
        or report["commercial_training_authorized"] is not False):
        raise ValueError("Not a research-only pilot")
    rows=report["rows"]
    if not 1<=len(rows)<=26:
        raise ValueError("Review budget exceeded")
    files={f["name"]:f for f in metadata()["files"] if f["name"].lower().endswith(".zip")}
    output.mkdir(parents=True,exist_ok=True)
    records=[]
    for i,row in enumerate(rows):
        if row["training_eligible"] is not False or row["annotation_status"]!="unreviewed":
            raise ValueError("Unexpected approval")
        try:
            f=files[row["archive"]]
            with zipfile.ZipFile(RangeFile(f.get("downloadUrl") or f.get("download_url"),int(f["size"]))) as z:
                info=z.getinfo(row["member"])
                if not 0<info.file_size<=MAX_PNG:
                    raise ValueError("Invalid image size")
                raw=z.read(info)
            if hashlib.sha256(raw).hexdigest()!=row["source_sha256"]:
                raise ValueError("Image digest mismatch")
            with Image.open(io.BytesIO(raw)) as src:
                image=ImageOps.exif_transpose(src).convert("RGB")
            if image.size!=(row["width"],row["height"]):
                raise ValueError("Image dimensions changed")
            name=f"review-{i+1:02d}.jpg"
            panel(image,row).save(output/name,quality=90)
            records.append(dict(member=row["member"],site_group=row["site_group"],
                pixel_sha256=row["pixel_sha256"],review_image=name,training_eligible=False))
        except (OSError,ValueError,TypeError,KeyError,RuntimeError,zipfile.BadZipFile) as exc:
            records.append(dict(member=row["member"],error=str(exc)[:180],training_eligible=False))
    count=sum("review_image" in r for r in records)
    (output/"index.json").write_text(json.dumps(dict(status="unreviewed",rendered=count,
        errors=len(rows)-count,training_eligible=0,rows=records),indent=2))
    print("RESEARCH_REVIEW_SHEETS",json.dumps(dict(rendered=count,errors=len(rows)-count)))
    if count!=len(rows):
        raise RuntimeError("Incomplete review sheets")

def self_test():
    image=Image.new("RGB",(640,360),"gray")
    row=dict(site_group="test",pixel_sha256="a"*64,member="test.png",
        suggestions=[dict(prompt="pipe",box_xyxy=[10,20,80,40])],
        panel_candidates=[dict(suggestions=[dict(prompt="trench",box_xyxy=[100,100,200,200])])])
    sheet=panel(image,row)
    assert sheet.size==(640,450)
    assert sheet.getpixel((10,20))==(251,191,36)
    assert sheet.getpixel((100,100))==(34,211,238)
    print("RESEARCH_REVIEW_SHEETS_SELF_TEST_OK")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--self-test",action="store_true")
    p.add_argument("--report",type=Path)
    p.add_argument("--output",type=Path)
    a=p.parse_args()
    if a.self_test:self_test()
    elif a.report and a.output:run(a.report,a.output)
    else:p.error("report and output required")
