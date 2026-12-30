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

def generate(freeze,extra=False,release=False):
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
    name="tatoeba-release" if release else "tatoeba-extra" if extra else "tatoeba"
    ids=ROOT/"tests"/(name+".ids")
    count=1000 if release else 500 if extra else 250
    if freeze:
        if ids.exists():raise FileExistsError("The evaluation set is already frozen.")
        if extra or release:
            # Keep the test blind to previously evaluated text and spellings,
            # including collisions in the numeric layout.
            def digits(py):
                return py.lower().translate(str.maketrans("abcdefghijklmnopqrstuvwxyz","22233344455566677778889999"))
            seen=set()
            previous=["tatoeba.ids","tatoeba-extra.ids"] if release else ["tatoeba.ids"]
            for prior in previous:
                for row in (ROOT/"tests"/prior).read_text(encoding="ascii").splitlines():
                    k,h=row.split()
                    s,code=pool[int(k)]
                    if digest(s)!=h:raise ValueError("Original evaluation set changed")
                    seen.add(digits(code))
            for name in ("typing.tsv","holdout.tsv"):
                for row in (ROOT/"tests"/name).read_text(encoding="utf8").splitlines():
                    if row and not row.startswith("#"):seen.add(digits(row.split("\t")[0].replace("'","")))
            selected=[]
            seed="yuyan-release-013/" if release else "yuyan-extra-v1/"
            for k in sorted(pool,key=lambda n:digest(seed+str(n))):
                key=digits(pool[k][1])
                if key not in seen:
                    selected.append(k)
                    seen.add(key)
                    if len(selected)==count:break
            if len(selected)!=count:raise ValueError("Insufficient distinct inputs")
        else:
            selected=sorted(pool,key=lambda n:digest("yuyan-v1/"+str(n)))[:count]
        with ids.open("w",encoding="ascii",newline="\n") as f:
            for n in selected:
                print(n,digest(pool[n][0]),file=f)
    total=0
    with (OUT/(ids.stem+".tsv")).open("w",encoding="utf8",newline="\n") as f:
        for row in ids.read_text(encoding="ascii").splitlines():
            n,h=row.split()
            s,code=pool.get(int(n),("",""))
            if not s or digest(s)!=h:continue
            print(code,s,file=f,sep="\t")
            total+=1
    print("Matching Tatoeba sentences:",total,"of",count)
    if total!=count:raise SystemExit("The upstream sample changed. Do not compare scores with the frozen set.")

if __name__=="__main__":
    p=argparse.ArgumentParser()
    p.add_argument("--freeze",action="store_true")
    group=p.add_mutually_exclusive_group()
    group.add_argument("--extra",action="store_true",help="Use the separate 500-sentence evaluation set")
    group.add_argument("--release-sample",action="store_true",help="Use the 1,000-sentence v0.1.3 validation set")
    args=p.parse_args()
    generate(args.freeze,args.extra,args.release_sample)
