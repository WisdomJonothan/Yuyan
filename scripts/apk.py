"""Package classes and keep lookup tables uncompressed for APK file mapping."""
from pathlib import Path
import sys
import zipfile
import shutil

if sys.argv[1:] == ["--prepare-data"]:
    import data

    data.DATA.mkdir(parents=True, exist_ok=True)
    data.CACHE.mkdir(parents=True, exist_ok=True)
    for url in data.FILES:
        if any(part in url for part in ("/cn_dicts/", "/en_dicts/", "radical_pinyin", "stroke.dict")):
            data.fetch(url)
    data.extra_tables()
    shutil.copyfile(data.ROOT / "data" / "symbols.tsv", data.DATA / "symbols.tsv")
    raise SystemExit(0)

out=Path("out")
stage=out/"mobile"
build=Path(sys.argv[1])
def add(z,src,dest,uncompressed=False):
    record=zipfile.ZipInfo(dest,(2026,1,1,0,0,0))
    record.compress_type=zipfile.ZIP_STORED if uncompressed else zipfile.ZIP_DEFLATED
    z.writestr(record,src.read_bytes())
with zipfile.ZipFile(build/"base.apk","a") as z:
    for dex in sorted((build/"dex").glob("classes*.dex")):
        add(z,dex,dex.name,True)
    for name in ["pinyin.yym","syllables.txt","follow.tsv"]:
        add(z,stage/name,"assets/"+name,name.endswith(".yym"))
    for name in ["symbols.tsv","joins.bin"]:
        add(z,out/"data"/name,"assets/"+name,True)
    add(z,Path("data/terms.tsv"),"assets/terms.tsv")
    for art in ("palace.jpg","mist.jpg"):
        add(z,Path("assets")/art,"assets/"+art,True)
    add(z,Path("data/chat.tsv"),"assets/chat.tsv")
    add(z,Path("data/idioms.tsv"),"assets/idioms.tsv")
    add(z,Path("data/gap.bin"),"assets/gap.bin",True)
    add(z,Path("data/usage.bin"),"assets/usage.bin",True)
    add(z,Path("data/triples.bin"),"assets/triples.bin",True)
    add(z,Path("data/sentence.bin"),"assets/sentence.bin",True)
    add(z,Path("data/association.bin"),"assets/association.bin",True)
    add(z,Path("data/pairs.bin"),"assets/pairs.bin",True)
    add(z,Path("data/qwen-context.tsv"),"assets/qwen-context.tsv")
    add(z,Path("licenses/Apache-2.0.txt"),"assets/Apache-2.0.txt")
    add(z,Path("LICENSE"),"assets/LICENSE.txt")
    add(z,Path("NOTICE.md"),"assets/NOTICE.txt")
