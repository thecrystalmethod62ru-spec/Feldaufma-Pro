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

from rasterize import rasterize
from proposals import LocalProposer, component, expand_labels, SIZE

def atomic_write(path, data):
    tmp=path.with_name(path.name+".tmp")
    tmp.write_bytes(data)
    os.replace(tmp,path)

class Annotator:
    def __init__(self,window,root):
        self.window=window;self.root=root.resolve()
        self.root.mkdir(parents=True,exist_ok=True)
        self.image=None;self.mask=None;self.vertices=[];self.polygons=[];self.photo=None
        self.proposer=None;self.suggestions=None;self.accepted=[];self.review_mode=False;self.display_rgb=None;self.base_item=None
        self.window.title("Spatial AI Tiefbau – lokale Bildannotation")
        bar=ttk.Frame(window);bar.pack(fill="x")
        ttk.Button(bar,text="Bild öffnen",command=self.open).pack(side="left")
        self.labels=[c["name"] for c in CLASSES["classes"]]+["Nicht beschriftet (255)"]
        self.category=ttk.Combobox(bar,values=self.labels,state="readonly",width=25)
        self.category.current(1);self.category.pack(side="left")
        ttk.Button(bar,text="Polygon abschließen",command=self.finish).pack(side="left")
        ttk.Button(bar,text="Rückgängig",command=self.undo).pack(side="left")
        ttk.Button(bar,text="Speichern / freigeben",command=self.save).pack(side="left")
        review=ttk.Frame(window);review.pack(fill="x")
        ttk.Button(review,text="Lokales Modell wählen",command=self.load_model).pack(side="left")
        ttk.Button(review,text="KI-Vorschläge anzeigen",command=self.suggest).pack(side="left")
        ttk.Button(review,text="Vorschlag prüfen / anklicken",command=self.review).pack(side="left")
        ttk.Button(review,text="Polygonmodus",command=self.polygon_mode).pack(side="left")
        self.canvas=tk.Canvas(window,width=1000,height=700,background="#202020")
        self.canvas.pack()
        self.canvas.bind("<Button-1>",self.vertex)
        self.canvas.bind("<Button-3>",lambda e:self.finish())
        self.status=tk.StringVar(value="Bild öffnen. Punkte anklicken, Polygon abschließen. Unmarkiert = ignoriert.")
        ttk.Label(window,textvariable=self.status).pack(fill="x")
    def open(self):
        if (self.polygons or self.accepted or self.vertices) and not messagebox.askyesno("Bild wechseln","Aktuelle Annotation verwerfen?"):return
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
            self.display_rgb=scaled.copy()
            ppm=f"P6\n{dw} {dh}\n255\n".encode()+scaled.tobytes()
            self.photo=tk.PhotoImage(data=ppm,format="PPM")
            self.canvas.delete("all");self.base_item=self.canvas.create_image(0,0,image=self.photo,anchor="nw")
            self.vertices=[];self.polygons=[];self.accepted=[];self.suggestions=None;self.review_mode=False;self.status.set(path.name)
        except Exception as e:messagebox.showerror("Bildfehler",str(e))
    def vertex(self,e):
        if self.mask is None:return
        x,y=e.x*self.sx,e.y*self.sy
        h,w=self.mask.shape
        if not(0<=x<w and 0<=y<h):return
        if self.review_mode:
            self.accept_region(x,y);return
        self.vertices.append((x,y));self.redraw()
    def finish(self):
        if len(self.vertices)<3:return
        index=self.category.current();label=IGNORE if index==len(self.labels)-1 else index
        self.polygons.append((self.vertices[:],label))
        self.vertices=[];self.redraw()
    def undo(self):
        if self.vertices:self.vertices.pop()
        elif self.polygons:self.polygons.pop()
        elif self.accepted:self.accepted.pop()
        self.redraw()
    def redraw(self):
        self.canvas.delete("annotation")
        self.refresh_preview()
        for vertices,label in self.polygons:
            coords=[v for x,y in vertices for v in (x/self.sx,y/self.sy)]
            color="#ffffff" if label==IGNORE else COLORS[label]
            self.canvas.create_polygon(*coords,fill=color,stipple="gray25",outline=color,width=2,tags="annotation")
        coords=[v for x,y in self.vertices for v in (x/self.sx,y/self.sy)]
        if len(coords)>=4:self.canvas.create_line(*coords,fill="white",width=2,tags="annotation")
        for x,y in self.vertices:
            x/=self.sx;y/=self.sy
            self.canvas.create_oval(x-3,y-3,x+3,y+3,fill="white",tags="annotation")
    def load_model(self):
        if self.accepted:
            messagebox.showerror("Modellwechsel","Bild zuerst speichern oder verwerfen.");return
        file=filedialog.askopenfilename(filetypes=[("Tiefbau TFLite","*.tflite")])
        if not file:return
        try:
            self.proposer=LocalProposer(file);self.suggestions=None;self.review_mode=False
            self.redraw();self.status.set("Lokales Modell geladen – noch keine Vorschläge.")
        except Exception as e:messagebox.showerror("Modellfehler",str(e))
    def suggest(self):
        if self.image is None or self.proposer is None:return
        try:
            raw=self.image.read_bytes()
            if hashlib.sha256(raw).hexdigest()!=self.source_hash:raise ValueError("Quelldatei geändert")
            rgb=tf.io.decode_image(raw,channels=3,expand_animations=False)
            self.suggestions=self.proposer.suggest(rgb)
            self.review_mode=False
            self.redraw()
            self.status.set("KI-Vorschläge: nur Vorschau, noch keine Trainingslabels.")
        except Exception as e:messagebox.showerror("KI-Vorschlag fehlgeschlagen",str(e))
    def polygon_mode(self):
        self.review_mode=False
        self.redraw();self.status.set("Polygonmodus – manuelle Korrekturen haben Vorrang.")
    def review(self):
        if self.suggestions is None or self.vertices:return
        self.review_mode=True
        self.status.set("Vorschlag anklicken, Kategorie prüfen und einzeln bestätigen.")
    def accept_region(self,x,y):
        if self.suggestions is None:return
        h,w=self.mask.shape
        mx=min(SIZE-1,int(x*SIZE/w));my=min(SIZE-1,int(y*SIZE/h))
        region=component(self.suggestions,mx,my)
        if not region.any():return
        predicted=int(self.suggestions[my,mx])
        proposed=self.labels[predicted]
        choice=simpledialog.askinteger("Vorschlag prüfen",
            f"Vorschlag: {proposed}. Kategorie-ID bestätigen oder ändern (0–22; Abbrechen = ignorieren).",
            initialvalue=predicted,minvalue=0,maxvalue=len(CLASSES["classes"])-1)
        if choice is None:return
        if not messagebox.askyesno("Region freigeben","Sind die sichtbaren Grenzen und die Kategorie korrekt?"):
            return
        self.accepted.append((region,choice))
        self.redraw();self.status.set("Region geprüft. Fehler können mit Polygonen korrigiert werden.")
    def accepted_mask(self):
        labels=np.full((SIZE,SIZE),IGNORE,np.uint8)
        for region,category in self.accepted:labels[region]=category
        return labels
    def refresh_preview(self):
        if self.display_rgb is None or self.image is None:return
        rgb=self.display_rgb.copy();h,w=rgb.shape[:2]
        palette=np.array([[int(color[i:i+2],16) for i in (1,3,5)] for color in COLORS],np.uint8)
        if self.suggestions is not None:
            labels=expand_labels(self.suggestions,h,w);valid=labels!=IGNORE
            rgb[valid]=(.78*rgb[valid]+.22*palette[labels[valid]]).astype(np.uint8)
        accepted=expand_labels(self.accepted_mask(),h,w);valid=accepted!=IGNORE
        rgb[valid]=(.45*rgb[valid]+.55*palette[accepted[valid]]).astype(np.uint8)
        ppm=f"P6\n{w} {h}\n255\n".encode()+rgb.tobytes()
        self.photo=tk.PhotoImage(data=ppm,format="PPM")
        self.canvas.itemconfigure(self.base_item,image=self.photo)
    def save(self):
        if self.image is None or not (self.polygons or self.accepted) or self.vertices:return
        site=simpledialog.askstring("Baustelle","Anonyme Baustellen-ID (gleiche Baustelle = gleiche ID):")
        if not site or not site.strip():return
        split=simpledialog.askstring("Datensatz","train, val oder test:")
        if split not in ("train","val","test"):return
        if self.accepted and split!="train":
            messagebox.showerror("Unabhängige Prüfung","KI-Vorschläge dürfen nur in Trainingsdaten übernommen werden.");return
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
            mask=expand_labels(self.accepted_mask(),*self.mask.shape)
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
                "commercial_training_authorized":True,"rights_record":rights.strip(),
                "reviewed_model_sha256":self.proposer.sha if self.accepted else None})
            atomic_write(manifest,json.dumps(data,ensure_ascii=False,indent=2).encode())
            self.polygons=[];self.accepted=[];self.suggestions=None;self.review_mode=False;self.image=None;self.mask=None;self.display_rgb=None;self.canvas.delete("all")
            self.status.set("Lokal gespeichert. Kein Upload.")
        except Exception as e:messagebox.showerror("Speichern fehlgeschlagen",str(e))

if __name__=="__main__":
    p=argparse.ArgumentParser();p.add_argument("dataset",type=Path);args=p.parse_args()
    window=tk.Tk();Annotator(window,args.dataset);window.mainloop()
