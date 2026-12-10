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
    def oriented(label,x,y,points,angle=0.):
        c,si=np.cos(angle),np.sin(angle)
        poly(label,[(x+u*c-v*si,y+u*si+v*c) for u,v in points])
    def oval(label,x,y,rx,ry,angle=0.):
        oriented(label,x,y,[(rx*np.cos(t),ry*np.sin(t))
                            for t in np.linspace(0,2*np.pi,24,endpoint=False)],angle)
    horizon=int(r.integers(65,118))
    center=int(r.integers(65,255))
    near_center=int(r.integers(65,255))
    span=int(r.integers(120,390))
    left=near_center-span//2;right=near_center+span//2
    topw=int(r.integers(18,80))
    # Perspective-like ground, facade, curb, open excavation and visible sole.
    rect(1,0,0,n,horizon)
    if r.random()<.45:
        rect(0,0,0,n,int(r.integers(12,35)))  # unclassified sky/background
    for x in range(-10,n, int(r.integers(42,72))):
        rect(2,x+10,18,int(r.integers(8,24)),int(r.integers(20,42)))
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
        # Partial bedding leaves independently visible trench bottom.
        t=r.uniform(.15,.65)
        by=y0+10+(n-y0-10)*t
        bl=floorFarL+(floorL-floorFarL)*t
        br=floorFarR+(floorR-floorFarR)*t
        poly(int(r.choice([6,7,8])),[(bl,by),(br,by),(floorR,n),(floorL,n)])
    # Several utilities of varying projected width and color, with occlusion.
    count=int(r.integers(0,5))
    for j in range(count):
        label=int(r.choice([12,13,14,15]))
        fraction=(j+1)/(count+1)
        a=floorFarL+(floorFarR-floorFarL)*fraction
        b=floorL+(floorR-floorL)*fraction
        width=int(r.integers(2,7) if label==12 else r.integers(5,19))
        poly(label,[(a-1,y0+10),(a+1,y0+10),(b+width,n),(b-width,n)])
        if r.random()<.65:
            y=int(r.integers(y0+25,n-20)); t=(y-y0-10)/(n-y0-10)
            x=a+(b-a)*t;w=max(3,width*t)
            length=float(r.uniform(5,18))
            angle=-np.arctan2(b-a,n-y0-10)
            # Sleeve with flared ends, aligned with the projected utility.
            oriented(16,x,y,[(-w-3,-length/2),(w+3,-length/2),
                (w+1,-length/4),(w+1,length/4),(w+3,length/2),
                (-w-3,length/2),(-w-1,length/4),(-w-1,-length/4)],angle)
    # Closed or not-yet-excavated scenes must not contain visible buried utilities.
    if r.random()<.18:
        rect(int(r.choice([4,5,6,8])),0,horizon+9,n,n-horizon-9)
    elif r.random()<.60:
        # Visible service branch near the excavation, not proof of function.
        y=int(r.integers(y0+18,n-30)); t=(y-y0-10)/(n-y0-10)
        x=floorFarL+(floorL-floorFarL)*t
        length=float(r.uniform(12,40));w=float(r.uniform(3,8))
        oriented(17,x,y,[(-length/2,-w),(length/2,-w),(length/2,w),
            (w,w),(w,2.4*w),(-w,2.4*w),(-w,w),(-length/2,w)],r.uniform(-.6,.6))
    if r.random()<.70:
        # Place manhole covers only on visible ground, outside the trench.
        ground=np.argwhere(np.isin(mask,[4,5,6,8]) &
                           (np.arange(n)[:,None]>horizon+20))
        if len(ground):
            y,x=ground[int(r.integers(len(ground)))]
            rx=float(r.uniform(8,24));ry=rx*r.uniform(.35,.8)
            old=mask.copy()
            oval(18,x,y,rx,ry,r.uniform(-.2,.2))
            invalid=(mask==18)&~np.isin(old,[4,5,6,8,18])
            mask[invalid]=old[invalid]
    if r.random()<.5:
        x=int(r.integers(20,270));y=int(r.integers(horizon-25,horizon+65))
        rect(19,x+4,y,8,8);rect(19,x,y+8,16,24);rect(19,x+2,y+32,5,16);rect(19,x+10,y+32,5,16)
    if r.random()<.45:
        x=int(r.integers(-15,260));y=int(r.integers(horizon-10,horizon+60))
        rect(20,x,y,56,25);rect(20,x+8,y-18,20,18)
        rect(20,x-4,y+24,64,9)
        poly(20,[(x+45,y+4),(x+65,y-28),(x+72,y-26),(x+55,y+12)])
    if r.random()<.80:
        # Varied movable items: shovel, crate or small equipment.
        for _ in range(int(r.integers(1,4))):
            x=int(r.integers(15,305));y=int(r.integers(horizon+10,n-15))
            angle=float(r.uniform(-np.pi,np.pi));scale=float(r.uniform(.6,1.6))
            shape=int(r.integers(0,3))
            points=([(-2,-24),(2,-24),(2,8),(8,8),(9,20),
                     (0,25),(-9,20),(-8,8),(-2,8)] if shape==0 else
                    [(-14,-9),(14,-9),(14,9),(-14,9)] if shape==1 else
                    [(-12,-7),(12,-7),(12,7),(4,7),(4,19),
                     (-4,19),(-4,7),(-12,7)])
            oriented(21,x,y,[(u*scale,v*scale) for u,v in points],angle)
    rgb=PALETTE[mask].copy()
    # Domain randomization: per-class color changes, grain, lighting and shadow.
    rgb+=r.normal(0,13,(NUM_CLASSES,3))[mask]
    # Several utilities can share a material/color; color is not proof of type.
    if r.random()<.55:
        pipe_color=np.array(r.choice([[48,49,52],[115,116,112],[190,104,51],[51,100,165]]))
        for label in (12,13,14,15):
            if r.random()<.6:
                rgb[mask==label]=pipe_color+r.normal(0,10,3)
    yy,xx=np.mgrid[:n,:n]
    noise=r.normal(0,1,(n,n))
    texture=np.where(np.isin(mask,[6,7,8,9,10,22]),15.,4.)
    rgb+= (noise*texture)[...,None]
    joints=((xx//15+yy//11)%2)*7
    rgb+=np.where(mask==5,joints,0)[...,None]
    # Surface relief on covers, with varied phase and contrast.
    relief=np.sin(xx*r.uniform(.6,1.2)+yy*r.uniform(.4,.9)+r.uniform(0,6.28))
    rgb+=np.where(mask==18,relief*r.uniform(4,17),0)[...,None]
    lighting=r.uniform(.65,1.3)*(1+r.uniform(-.25,.25)*(yy/n-.5))
    shadow=np.where(xx+float(r.uniform(-1,1))*yy>r.uniform(80,400),r.uniform(.55,.95),1.)
    rgb*= (lighting*shadow)[...,None]
    rgb+=r.uniform(-16,16,(1,1,3))
    if style=="test":
        rgb=rgb*.83+12 # separate color shift; still same procedural family
    if r.random()<.25:
        # Simulated camera blur. Label boundaries remain original geometry.
        rgb=tf.nn.avg_pool2d(rgb.astype(np.float32)[None],3,1,"SAME")[0].numpy()
    # Simulate different viewing orientations with identical label transforms.
    if r.random()<.5:
        rgb=rgb[:,::-1];mask=mask[:,::-1]
    if r.random()<.20:
        k=int(r.integers(1,4))
        rgb=np.rot90(rgb,k);mask=np.rot90(mask,k)
    return np.ascontiguousarray(np.clip(rgb,0,255).astype(np.uint8)),np.ascontiguousarray(mask)

def generate(root,counts):
    root=Path(root);root.mkdir(parents=True,exist_ok=False)
    (root/"images").mkdir();(root/"masks").mkdir()
    rows=[];hist=np.zeros(NUM_CLASSES,np.int64)
    split_hist={}
    for split,count,base in zip(("train","val","test"),counts,(10000,50000,90000)):
        split_hist[split]=np.zeros(NUM_CLASSES,np.int64)
        for i in range(count):
            seed=base+i
            rgb,mask=scene(seed,split)
            pixels=np.bincount(mask.ravel(),minlength=NUM_CLASSES)
            if rgb.shape!=(SIZE,SIZE,3) or mask.shape!=(SIZE,SIZE) or len(pixels)!=NUM_CLASSES:
                raise RuntimeError("Invalid generated scene")
            hist+=pixels
            split_hist[split]+=pixels
            img=f"images/{split}_{seed}.png";lab=f"masks/{split}_{seed}.png"
            tf.io.write_file(str(root/img),tf.io.encode_png(rgb))
            tf.io.write_file(str(root/lab),tf.io.encode_png(mask[...,None]))
            rows.append({"image":img,"mask":lab,"split":split,"site_group":f"procedural_{seed}",
                         "commercial_training_authorized":True,"rights_record":"original procedural assets; no external source",
                         "source_type":"synthetic_2d_v3","seed":seed})
    (root/"manifest.json").write_text(json.dumps({"schema_version":1,"samples":rows},indent=2))
    print("SYNTHETIC_2D_V3",len(rows),"images; class pixels",hist.tolist())
    for split,counts in split_hist.items():
        print(split,"class pixels",counts.tolist(),"missing classes",np.flatnonzero(counts==0).tolist())

if __name__=="__main__":
    p=argparse.ArgumentParser();p.add_argument("output");p.add_argument("--train",type=int,default=80)
    p.add_argument("--val",type=int,default=16);p.add_argument("--test",type=int,default=16)
    a=p.parse_args()
    if min(a.train,a.val,a.test)<1 or max(a.train,a.val,a.test)>10000:p.error("counts must be 1..10000")
    generate(a.output,(a.train,a.val,a.test))
