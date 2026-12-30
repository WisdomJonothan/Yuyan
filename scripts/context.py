"""Optional build step for the two read-only context tables (Python 3.10+ and NumPy).

Input is one fixed, independent, synthetic Chinese dialogue shard. No benchmark,
user dictionary, keyboard text or remote inference is used. See NOTICE.md.
"""
from collections import Counter
from pathlib import Path
from tempfile import TemporaryDirectory
import argparse
import gzip
import hashlib
import json
import math
import re
import struct
import numpy as np

SOURCE=("https://huggingface.co/datasets/DALabCommunity/Haidass-Chat-2.0-146M-Data/"
        "resolve/1215c7d20ee5e1a8c0e7b4111a13b65278da9e77/zh/haidass_zh_part_00.jsonl.gz")
SHA256="82c97b98d98a42674ba6b26ee8cae3ffabe577e2e98ba4dbfdcd1d19cfb5b4b6"
SEGMENT=re.compile(r"[\u4e00-\u9fff]{2,}")

def collect(source,raw):
    # 1,2 mark the start and the end. Never count a transition across turns.
    pairs=Counter()
    def batch(items,dest):
        data=("\x01"+"\x02\x01".join(items)+"\x02").encode("utf-16-le")
        c=np.frombuffer(data,dtype="<u2").astype("uint64")
        k=(c[:-2]<<32)|(c[1:-1]<<16)|c[2:]
        k[c[1:-1]>2].tofile(dest)
    items=[]
    with gzip.open(source,"rt",encoding="utf8") as stream,raw.open("wb") as dest:
        for row in stream:
            for m in json.loads(row)["messages"]:
                if m["role"] not in ("user","assistant"):continue
                for s in SEGMENT.findall(m["content"]):
                    t="\x01"+s+"\x02"
                    pairs.update(map(str.__add__,t,t[1:]))
                    items.append(s)
            if len(items)>=32000:
                batch(items,dest)
                items=[]
        if items:batch(items,dest)
    # Sort on disk. A run split at a block boundary must be counted in both
    # blocks even when each fragment alone is below the cut-off.
    a=np.memmap(raw,dtype=np.uint64,mode="r+")
    a.sort()
    counts=Counter()
    for i in range(0,len(a),500000):
        v,c=np.unique(a[i:i+500000],return_counts=True)
        mask=c>=16
        mask[0]=mask[-1]=True
        for k,n in zip(v[mask].tolist(),c[mask].tolist()):counts[k]+=n
    del a
    return pairs,counts

# Both formats have 65,537 unsigned indices after the header. The high
# character selects a bucket, then a sorted low key selects a quantized score.
def encode(pairs,dest):
    prior=Counter()
    left=Counter()
    for (x,y),n in pairs.items():
        prior[y]+=n
        left[x]+=n
    total=sum(prior.values())
    rows={}
    for (x,y),n in pairs.items():
        if n<8:continue
        logp=math.log((n+0.5)/(left[x]+120))
        logq=math.log(prior[y]/total)
        rows.setdefault(ord(x),[]).append((ord(y),min(255,round(-logp*16)),min(255,round(-logq*16))))
    offset=0
    block=bytearray()
    index=[]
    for ch in range(65536):
        index.append(offset)
        for rec in sorted(rows.get(ch,())):
            block.extend(struct.pack('<HBB',*rec))
            offset+=1
    index.append(offset)
    with dest.open('wb') as f:
        f.write(struct.pack('<4sI',b'YYB1',offset))
        f.write(struct.pack('<65537I',*index))
        f.write(block)
    print('Saved',offset,'transitions',dest.stat().st_size)

def triples(pairs,counts,dest):
    left=Counter()
    for (x,y),n in pairs.items():left[x]+=n
    offsets=[0]*65537
    data=bytearray()
    for k,v in sorted(counts.items()):
        if v<16:continue
        i,j,h=k>>32,(k>>16)&65535,k&65535
        a,b,c=chr(i),chr(j),chr(h)
        base=(pairs[b+c]+.5)/(left[b]+100)
        lift=math.log((v+5)/(pairs[a+b]*base+5))
        if lift<.25:continue
        data.extend(struct.pack("<IB",k&0xffffffff,round(min(4,lift)*32)))
        offsets[i+1]+=1
    for i in range(65536):offsets[i+1]+=offsets[i]
    with dest.open("wb") as f:
        f.write(struct.pack('<4sI',b'YYT1',offsets[-1]))
        f.write(struct.pack('<65537I',*offsets))
        f.write(data)
    print('triples',offsets[-1],dest.stat().st_size)

if __name__=="__main__":
    cli=argparse.ArgumentParser(description=__doc__,epilog=SOURCE)
    cli.add_argument("shard",type=Path,help="local haidass_zh_part_00.jsonl.gz")
    cli.add_argument("--out",type=Path,default=Path(__file__).resolve().parents[1]/"data")
    opt=cli.parse_args()
    digest=hashlib.sha256()
    with opt.shard.open("rb") as f:
        for block in iter(lambda:f.read(1<<20),b""):digest.update(block)
    if digest.hexdigest()!=SHA256:raise SystemExit("Unexpected source shard")
    opt.out.mkdir(parents=True,exist_ok=True)
    with TemporaryDirectory(dir=opt.out) as tmp:
        pairs,counts=collect(opt.shard,Path(tmp)/"triples.raw")
        encode(pairs,opt.out/"pairs.bin")
        triples(pairs,counts,opt.out/"triples.bin")
