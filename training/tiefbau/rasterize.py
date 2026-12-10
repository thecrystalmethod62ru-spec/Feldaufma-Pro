import numpy as np
from dataset import CLASSES, IGNORE

def rasterize(mask, polygon, label):
    """Fill at pixel centers with even-odd rule. Later polygons may overwrite."""
    if len(polygon)<3:
        raise ValueError("At least three vertices")
    if label!=IGNORE and not 0<=label<len(CLASSES["classes"]):
        raise ValueError("Invalid class")
    h,w=mask.shape
    for y in range(max(0,int(min(p[1] for p in polygon))),min(h,int(max(p[1] for p in polygon))+1)):
        line=y+.5
        intersections=[]
        for a,b in zip(polygon,polygon[1:]+polygon[:1]):
            if (a[1]<=line<b[1]) or (b[1]<=line<a[1]):
                intersections.append(a[0]+(line-a[1])*(b[0]-a[0])/(b[1]-a[1]))
        intersections.sort()
        for a,b in zip(intersections[::2],intersections[1::2]):
            lo=max(0,int(np.ceil(a-.5))); hi=min(w,int(np.ceil(b-.5)))
            if hi>lo: mask[y,lo:hi]=label

