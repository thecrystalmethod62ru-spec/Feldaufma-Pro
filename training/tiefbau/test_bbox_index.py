import io
import unittest
import zipfile

from bbox_index import summarize, probe, records, scan_prefix, compare_coco, RangeCache, batch_keys, clustered_keys


class IndexTest(unittest.TestCase):
    def test_large_offsets(self):
        from bbox_index import expand_fields
        import struct
        extra = struct.pack('<HHQ', 1, 8, 9_000_000_000)
        self.assertEqual(expand_fields(extra, 7, 9, 0xffffffff, 2), [7, 9, 9_000_000_000, 2])
        with self.assertRaises(ValueError):
            expand_fields(extra[:-1], 7, 9, 0xffffffff, 2)

    def test_prefix(self):
        from PIL import Image
        f, jpg = io.BytesIO(), io.BytesIO()
        Image.new("RGB", (16, 16)).save(jpg, "JPEG")
        with zipfile.ZipFile(f, "w") as archive:
            for name in ("a.jpg", "b.jpg", "c.jpg"):
                archive.writestr(name, jpg.getvalue())
            offset = archive.start_dir
        raw = f.getvalue()
        data = bytearray(raw[offset:-22])
        for i in range(3):
            data[i*51+34] = 2
        report = scan_prefix(bytes(data), raw[:offset-1], 3)
        self.assertEqual(report["distinct_rgb"], 1)
        self.assertEqual(report["checks"], {"jpeg_markers_and_crc_ok": 2, "partial_record": 1})

    def test_inventory(self):
        for method in (0, 8):
            f = io.BytesIO()
            with zipfile.ZipFile(f, 'w', compression=method) as z:
                for name in ('photos/A.JPG', 'labels/a.xml', 'labels/a.json', 'b.png', 'other/b.png', 'b.txt', 'x.bin'):
                    z.writestr(name, b'\xff\xd8test\xff\xd9')
                offset = z.start_dir
            raw = f.getvalue()
            central = raw[offset:-22]
            summary = summarize(central, 7)
            samples = list(records(central, 7))
            self.assertEqual((summary['image_entries'], summary['possible_label_files'],
                              summary['unique_stem_triplets']), (3, 3, 1))
            self.assertEqual(probe(samples[0], lambda i,n: raw[i:i+n]), 'jpeg_markers_and_crc_ok')
            self.assertEqual(probe(samples[0], lambda i,n: b'bad'), 'header_mismatch')
            for invalid in (central[:-1], central+b'x', b'x'+central):
                with self.assertRaises(ValueError):
                    summarize(invalid, 7)

    def test_coco_voc_agreement(self):
        doc = {
            'images': [{'id': 42, 'width': 1920, 'height': 1080}],
            'categories': [{'id': 7, 'name': 'excavator'}],
            'annotations': [{'image_id': 42, 'category_id': 7, 'bbox': [10, 20, 100, 200]}],
        }
        boxes = [('excavator', 10, 20, 110, 220)]
        self.assertEqual(compare_coco(doc, (1920, 1080), boxes),
                         ('json_xml_geometry_agrees', ['excavator']))
        self.assertEqual(compare_coco(doc, (1920, 1080), [('excavator', 10, 20, 111, 220)])[0],
                         'json_xml_geometry_agrees')
        self.assertEqual(compare_coco(doc, (1920, 1080), [('excavator', 10, 20, 112, 220)])[0],
                         'json_xml_box_mismatch')
        self.assertEqual(compare_coco(doc, (1920, 1080), [])[0],
                         'json_xml_count_mismatch')
        self.assertEqual(compare_coco(doc, (1280, 720), boxes)[0], 'json_dimension_mismatch')
        doc['annotations'][0]['image_id'] = 999
        self.assertEqual(compare_coco(doc, (1920, 1080), boxes)[0], 'json_image_id_mismatch')
        doc['annotations'][0]['image_id'] = 42
        doc['annotations'][0]['bbox'] = [10, 20, -1, 200]
        self.assertEqual(compare_coco(doc, (1920, 1080), boxes)[0], 'json_invalid_geometry')
        doc['annotations'][0]['bbox'] = [10, 20, 100, 200]
        doc['annotations'][0]['category_id'] = 99
        self.assertEqual(compare_coco(doc, (1920, 1080), boxes)[0], 'json_schema_review')

    def test_batch_keys(self):
        keys = list(range(550))
        batches = [batch_keys(keys, offset, 256) for offset in range(0, len(keys), 256)]
        self.assertEqual([x for batch in batches for x in batch], keys)
        self.assertEqual(batch_keys(keys, len(keys), 256), [])
        with self.assertRaises(ValueError):
            batch_keys(keys, -1, 256)
        with self.assertRaises(ValueError):
            batch_keys(keys, 0, 1025)
        with self.assertRaises(ValueError):
            batch_keys(keys, len(keys)+1, 256)
        sample = clustered_keys(keys, 256)
        self.assertEqual(len(set(sample)), 256)

    def test_range_cache(self):
        source = bytes(range(29))
        calls = []
        def read(start, length):
            calls.append((start, length))
            return source[start:start+length]
        cache = RangeCache(read, block_size=8, max_blocks=2, end=len(source))
        self.assertEqual(cache(6, 8), source[6:14])
        self.assertEqual(cache(7, 4), source[7:11])
        self.assertEqual(len(calls), 2)
        self.assertEqual(cache(24, 5), source[24:29])
        self.assertEqual(calls[-1], (24, 5))
        self.assertEqual(len(cache.blocks), 2)
        self.assertEqual(cache(0, 1), source[:1])
        self.assertEqual(cache.report()['requests'], 4)
        with self.assertRaises(ValueError):
            cache(28, 2)
