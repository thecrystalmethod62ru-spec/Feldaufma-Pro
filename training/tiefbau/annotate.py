"""Local polygon annotation with the existing TensorFlow dependency.
No network access, image upload or automatic training approval.
Run: python training/tiefbau/annotate.py /path/to/private/dataset
"""
import argparse
import json
import hashlib
import os
from pathlib import Path
import tkinter as tk
from tkinter import filedialog, messagebox, simpledialog, ttk
import numpy as np
import tensorflow as tf
from dataset import CLASSES, IGNORE

COLORS = ["#808080","#2980b9","#4169e1","#9932cc","#363636","#a1a1a1",
          "#b2a38d","#edcf87","#8b4513","#d49a6a","#af693c","#f39c12",
          "#d82929","#ff6f00","#0099ff","#00c4ad","#ef77bc","#b654d5",
          "#607d8b","#ff3e80","#ffdc00","#9c27b0","#38a34a"]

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

def atomic_write(path, data):
    tmp=path.with_name(path.name+".tmp")
    tmp.write_bytes(data)
    os.replace(tmp,path)

class Annotator:
    def __init__(self,window,root):
        self.window=window;self.root=root.resolve()
        self.root.mkdir(parents=True,exist_ok=True)
        self.image=None;self.mask=None;self.vertices=[];self.polygons=[];self.photo=None
        self.window.title("Spatial AI Tiefbau – lokale Bildannotation")
        bar=ttk.Frame(window);bar.pack(fill="x")
        ttk.Button(bar,text="Bild öffnen",command=self.open).pack(side="left")
        self.labels=[c["name"] for c in CLASSES["classes"]]+["Nicht beschriftet (255)"]
        self.category=ttk.Combobox(bar,values=self.labels,state="readonly",width=25)
        self.category.current(1);self.category.pack(side="left")
        ttk.Button(bar,text="Polygon abschließen",command=self.finish).pack(side="left")
        ttk.Button(bar,text="Rückgängig",command=self.undo).pack(side="left")
        ttk.Button(bar,text="Speichern / freigeben",command=self.save).pack(side="left")
        self.canvas=tk.Canvas(window,width=1000,height=700,background="#202020")
        self.canvas.pack()
        self.canvas.bind("<Button-1>",self.vertex)
        self.canvas.bind("<Button-3>",lambda e:self.finish())
        self.status=tk.StringVar(value="Bild öffnen. Punkte anklicken, Polygon abschließen. Unmarkiert = ignoriert.")
        ttk.Label(window,textvariable=self.status).pack(fill="x")
    def open(self):
        if self.polygons and not messagebox.askyesno("Bild wechseln","Aktuelle Annotation verwerfen?"):return
        file=filedialog.askopenfilename(filetypes=[("Bilder","*.png *.jpg *.jpeg")])
        if not file:return
        try:
            path=Path(file)
            raw=path.read_bytes()
            data=tf.io.decode_image(raw,channels=3,expand_animations=False).numpy()
            h,w=data.shape[:2]
            if h*w>24_000_000:raise ValueError("Maximal 24 Megapixel")
            self.image=path;self.source_hash=hashlib.sha256(raw).hexdigest();self.mask=np.full((h,w),IGNORE,np.uint8)
            self.scale=min(1000/w,700/h,1.0)
            dw,dh=max(1,int(w*self.scale)),max(1,int(h*self.scale))
            self.sx=w/dw;self.sy=h/dh
            scaled=tf.cast(tf.image.resize(data,(dh,dw)),tf.uint8).numpy()
            ppm=f"P6\n{dw} {dh}\n255\n".encode()+scaled.tobytes()
            self.photo=tk.PhotoImage(data=ppm,format="PPM")
            self.canvas.delete("all");self.canvas.create_image(0,0,image=self.photo,anchor="nw")
            self.vertices=[];self.polygons=[];self.status.set(path.name)
        except Exception as e:messagebox.showerror("Bildfehler",str(e))
    def vertex(self,e):
        if self.mask is None:return
        x,y=e.x*self.sx,e.y*self.sy
        h,w=self.mask.shape
        if not(0<=x<w and 0<=y<h):return
        self.vertices.append((x,y));self.redraw()
    def finish(self):
        if len(self.vertices)<3:return
        index=self.category.current();label=IGNORE if index==len(self.labels)-1 else index
        self.polygons.append((self.vertices[:],label))
        self.vertices=[];self.redraw()
    def undo(self):
        if self.vertices:self.vertices.pop()
        elif self.polygons:self.polygons.pop()
        self.redraw()
    def redraw(self):
        self.canvas.delete("annotation")
        for vertices,label in self.polygons:
            coords=[v for x,y in vertices for v in (x/self.sx,y/self.sy)]
            color="#ffffff" if label==IGNORE else COLORS[label]
            self.canvas.create_polygon(*coords,fill=color,stipple="gray25",outline=color,width=2,tags="annotation")
        coords=[v for x,y in self.vertices for v in (x/self.sx,y/self.sy)]
        if len(coords)>=4:self.canvas.create_line(*coords,fill="white",width=2,tags="annotation")
        for x,y in self.vertices:
            x/=self.sx;y/=self.sy
            self.canvas.create_oval(x-3,y-3,x+3,y+3,fill="white",tags="annotation")
    def save(self):
        if self.image is None or not self.polygons or self.vertices:return
        site=simpledialog.askstring("Baustelle","Anonyme Baustellen-ID (gleiche Baustelle = gleiche ID):")
        if not site or not site.strip():return
        split=simpledialog.askstring("Datensatz","train, val oder test:")
        if split not in ("train","val","test"):return
        if not messagebox.askyesno("Nutzungsrechte","Sind kommerzielles Training und die Nutzung des resultierenden Modells für dieses Bild ausdrücklich erlaubt?"):
            return
        rights=simpledialog.askstring("Nachweis","Interne Referenz auf die Freigabe (keine personenbezogenen Daten):")
        if not rights or not rights.strip():return
        try:
            manifest=self.root/"manifest.json"
            data=json.loads(manifest.read_text()) if manifest.exists() else {"schema_version":1,"samples":[]}
            if any(r["site_group"]==site.strip() and r["split"]!=split for r in data["samples"]):
                raise ValueError("Baustelle bereits einem anderen Split zugeordnet")
            raw=self.image.read_bytes()
            key=hashlib.sha256(raw).hexdigest()
            if key!=self.source_hash:raise ValueError("Quelldatei geändert")
            if any(Path(r["image"]).stem==key for r in data["samples"]):
                raise ValueError("Bild bereits im Datensatz")
            mask=np.full_like(self.mask,IGNORE)
            for polygon,label in self.polygons:rasterize(mask,polygon,label)
            if np.all(mask==IGNORE):raise ValueError("Keine beschrifteten Pixel")
            (self.root/"images").mkdir(exist_ok=True);(self.root/"masks").mkdir(exist_ok=True)
            # Strip EXIF and other metadata. Pixel coordinates match original decoder.
            pixels=tf.io.decode_image(raw,channels=3,expand_animations=False)
            filename="images/"+key+".png"
            atomic_write(self.root/filename,bytes(tf.io.encode_png(pixels).numpy()))
            maskname="masks/"+key+".png"
            atomic_write(self.root/maskname,bytes(tf.io.encode_png(mask[...,None]).numpy()))
            data["samples"].append({"image":filename,"mask":maskname,"split":split,"site_group":site.strip(),
                "commercial_training_authorized":True,"rights_record":rights.strip()})
            atomic_write(manifest,json.dumps(data,ensure_ascii=False,indent=2).encode())
            self.polygons=[];self.image=None;self.mask=None;self.canvas.delete("all")
            self.status.set("Lokal gespeichert. Kein Upload.")
        except Exception as e:messagebox.showerror("Speichern fehlgeschlagen",str(e))

if __name__=="__main__":
    p=argparse.ArgumentParser();p.add_argument("dataset",type=Path);args=p.parse_args()
    window=tk.Tk();Annotator(window,args.dataset);window.mainloop()
