import io
import unittest
import zipfile

from bbox_index import summarize, probe, records, scan_prefix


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
