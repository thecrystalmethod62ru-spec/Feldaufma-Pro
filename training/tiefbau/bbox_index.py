"""Read the pinned Mendeley ZIP64 directory. No extraction or training."""
import argparse
import collections
import hashlib
import json
from pathlib import Path
import struct
import urllib.request
import urllib.parse
import zlib

URL = ('https://data.mendeley.com/public-files/datasets/rz8723t6d7/files/'
       '3339180e-a181-4d48-937e-14a72f40a572/file_downloaded')
TOTAL, START, LENGTH, COUNT = 9365648759, 9314340660, 51308001, 269807
DIRECTORY_SHA256 = 'd8199261cfde29aaa1e570a01303083b59feb61f257dd6b87d9722bbd22ae319'
SOURCE = {
    'title': 'Development of an AI Dataset for Object Detection at Construction Sites',
    'dataset_id': 'rz8723t6d7',
    'repository': 'Mendeley Data',
    'license': 'CC BY 4.0',
    'license_url': 'https://creativecommons.org/licenses/by/4.0/',
    'version_pages': [
        'https://data.mendeley.com/datasets/rz8723t6d7/1',
        'https://data.mendeley.com/datasets/rz8723t6d7/2',
    ],
    'contributors_v1': ['jongho na', 'HyuSoung Shin', 'IlDong Yun'],
    'additional_contributor_v2': 'JaeKang Lee',
    'archive_file_uuid': '3339180e-a181-4d48-937e-14a72f40a572',
    'archive_version_verified': False,
    'license_checked': '2026-12-14',
    'published_image_count': 87766,
    'scope': 'construction machinery; not verified pipe or cable annotations',
}
IMAGES = {b'jpg', b'jpeg', b'png', b'bmp', b'webp', b'tiff', b'tif'}
LABELS = {b'xml', b'json', b'txt', b'csv', b'yaml', b'yml'}


class PublicRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        parsed = urllib.parse.urlsplit(newurl)
        if parsed.scheme != 'https' or parsed.netloc not in {
                'data.mendeley.com', 'prod-dcd-datasets-public-files-eu-west-1.s3.eu-west-1.amazonaws.com'}:
            raise ValueError('Unexpected public download host')
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def read_range(start, length):
    end = start + length - 1
    if not (0 <= start <= end < TOTAL and length <= LENGTH + 98):
        raise ValueError('Invalid range')
    request = urllib.request.Request(URL, headers={'Range': f'bytes={start}-{end}',
        'Accept-Encoding': 'identity', 'User-Agent': 'FeldaufmassProResearch/1.0'})
    with urllib.request.build_opener(PublicRedirect).open(request, timeout=90) as response:
        if response.status != 206 or response.headers.get('Content-Range') != f'bytes {start}-{end}/{TOTAL}':
            raise ValueError('Server did not return the requested range')
        data = response.read(length + 1)
        if len(data) != length:
            raise ValueError('Short response')
        return data


def directory(raw):
    footer = raw[LENGTH:]
    if (len(footer) != 98 or footer[:4] != b'PK\x06\x06' or footer[56:60] != b'PK\x06\x07'
            or footer[76:80] != b'PK\x05\x06'
            or struct.unpack_from('<QQQ', footer, 32) != (COUNT, LENGTH, START)):
        raise ValueError('Unexpected ZIP64 footer')
    return raw[:LENGTH]


def expand_fields(extra, size, packed, offset, disk):
    fields = [size, packed, offset, disk]
    if 0xffffffff not in fields[:3] and disk != 65535:
        return fields
    cursor = 0
    while cursor + 4 <= len(extra):
        tag, length = struct.unpack_from('<HH', extra, cursor)
        cursor += 4
        if cursor + length > len(extra):
            raise ValueError('Truncated extra field')
        if tag == 1:
            end = cursor + length
            for index, width in enumerate((8, 8, 8, 4)):
                if fields[index] == (65535 if index == 3 else 0xffffffff):
                    if cursor + width > end:
                        raise ValueError('Truncated ZIP64 values')
                    fields[index] = int.from_bytes(extra[cursor:cursor+width], 'little')
                    cursor += width
            return fields
        cursor += length
    raise ValueError('Missing ZIP64 field')


def records(data, expected):
    pos = 0
    for _ in range(expected):
        if pos + 46 > len(data) or data[pos:pos+4] != b'PK\x01\x02':
            raise ValueError(f'Bad directory record at {pos}')
        n, extra, comment, disk = struct.unpack_from('<4H', data, pos+28)
        end = pos + 46 + n + extra + comment
        if not n or end > len(data):
            raise ValueError('Invalid record size')
        name = data[pos+46:pos+46+n]
        flags, method = struct.unpack_from('<HH', data, pos+8)
        crc, compressed, size = struct.unpack_from('<III', data, pos+16)
        local, = struct.unpack_from('<I', data, pos+42)
        start = pos + 46 + n
        size, compressed, local, disk = expand_fields(
            data[start:start+extra], size, compressed, local, disk)
        yield name, disk, local, flags, method, crc, compressed, size
        pos = end
    if pos != len(data):
        raise ValueError('Unused directory bytes')


def summarize(data, expected):
    counts, disks, images, labels = (collections.Counter() for _ in range(4))
    xml, js = collections.Counter(), collections.Counter()
    for row in records(data, expected):
        name, disk, local, flags, method, _, packed, size = row
        disks[disk] += 1
        leaf = name.replace(b'\\', b'/').rsplit(b'/', 1)[-1].lower()
        stem, _, ext = leaf.rpartition(b'.')
        key = ext.decode() if stem and ext in IMAGES | LABELS else ('other' if leaf else 'folder')
        counts[key] += 1
        if key == 'other' or not stem:
            continue
        if ext in IMAGES:
            images[stem] += 1
        elif ext in LABELS:
            labels[stem] += 1
            if ext in (b'xml', b'json'):
                (xml if ext == b'xml' else js)[stem] += 1
    return dict(directory_sha256=hashlib.sha256(data).hexdigest(), entries=expected,
                types=dict(counts), disk_fields=dict(disks), image_entries=sum(images.values()),
                possible_label_files=sum(labels.values()), distinct_image_stems=len(images),
                unique_stem_triplets=sum(n == xml[k] == js[k] == 1 for k, n in images.items()),
                images_missing_either_label=sum(n for k,n in images.items() if not xml[k] or not js[k]),
                training_eligible=False)


def probe(row, reader=read_range, validate=None):
    name, _, pos, flags, method, crc, packed, size = row
    if pos + 30 + len(name) + packed > START:
        return 'outside_payload'
    raw = reader(pos, min(START-pos, 30+len(name)+65535+packed))
    if (len(raw) < 30 or raw[:4] != b'PK\x03\x04' or struct.unpack_from('<HH', raw, 6) != (flags, method)):
        return 'header_mismatch'
    n, extra = struct.unpack_from('<HH', raw, 26)
    if raw[30:30+n] != name:
        return 'filename_mismatch'
    begin = 30 + n + extra
    buf = raw[begin:begin+packed]
    if len(buf) != packed:
        return 'short_payload'
    if method == 8:
        inflater = zlib.decompressobj(-15)
        try:
            buf = inflater.decompress(buf, size+1)
        except zlib.error:
            return 'bad_deflate'
        if not inflater.eof or inflater.unused_data:
            return 'bad_stream'
    if len(buf) != size or zlib.crc32(buf) != crc:
        return 'crc_or_size_mismatch'
    if validate:
        validate(buf)
    if not name.lower().endswith((b'.jpg', b'.jpeg')):
        return 'verified'
    return 'jpeg_markers_and_crc_ok' if buf.startswith(b'\xff\xd8') and buf.endswith(b'\xff\xd9') else 'bad_markers'


def scan_prefix(data, raw, expected=COUNT):
    """Decode complete images from one contiguous range, without retaining photos."""
    from PIL import Image
    import io
    lookup = {row[2]: row for row in records(data, expected) if row[1] == 2 and row[2] < len(raw)}
    stats, dimensions = collections.Counter(), collections.Counter()
    unique = set()
    for pos, row in sorted(lookup.items()):
        name, _, _, flags, method, _, packed, size = row
        if not name.lower().endswith((b'.jpg', b'.jpeg')):
            continue
        if pos + 30 > len(raw):
            continue
        n, extra = struct.unpack_from('<HH', raw, pos + 26)
        if pos + 30 + n + extra + packed > len(raw):
            stats['partial_record'] += 1
            continue
        if flags & 0x2041 or method not in (0, 8) or not 0 < size <= 8000000 or packed > 4000000:
            stats['skipped'] += 1
            continue

        def decode(buf):
            with Image.open(io.BytesIO(buf), formats=['JPEG']) as im:
                if im.width * im.height > 40000000:
                    raise ValueError('oversized')
                rgb = im.convert('RGB')
                unique.add((im.size, hashlib.sha256(rgb.tobytes()).digest()))
                dimensions[f'{im.width}x{im.height}'] += 1

        try:
            result = probe(row, lambda i,n: raw[i:i+n], decode)
            stats[result] += 1
        except (ValueError, OSError, SyntaxError):
            stats['decode_failed'] += 1
    return dict(range_bytes=len(raw), checks=dict(stats), distinct_rgb=len(unique),
                common_dimensions=dimensions.most_common(5))


def compare_coco(doc, dimensions, xml_boxes):
    """Check a single-image COCO record against Pascal VOC without assuming agreement."""
    try:
        images = doc['images']
        if not isinstance(images, list) or len(images) != 1:
            return 'json_image_count_review', []
        image = images[0]
        if (int(image['width']), int(image['height'])) != dimensions:
            return 'json_dimension_mismatch', []
        categories = {entry['id']: str(entry['name']).strip() for entry in doc['categories']}
        boxes = []
        w, h = dimensions
        for ann in doc['annotations']:
            if ann['image_id'] != image['id']:
                return 'json_image_id_mismatch', []
            name = categories[ann['category_id']]
            x, y, bw, bh = map(float, ann['bbox'])
            if not name or not (0 <= x < x+bw <= w and 0 <= y < y+bh <= h):
                return 'json_invalid_geometry', []
            boxes.append((name, x, y, x+bw, y+bh))
        names = [b[0] for b in boxes]
        if len(boxes) != len(xml_boxes):
            return 'json_xml_count_mismatch', names
        remaining = list(xml_boxes)
        for name, *coords in boxes:
            matches = [(sum(abs(a-b) for a,b in zip(coords, other[1:])), i)
                       for i, other in enumerate(remaining)
                       if other[0] == name and all(abs(a-b) <= 1.0 for a,b in zip(coords, other[1:]))]
            if not matches:
                return 'json_xml_box_mismatch', names
            remaining.pop(min(matches)[1])
        return 'json_xml_geometry_agrees', names
    except (TypeError, ValueError, KeyError, AttributeError, OverflowError):
        return 'json_schema_review', []


class RangeCache:
    """Bounded block cache for adjacent image and annotation records."""
    def __init__(self, reader, block_size=4*1024**2, max_blocks=8, end=START):
        if block_size <= 0 or max_blocks <= 0 or end <= 0:
            raise ValueError('Invalid cache configuration')
        self.reader, self.block_size, self.max_blocks, self.end = reader, block_size, max_blocks, end
        self.blocks = collections.OrderedDict()
        self.requests = self.bytes_read = self.hits = 0

    def __call__(self, start, length):
        if start < 0 or length < 0 or start + length > self.end:
            raise ValueError('Range outside archive payload')
        parts = []
        stop = start + length
        while start < stop:
            base = start // self.block_size * self.block_size
            if base not in self.blocks:
                count = min(self.block_size, self.end - base)
                block = self.reader(base, count)
                if len(block) != count:
                    raise ValueError('Short cache block')
                self.requests += 1
                self.bytes_read += count
                self.blocks[base] = block
                if len(self.blocks) > self.max_blocks:
                    self.blocks.popitem(last=False)
            else:
                self.hits += 1
            self.blocks.move_to_end(base)
            block = self.blocks[base]
            take = min(stop-start, len(block)-(start-base))
            parts.append(block[start-base:start-base+take])
            start += take
        return b''.join(parts)

    def report(self):
        return dict(requests=self.requests, bytes_read=self.bytes_read, cache_hits=self.hits)


def clustered_keys(keys, limit=256, cluster_size=32):
    """Sample contiguous groups across the archive, avoiding repeated keys."""
    if limit <= 0 or cluster_size <= 0:
        raise ValueError('Invalid sample size')
    total = min(limit, len(keys))
    if not total:
        return []
    groups = (total + cluster_size - 1) // cluster_size
    result = []
    remaining = total
    for i in range(groups):
        count = min(cluster_size, remaining)
        lower = i * len(keys) // groups
        upper = (i+1) * len(keys) // groups
        start = lower + (upper-lower-count)//2
        if start < lower or start + count > upper:
            # Small archives and non-divisible limits: deterministic full spread.
            return [keys[j*len(keys)//total] for j in range(total)]
        result.extend(keys[start:start+count])
        remaining -= count
    return result


def batch_keys(keys, offset, limit):
    if offset < 0 or not 1 <= limit <= 1024:
        raise ValueError('Invalid batch offset or size')
    if offset > len(keys):
        raise ValueError('Batch offset exceeds available candidates')
    return keys[offset:offset+limit]


def volume_report(data, reader=read_range, offset=None, limit=256):
    from PIL import Image
    import io
    volumes = collections.defaultdict(collections.Counter)
    members = collections.defaultdict(list)
    for row in records(data, COUNT):
        name, disk, pos, flags, method, crc, packed, size = row
        ext = name.rsplit(b'.', 1)[-1].lower()
        if ext not in (b'jpg', b'json', b'xml'):
            continue
        volumes[disk][ext.decode()] += 1
        if disk == 2 and pos + 30 + len(name) + packed <= START and not flags & 0x2041 and method in (0, 8) and 0 < packed <= 4000000 and 0 < size <= 8000000:
            members[ext].append(row)
    print('BBOX_VOLUMES', json.dumps(volumes), flush=True)
    by_type = [{r[0].replace(b'\\', b'/').rsplit(b'/', 1)[-1].lower().rsplit(b'.', 1)[0]: r
                for r in members[k]} for k in (b'jpg', b'json', b'xml')]
    common = sorted(set.intersection(*(set(m) for m in by_type)))
    print('BBOX_COMPLETE_CANDIDATES', len(common), flush=True)
    stats = collections.Counter()
    # Physical order improves locality across sequential, non-overlapping batches.
    ordered = sorted(common, key=lambda key: (by_type[0][key][2], key))
    sample_keys = clustered_keys(common, limit) if offset is None else batch_keys(ordered, offset, limit)
    sample_count = len(sample_keys)
    cached_reader = RangeCache(reader)
    schemas, classes = collections.Counter(), collections.Counter()
    unique_images = set()
    json_classes = collections.Counter()
    verified = []
    for key in sample_keys:
        decoded = {}
        complete = True
        for ext, mapping in zip((b'jpg', b'json', b'xml'), by_type):
            row = mapping[key]
            def validate(buf):
                if ext == b'jpg':
                    with Image.open(io.BytesIO(buf), formats=['JPEG']) as im:
                        if im.width * im.height > 40000000:
                            raise ValueError('oversized')
                        rgb = im.convert('RGB')
                        decoded['pixel_digest'] = hashlib.sha256(rgb.tobytes()).digest()
                        decoded['dimensions'] = im.size
                        stats['jpeg_decoded'] += 1
                elif ext == b'json':
                    obj = json.loads(buf)
                    decoded['json'] = obj
                    schemas['json:' + type(obj).__name__] += 1
                    if isinstance(obj, dict):
                        for field in sorted(obj)[:30]:
                            schemas['json_key:' + field[:80]] += 1
                    stats['json_parsed'] += 1
                else:
                    import xml.etree.ElementTree as ET
                    if b'<!DOCTYPE' in buf.upper():
                        raise ValueError('unsupported XML')
                    decoded['xml'] = ET.fromstring(buf)
                    schemas['xml_root:' + decoded['xml'].tag[:80]] += 1
                    stats['xml_parsed'] += 1
            try:
                result = probe(row, cached_reader, validate)
                if result not in ('jpeg_markers_and_crc_ok','verified'):
                    stats[result] += 1
                    complete = False
            except (OSError, ValueError, SyntaxError, EOFError) as e:
                stats[type(e).__name__] += 1
                complete = False
        if not complete:
            continue
        stats['complete_triplets'] += 1
        unique_images.add((decoded['dimensions'], decoded['pixel_digest']))
        root = decoded['xml']
        width, height = decoded['dimensions']
        if root.tag != 'annotation':
            stats['unrecognized_xml_schema'] += 1
            continue
        try:
            if (int(root.findtext('size/width')), int(root.findtext('size/height'))) != (width, height):
                stats['xml_dimension_mismatch'] += 1
                continue
            objects = root.findall('object')
            invalid = 0
            xml_boxes = []
            for obj in objects:
                name = (obj.findtext('name') or '').strip()
                x1, y1, x2, y2 = (float(obj.findtext('bndbox/' + field))
                                  for field in ('xmin', 'ymin', 'xmax', 'ymax'))
                if not name or not (0 <= x1 < x2 <= width and 0 <= y1 < y2 <= height):
                    invalid += 1
                else:
                    classes[name[:80]] += 1
                    xml_boxes.append((name, x1, y1, x2, y2))
            stats['xml_valid_boxes'] += len(objects) - invalid
            stats['xml_invalid_boxes'] += invalid
            stats['xml_geometry_ok' if objects and not invalid else 'xml_geometry_review'] += 1
            if objects and not invalid:
                result, names = compare_coco(decoded['json'], (width, height), xml_boxes)
                stats[result] += 1
                json_classes.update(names)
                if result == 'json_xml_geometry_agrees':
                    verified.append(dict(key_sha256=hashlib.sha256(key).hexdigest(),
                                         rgb_sha256=decoded['pixel_digest'].hex(),
                                         width=width, height=height,
                                         classes=dict(collections.Counter(names))))
        except (ValueError, TypeError):
            stats['xml_geometry_review'] += 1
    stats['distinct_sample_rgb'] = len(unique_images)
    print('BBOX_RANGE_IO', json.dumps(cached_reader.report()), flush=True)
    print('BBOX_JSON_CLASSES', json.dumps(json_classes), flush=True)
    print('BBOX_SCHEMA', json.dumps(schemas), flush=True)
    print('BBOX_CLASSES', json.dumps(classes), flush=True)
    print('BBOX_DECODE', json.dumps(stats), flush=True)
    return dict(volumes=volumes, candidate_triplets=len(common), sampled_triplets=sample_count,
                sample_checks=stats, schemas=schemas, sampled_xml_classes=classes,
                sampled_json_classes=json_classes, range_io=cached_reader.report(),
                batch_offset=offset, next_offset=None if offset is None else offset+sample_count,
                batch_limit=limit, verified_records=verified)


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--offset', type=int, default=None)
    parser.add_argument('--limit', type=int, choices=range(1, 1025), default=256)
    args = parser.parse_args()
    if args.offset is not None and args.offset < 0:
        parser.error('offset must be nonnegative')
    data = directory(read_range(START, TOTAL-START))
    report = summarize(data, COUNT)
    if report['directory_sha256'] != DIRECTORY_SHA256:
        raise ValueError('Archive directory fingerprint changed; review source before processing')
    report['source'] = SOURCE
    report['published_count_delta'] = report['image_entries'] - SOURCE['published_image_count']
    print('BBOX_DIRECTORY', json.dumps(report), flush=True)
    report['prefix'] = scan_prefix(data, read_range(0, 48*1024**2))
    print('BBOX_PHYSICAL', json.dumps(report['prefix']))
    report.update(volume_report(data, offset=args.offset, limit=args.limit))
    Path('bbox-summary.json').write_text(json.dumps(report, indent=2))
