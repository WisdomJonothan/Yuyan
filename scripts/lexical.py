"""Combine Ice coverage and Wanxiang statistics. No evaluation data is read."""
import math
import re
from data import CACHE, FILES, fetch, entries

WX="https://raw.githubusercontent.com/amzxyz/rime-wanxiang-data/eec6c4d597d86b2eddf7df744e94e83a42921a6d/dicts/"
FILES[WX+"jichu.dict.yaml"]="f6545706f2a108b40bafaaa26153985667794643d2654a00f68147c4c8177dcb"
TONE=str.maketrans("āáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜüńňǹḿ","aaaaeeeeiiiioooouuuuvvvvvnnnm")
HAN=re.compile(r"[\u3400-\u9fff]{2,10}")
PINYIN=re.compile(r"[a-z]+(?: [a-z]+)+")

def hybrid():
    fetch(WX+"jichu.dict.yaml")
    # Long tail entries have a shared floor in both sources. Restrict to
    # pairs with usable evidence, retaining alternate readings separately.
    vocab={}
    for word,py,w in entries("jichu.dict.yaml"):
        if w<150 or not HAN.fullmatch(word):continue
        code=py.translate(TONE)
        if PINYIN.fullmatch(code) and code.count(" ")+1==len(word):
            k=(word,code)
            vocab[k]=max(w,vocab.get(k,0))
    for word,py,w in entries("base.dict.yaml"):
        other=vocab.pop((word,py),0)
        if other:
            blended=round(math.exp(.36*math.log(max(w,20))+.64*math.log(other*4)))
            yield word,py,max(blended,other)
        elif w>=100:
            yield word,py,max(20,round(w*.23))
        else:
            yield word,py,w
    for (word,py),w in vocab.items():
        if w>=650:
            yield word,py,round(w*1.7)

if __name__=="__main__":
    with (CACHE/"hybrid.tsv").open("w",encoding="utf8",newline="\n") as out:
        for word,py,w in hybrid():print(word,py,w,file=out,sep="\t")
