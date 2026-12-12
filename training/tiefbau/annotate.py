"""Local polygon annotation with the existing TensorFlow dependency.
No network access, image upload or automatic training approval.
Run: python training/tiefbau/annotate.py /path/to/private/dataset
"""
import argparse
from datetime import datetime, timezone
import json
import hashlib
import os
from pathlib import Path
from tempfile import NamedTemporaryFile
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
from scene_annotation import (
    MODEL_SHA256, decode_verified, find_sources, load_review_report,
    load_scene_draft, scene_draft, scene_review_record, straight_trace,
)
from scene_viewport import SceneViewport

CANVAS_SIZE = (1000, 700)


def rgb_photo(width, height, pixels):
    ppm = f"P6\n{width} {height}\n255\n".encode() + pixels
    return tk.PhotoImage(data=ppm, format="PPM")

def atomic_write(path, data):
    with NamedTemporaryFile(dir=path.parent, delete=False) as output:
        tmp = Path(output.name)
        try:
            output.write(data)
            output.close()
            os.replace(tmp, path)
        finally:
            tmp.unlink(missing_ok=True)

class Annotator:
    def __init__(self,window,root,scene_rows=None,scene_paths=None):
        self.window=window;self.root=root.resolve()
        self.root.mkdir(parents=True,exist_ok=True)
        self.image=None;self.mask=None;self.vertices=[];self.polygons=[];self.photo=None
        self.proposer=None;self.suggestions=None;self.accepted=[];self.review_mode=False;self.display_rgb=None;self.base_item=None
        self.scene_rows = scene_rows or {}
        self.scene_paths = scene_paths or {}
        self.scene_row = None
        self.saved_draft = None
        self.trace_tool = "polygon"
        self.viewport = None
        self.pan_start = None
        self.show_scene_boxes = tk.BooleanVar(value=True)
        self.window.title("Spatial AI Tiefbau – lokale Bildannotation")
        bar=ttk.Frame(window);bar.pack(fill="x")
        ttk.Button(bar,text="Bild öffnen",command=self.open).pack(side="left")
        self.labels=[c["name"] for c in CLASSES["classes"]]+["Nicht beschriftet (255)"]
        self.category=ttk.Combobox(bar,values=self.labels,state="readonly",width=25)
        self.category.current(1);self.category.pack(side="left")
        ttk.Button(bar,text="Polygon abschließen",command=self.finish).pack(side="left")
        ttk.Button(bar,text="Rückgängig",command=self.undo).pack(side="left")
        if self.scene_rows:
            ttk.Button(bar, text="Entwurf speichern", command=self.save_draft).pack(side="left")
            window.protocol("WM_DELETE_WINDOW", self.close)
        ttk.Button(bar,text="Freigeben" if self.scene_rows else "Speichern / freigeben",
                   command=self.save).pack(side="left")
        review=ttk.Frame(window);review.pack(fill="x")
        if not self.scene_rows:
            ttk.Button(review,text="Lokales Modell wählen",command=self.load_model).pack(side="left")
            ttk.Button(review,text="KI-Vorschläge anzeigen",command=self.suggest).pack(side="left")
            ttk.Button(review,text="Vorschlag prüfen / anklicken",command=self.review).pack(side="left")
        ttk.Button(review,text="Polygonmodus",command=self.polygon_mode).pack(side="left")
        if self.scene_rows:
            ttk.Button(review, text="Gerader Abschnitt", command=self.strip_mode).pack(side="left")
            ttk.Checkbutton(review, text="KI-Rahmen anzeigen", variable=self.show_scene_boxes,
                            command=self.redraw).pack(side="left")
            ttk.Button(review, text="Ganzes Bild", command=self.reset_view).pack(side="left")
        if self.scene_paths:
            ttk.Button(review, text="Nächstes ungeprüftes Bild", command=self.next_scene).pack(side="left")
        self.canvas=tk.Canvas(window,width=CANVAS_SIZE[0],height=CANVAS_SIZE[1],background="#202020")
        self.canvas.pack()
        self.canvas.bind("<Button-1>",self.vertex)
        self.canvas.bind("<Button-3>",lambda e:self.finish())
        if self.scene_rows:
            for event in ("<MouseWheel>", "<Button-4>", "<Button-5>"):
                self.canvas.bind(event, self.zoom_view)
            for event in ("<ButtonPress-2>", "<Shift-ButtonPress-1>"):
                self.canvas.bind(event, self.start_pan)
            for event in ("<B2-Motion>", "<Shift-B1-Motion>"):
                self.canvas.bind(event, self.pan_view)
        self.status=tk.StringVar(value="Bild öffnen. Punkte anklicken, Polygon abschließen. Unmarkiert = ignoriert.")
        ttk.Label(window,textvariable=self.status).pack(fill="x")
    def next_scene(self):
        manifest = self.root / "scene-reviewed.json"
        reviewed = json.loads(manifest.read_text())["samples"] if manifest.exists() else []
        saved = {sample["real_world_review"]["source_image_id"] for sample in reviewed}
        keys = list(self.scene_rows)
        start = keys.index(self.source_hash) + 1 if self.scene_row is not None else 0
        candidates = keys[start:] + keys[:start]
        pending = next((sha for sha in candidates if sha not in saved and
                        (self.scene_row is None or sha != self.source_hash)), None)
        if pending is None:
            self.status.set("Keine weiteren ungeprüften Bilder.")
            return
        self.open(self.scene_paths[pending])

    @property
    def active_class(self):
        index = self.category.current()
        return IGNORE if index == len(self.labels) - 1 else index

    def draft_path(self, sha):
        return self.root / "scene" / "drafts" / f"{sha}.json"

    def draft_matches_editor(self):
        if self.saved_draft is None:
            return False
        snapshot = scene_draft(self.scene_row, self.saved_draft["annotator"],
                               self.polygons, self.vertices, self.saved_draft["active_class"], self.trace_tool)
        return snapshot == self.saved_draft and (not self.vertices or self.active_class == snapshot["active_class"])

    def can_leave(self):
        dirty = (not self.draft_matches_editor() if self.saved_draft is not None
                 else bool(self.polygons or self.accepted or self.vertices))
        return not dirty or messagebox.askyesno("Annotation", "Ungespeicherte Änderungen verwerfen?")

    def close(self):
        if self.can_leave():
            self.window.destroy()

    def save_draft(self):
        if self.scene_row is None or not (self.polygons or self.vertices or self.saved_draft):
            return
        annotator = simpledialog.askstring(
            "Annotation", "Eigenes Kürzel für diesen Entwurf:",
            initialvalue=self.saved_draft["annotator"] if self.saved_draft else "",
        )
        if not annotator:
            return
        try:
            path = self.draft_path(self.source_hash)
            if load_scene_draft(path, self.scene_row) != self.saved_draft:
                raise ValueError("Entwurf wurde geändert. Bild erneut öffnen.")
            draft = scene_draft(self.scene_row, annotator, self.polygons, self.vertices,
                                self.active_class, self.trace_tool)
            path.parent.mkdir(parents=True, exist_ok=True)
            atomic_write(path, json.dumps(draft, ensure_ascii=False, indent=2).encode())
            self.saved_draft = draft
            self.status.set("Entwurf gespeichert. Unabhängige Prüfung steht aus.")
        except Exception as e:
            messagebox.showerror("Entwurf konnte nicht gespeichert werden", str(e))

    def open(self, path=None):
        if not self.can_leave():
            return
        if path is None:
            file=filedialog.askopenfilename(filetypes=[("Bilder","*.png *.jpg *.jpeg *.webp *.JPG *.JPEG")])
            if not file:return
            path = Path(file)
        try:
            raw=path.read_bytes()
            source_hash = hashlib.sha256(raw).hexdigest()
            scene_row = self.scene_rows.get(source_hash)
            if self.scene_rows and scene_row is None:
                raise ValueError("Das Bild fehlt im Szenenbericht oder die Datei wurde geändert.")
            draft = load_scene_draft(self.draft_path(source_hash), scene_row) if scene_row is not None else None
            if scene_row is not None:
                scene = decode_verified(raw, scene_row)
                w, h = scene.size
                self.viewport = SceneViewport(scene, CANVAS_SIZE)
                self.pan_start = None
                self.display_rgb = None
                preview = self.viewport.render()
                self.photo = rgb_photo(*preview.size, preview.tobytes())
            else:
                data = self.decode(raw, None)
                h, w = data.shape[:2]
                if h * w > 24_000_000:
                    raise ValueError("Maximal 24 Megapixel")
                scale = min(CANVAS_SIZE[0] / w, CANVAS_SIZE[1] / h, 1.0)
                dw, dh = max(1, int(w * scale)), max(1, int(h * scale))
                self.sx, self.sy = w / dw, h / dh
                self.viewport = None
                self.display_rgb = tf.cast(tf.image.resize(data, (dh, dw)), tf.uint8).numpy()
                self.photo = rgb_photo(dw, dh, self.display_rgb.tobytes())
            self.image=path;self.source_hash=source_hash;self.mask=np.full((h,w),IGNORE,np.uint8)
            self.scene_row = scene_row
            self.canvas.delete("all");self.base_item=self.canvas.create_image(0,0,image=self.photo,anchor="nw")
            self.vertices=[];self.polygons=[];self.accepted=[];self.suggestions=None;self.review_mode=False;self.status.set(path.name)
            self.saved_draft = draft
            self.trace_tool = "polygon"
            if scene_row is not None:
                if draft is not None:
                    self.vertices = draft["vertices"].copy()
                    self.polygons = draft["polygons"].copy()
                    self.trace_tool = draft.get("trace_tool", "polygon")
                    category = draft["active_class"]
                    self.category.current(len(self.labels) - 1 if category == IGNORE else category)
                self.redraw()
                self.status.set("Entwurf geladen. Bitte Konturen und Klassen prüfen." if draft is not None else
                                f"{len(scene_row['suggestions'])} ungeprüfte KI-Rahmen. "
                                "Sichtbare Konturen manuell nachzeichnen.")
                if self.trace_tool == "strip":
                    self.show_strip_instruction()
        except Exception as e:messagebox.showerror("Bildfehler",str(e))
    @staticmethod
    def decode(raw, scene_row):
        if scene_row is not None:
            return np.asarray(decode_verified(raw, scene_row))
        return tf.io.decode_image(raw, channels=3, expand_animations=False).numpy()
    def vertex(self,e):
        if self.mask is None:return
        if self.viewport is None:
            x, y = e.x * self.sx, e.y * self.sy
        else:
            width, height = self.viewport.display_size
            if not (0 <= e.x < width and 0 <= e.y < height):
                return
            x, y = self.viewport.to_image(e.x, e.y)
        h,w=self.mask.shape
        if not(0<=x<w and 0<=y<h):return
        if self.review_mode:
            self.accept_region(x,y);return
        if self.trace_tool == "strip":
            self.add_strip_point((x, y))
        else:
            self.vertices.append((x, y))
        self.redraw()

    def show_strip_instruction(self):
        steps = ("Ersten Punkt auf eine sichtbare Längskante setzen.",
                 "Endpunkt auf dieselbe Längskante setzen.",
                 "Dritten Punkt auf die gegenüberliegende Kante setzen.")
        self.status.set(steps[len(self.vertices)])

    def add_strip_point(self, point):
        if len(self.vertices) < 2:
            self.vertices.append(point)
            self.show_strip_instruction()
            return
        h, w = self.mask.shape
        try:
            polygon = straight_trace(*self.vertices, point, (w, h))
        except ValueError as error:
            self.status.set(str(error))
            return
        self.polygons.append((polygon, self.active_class))
        self.vertices = []
        self.status.set("Kontur ergänzt. Für einen weiteren Abschnitt die erste Längskante markieren.")

    def finish(self):
        if len(self.vertices)<3:return
        self.polygons.append((self.vertices[:],self.active_class))
        self.vertices=[];self.redraw()
    def undo(self):
        if self.vertices:self.vertices.pop()
        elif self.polygons:self.polygons.pop()
        elif self.accepted:self.accepted.pop()
        if self.trace_tool == "strip":
            self.show_strip_instruction()
        self.redraw()
    def redraw(self):
        self.canvas.delete("annotation")
        self.refresh_preview()
        if self.scene_row is not None and self.show_scene_boxes.get():
            for box in self.scene_row["suggestions"]:
                x0, y0, x1, y1 = box["box_xyxy"]
                color = "#ffe078"
                left, top = self.viewport.to_canvas(x0, y0)
                right, bottom = self.viewport.to_canvas(x1, y1)
                self.canvas.create_rectangle(left, top, right, bottom,
                                             outline=color, dash=(4, 3), tags="annotation")
                names = " / ".join(self.labels[category] for category in box["possible_class_ids"])
                self.canvas.create_text(left + 2, top + 2, anchor="nw", fill=color,
                                        text=names, tags="annotation")
        for vertices,label in self.polygons:
            coords = [value for point in vertices for value in self.to_canvas(*point)]
            color="#ffffff" if label==IGNORE else COLORS[label]
            self.canvas.create_polygon(*coords,fill=color,stipple="gray25",outline=color,width=2,tags="annotation")
        coords = [value for point in self.vertices for value in self.to_canvas(*point)]
        if len(coords)>=4:self.canvas.create_line(*coords,fill="white",width=2,tags="annotation")
        for point in self.vertices:
            x, y = self.to_canvas(*point)
            self.canvas.create_oval(x-3,y-3,x+3,y+3,fill="white",tags="annotation")
    def to_canvas(self, x, y):
        if self.viewport is not None:
            return self.viewport.to_canvas(x, y)
        return x / self.sx, y / self.sy

    def update_scene_view(self):
        preview = self.viewport.render()
        self.photo = rgb_photo(*preview.size, preview.tobytes())
        self.canvas.itemconfigure(self.base_item, image=self.photo)
        self.redraw()

    def reset_view(self):
        if self.viewport is not None:
            self.viewport.reset()
            self.update_scene_view()

    def zoom_view(self, event):
        if self.viewport is None:
            return
        zoom_in = event.num == 4 or event.delta > 0
        self.viewport.zoom(event.x, event.y, 1.25 if zoom_in else 1 / 1.25)
        self.update_scene_view()

    def start_pan(self, event):
        if self.viewport is not None:
            self.pan_start = event.x, event.y

    def pan_view(self, event):
        if self.viewport is not None and self.pan_start is not None:
            x, y = self.pan_start
            self.viewport.pan(event.x - x, event.y - y)
            self.pan_start = event.x, event.y
            self.update_scene_view()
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
        if self.scene_row is not None:
            self.status.set("Bei Szenen mit KI-Rahmen sind nur manuelle Polygone verfügbar.")
            return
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
        if self.trace_tool == "strip" and self.vertices:
            self.status.set("Geraden Abschnitt abschließen oder seine Punkte rückgängig machen.")
            return
        self.trace_tool = "polygon"
        self.review_mode = False
        self.redraw()
        self.status.set("Polygonmodus – manuelle Korrekturen haben Vorrang.")

    def strip_mode(self):
        if self.scene_row is None:
            return
        if self.trace_tool == "polygon" and self.vertices:
            self.status.set("Offenes Polygon abschließen oder seine Punkte rückgängig machen.")
            return
        self.trace_tool = "strip"
        self.show_strip_instruction()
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
        self.photo = rgb_photo(w, h, rgb.tobytes())
        self.canvas.itemconfigure(self.base_item,image=self.photo)
    def save(self):
        if self.image is None or not (self.polygons or self.accepted) or self.vertices:return
        scene_mode = self.scene_row is not None
        if scene_mode and not self.draft_matches_editor():
            messagebox.showerror("Unabhängige Prüfung", "Aktuellen Entwurf zuerst speichern.")
            return
        site=simpledialog.askstring("Baustelle","Anonyme Baustellen-ID (gleiche Baustelle = gleiche ID):")
        if not site or not site.strip():return
        site = ("real_site_" if scene_mode else "") + site.strip()
        split = "train" if scene_mode else simpledialog.askstring("Datensatz","train, val oder test:")
        if split not in ("train","val","test"):return
        if self.accepted and split!="train":
            messagebox.showerror("Unabhängige Prüfung","KI-Vorschläge dürfen nur in Trainingsdaten übernommen werden.");return
        if not messagebox.askyesno("Nutzungsrechte","Sind kommerzielles Training und die Nutzung des resultierenden Modells für dieses Bild ausdrücklich erlaubt?"):
            return
        rights=simpledialog.askstring("Nachweis","Interne Referenz auf die Freigabe (keine personenbezogenen Daten):")
        if not rights or not rights.strip():return
        if scene_mode:
            if not messagebox.askyesno("Datenschutz", "Ist die Nutzung dieses Bildes einschließlich sichtbarer Personen, Kennzeichen und Orte geprüft?"):
                return
            if self.scene_row["near_duplicate_review_required"] and not messagebox.askyesno(
                    "Ähnliche Aufnahme", "Sind ähnliche Aufnahmen geprüft und derselben Baustelle zugeordnet?"):
                return
            label_reviewer = simpledialog.askstring(
                "Unabhängige Prüfung", "Kürzel der zweiten Person nach Sichtprüfung aller Konturen und Klassen:")
            if not label_reviewer:
                return
            rights_reviewer = simpledialog.askstring(
                "Rechte und Datenschutz", "Kürzel der Person, die Rechte und Datenschutz geprüft hat:")
            if not rights_reviewer:
                return
        try:
            manifest = self.root / ("scene-reviewed.json" if scene_mode else "manifest.json")
            data = json.loads(manifest.read_text()) if manifest.exists() else {"schema_version": 1, "samples": []}
            if scene_mode:
                data["status"] = "reviewed_real_world_training_only"
            if any(r["site_group"]==site and r["split"]!=split for r in data["samples"]):
                raise ValueError("Baustelle bereits einem anderen Split zugeordnet")
            raw=self.image.read_bytes()
            key=hashlib.sha256(raw).hexdigest()
            if key!=self.source_hash:raise ValueError("Quelldatei geändert")
            if any(Path(r["image"]).stem==key for r in data["samples"]):
                raise ValueError("Bild bereits im Datensatz")
            mask=expand_labels(self.accepted_mask(),*self.mask.shape)
            for polygon,label in self.polygons:rasterize(mask,polygon,label)
            if np.all(mask==IGNORE):raise ValueError("Keine beschrifteten Pixel")
            # Strip EXIF and other metadata. Pixel coordinates match original decoder.
            pixels=self.decode(raw, self.scene_row)
            image_bytes = bytes(tf.io.encode_png(pixels).numpy())
            mask_bytes = bytes(tf.io.encode_png(mask[..., None]).numpy())
            data_dir = "scene/" if scene_mode else ""
            filename = data_dir + "images/" + key + ".png"
            maskname = data_dir + "masks/" + key + ".png"
            sample = {"image":filename,"mask":maskname,"split":split,"site_group":site,
                "commercial_training_authorized":True,"rights_record":rights.strip(),
                "reviewed_model_sha256":self.proposer.sha if self.accepted else None}
            if scene_mode:
                draft_path = self.draft_path(key)
                draft = load_scene_draft(draft_path, self.scene_row)
                if draft != self.saved_draft:
                    raise ValueError("Entwurf wurde geändert. Bild erneut öffnen und prüfen.")
                review = scene_review_record(
                    self.scene_row, draft["annotator"], label_reviewer, rights_reviewer,
                    datetime.now(timezone.utc).isoformat(), rights, image_bytes, mask_bytes,
                )
                review["draft_sha256"] = hashlib.sha256(
                    json.dumps(draft, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode()
                ).hexdigest()
                sample.update(source_type="real_world_reviewed", training_eligible=True,
                              reviewed_model_sha256=MODEL_SHA256, real_world_review=review)
            for name, content in ((filename, image_bytes), (maskname, mask_bytes)):
                target = self.root / name
                target.parent.mkdir(parents=True, exist_ok=True)
                atomic_write(target, content)
            data["samples"].append(sample)
            atomic_write(manifest,json.dumps(data,ensure_ascii=False,indent=2).encode())
            self.polygons=[];self.accepted=[];self.suggestions=None;self.review_mode=False;self.image=None;self.mask=None;self.display_rgb=None;self.canvas.delete("all")
            self.scene_row = None
            self.saved_draft = None
            self.trace_tool = "polygon"
            self.viewport = None
            self.pan_start = None
            self.status.set("Lokal gespeichert. Kein Upload.")
        except Exception as e:messagebox.showerror("Speichern fehlgeschlagen",str(e))

if __name__=="__main__":
    p = argparse.ArgumentParser()
    p.add_argument("dataset", type=Path)
    p.add_argument("--scene-proposals", type=Path)
    p.add_argument("--scene-images", type=Path, help="Find report images by hash and enable queue navigation")
    args = p.parse_args()
    rows = load_review_report(args.scene_proposals) if args.scene_proposals else None
    if args.scene_images and rows is None:
        p.error("--scene-images requires --scene-proposals")
    paths = find_sources(args.scene_images, rows.values()) if args.scene_images else None
    window = tk.Tk()
    Annotator(window, args.dataset, rows, paths)
    window.mainloop()
