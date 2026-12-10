#!/usr/bin/env python3
"""Developer-only installer for the pinned local LLM experiment."""
import argparse
import hashlib
import json
import pathlib
import re
import shlex
import shutil
import subprocess
import tarfile
import tempfile
import urllib.request

TAG = "b13132"
ASSET = f"llama-{TAG}-bin-android-arm64.tar.gz"
RELEASE = f"https://api.github.com/repos/ggml-org/llama.cpp/releases/tags/{TAG}"
MODEL_URL = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf"
MODEL_SHA = "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db"
REMOTE = "/data/local/tmp/feldaufmass-llm"
LIMIT = 1024**3


def digest(path):
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024*1024), b""):
            h.update(chunk)
    return h.hexdigest()


def request(url):
    return urllib.request.urlopen(urllib.request.Request(url,headers={
        "User-Agent":"Feldaufmass-development-probe/1"
    }),timeout=60)


def download(url, path, expected, limit=LIMIT):
    if path.exists() and digest(path)==expected:
        return
    with tempfile.NamedTemporaryFile(dir=path.parent,delete=False) as f:
        temp=pathlib.Path(f.name)
        try:
            n=0
            with request(url) as source:
                while True:
                    data=source.read(1024*1024)
                    if not data:
                        break
                    n+=len(data)
                    if n>limit:
                        raise ValueError("Download too large")
                    f.write(data)
            f.close()
            if digest(temp)!=expected:
                raise ValueError("SHA-256 mismatch; refusing installation")
            temp.replace(path)
        finally:
            temp.unlink(missing_ok=True)


def asset_info():
    with request(RELEASE) as f:
        release=json.loads(f.read(4*1024*1024))
    if release.get("tag_name")!=TAG or release.get("draft"):
        raise ValueError("Unexpected release")
    assets=[a for a in release.get("assets",[]) if a.get("name")==ASSET]
    if len(assets)!=1:
        raise ValueError("Pinned CPU ARM64 asset unavailable")
    asset=assets[0]
    sha=asset.get("digest","")
    url=f"https://github.com/ggml-org/llama.cpp/releases/download/{TAG}/{ASSET}"
    if not re.fullmatch(r"sha256:[0-9a-f]{64}",sha) or asset.get("browser_download_url")!=url:
        raise ValueError("Missing or invalid official asset checksum")
    return url,sha[7:]


def extract_runtime(archive, target):
    # Flatten only named CLI and shared libraries, never extract arbitrary paths.
    selected={}
    aliases={}
    with tarfile.open(archive,"r:gz") as tar:
        total=0
        for member in tar:
            name=pathlib.PurePosixPath(member.name).name
            if name!="llama-cli" and not re.fullmatch(r"lib[A-Za-z0-9_.+-]+\.so(?:\.[0-9]+)*",name):
                continue
            if name in selected or name in aliases:
                raise ValueError("Duplicate runtime file")
            if member.issym():
                link=pathlib.PurePosixPath(member.linkname)
                if len(link.parts)!=1 or link.name in ("",".",".."):
                    raise ValueError("Unsupported runtime symlink")
                aliases[name]=link.name
                continue
            if not member.isfile() or member.size<1:
                raise ValueError("Unsupported runtime archive entry")
            total+=member.size
            if total>LIMIT:
                raise ValueError("Expanded runtime too large")
            file=target/name
            with tar.extractfile(member) as src, file.open("xb") as dst:
                shutil.copyfileobj(src,dst)
            selected[name]=file
        while aliases:
            ready=[name for name,link in aliases.items() if link in selected]
            if not ready:
                raise ValueError("Unresolved library aliases")
            for name in ready:
                file=target/name
                shutil.copyfile(selected[aliases.pop(name)],file)
                selected[name]=file
    if "llama-cli" not in selected:
        raise ValueError("llama-cli missing in release")
    # ELF64 little-endian AArch64: reject desktop files.
    for file in selected.values():
        with file.open("rb") as f:
            header=f.read(20)
        if len(header)!=20 or header[:6]!=b"\x7fELF\x02\x01" or int.from_bytes(header[18:20],"little")!=183:
            raise ValueError("Unexpected executable architecture: "+file.name)
    return selected


def checked(args, timeout=30):
    r=subprocess.run(args,stdin=subprocess.DEVNULL,capture_output=True,
        text=True,encoding="utf-8",errors="replace",timeout=timeout)
    if r.returncode:
        raise RuntimeError(f"{args[0]} failed: {r.stderr[-500:]}")
    return r.stdout


def install(args):
    cache=args.cache
    cache.mkdir(parents=True,exist_ok=True)
    base=["adb"]+(["-s",args.serial] if args.serial else [])
    abi=checked(base+["shell","getprop ro.product.cpu.abilist"]).strip().split(",")
    if "arm64-v8a" not in abi:
        raise ValueError("Requires ARM64 Android")
    url,sha=asset_info()
    archive=cache/ASSET
    model=cache/"model.gguf"
    print("Downloading/verifying official runtime and 491 MB model...",flush=True)
    download(url,archive,sha)
    download(MODEL_URL,model,MODEL_SHA)
    with tempfile.TemporaryDirectory() as tmp:
        files=extract_runtime(archive,pathlib.Path(tmp))
        files["model.gguf"]=model
        checked(base+["shell","mkdir -p "+REMOTE+" && chmod 700 "+REMOTE])
        # Do not execute anything until every pushed file has been verified.
        for name,path in sorted(files.items()):
            remote=REMOTE+"/"+name
            pending=remote+".pending"
            expected=digest(path)
            checked(base+["push",str(path),pending],timeout=300)
            actual=checked(base+["shell","sha256sum "+shlex.quote(pending)]).split()
            if not actual or actual[0]!=expected:
                raise ValueError("Device checksum mismatch: "+name)
            checked(base+["shell","chmod "+("700" if name=="llama-cli" else "600")+" "+shlex.quote(pending)+" && mv "+shlex.quote(pending)+" "+shlex.quote(remote)])
        help_text=checked(base+["shell","export LD_LIBRARY_PATH="+REMOTE+"; "+REMOTE+"/llama-cli --help"],timeout=30)
        for flag in ("--single-turn","--no-display-prompt","--threads-batch","--gpu-layers"):
            if flag not in help_text:
                raise ValueError("Runtime CLI lacks required option: "+flag)
    manifest={"runtime_tag":TAG,"runtime_sha256":sha,"model_sha256":MODEL_SHA,
              "architecture":"arm64-v8a","deployment_authorized":False}
    (cache/"installation.json").write_text(json.dumps(manifest,indent=2)+"\n",encoding="utf-8")
    print("Verified local installation. Open AR and run llm_ar_probe.py; no inference has run yet.")


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial")
    parser.add_argument("--cache",type=pathlib.Path,default=pathlib.Path.home()/".feldaufmass-dev"/"llm")
    args=parser.parse_args()
    try:
        install(args)
    except (OSError,ValueError,RuntimeError,tarfile.TarError,subprocess.TimeoutExpired) as e:
        parser.exit(2,"Installation stopped: "+str(e)+"\n")


if __name__=="__main__":
    main()
