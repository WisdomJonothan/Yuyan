"""Make an independent evaluation set locally, never a training input.

Only sentence identifiers and a verification hash are checked in. Mandarin
text is downloaded from the Tatoeba project, see https://tatoeba.org/en/downloads.
"""
import argparse
import bz2
from collections import defaultdict
import hashlib
from pathlib import Path
import re
import urllib.request
from data import ROOT,CACHE,OUT,FILES,entries,fetch

SOURCE="https://downloads.tatoeba.org/exports/per_language/cmn/cmn_sentences_detailed.tsv.bz2"
def digest(s):
    return hashlib.sha256(s.encode("utf8")).hexdigest()

def generate(freeze):
    CACHE.mkdir(parents=True,exist_ok=True)
    OUT.mkdir(parents=True,exist_ok=True)
    fetch(next(x for x in FILES if x.endswith("/8105.dict.yaml")))
    sounds=defaultdict(set)
    for char,pinyin,weight in entries("8105.dict.yaml"):
        if len(char)==1 and weight>0 and re.fullmatch("[a-z]+",pinyin):
            sounds[char].add(pinyin)
    path=CACHE/SOURCE.rsplit("/",1)[-1]
    if not path.exists():
        with urllib.request.urlopen(SOURCE,timeout=70) as response:
            path.write_bytes(response.read())
    pool={}
    with bz2.open(path,"rt",encoding="utf8") as rows:
        for line in rows:
            number,lang,s,*_=line.strip().split("\t")
            s=s.strip("。！？")
            if not re.fullmatch("[\u4e00-\u9fff]{4,10}",s):continue
            if any(len(sounds.get(ch,()))!=1 for ch in s):continue
            code="".join(next(iter(sounds[ch])) for ch in s)
            pool[int(number)]=(s,code)
    ids=ROOT/"tests/tatoeba.ids"
    if freeze:
        if ids.exists():raise FileExistsError("The evaluation set is already frozen.")
        selected=sorted(pool,key=lambda n:digest("yuyan-v1/"+str(n)))[:250]
        with ids.open("w",encoding="ascii",newline="\n") as f:
            for n in selected:
                print(n,digest(pool[n][0]),file=f)
    total=0
    with (OUT/"tatoeba.tsv").open("w",encoding="utf8",newline="\n") as f:
        for row in ids.read_text(encoding="ascii").splitlines():
            n,h=row.split()
            s,code=pool.get(int(n),("",""))
            if not s or digest(s)!=h:continue
            print(code,s,file=f,sep="\t")
            total+=1
    print("Matching Tatoeba sentences:",total,"of 250")
    if total!=250:raise SystemExit("The upstream sample changed. Do not compare scores with the frozen set.")

if __name__=="__main__":
    p=argparse.ArgumentParser()
    p.add_argument("--freeze",action="store_true")
    generate(p.parse_args().freeze)
