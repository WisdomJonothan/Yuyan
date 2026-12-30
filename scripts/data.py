"""Fetch pinned upstream dictionaries and compile the distributable data.

Requires Python 3.10+, Windows tar.exe with 7z support and an x64 Windows host.
No Python packages or network access are required at input time.
"""
from __future__ import annotations

import concurrent.futures
import hashlib
import os
import re
import shutil
import struct
import subprocess
import sys
import time
import urllib.request
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CACHE = Path(os.environ.get("YUYAN_CACHE", ROOT / ".cache")).resolve()
OUT = ROOT / "out"
DATA = OUT / "data"
SCHEMA = CACHE / "schema"
ICE = "https://raw.githubusercontent.com/iDvel/rime-ice/1b6b7d8f02889df9a7fb17e6597bcb4b3835c8f9/"
STROKE = "https://raw.githubusercontent.com/rime/rime-stroke/f82e1d854e8bed022a743e6bbdeb798b6193ce07/"
RIME = "https://github.com/rime/librime/releases/download/1.19.0/rime-1.19.0-Windows-msvc-x64.7z"
FILES = {
    RIME: "bbe49f598d85f6877637ddc912eb2915cc9e0d3901cf0853d64296ae6606e124",
    ICE+"cn_dicts/8105.dict.yaml": "1f9a42b91dea6982baee2551981780271aeffd78876662b9c9f324e56b37b120",
    ICE+"cn_dicts/41448.dict.yaml": "39102601365554433396fa64947010f5a15e7a2c27d22f6cce4d80775919e7bc",
    ICE+"cn_dicts/base.dict.yaml": "1de30492140ebe050d221f29af612f8ec3c1e8045487c8777c89c131c8e715cb",
    ICE+"cn_dicts/ext.dict.yaml": "028f95be1ebfbbcb7984d5bd8db593e47b754623a35371172e46e36f2d12da27",
    ICE+"double_pinyin.schema.yaml": "46393c3fb4d19349e89b14e7177d1e92fa09218a7964f0f8c891022aa1bfeb0c",
    ICE+"double_pinyin_flypy.schema.yaml": "73c4f66483b7ff19c3bd64308df37de2d22693511711f75da657d1b179b88e32",
    ICE+"double_pinyin_mspy.schema.yaml": "4ac404a2264858b4136b1003ca4b8b61960f654b196d0d979e2dae782ff7b1db",
    ICE+"double_pinyin_sogou.schema.yaml": "5fbef7d040cbb6ae5db4b18b94c9968171ac8c646c72aa7b26a7c5d03c32b0d8",
    ICE+"double_pinyin_abc.schema.yaml": "fc37dd64b683208a0ea6e96e77a59c39c1b68c6176f276bc2dc22e091f55ef58",
    ICE+"double_pinyin_jiajia.schema.yaml": "4cf23dcc9cc640990fb62764cd1af60ec5cda839acf81add45e80c333ede7fda",
    ICE+"double_pinyin_ziguang.schema.yaml": "72218f6d1f1c022e017b523ae191677d36e907c6dde1c2fd577baa0bf9d205a5",
    ICE+"en_dicts/en.dict.yaml": "1049164da983c1c5a933d6401df9a8e5f8a378b0c67b102e0f75f0a65226ec44",
    ICE+"en_dicts/en_ext.dict.yaml": "67151f461391047171c18541673f0cc2d10b52b9860e489d7ddd75a1b11354ad",
    ICE+"en_dicts/cn_en.txt": "e52ffc88598eb3d4db476a10064df3e8bbb6c23bc4c3969723f3dfab45ad4089",
    ICE+"radical_pinyin.dict.yaml": "298bb907aff1d17fdc34e097f35dcfd3547e8a28d2640fa2c87340ce7e2ce058",
    STROKE+"stroke.dict.yaml": "b3e93dce89c185f45c3d6e189b86b3a8626913352cc85e1094c786579a665791",
    STROKE+"LICENSE": "da7eabb7bafdf7d3ae5e9f223aa5bdc1eece45ac569dc21b3b037520b4464768",
    STROKE+"AUTHORS": "f0cbba217e049471ccb40751b7d2e1c98144bb2ad4ec15b9f5af057121ec99d6",
}

def fetch(url: str) -> Path:
    name = url.rsplit("/", 1)[-1]
    if name in {"LICENSE", "AUTHORS"}:
        name = "stroke-" + name
    target = CACHE / name
    for n in range(4):
        if target.is_file() and hashlib.sha256(target.read_bytes()).hexdigest() == FILES[url]:
            return target
        if n == 3:
            raise RuntimeError("Failed SHA-256 check: " + name)
        try:
            with urllib.request.urlopen(url, timeout=70) as response:
                contents = response.read()
            if hashlib.sha256(contents).hexdigest() != FILES[url]:
                raise ValueError("SHA-256 mismatch: " + name)
            target.write_bytes(contents)
        except (OSError, ValueError):
            if n == 2:
                raise
            time.sleep(1+n)
    raise RuntimeError(name)

def entries(filename: str):
    with (CACHE/filename).open(encoding="utf-8-sig") as fp:
        for line in fp:
            if not line or line.startswith("#") or "\t" not in line:
                continue
            fields = line.strip().split("\t")
            if len(fields) >= 2:
                yield fields[0], fields[1], int(fields[2]) if len(fields) >= 3 and fields[2].isdigit() else 0

def prepare_schemas():
    for name in ["8105", "41448", "base", "ext"]:
        f = name + ".dict.yaml"
        if name == "base":
            from lexical import hybrid
            with (SCHEMA/"cn_dicts"/f).open("w",encoding="utf8",newline="\n") as dest:
                print('---\nname: base\nversion: "2.0"\nsort: by_weight\n...',file=dest)
                for word,py,w in hybrid():
                    print(word,py,w,file=dest,sep="\t")
        else:
            shutil.copy2(CACHE / f, SCHEMA / "cn_dicts" / f)
    for p in (ROOT / "data").glob("*.yaml"):
        shutil.copy2(p, SCHEMA / p.name)
    normal = (SCHEMA/"yuyan.schema.yaml").read_text(encoding="utf-8")
    config = (SCHEMA/"default.yaml").read_text(encoding="utf-8")
    names = []
    for suffix in ["fuzzy", "natural", "flypy", "abc", "jiajia", "mspy", "sogou", "ziguang"]:
        name = "yy_" + suffix
        names.append(name)
        schema = normal.replace("schema_id: yuyan", "schema_id: "+name).replace(
            "dictionary: yuyan", "dictionary: yuyan\n  prism: "+name)
        if suffix == "fuzzy":
            extra = []
            for a,b in [("z","zh"),("c","ch"),("s","sh"),("l","n"),("f","h")]:
                for src,dst in [(a,b),(b,a)]:
                    extra.append(f"    - derive/^{src}([aeiouv].*)$/{dst}$1/")
            for ending in ["an","en","in"]:
                extra.extend([f"    - derive/{ending}$/{ending}g/", f"    - derive/{ending}g$/{ending}/"])
            schema = schema.replace("\ntranslator:", "\n"+"\n".join(extra)+"\n\ntranslator:")
        else:
            fn = "double_pinyin" + ("" if suffix=="natural" else "_"+suffix) + ".schema.yaml"
            source = (CACHE/fn).read_text(encoding="utf-8").split("\nspeller:\n")[1]
            algebra = source.split("\n  algebra:\n",1)[1]
            rules = []
            for line in algebra.splitlines():
                if line and not line.startswith(" "):
                    break
                if line.startswith("    - "):
                    rules.append(line.split("  #",1)[0].rstrip())
            if len(rules)<15:
                raise RuntimeError("Incomplete double pinyin rules for "+name)
            schema = schema.split("  algebra:",1)[0].replace("alphabet: abcdefghijklmnopqrstuvwxyz",
                "alphabet: abcdefghijklmnopqrstuvwxyz;") + "  algebra:\n"+"\n".join(rules)+"\n\ntranslator:\n"+(
                schema.split("\ntranslator:\n",1)[1].split("\n  preedit_format:",1)[0])+"\nmenu:\n  page_size: 5\n"
        dest = SCHEMA/(name+".schema.yaml")
        if not dest.exists() or dest.read_text(encoding="utf-8")!=schema:
            dest.write_text(schema,encoding="utf-8")
    config = config.replace("  - schema: yuyan","  - schema: yuyan\n"+"\n".join("  - schema: "+n for n in names))
    (SCHEMA/"default.yaml").write_text(config,encoding="utf-8")
    return ["yuyan", *names]

def readings():
    # Keep exact single-syllable readings. The normal Rime candidate list
    # also contains completions, which should not enter automatic rewrites.
    sounds=defaultdict(dict)
    for word,code,freq in entries("8105.dict.yaml"):
        if re.fullmatch("[\u3400-\u9fff]",word) and re.fullmatch("[a-z]+",code):
            sounds[code][word]=max(freq,sounds[code].get(word,0))
    with (DATA/"readings.tsv").open("w",encoding="utf8",newline="\n") as out:
        for code,words in sorted(sounds.items()):
            print(code,"".join(sorted(words,key=words.get,reverse=True)[:32]),sep="\t",file=out)

def extra_tables():
    readings()
    alphabet = defaultdict(list)
    for filename in ["cn_en.txt","en_ext.dict.yaml","en.dict.yaml"]:
        for text,code,_ in entries(filename):
            key=code.lower()
            if re.fullmatch("[a-z]{2,30}",key) and text not in alphabet[key]:
                alphabet[key].append(text)
    with (DATA / "english.tsv").open("w",encoding="utf-8",newline="\n") as out:
        for key,words in sorted(alphabet.items()):
            print(key,*words[:4],file=out,sep="\t")

    freq = {word:w for word,_,w in entries("8105.dict.yaml")}
    index = defaultdict(dict)
    for word,code,w in entries("radical_pinyin.dict.yaml"):
        if not re.fullmatch("[a-z']+",code):
            continue
        parts=code.split("'")
        for key in {"".join(parts),"".join(p[:1] for p in parts)}:
            if len(key)>=2:
                index[key][word]=max(w, index[key].get(word,0))
    for word,code,_ in entries("stroke.dict.yaml"):
        if re.fullmatch("[hspnz]+",code):
            index[code][word]=freq.get(word,1)
    with (DATA/"components.tsv").open("w",encoding="utf-8",newline="\n") as out:
        for key,words in sorted(index.items()):
            print(key,*sorted(words, key=words.get,reverse=True)[:50],sep="\t",file=out)

    # Word boundaries can cross a commit. Compact, sorted keys cover common
    # 2–4 character joins with no logging or learned text on disk.
    weights = {}
    for word,_,weight in entries("base.dict.yaml"):
        if not 2<=len(word)<=4 or weight<1200 or not re.fullmatch("[\u3400-\u9fff]+",word):
            continue
        key=int.from_bytes(word.encode("utf-16-be"),"big")
        weights[key]=max(weight,weights.get(key,0))
    keys = sorted(weights)
    with (DATA/"joins.bin").open("wb") as out:
        for k in keys:
            out.write(struct.pack("<Q",k))
        for k in keys:
            out.write(struct.pack("<I",min(weights[k],2**31-1)))
    print(f"{len(alphabet)} Latin codes, {len(index)} component codes, {len(keys)} word joins")

def main():
    for path in [CACHE, SCHEMA / "cn_dicts", CACHE/"build-user", DATA/"build"]:
        path.mkdir(exist_ok=True,parents=True)
    with concurrent.futures.ThreadPoolExecutor(5) as pool:
        list(pool.map(fetch,FILES))
    subprocess.run(["tar.exe","-xf",str(fetch(RIME)),"dist/bin/rime_deployer.exe","dist/lib/rime.dll"],
                   cwd=CACHE,check=True)
    rime = CACHE/"dist/lib/rime.dll"
    shutil.copy2(rime, CACHE/"dist/bin/rime.dll")
    shutil.copy2(rime, OUT/"rime.dll")
    names=prepare_schemas()
    subprocess.run([str(CACHE/"dist/bin/rime_deployer.exe"),"--build",str(CACHE/"build-user"),str(SCHEMA),
                   str(DATA/"build")],cwd=CACHE,check=True)
    for name in names:
        for suffix in [".schema.yaml",".prism.bin"]:
            if not (DATA/"build"/(name+suffix)).is_file():
                raise RuntimeError("Missing compiled schema: "+name+suffix)
    extra_tables()
    shutil.copy2(ROOT/"data/symbols.tsv", DATA/"symbols.tsv")
    for p in ["stroke-LICENSE","stroke-AUTHORS"]:
        shutil.copy2(CACHE/p, OUT/(p+".txt"))
    shutil.copy2(ROOT/"licenses/librime.txt", OUT/"LICENSE-librime.txt")
    print("Data ready: "+", ".join(names))

if __name__=="__main__":
    main()
