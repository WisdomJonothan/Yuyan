"""Build the secondary word frequency table from Jieba 0.42.1 (MIT).
Never import the package or run its installer. See NOTICE.md for attribution.
"""
import argparse
import hashlib
import math
from pathlib import Path
import struct
import tarfile

SOURCE = "https://files.pythonhosted.org/packages/c6/cb/18eeb235f833b726522d7ebed54f2278ce28ba9438e3135ab0278d9792a2/jieba-0.42.1.tar.gz"
SHA256 = "055ca12f62674fafed09427f176506079bc135638a14e23e25be909131928db2"


def build(path, dest):
    if hashlib.sha256(path.read_bytes()).hexdigest() != SHA256:
        raise ValueError("Unexpected jieba source archive")
    records = {}
    with tarfile.open(path) as tar:
        for line in tar.extractfile("jieba-0.42.1/jieba/dict.txt"):
            text, count, tag = line.decode("utf8").split()
            if not (1 <= len(text) <= 4 and int(count) >= 4):
                continue
            if not all(0x3400 <= ord(c) <= 0x9fff for c in text):
                continue
            key = int.from_bytes(text.encode("utf-16-be"), "big")
            name = 128 if len(text)>1 and tag in ("nr","nrfg","nrt") else 0
            records[key] = name | min(127, round(math.log(int(count))*8))
    items=sorted(records)
    with dest.open("wb") as out:
        out.write(struct.pack("<4sI",b"YYU1",len(items)))
        for k in items:
            out.write(struct.pack("<Q",k))
        out.write(bytes(records[k] for k in items))
    print("Entries",len(items))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source",type=Path,help=SOURCE)
    parser.add_argument("dest",type=Path)
    args = parser.parse_args()
    build(args.source,args.dest)
