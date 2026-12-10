"""Procedural perspective-like 2D construction scenes and exact pixel labels.
No external assets, photos, downloads or human annotation. These illustrations
are synthetic pretraining/engineering fixtures, not a real-world benchmark."""
import argparse
import json
from pathlib import Path
import numpy as np
import tensorflow as tf
from rasterize import rasterize
from dataset import NUM_CLASSES

SIZE=320
# RGB reflectance ranges overlap intentionally. Geometry and texture matter.
PALETTE=np.array([
    [155,165,175],[185,165,145],[145,145,140],[155,150,145],
    [78,79,80],[148,132,120],[143,135,118],[190,165,117],
    [110,82,58],[139,112,83],[119,89,64],[150,118,82],
    [35,35,38],[215,85,42],[45,109,175],[100,110,115],
    [80,80,82],[130,115,98],[77,78,79],[210,140,45],
    [215,162,32],[130,100,65],[68,108,52]],dtype=np.float32)

def scene(seed,style):
    r=np.random.default_rng(seed)
    n=SIZE
    mask=np.zeros((n,n),np.uint8)
    def poly(label,points):
        rasterize(mask,[(float(x),float(y)) for x,y in points],label)
    def rect(label,x,y,w,h):
        poly(label,[(x,y),(x+w,y),(x+w,y+h),(x,y+h)])
    horizon=int(r.integers(65,118))
    center=int(r.integers(105,215))
    left=int(r.integers(-70,40));right=int(r.integers(255,390))
    topw=int(r.integers(20,54))
    # Perspective-like ground, facade, curb, open excavation and visible sole.
    rect(1,0,0,n,horizon)
    for x in range(-10,n, int(r.integers(42,72))):
        rect(2,x+10,18,14,34)
    if r.random()<.7:rect(22,int(r.integers(0,55)),15,35,horizon-12)
    rect(int(r.choice([4,5,6,8])),0,horizon,n,n-horizon)
    rect(3,0,horizon,n,int(r.integers(3,9)))
    # Trench sides and bottom are mutually exclusive semantic labels.
    farL,farR=center-topw//2,center+topw//2
    nearL,nearR=left,right
    floorL,floorR=nearL+int((nearR-nearL)*.24),nearR-int((nearR-nearL)*.24)
    floorFarL,floorFarR=center-topw*.23,center+topw*.23
    y0=horizon+int(r.integers(12,40))
    poly(10,[(farL,y0),(floorFarL,y0+10),(floorL,n),(nearL,n)])
    poly(10,[(farR,y0),(nearR,n),(floorR,n),(floorFarR,y0+10)])
    poly(9,[(floorFarL,y0+10),(floorFarR,y0+10),(floorR,n),(floorL,n)])
    poly(11,[(farL-2,y0),(farL+2,y0),(nearL+5,n),(nearL-5,n)])
    poly(11,[(farR-2,y0),(farR+2,y0),(nearR+5,n),(nearR-5,n)])
    if r.random()<.65:
        poly(int(r.choice([6,7,8])),[(floorFarL,y0+12),(floorFarR,y0+12),
            (floorR,n),(floorL,n)])
    # Several utilities of varying projected width and color, with occlusion.
    count=int(r.integers(1,4))
    for j in range(count):
        label=int(r.choice([12,13,14,15]))
        fraction=(j+1)/(count+1)
        a=floorFarL+(floorFarR-floorFarL)*fraction
        b=floorL+(floorR-floorL)*fraction
        width=int(r.integers(3,13))
        poly(label,[(a-1,y0+10),(a+1,y0+10),(b+width,n),(b-width,n)])
        if r.random()<.45:
            y=int(r.integers(y0+25,n-20)); t=(y-y0-10)/(n-y0-10)
            x=a+(b-a)*t;w=max(3,width*t)
            rect(16,x-w-2,y,2*w+4,int(r.integers(5,12)))
    if r.random()<.25:rect(17,center-5,y0+8,10,20)
    if r.random()<.45:rect(18,int(r.integers(0,45)),horizon+25,20,10)
    if r.random()<.5:
        x=int(r.integers(20,270));y=int(r.integers(horizon-25,horizon+65))
        rect(19,x+4,y,8,8);rect(19,x,y+8,16,24);rect(19,x+2,y+32,5,16);rect(19,x+10,y+32,5,16)
    if r.random()<.45:
        x=int(r.integers(-15,260));y=int(r.integers(horizon-10,horizon+60))
        rect(20,x,y,56,25);rect(20,x+8,y-18,20,18)
        rect(20,x-4,y+24,64,9)
        poly(20,[(x+45,y+4),(x+65,y-28),(x+72,y-26),(x+55,y+12)])
    if r.random()<.45:rect(21,int(r.integers(0,280)),int(r.integers(horizon+10,n-15)),24,10)
    rgb=PALETTE[mask].copy()
    # Domain randomization: per-class color changes, grain, lighting and shadow.
    rgb+=r.normal(0,13,(NUM_CLASSES,3))[mask]
    yy,xx=np.mgrid[:n,:n]
    noise=r.normal(0,1,(n,n))
    texture=np.where(np.isin(mask,[6,7,8,9,10,22]),15.,4.)
    rgb+= (noise*texture)[...,None]
    joints=((xx//15+yy//11)%2)*7
    rgb+=np.where(mask==5,joints,0)[...,None]
    lighting=r.uniform(.65,1.3)*(1+r.uniform(-.25,.25)*(yy/n-.5))
    shadow=np.where(xx+float(r.uniform(-1,1))*yy>r.uniform(80,400),r.uniform(.55,.95),1.)
    rgb*= (lighting*shadow)[...,None]
    rgb+=r.uniform(-16,16,(1,1,3))
    if style=="test":
        rgb=rgb*.83+12 # separate color shift; still same procedural family
    if r.random()<.25:
        # Simulated camera blur. Label boundaries remain original geometry.
        rgb=tf.nn.avg_pool2d(rgb.astype(np.float32)[None],3,1,"SAME")[0].numpy()
    return np.clip(rgb,0,255).astype(np.uint8),mask

def generate(root,counts):
    root=Path(root);root.mkdir(parents=True,exist_ok=False)
    (root/"images").mkdir();(root/"masks").mkdir()
    rows=[];hist=np.zeros(NUM_CLASSES,np.int64)
    for split,count,base in zip(("train","val","test"),counts,(10000,50000,90000)):
        for i in range(count):
            seed=base+i
            rgb,mask=scene(seed,split)
            hist+=np.bincount(mask.ravel(),minlength=NUM_CLASSES)
            img=f"images/{split}_{seed}.png";lab=f"masks/{split}_{seed}.png"
            tf.io.write_file(str(root/img),tf.io.encode_png(rgb))
            tf.io.write_file(str(root/lab),tf.io.encode_png(mask[...,None]))
            rows.append({"image":img,"mask":lab,"split":split,"site_group":f"procedural_{seed}",
                         "commercial_training_authorized":True,"rights_record":"original procedural assets; no external source",
                         "source_type":"synthetic_2d_v1","seed":seed})
    (root/"manifest.json").write_text(json.dumps({"schema_version":1,"samples":rows},indent=2))
    print("SYNTHETIC_2D",len(rows),"images; class pixels",hist.tolist())

if __name__=="__main__":
    p=argparse.ArgumentParser();p.add_argument("output");p.add_argument("--train",type=int,default=80)
    p.add_argument("--val",type=int,default=16);p.add_argument("--test",type=int,default=16)
    a=p.parse_args()
    if min(a.train,a.val,a.test)<1 or max(a.train,a.val,a.test)>10000:p.error("counts must be 1..10000")
    generate(a.output,(a.train,a.val,a.test))
