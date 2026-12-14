"""Conservative crop hints for composite utility-survey figures.

White gutters and photographic texture are weak layout cues, not labels.
Never approve a crop or classify it as a photograph automatically.
"""
import math
from PIL import Image, ImageFilter

MAX_REGIONS = 12


def gutters(image, axis):
    """Return interior, mostly white bands in normalized thumbnail coordinates."""
    w, h = image.size
    length, across = (w,h) if axis == 0 else (h,w)
    if length < 60 or across < 60:
        return []
    p = image.load()
    white = []
    for i in range(length):
        n = 0
        for j in range(across):
            r,g,b = p[i,j] if axis == 0 else p[j,i]
            n += min(r,g,b) >= 244
        white.append(n/across >= .985)
    bands = []
    start = None
    for i, blank in enumerate(white+[False]):
        if blank and start is None:
            start = i
        elif not blank and start is not None:
            if i-start >= 3 and start >= length*.10 and i <= length*.90:
                bands.append((start,i))
            start = None
    return bands


def intervals(length,bands):
    result=[]; start=0
    for lo,hi in bands:
        if lo-start >= length*.12:
            result.append((start,lo))
        start=hi
    if length-start >= length*.12:
        result.append((start,length))
    return result


def texture_metrics(image):
    small=image.copy()
    small.thumbnail((192,192),Image.Resampling.LANCZOS)
    n=small.width*small.height
    px=list(small.getdata())
    colored=sum(max(p)-min(p)>=18 and min(p)<235 for p in px)/n
    white=sum(min(p)>=244 for p in px)/n
    lum=small.convert("L")
    entropy=lum.entropy()
    edges=lum.filter(ImageFilter.FIND_EDGES)
    # Exclude artificial filter borders.
    if min(edges.size)>2:
        edges=edges.crop((1,1,edges.width-1,edges.height-1))
    edge_fraction=sum(v>=24 for v in edges.getdata())/(edges.width*edges.height)
    return dict(colored_fraction=round(colored,4),white_fraction=round(white,4),
                luminance_entropy=round(entropy,4),edge_fraction=round(edge_fraction,4))


def propose_regions(image):
    rgb=image.convert("RGB")
    thumb=rgb.copy()
    thumb.thumbnail((512,512),Image.Resampling.LANCZOS)
    w,h=thumb.size
    if min(w,h)<60:
        return []
    xbands,ybands=gutters(thumb,0),gutters(thumb,1)
    # Avoid pretending that every textured part of a page is a photo.
    if not (xbands or ybands):
        return []
    xi,yi=intervals(w,xbands),intervals(h,ybands)
    if len(xi)*len(yi)>MAX_REGIONS:
        return []
    result=[]
    for y0,y1 in yi:
        for x0,x1 in xi:
            box=[math.ceil(x0*rgb.width/w),math.ceil(y0*rgb.height/h),
                 math.floor(x1*rgb.width/w),math.floor(y1*rgb.height/h)]
            if min(box[2]-box[0],box[3]-box[1])<96:
                continue
            crop=rgb.crop(box)
            m=texture_metrics(crop)
            hint=(m["colored_fraction"]>=.12 and m["white_fraction"]<=.55
                  and m["luminance_entropy"]>=4 and m["edge_fraction"]>=.06)
            result.append(dict(box_xyxy=box,metrics=m,
                layout_hint="textured_panel_candidate" if hint else "other_panel_candidate",
                visual_type="unreviewed",annotation_status="unreviewed",training_eligible=False))
    return result


def self_test():
    from PIL import ImageDraw
    # Deliberately artificial fixture; it is not evidence of real-world accuracy.
    image=Image.new("RGB",(640,360),"white")
    draw=ImageDraw.Draw(image)
    draw.rectangle((0,0,303,359),fill=(160,100,60))
    for y in range(0,360,3):
        for x in range(0,303,3):
            v=(x*13+y*7)%180
            draw.rectangle((x,y,min(303,x+2),min(359,y+2)),fill=(v+60,v//2+20,v//3+10))
    draw.rectangle((336,0,639,359),fill=(248,248,248))
    draw.rectangle((370,40,600,300),outline=(10,10,10),width=3)
    boxes=propose_regions(image)
    assert len(boxes)==2
    assert boxes[0]["box_xyxy"][2] <= boxes[1]["box_xyxy"][0]
    assert all(r["training_eligible"] is False for r in boxes)
    assert propose_regions(Image.new("RGB",(640,360),"white"))==[]
    print("RESEARCH_PHOTO_PANEL_SELF_TEST_OK")


if __name__=="__main__":
    import argparse
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--self-test",action="store_true")
    args=parser.parse_args()
    if args.self_test:self_test()
    else:parser.error("--self-test required; import propose_regions for verified images")
