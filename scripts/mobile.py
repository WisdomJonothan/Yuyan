"""Compile a shared, memory-mappable lexicon for QWERTY and T9.

The file has a 16-byte little-endian header, an offset directory, sorted
key records and a shared word pool. No runtime SQLite or language pack.
"""
from __future__ import annotations
from collections import defaultdict
import heapq
import math
import re
import struct

from data import CACHE, DATA, OUT, ROOT, FILES, fetch, entries
from lexical import hybrid

PHONE = OUT/"mobile"
ALPHA = "abcdefghijklmnopqrstuvwxyz"
KEYPAD = "22233344455566677778889999"
KEYMAP = str.maketrans(ALPHA,KEYPAD)

def build():
    CACHE.mkdir(parents=True,exist_ok=True)
    PHONE.mkdir(parents=True,exist_ok=True)
    for url in FILES:
        if "/cn_dicts/" in url:
            fetch(url)
    vocab=bytearray()
    keys=defaultdict(list)
    syllables=set()
    next_words=defaultdict(list)
    rec=struct.Struct("<hBB")
    count=0

    def add(word,seq,freq,extra=False):
        nonlocal count
        parts=seq.lower().split()
        py="".join(parts)
        if not 1<=len(py)<=38 or not py.isascii() or not py.isalpha() or len(parts)!=len(word):
            return
        if not re.fullmatch("[\u3400-\u9fff]+",word):
            return
        if len(parts)==1:
            syllables.add(py)
        text=word.encode()
        pronunciation="'".join(parts).encode("ascii")
        score=math.log(max(1,freq))-(21.0 if len(parts)==1 else 16.5)
        if extra:
            score+=1.4
        pos=len(vocab)
        vocab.extend(rec.pack(round(score*256),len(text),len(pronunciation)))
        vocab.extend(text);vocab.extend(pronunciation)
        keys[py].append(pos)
        keys[py.translate(KEYMAP)].append(pos)
        if 2<=len(parts)<=8 and (freq>=1000 or extra):
            initials="".join(p[0] for p in parts)
            keys[initials].append(pos | 0x80000000)
            keys[initials.translate(KEYMAP)].append(pos | 0x80000000)
        if 2<=len(parts)<=5 and freq>=4000:
            for length in range(1,min(len(parts),3)):
                previous=word[:length]
                choices=next_words[previous]
                pair=(freq,word[length:])
                if len(choices)<5:heapq.heappush(choices,pair)
                elif choices[0][0]<freq:heapq.heapreplace(choices,pair)
        count+=1

    for file in ["8105","41448","base"]:
        for word,pinyin,weight in (hybrid() if file=="base" else entries(file+".dict.yaml")):
            if file=="base" and weight<150:continue
            add(word,pinyin,weight)
    for source in ("yuyan.dict.yaml","daily.dict.yaml"):
        path=ROOT/"data"/source
        if not path.exists():continue
        for line in path.read_text(encoding="utf8").splitlines():
            if line.startswith("#") or line.count("\t")!=2:continue
            word,pinyin,weight=line.split("\t")
            add(word,pinyin,int(weight),True)

    offsets=bytearray()
    table=bytearray()
    def weight(v):
        return struct.unpack_from("<h",vocab,v&0x7fffffff)[0] - (1600 if v>>31 else 0)
    start=16+4*len(keys)
    for key in sorted(keys):
        items=keys[key]
        offsets.extend(struct.pack("<I",start+len(table)))
        if len(items)>1:
            items.sort(key=weight,reverse=True)
        items=items[:64]
        table.append(len(key));table.extend(key.encode("ascii"));table.append(len(items))
        table.extend(struct.pack("<%dI"%len(items),*items))
    with (PHONE/"pinyin.yym").open("wb") as out:
        out.write(struct.pack("<4sIII",b"YYM3",len(keys),start+len(table),count))
        out.write(offsets);out.write(table);out.write(vocab)
    (PHONE/"syllables.txt").write_text("\n".join(sorted(syllables)),encoding="utf8")
    with (PHONE/"follow.tsv").open("w",encoding="utf8",newline="\n") as out:
        for prev,items in sorted(next_words.items()):
            print(prev,*dict.fromkeys(p[1] for p in sorted(items,reverse=True)),sep="\t",file=out)
    print(f"{count:,} entries; {len(keys):,} keys; {(PHONE/'pinyin.yym').stat().st_size:,} bytes")

if __name__=="__main__":
    build()
