"""Read the pinned Mendeley ZIP64 directory. No extraction or training."""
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
        yield name, disk, local, flags, method, crc, compressed, size
        pos = end
    if pos != len(data):
        raise ValueError('Unused directory bytes')


def summarize(data, expected):
    counts, disks, images, labels = (collections.Counter() for _ in range(4))
    probes = []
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
            if (len(probes) < 3 and ext in (b'jpg', b'jpeg') and disk == 0
                    and not flags & 0x2041 and method in (0, 8)
                    and 0 < packed <= 2_000_000 and 0 < size <= 8_000_000
                    and local + 30 + len(name) + packed <= START):
                probes.append(row)
        elif ext in LABELS:
            labels[stem] += 1
    return dict(directory_sha256=hashlib.sha256(data).hexdigest(), entries=expected,
                types=dict(counts), disk_fields=dict(disks), image_entries=sum(images.values()),
                possible_label_files=sum(labels.values()), unique_stem_pairs=sum(
                    n == 1 and labels[k] == 1 for k, n in images.items()),
                training_eligible=False), probes


def probe(row, reader=read_range):
    name, _, pos, flags, method, crc, packed, size = row
    if pos + 30 + len(name) + packed > START:
        return 'outside_payload'
    raw = reader(pos, min(START-pos, 30+len(name)+65535+packed))
    if (raw[:4] != b'PK\x03\x04' or struct.unpack_from('<HH', raw, 6) != (flags, method)):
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
    return 'jpeg_markers_and_crc_ok' if buf.startswith(b'\xff\xd8') and buf.endswith(b'\xff\xd9') else 'bad_markers'


if __name__ == '__main__':
    data = directory(read_range(START, TOTAL-START))
    report, candidates = summarize(data, COUNT)
    print('BBOX_DIRECTORY', json.dumps(report), flush=True)
    report['jpeg_probes'] = [probe(c) for c in candidates]
    print('BBOX_PROBES', report['jpeg_probes'])
    Path('bbox-summary.json').write_text(json.dumps(report, indent=2))
