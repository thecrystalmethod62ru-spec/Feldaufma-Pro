"""Small offline regression tests for annotation suggestions and review."""

import hashlib
import io
import json
import tempfile
import unittest
from unittest.mock import patch
from pathlib import Path

import numpy as np
from PIL import Image, ImageOps

from dataset import DIAGNOSTIC_HOLDOUT, diagnostic_originals, validate, validate_real_world
from rasterize import rasterize
from scene_annotation import (
    MODEL_SHA256, SCENE_ARCHIVE_ID, SCENE_RENDER_PIXELS, SCENE_SOURCE, decode_verified, generate_report,
    load_review_report, load_scene_draft, scene_draft, scene_review_record, straight_trace, suggest,
)
from scene_viewport import SceneViewport


def encode(image, fmt="PNG", **kwargs):
    output = io.BytesIO()
    image.save(output, format=fmt, **kwargs)
    return output.getvalue()


def digest(raw):
    return hashlib.sha256(raw).hexdigest()


class SceneAnnotationTest(unittest.TestCase):
    def setUp(self):
        image = Image.new("RGB", (240, 160), "red")
        exif = image.getexif()
        exif[274] = 6
        self.raw = encode(image, "JPEG", exif=exif)
        with Image.open(io.BytesIO(self.raw)) as original:
            self.image = ImageOps.exif_transpose(original)
        self.row = {
            "width": 160, "height": 240, "source_sha256": digest(self.raw),
            "pixel_sha256": digest(self.image.tobytes()), "annotation_status": "unreviewed",
            "near_duplicate_review_required": True, "training_eligible": False,
            "commercial_training_authorized": False,
        }
        self.queue = {
            "schema_version": 1, "status": "annotation_queue_not_training_data",
            "source_url": SCENE_SOURCE, "archive_id": SCENE_ARCHIVE_ID,
            "production_approved": False, "summary": {"training_eligible": 0}, "rows": [self.row],
        }

    def test_zoom_preserves_cursor_anchor_and_full_resolution_vertex(self):
        image = Image.new("RGB", (1920, 1080), "blue")
        viewport = SceneViewport(image, (1000, 700))
        target = 430, 280
        source_x, source_y = viewport.to_image(*target)
        viewport.zoom(*target, factor=3)
        self.assertAlmostEqual(viewport.to_image(*target)[0], source_x)
        self.assertAlmostEqual(viewport.to_image(*target)[1], source_y)
        viewport.pan(-55, -34)
        mapped = viewport.to_canvas(source_x, source_y)
        self.assertAlmostEqual(mapped[0], target[0] - 55)
        self.assertAlmostEqual(mapped[1], target[1] - 34)
        self.assertAlmostEqual(viewport.to_image(*mapped)[0], source_x)
        self.assertAlmostEqual(viewport.to_image(*mapped)[1], source_y)
        self.assertEqual(viewport.render().size, (1000, 700))
        self.assertEqual(viewport.render().getpixel((0, 0)), (0, 0, 255))

    def test_viewport_clamps_pan_and_restores_portrait_image(self):
        image = Image.new("RGB", (721, 1500))
        viewport = SceneViewport(image, (1000, 700))
        fit_size = viewport.display_size
        viewport.zoom(120, 310, factor=100)
        self.assertEqual(viewport.scale, 4)
        viewport.pan(-10000, -10000)
        self.assertEqual(viewport.to_image(*viewport.display_size), image.size)
        viewport.pan(10000, 10000)
        self.assertEqual(viewport.to_image(0, 0), (0, 0))
        viewport.reset()
        self.assertEqual(viewport.display_size, fit_size)
        self.assertEqual(viewport.to_image(*fit_size), image.size)

    def test_hash_addressed_review_and_exif_orientation(self):
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            (root / "renamed.jpg").write_bytes(self.raw)
            detector = lambda image, prompts: [("pipe", .91, [0, 0, *image.size])]
            queue_bytes = json.dumps(self.queue).encode()
            report = generate_report(queue_bytes, root, detector, 1)
            path = root / "proposals.json"
            path.write_text(json.dumps(report))
            row = load_review_report(path)[self.row["source_sha256"]]
            self.assertEqual(row["suggestions"][0]["box_xyxy"], [0, 0, 160, 240])
            self.assertEqual(row["suggestions"][0]["possible_class_ids"], [13, 14, 15])
            self.assertFalse(row["training_eligible"])
            self.assertEqual(report["training_eligible_count"], 0)
            report["rows"][0]["suggestions"][0]["box_xyxy"][2] = 161
            path.write_text(json.dumps(report))
            with self.assertRaisesRegex(ValueError, "geometry"):
                load_review_report(path)
            (root / "renamed.jpg").write_bytes(self.raw + b"extra")
            with self.assertRaisesRegex(ValueError, "missing or modified"):
                generate_report(queue_bytes, root, detector, 1)

    def test_tiles_translate_clip_and_merge_only_matching_prompts(self):
        def detector(image, prompts):
            if "pipe" not in prompts:
                return []
            if image.width == 1600:
                return [("pipe", .51, [720, 10, 800, 70]), ("unmapped", .96, [1, 1, 4, 4])]
            return [("pipe", .88, [-5, 10, 80, 70]), ("cable conduit", .85, [0, 10, 80, 70]),
                    ("pipe", .96, [0, 5, 1, 5]), ("pipe", .97, [0, float("nan"), 5, 6])]
        boxes, unknown = suggest(Image.new("RGB", (1600, 1000)), detector, tiles=True)
        self.assertEqual(unknown, 1)
        matching = [b for b in boxes if b["box_xyxy"] == [720, 10, 800, 70]]
        self.assertEqual({b["prompt"] for b in matching}, {"pipe", "cable conduit"})
        self.assertFalse(any(b["view"] == "full" for b in boxes))

    def test_utilities_and_trench_survive_crowded_proposal_budget(self):
        def detector(image, prompts):
            rows = [("excavator", .95, [i*12, 0, i*12+10, 10]) for i in range(35)]
            rows += [("pipe valve", .35, [0, 20, 10, 30]),
                     ("corrugated cable duct", .36, [20, 20, 30, 30]),
                     ("trench bottom", .33, [0, 40, 100, 60])]
            return [row for row in rows if row[0] in prompts]
        boxes, unknown = suggest(Image.new("RGB", (500, 100)), detector, tiles=False)
        self.assertEqual(len(boxes), 30)
        self.assertEqual(unknown, 0)
        prompts = {b["prompt"] for b in boxes}
        self.assertTrue({"pipe valve", "corrugated cable duct", "trench bottom"} <= prompts)
        self.assertEqual(next(b for b in boxes if b["prompt"] == "pipe valve")["possible_class_ids"], [16])

    def test_trench_focus_and_tiles_have_geometry_prompts(self):
        calls = []
        def detector(image, prompts):
            calls.append((image.size, prompts))
            if "person" not in prompts and "open utility trench" in prompts:
                return [("open utility trench", .70, [10, 10, 100, 100])]
            return []
        boxes, unknown = suggest(Image.new("RGB", (1920, 1080)), detector, tiles=True)
        self.assertEqual(len(calls), 6)
        self.assertEqual(unknown, 0)
        self.assertTrue(any(b["view"] == "trench_focus" for b in boxes))
        self.assertTrue(any(b["view"].startswith("tile_") for b in boxes))
        self.assertTrue(all(b["possible_class_ids"] == [9, 10, 11] for b in boxes))

    def test_known_illustration_excluded_before_model_sees_it(self):
        rendered = {**self.row, "source_sha256": "1" * 64, "pixel_sha256": min(SCENE_RENDER_PIXELS)}
        queue = {**self.queue, "rows": [rendered, self.row]}
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            (root / "photo.jpg").write_bytes(self.raw)
            report = generate_report(json.dumps(queue).encode(), root, lambda *_: [], 1)
            self.assertEqual(report["excluded_illustrations"], [rendered["source_sha256"]])
            self.assertEqual(report["rows"][0]["source_sha256"], self.row["source_sha256"])
            with self.assertRaisesRegex(ValueError, "Rendered"):
                scene_review_record(rendered, "a", "b", "c", "2026-12-12", "record", b"", b"")

    def test_draft_round_trip_restores_finished_and_pending_geometry(self):
        polygon = ([(1.5, 3), (15, 3), (9, 20)], 13)
        vertices = [(34, 55.25), (38, 51)]
        draft = scene_draft(self.row, " annotator ", [polygon], vertices, 255)
        with tempfile.TemporaryDirectory() as work:
            path = Path(work) / "draft.json"
            self.assertIsNone(load_scene_draft(path, self.row))
            path.write_text(json.dumps(draft))
            self.assertEqual(load_scene_draft(path, self.row), draft)
            self.assertEqual(draft["active_class"], 255)
            self.assertEqual(draft["annotator"], "annotator")
            self.assertIs(draft["training_eligible"], False)
            with self.assertRaisesRegex(ValueError, "does not match"):
                load_scene_draft(path, {**self.row, "source_sha256": "1" * 64})
            path.write_text(json.dumps({**draft, "training_eligible": True}))
            with self.assertRaisesRegex(ValueError, "does not match"):
                load_scene_draft(path, self.row)

    def test_draft_rejects_bad_geometry_or_class(self):
        with self.assertRaisesRegex(ValueError, "outside"):
            scene_draft(self.row, "a", [], [(160, 1)], 13)
        with self.assertRaisesRegex(ValueError, "outside"):
            scene_draft(self.row, "a", [], [(float("nan"), 1)], 13)
        with self.assertRaisesRegex(ValueError, "draft class"):
            scene_draft(self.row, "a", [([(1, 1), (2, 1), (1, 2)], 300)], [], 13)

    def test_straight_trace_marks_only_the_selected_strip(self):
        bounds = (32, 24)
        contour = straight_trace((4, 8), (20, 8), (12, 11), bounds)
        self.assertEqual(contour, [(4, 8), (20, 8), (20, 11), (4, 11)])
        self.assertEqual(straight_trace((20, 8), (4, 8), (12, 11), bounds),
                         [(20, 8), (4, 8), (4, 11), (20, 11)])
        mask = np.full((24, 32), 255, dtype=np.uint8)
        rasterize(mask, contour, 13)
        self.assertEqual(np.count_nonzero(mask == 13), 16 * 3)
        self.assertTrue(np.all(mask[8:11, 4:20] == 13))
        angled = straight_trace((4, 4), (14, 14), (6, 12), bounds)
        np.testing.assert_allclose(angled, [(4, 4), (14, 14), (11, 17), (1, 7)])

    def test_straight_trace_rejects_invalid_edge_points(self):
        bounds = (32, 24)
        for points, message in (
            (((4, 8), (4, 8), (4, 12)), "weiter auseinander"),
            (((4, 8), (20, 8), (12, 8.5)), "mindestens 1 Pixel"),
            (((4, 8), (20, 8), (24, 11)), "zwischen Anfang und Ende"),
            (((1, 1), (12, 12), (2, 15)), "über den Bildrand"),
        ):
            with self.subTest(points=points), self.assertRaisesRegex(ValueError, message):
                straight_trace(*points, bounds)

    def test_draft_restores_an_unfinished_straight_trace(self):
        draft = scene_draft(self.row, "a", [], [(4, 8), (20, 8)], 13, "strip")
        with tempfile.TemporaryDirectory() as work:
            path = Path(work) / "draft.json"
            path.write_text(json.dumps(draft))
            self.assertEqual(load_scene_draft(path, self.row)["trace_tool"], "strip")
            self.assertIs(draft["training_eligible"], False)
            path.write_text(json.dumps({**draft, "vertices": draft["vertices"] + [[12, 11]]}))
            with self.assertRaisesRegex(ValueError, "pending points"):
                load_scene_draft(path, self.row)

    def test_seen_diagnostic_photo_is_blocked_by_export_and_original_identity(self):
        image = encode(decode_verified(self.raw, self.row))
        mask = encode(Image.new("L", self.image.size, 13))
        record = scene_review_record(self.row, "a", "b", "c", "2026-12-12", "record", image, mask)
        original = json.loads(DIAGNOSTIC_HOLDOUT.read_text(encoding="utf-8"))[
            "additional_previously_inspected"][0]["original_sha256"]
        self.assertNotEqual(digest(image), original)
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            image_path, mask_path = root / "image.png", root / "mask.png"
            image_path.write_bytes(image)
            mask_path.write_bytes(mask)
            # Even a different export with valid review hashes retains the original ID.
            manual = {**record, "label_method": "manual_independent", "source_image_id": original}
            for split in ("train", "val", "test"):
                with self.subTest(split=split), self.assertRaisesRegex(ValueError, "diagnostic photo"):
                    validate_real_world({"split": split, "real_world_review": manual}, image_path, mask_path)

            # An unchanged original must also be rejected without a source ID.
            manual.pop("source_image_id")
            with patch("dataset.diagnostic_originals", return_value={digest(image)}):
                with self.assertRaisesRegex(ValueError, "diagnostic photo"):
                    validate_real_world({"split": "train", "real_world_review": manual}, image_path, mask_path)

    def test_exported_originals_and_site_aliases_cannot_cross_splits(self):
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            rows = []
            for n, split in enumerate(("train", "val", "test")):
                image_path, mask_path = root / f"{n}.jpg", root / f"{n}.png"
                Image.new("RGB", (32, 32), (n * 60, 35, 40)).save(image_path)
                Image.new("L", (32, 32), 13).save(mask_path)
                rows.append(dict(image=image_path.name, mask=mask_path.name, split=split,
                    site_group=f"fixture_site_{n}", source_type="real_world_reviewed",
                    commercial_training_authorized=True, rights_record="fixture only",
                    real_world_review=dict(rights_status="reviewed_approved",
                        privacy_status="reviewed_approved", label_status="independently_reviewed",
                        rights_reviewer="rights", label_reviewer="labels", annotator="drawing",
                        reviewed_at="2026-12-17", license="CC0-1.0", source_page=f"fixture {n}",
                        author="fixture", rights_evidence="fixture only", label_method="manual_independent",
                        image_sha256=digest(image_path.read_bytes()), mask_sha256=digest(mask_path.read_bytes()),
                        source_image_id=digest(f"original {n}".encode()),
                        source_pixel_sha256=digest(f"source pixels {n}".encode()))))
            manifest = root / "manifest.json"
            def write(samples):
                manifest.write_text(json.dumps(dict(schema_version=1, samples=samples)))
            write(rows)
            self.assertEqual({k:len(v) for k,v in validate(manifest).items()}, dict(train=1,val=1,test=1))
            for field in ("source_image_id", "source_pixel_sha256"):
                linked = {**rows[1], "real_world_review": {**rows[1]["real_world_review"],
                          field: rows[0]["real_world_review"][field]}}
                write([rows[0], linked, rows[2]])
                with self.subTest(field=field), self.assertRaisesRegex(ValueError, "identity overlaps"):
                    validate(manifest)
            write([rows[0], {**rows[1], "site_group": " FIXTURE_SITE_0 "}, rows[2]])
            with self.assertRaisesRegex(ValueError, "Site leakage"):
                validate(manifest)

    def test_diagnostic_inventory_cannot_silently_disappear_or_allow_training(self):
        data = json.loads(DIAGNOSTIC_HOLDOUT.read_text(encoding="utf-8"))
        self.assertEqual(len(data["cohort"]), 25)
        self.assertEqual(len(diagnostic_originals()), 72)
        self.assertTrue(all(row["original_sha256"] in diagnostic_originals()
                            for row in data["additional_previously_inspected"]))
        with tempfile.TemporaryDirectory() as work:
            path = Path(work) / "holdout.json"
            with patch("dataset.DIAGNOSTIC_HOLDOUT", path):
                with self.assertRaises(FileNotFoundError):
                    diagnostic_originals()
                data["cohort"][0]["training_eligible"] = True
                path.write_text(json.dumps(data), encoding="utf-8")
                with self.assertRaisesRegex(ValueError, "diagnostic photo exclusion"):
                    diagnostic_originals()

    def test_outdoor_intake_reuses_existing_quarantined_drafts_by_original(self):
        root = DIAGNOSTIC_HOLDOUT.parent
        intake = json.loads((root / "outdoor_photo_intake_2026-12-15.json").read_text())
        linked = [row for row in intake["rows"] if row["status"] == "existing_draft_pending_review"]
        self.assertEqual(len(linked), 2)
        for row in linked:
            with self.subTest(page_id=row["page_id"]):
                ref = row["existing_draft"]
                staging = json.loads((root / ref["staging_report"]).read_text())
                drafted = next(r for r in staging["rows"] if r["id"] == ref["id"])
                source = json.loads((root / ref["original_report"]).read_text())
                original = (source["sha256"] if "sha256" in source else
                            next(r["original_sha256"] for r in source["rows"] if r["id"] == ref["id"]))
                self.assertEqual(row["original_sha256"], original)
                self.assertEqual(row["site_group_hypothesis"], drafted["site_group"])
                self.assertEqual(ref["staged_image_sha256"], drafted["image_sha256"])
                self.assertEqual(ref["staged_mask_sha256"], drafted["mask_sha256"])
                self.assertEqual(drafted["split"], "quarantine")
                self.assertIs(drafted["training_eligible"], False)
                for flag in ("training_eligible", "commercial_training_authorized", "evaluation_eligible"):
                    self.assertIs(row[flag], False)
        mattes = next(row for row in linked if row["existing_draft"]["id"] == "mattes_trench")
        self.assertNotEqual(mattes["original_sha256"], mattes["existing_draft"]["staged_image_sha256"])

    def test_round70_and_71_diagnostic_originals_remain_excluded(self):
        experiments = DIAGNOSTIC_HOLDOUT.parent / "experiments"
        negative = json.loads((experiments / "round70/negative_diagnostic.json").read_text())
        positive = json.loads((experiments / "round71/results_review.json").read_text())
        expected = {row["original_sha256"] for row in negative["results"]}
        expected.update(row["sha256"] for row in positive["reviewed_sources"])
        self.assertEqual(len(expected), 7)
        self.assertLessEqual(expected, diagnostic_originals())

    def test_review_requires_second_person_geometry_and_hash_bound_mask(self):
        image = encode(decode_verified(self.raw, self.row))
        mask = encode(Image.new("L", self.image.size, 13))
        with self.assertRaisesRegex(ValueError, "second reviewer"):
            scene_review_record(self.row, "a", " A ", "b", "2026-12-12", "record", image, mask)
        with self.assertRaisesRegex(ValueError, "foreground"):
            ignored = encode(Image.new("L", self.image.size, 255))
            scene_review_record(self.row, "a", "b", "c", "2026-12-12", "record", image, ignored)
        record = scene_review_record(self.row, "a", "b", "c", "2026-12-12", "record", image, mask)
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            image_path, mask_path = root / "image.png", root / "mask.png"
            image_path.write_bytes(image)
            mask_path.write_bytes(mask)
            sample = {"split": "train", "reviewed_model_sha256": MODEL_SHA256, "real_world_review": record}
            validate_real_world(sample, image_path, mask_path)
            with self.assertRaisesRegex(ValueError, "training-only"):
                validate_real_world({**sample, "split": "val"}, image_path, mask_path)
            mask_path.write_bytes(encode(Image.new("L", self.image.size, 14)))
            with self.assertRaisesRegex(ValueError, "bytes changed"):
                validate_real_world(sample, image_path, mask_path)


if __name__ == "__main__":
    unittest.main()
