"""Bounded range-backed ZIP directory reader for the public 4TU utility dataset."""
import collections
import io
import json
import re
import urllib.request
import urllib.parse
import zipfile

HOSTS = {"data.4tu.nl", "s3.data.4tu.nl"}
DATASET = "96303227-5886-41c9-8607-70fdd2cfe7c1"
MAX_BYTES = 8 * 1024**2
BLOCK = 256 * 1024
IMAGES = {".jpg", ".jpeg", ".png", ".tif", ".tiff", ".bmp", ".webp", ".heic"}


class Redirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        parsed = urllib.parse.urlsplit(newurl)
        if parsed.scheme != "https" or parsed.netloc not in HOSTS:
            raise ValueError("Unreviewed redirect host")
        return super().redirect_request(req, fp, code, msg, headers, newurl)


class RangeFile(io.RawIOBase):
    def __init__(self, url, size, reader=None):
        parsed = urllib.parse.urlsplit(url)
        if parsed.scheme != "https" or parsed.netloc not in HOSTS or not 0 < size:
            raise ValueError("Unexpected archive URL or size")
        self.url, self.size, self.pos = url, size, 0
        self.reader = reader or self.remote
        self.cache = collections.OrderedDict()
        self.bytes_read = 0

    def readable(self): return True
    def seekable(self): return True
    def tell(self): return self.pos

    def seek(self, offset, whence=0):
        pos = offset if whence == 0 else self.pos + offset if whence == 1 else self.size + offset if whence == 2 else -1
        if pos < 0:
            raise ValueError("Negative seek")
        self.pos = pos
        return pos

    def remote(self, start, size):
        end = start + size - 1
        req = urllib.request.Request(self.url, headers={"Range":f"bytes={start}-{end}",
            "Accept-Encoding":"identity", "User-Agent":"FeldaufmassProResearch/1.0"})
        with urllib.request.build_opener(Redirect).open(req, timeout=30) as resp:
            if resp.status != 206 or resp.headers.get("Content-Range") != f"bytes {start}-{end}/{self.size}":
                raise ValueError("Range unsupported")
            if resp.headers.get("Content-Encoding","identity") != "identity":
                raise ValueError("Unexpected encoding")
            return resp.read(size+1)

    def read(self, n=-1):
        left = max(0, self.size-self.pos)
        n = left if n < 0 else min(n,left)
        if n > MAX_BYTES:
            raise ValueError("Directory read exceeds cap")
        result = bytearray()
        while n:
            start = self.pos // BLOCK * BLOCK
            size = min(BLOCK,self.size-start)
            if start not in self.cache:
                if self.bytes_read+size > MAX_BYTES:
                    raise ValueError("Archive range budget exceeded")
                raw = self.reader(start,size)
                if len(raw) != size:
                    raise ValueError("Range length mismatch")
                self.bytes_read += size
                self.cache[start] = raw
                if len(self.cache) > 8:
                    self.cache.popitem(last=False)
            else:
                self.cache.move_to_end(start)
            offset = self.pos-start
            take = min(n,size-offset)
            result.extend(self.cache[start][offset:offset+take])
            self.pos += take
            n -= take
        return bytes(result)


def scan(stream):
    from pathlib import PurePosixPath
    with zipfile.ZipFile(stream) as z:
        infos = z.infolist()
        if len(infos)>100000:
            raise ValueError("Entry count cap")
        counts = collections.Counter()
        images = []
        for f in infos:
            if f.is_dir():
                continue
            path = PurePosixPath(f.filename.replace(chr(92),"/"))
            ext = path.suffix.lower()
            counts[ext or "(no extension)"] += 1
            if ext in IMAGES:
                images.append(dict(member=f.filename, size=f.file_size, crc32=f.CRC,
                    encrypted=bool(f.flag_bits & 1)))
        return dict(entries=len(infos), extensions=dict(counts), image_candidates=len(images),
                    image_members=images, range_bytes=stream.bytes_read,
                    content_verified=0, training_eligible=False)


def self_test():
    buf=io.BytesIO()
    with zipfile.ZipFile(buf,"w") as z:
        z.writestr("site/photo.jpg",b"not an image")
        z.writestr("site/radar.dat",b"fixture")
        z.writestr("padding.bin",b"0"*(BLOCK*3))
    raw=buf.getvalue()
    stream=RangeFile("https://data.4tu.nl/test",len(raw),lambda start,size:raw[start:start+size])
    report=scan(stream)
    assert report["image_candidates"]==1 and report["content_verified"]==0
    assert report["range_bytes"]<len(raw) and report["training_eligible"] is False
    print("UTILITY_ZIP_SELF_TEST_OK")


if __name__=="__main__":
    import argparse
    from pathlib import Path
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--self-test",action="store_true")
    p.add_argument("--output",type=Path)
    a=p.parse_args()
    if a.self_test:
        self_test()
    else:
        if not a.output:p.error("output required")
        url="https://data.4tu.nl/v2/articles/"+DATASET
        req=urllib.request.Request(url,headers={"Accept":"application/json","User-Agent":"FeldaufmassProResearch/1.0"})
        with urllib.request.build_opener(Redirect).open(req,timeout=30) as resp:
            raw=resp.read(8_000_001)
        if len(raw)>8_000_000:raise ValueError("Metadata cap")
        meta=json.loads(raw)
        if meta["doi"]!="10.4121/"+DATASET+".v1" or meta["license"]["name"]!="CC0" or not meta["is_public"] or meta["is_embargoed"]:
            raise ValueError("Dataset identity or rights changed")
        files=[f for f in meta["files"] if f["name"].lower().endswith(".zip")]
        if len(files)!=13:raise ValueError("Unexpected archive count")
        results, errors=[], []
        for f in files:
            try:
                link=f.get("downloadUrl") or f.get("download_url")
                if not isinstance(link,str):raise ValueError("Missing download URL")
                result=scan(RangeFile(link,int(f["size"])))
                results.append(dict(archive=f["name"],archive_size=f["size"],**result))
                print("UTILITY_ZIP",json.dumps({k:v for k,v in results[-1].items() if k!="image_members"}),flush=True)
            except (OSError,ValueError,TypeError,KeyError,zipfile.BadZipFile) as e:
                errors.append(dict(archive=f["name"],error=str(e)[:200]))
                print("UTILITY_ZIP_ERROR",json.dumps(errors[-1]),flush=True)
        summary=dict(archives=len(files),scanned=len(results),failed=len(errors),
            image_candidates=sum(r["image_candidates"] for r in results),
            range_bytes=sum(r["range_bytes"] for r in results),
            content_verified=0,training_eligible=0)
        a.output.write_text(json.dumps(dict(summary=summary,archives=results,errors=errors,
            source_doi=meta["doi"],license="CC0-1.0",production_approved=False),indent=2))
        print("UTILITY_ZIP_SUMMARY",json.dumps(summary),flush=True)
        if not results:raise RuntimeError("No accessible ZIP directory")
