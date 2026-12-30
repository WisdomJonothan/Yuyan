"""Compare two complete TestDecoder or Windows Checks logs for one shared TSV.

This counts edits in strings, not user taps. The first column of the test file
is full pinyin or initials, the second is the intended output.
"""
import argparse
from pathlib import Path
import re

DIGITS=str.maketrans("abcdefghijklmnopqrstuvwxyz","22233344455566677778889999")

def distance(a,b):
    prev=list(range(len(b)+1))
    for i,x in enumerate(a,1):
        line=[i]
        for j,y in enumerate(b,1):
            line.append(min(prev[j]+1,line[-1]+1,prev[j-1]+(x!=y)))
        prev=line
    return prev[-1]

def results(path,layout,name,sample):
    misses={}
    for line in path.read_text(encoding="utf-8-sig").splitlines():
        if layout=="win":
            row=re.fullmatch(r"miss (.*?) -> (.*?) \(expected (.*?)\)",line)
            if row:
                key,output,goal=row.groups()
                misses[(key,goal)]=output
            summary=re.match(r"Typing (\S+): top1=(\d+)/(\d+) top5=(\d+)/",line)
        else:
            fields=line.split("\t")
            if len(fields)==3 and fields[2].startswith("["):
                key,goal,values=fields
                misses[(key,goal)]=values[1:-1].split(", ")[0]
            summary=re.match(r"layout=(\d+) top1=(\d+)/(\d+) top5=(\d+)/",line)
        if summary:
            tag,p1,n,p5=summary.groups()
            if tag==(name if layout=="win" else layout):
                if int(n)!=len(sample) or len(misses)!=int(n)-int(p1) or not set(misses)<=sample:
                    raise ValueError(f"Wrong or incomplete input for {path} ({tag})")
                dist=sum(distance(output,goal) for (_,goal),output in misses.items())
                return int(p1),int(p5),dist,set(misses)
            misses={}
    raise ValueError(f"No result for {layout} {name} in {path}")

def compare(tsv,old,new,layout,old_name=None,new_name=None):
    sample=set()
    for line in tsv.read_text(encoding="utf8").splitlines():
        if not line or line.startswith("#"):continue
        code,goal=line.split("\t")[:2]
        if layout!="win":code=code.replace("'","")
        if layout=="9":code=code.translate(DIGITS)
        sample.add((code,goal))
    a=results(old,layout,old_name or tsv.stem,sample)
    b=results(new,layout,new_name or tsv.stem,sample)
    length=sum(len(g) for _,g in sample)
    print(tsv.stem,layout,"chars",length,"top1/top5/edits",a[:3],"->",b[:3],
          "fixed",len(a[3]-b[3]),"regressed",len(b[3]-a[3]),
          "edits/100",round(100*a[2]/length,2),"->",round(100*b[2]/length,2))

if __name__=="__main__":
    cli=argparse.ArgumentParser(description=__doc__)
    for arg in ("tsv","old","new"):cli.add_argument(arg,type=Path)
    cli.add_argument("--layout",choices=("9","26","win"),required=True)
    cli.add_argument("--old-name",help="Windows case label when replaying with older Checks.exe")
    cli.add_argument("--new-name")
    compare(**vars(cli.parse_args()))
