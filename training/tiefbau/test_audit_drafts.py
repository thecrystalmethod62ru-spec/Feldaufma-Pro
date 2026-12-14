"""Run from training/tiefbau with python -m unittest test_audit_drafts."""
import io
import json
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile

from PIL import Image

from audit_drafts import audit, digest


class AuditDrafts(unittest.TestCase):
    def package(self, test=False, **changes):
        pixels = Image.new("L", (5, 5), 255)
        pixels.paste(12, (1, 1, 4, 4))
        raw = io.BytesIO()
        pixels.save(raw, "PNG")
        mask = raw.getvalue()
        row = dict(source_sha256="a"*64, oriented_rgb_sha256="b"*64,
                   width=5, height=5, labelled_pixels={"12": 9},
                   polygons=[dict(class_id=12, polygon_xy=[[1,1],[4,1],[4,4],[1,4]])])
        data = dict(schema_version=1, training_eligible=False)
        if test:
            row.update(mask_file="mask.png", mask_sha256=digest(mask), intended_split="test",
                       commercial_evaluation_authorized=False,
                       annotation_method="manual_without_model_predictions")
            row.update(changes)
            data.update(status="unreviewed_evaluation_candidate", **row)
        else:
            row.update(draft_mask="mask.png", draft_mask_sha256=digest(mask))
            row.update(changes)
            data.update(status="unreviewed_utility_polygon_draft", samples=[row])
        buffer = io.BytesIO()
        with ZipFile(buffer, "w") as archive:
            archive.writestr("drafts.json", json.dumps(data))
            archive.writestr("mask.png", mask)
        return buffer

    def test_quarantine(self):
        report = audit([self.package(), self.package(True, source_sha256="c"*64,
                                                     oriented_rgb_sha256="d"*64, labelled_pixels=9)])
        self.assertEqual(len(report["drafts"]), 2)
        self.assertEqual(report["training_eligible_count"], 0)
        self.assertFalse(report["original_images_verified"])

    def test_originals(self):
        with TemporaryDirectory() as folder:
            root = Path(folder)
            photo = Image.new("RGB", (5, 5), (10, 20, 30))
            photo.save(root / "test.png")
            source = digest((root / "test.png").read_bytes())
            def check_original(rgb_hash):
                package = self.package(source_sha256=source, oriented_rgb_sha256=rgb_hash)
                return audit([package], originals=root)
            self.assertTrue(check_original(digest(photo.tobytes()))["original_images_verified"])
            with self.assertRaisesRegex(ValueError, "decoded pixels"):
                check_original("c"*64)
            (root / "test.png").unlink()
            with self.assertRaisesRegex(ValueError, "missing"):
                check_original(digest(photo.tobytes()))

    def test_large_utility_original(self):
        from scene_annotation import find_sources
        with TemporaryDirectory() as folder:
            root = Path(folder)
            photo = Image.new("RGB", (5, 5))
            photo.save(root / "test.png")
            # Padding after IEND changes the source hash but not the RGB pixels.
            with (root / "test.png").open("ab") as stream:
                stream.write(bytes(4_000_000))
            source = digest((root / "test.png").read_bytes())
            with self.assertRaisesRegex(ValueError, "missing"):
                find_sources(root, [{"source_sha256": source}])
            package = self.package(source_sha256=source, oriented_rgb_sha256=digest(photo.tobytes()))
            self.assertTrue(audit([package], originals=root)["original_images_verified"])

    def test_leakage(self):
        for changes in (dict(source_sha256="c"*64), dict(oriented_rgb_sha256="c"*64)):
            with self.assertRaisesRegex(ValueError, "Repeated"):
                audit([self.package(), self.package(True, **changes)])

    def test_mismatch(self):
        for change in (dict(draft_mask_sha256="c"*64), dict(labelled_pixels=12),
                       dict(polygons=[dict(class_id=13, polygon_xy=[[1,1],[4,1],[4,4],[1,4]])])):
            with self.assertRaises(ValueError):
                audit([self.package(**change)])
        with self.assertRaises(ValueError):
            audit([self.package(True, intended_split="train")])
