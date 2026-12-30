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

def generate(freeze,extra=False,release=False,validation=False,long_sentences=False,long_check=False,
             recall=False,messages=False,sentence=False,chat=False,rank=False,talk=False,strict=False,
             everyday=False,remaining=False):
    if remaining:rank=True
    if everyday:talk=True
    if rank or strict:sentence=True
    if talk:chat=True
    if sentence:recall=True
    if chat:messages=True
    CACHE.mkdir(parents=True,exist_ok=True)
    OUT.mkdir(parents=True,exist_ok=True)
    fetch(next(x for x in FILES if x.endswith("/8105.dict.yaml")))
    sounds=defaultdict(set)
    weights=defaultdict(dict)
    for char,pinyin,weight in entries("8105.dict.yaml"):
        if len(char)==1 and weight>0 and re.fullmatch("[a-z]+",pinyin):
            sounds[char].add(pinyin)
            weights[char][pinyin]=weight
    uncertain=set()
    if long_check or recall or messages:
        # A distinct task with frequent polyphones. Project dictionary
        # weights are a proxy, not a human annotation of the whole sentence.
        for char,values in weights.items():
            main=max(values,key=values.get)
            # Build the larger pool to exclude prior nine-key codes, then
            # keep the stricter reading threshold for ordinary short inputs.
            if everyday and values[main]*100<98*sum(values.values()):uncertain.add(char)
            if values[main]*100>=(80 if rank or everyday else 98)*sum(values.values()):
                sounds[char]={main}
        long_sentences=not messages
    path=CACHE/SOURCE.rsplit("/",1)[-1]
    if not path.exists():
        with urllib.request.urlopen(SOURCE,timeout=70) as response:
            path.write_bytes(response.read())
    pool={}
    with bz2.open(path,"rt",encoding="utf8") as rows:
        for line in rows:
            number,lang,s,*_=line.strip().split("\t")
            s=s.strip("。！？")
            if not re.fullmatch("[\u4e00-\u9fff]{4,15}",s):continue
            if any(len(sounds.get(ch,()))!=1 for ch in s):continue
            code="".join(next(iter(sounds[ch])) for ch in s)
            pool[int(number)]=(s,code)
    name="tatoeba-release" if release else "tatoeba-extra" if extra else "tatoeba"
    if validation:name="tatoeba-014"
    if long_sentences:name="tatoeba-long"
    if long_check:name="tatoeba-long-check"
    if recall:name="tatoeba-recall"
    if messages:name="tatoeba-messages"
    if sentence:name="tatoeba-sentence"
    if chat:name="tatoeba-chat"
    if rank:name="tatoeba-rank"
    if strict:name="tatoeba-strict"
    if talk:name="tatoeba-talk"
    if everyday:name="tatoeba-everyday"
    if remaining:name="tatoeba-remaining"
    ids=ROOT/"tests"/(name+".ids")
    count=400 if long_sentences else 1000 if release or validation else 500 if extra else 250
    if long_check or recall:count=1500
    if messages or sentence:count=1000
    if strict:count=138
    if rank:count=900
    if remaining:count=48
    if freeze:
        if ids.exists():raise FileExistsError("The evaluation set is already frozen.")
        if extra or release or validation or long_sentences or messages:
            # Keep the test blind to previously evaluated text and spellings,
            # including collisions in the numeric layout.
            def digits(py):
                return py.lower().translate(str.maketrans("abcdefghijklmnopqrstuvwxyz","22233344455566677778889999"))
            seen=set()
            previous=["tatoeba.ids","tatoeba-extra.ids"] if release else ["tatoeba.ids"]
            if validation or long_sentences:
                previous=["tatoeba.ids","tatoeba-extra.ids","tatoeba-release.ids"]
            if long_sentences:previous.append("tatoeba-014.ids")
            if long_check:previous.append("tatoeba-long.ids")
            if recall or messages:
                previous=["tatoeba"+suffix+".ids" for suffix in
                          ("","-extra","-release","-014","-long","-long-check")]
            if sentence or chat:
                previous+=["tatoeba-recall.ids","tatoeba-messages.ids"]
            if chat or rank or strict:previous.append("tatoeba-sentence.ids")
            if rank or talk or strict:previous.append("tatoeba-chat.ids")
            if rank or talk:previous.append("tatoeba-strict.ids")
            if rank or everyday:previous.append("tatoeba-talk.ids")
            if remaining or everyday:previous.append("tatoeba-rank.ids")
            if everyday:previous.append("tatoeba-remaining.ids")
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
            if validation or long_sentences or messages:seed="yuyan-"+ids.stem+"/"
            for k in sorted(pool,key=lambda n:digest(seed+str(n))):
                if (len(pool[k][0])>10)!=long_sentences:continue
                if everyday and uncertain.intersection(pool[k][0]):continue
                if (validation or long_sentences or messages) and len(pool[k][1])>48:continue
                key=digits(pool[k][1])
                if key not in seen:
                    selected.append(k)
                    seen.add(key)
                    if len(selected)==count:break
            if len(selected)!=count:raise ValueError("Insufficient distinct inputs")
        else:
            selected=sorted((k for k in pool if len(pool[k][0])<=10),key=lambda n:digest("yuyan-v1/"+str(n)))[:count]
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
    group.add_argument("--validation",action="store_true",help="Use the 1,000-sentence v0.1.4 validation set")
    group.add_argument("--long",action="store_true",help="Use the 400 sentences with 11–15 Han characters")
    group.add_argument("--long-check",action="store_true",help="Use 1,500 further long sentences with dominant readings")
    group.add_argument("--recall",action="store_true",help="Use the 1,500 new long sentences for v0.1.5")
    group.add_argument("--messages",action="store_true",help="Use the 1,000 new short sentences for v0.1.5")
    group.add_argument("--sentence",action="store_true",help="Use the 1,000 new long sentences for v0.1.6")
    group.add_argument("--chat",action="store_true",help="Use the 1,000 new short sentences for v0.1.6")
    group.add_argument("--strict",action="store_true",help="Remaining 138 long inputs using the original reading threshold")
    group.add_argument("--rank",action="store_true",help="900 new long sentences with a broader reading threshold")
    group.add_argument("--talk",action="store_true",help="1,000 new short sentences for v0.1.7")
    group.add_argument("--remaining",action="store_true",help="Last 48 unseen long inputs with 80% reading threshold")
    group.add_argument("--everyday",action="store_true",help="1,000 new short inputs for v0.1.8")
    args=p.parse_args()
    generate(args.freeze,args.extra,args.release_sample,args.validation,args.long,args.long_check,
             args.recall,args.messages,args.sentence,args.chat,args.rank,args.talk,args.strict,
             args.everyday,args.remaining)
