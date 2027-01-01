"""Stage YYM3 assets for Xcode and optionally make a source kit. Python 3.10+."""
import argparse
import json
from pathlib import Path
import plistlib
import re
import shutil
import struct
from xml.etree import ElementTree
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

ROOT=Path(__file__).resolve().parents[1]
VERSION="0.1.14"
BUILD=13
IOS=ROOT/"mobile/ios"
RES=IOS/"Resources"
ASSETS={
    "palace.jpg":"assets/palace.jpg",
    "mist.jpg":"assets/mist.jpg",
    "pinyin.yym":"out/mobile/pinyin.yym",
    "syllables.txt":"out/mobile/syllables.txt",
    "follow.tsv":"out/mobile/follow.tsv",
    "joins.bin":"out/data/joins.bin",
    "symbols.tsv":"data/symbols.tsv",
    "terms.tsv":"data/terms.tsv",
    "chat.tsv":"data/chat.tsv",
    "idioms.tsv":"data/idioms.tsv",
    "gap.bin":"data/gap.bin",
    "usage.bin":"data/usage.bin",
    "pairs.bin":"data/pairs.bin",
    "triples.bin":"data/triples.bin",
    "sentence.bin":"data/sentence.bin",
    "association.bin":"data/association.bin",
    "Apache-2.0.txt":"licenses/Apache-2.0.txt",
    "qwen-context.tsv":"data/qwen-context.tsv",
    "LICENSE.txt":"LICENSE",
    "NOTICE.txt":"NOTICE.md",
}
PROJECT=[
    "Chat.hpp","Idioms.hpp",
    "App.m","App-Info.plist","Keyboard.mm","Keyboard-Info.plist","Decoder.hpp","Editing.hpp","SentenceModel.hpp","PrivacyInfo.xcprivacy",
    "Assets.xcassets/Contents.json","Assets.xcassets/AppIcon.appiconset/Contents.json",
    "Assets.xcassets/AppIcon.appiconset/Icon.png","Assets.xcassets/Swallow.imageset/Contents.json",
    "Assets.xcassets/Swallow.imageset/Icon.png","Yuyan.xcodeproj/project.pbxproj",
    "Yuyan.xcodeproj/xcshareddata/xcschemes/Yuyan.xcscheme",
]

def prepare(rebuild):
    if rebuild or any(not (ROOT/p).exists() for p in ASSETS.values() if p.startswith("out/")):
        import data
        import mobile
        data.CACHE.mkdir(exist_ok=True,parents=True)
        data.DATA.mkdir(exist_ok=True,parents=True)
        for url in data.FILES:
            if any(key in url for key in ["/cn_dicts/","/en_dicts/","radical_pinyin","stroke.dict"]):
                data.fetch(url)
        data.extra_tables()
        mobile.build()
    RES.mkdir(parents=True,exist_ok=True)
    for name,source in ASSETS.items():
        src=ROOT/source
        if not src.is_file() or not src.stat().st_size or src.is_symlink():
            raise ValueError("Missing or invalid input: "+str(src))
        shutil.copyfile(src,RES/name)

def verify():
    for name in PROJECT:
        path=IOS/name
        if not path.is_file() or path.is_symlink():
            raise ValueError("Missing project file: "+name)
        if path.suffix in {".plist",".xcprivacy"}:
            plistlib.loads(path.read_bytes())
        elif path.suffix==".json":
            json.loads(path.read_bytes())
        elif path.suffix==".xcscheme":
            ElementTree.parse(path)
    ext=plistlib.loads((IOS/"Keyboard-Info.plist").read_bytes())["NSExtension"]
    if ext["NSExtensionPointIdentifier"]!="com.apple.keyboard-service" or ext["NSExtensionAttributes"]["RequestsOpenAccess"]:
        raise ValueError("Unexpected keyboard configuration")
    text=(IOS/"Yuyan.xcodeproj/project.pbxproj").read_text(encoding="utf8")
    for setting,expected in [("MARKETING_VERSION",VERSION),("CURRENT_PROJECT_VERSION",str(BUILD))]:
        values=re.findall(r"^\s*"+setting+r"\s*=\s*([^;]+);",text,re.M)
        if not values or any(value!=expected for value in values):
            raise ValueError("Mismatched iOS build setting: "+setting)
    ids=re.findall(r"^\s*([0-9A-F]{24}) = \{ isa =",text,re.M)
    if len(ids)!=len(set(ids)) or set(ids)!=set(re.findall(r"[0-9A-F]{24}",text)):
        raise ValueError("Inconsistent Xcode object references")
    # A PBXFileReference alone makes the file visible in Xcode, but does not
    # copy it to the keyboard extension. Follow the build-file links as well.
    resources=re.findall(r"isa = PBXResourcesBuildPhase;[^\n]*?files = \((.*?)\);",text)
    phases={}
    for name in ASSETS:
        ref=re.search(r'([0-9A-F]{24}) = \{ isa = PBXFileReference;[^\n]*?path = "Resources/'+re.escape(name)+r'";',text)
        build=ref and re.search(r'([0-9A-F]{24}) = \{ isa = PBXBuildFile; fileRef = '+ref[1]+';',text)
        phases[name]=next((i for i,phase in enumerate(resources) if build and build[1] in phase),None)
        if phases[name] is None:
            raise ValueError("Missing Xcode resource build entry: "+name)
    if any(phases[name]!=phases["pinyin.yym"] for name in ASSETS if not name.endswith(".txt") or name=="syllables.txt"):
        raise ValueError("Keyboard resources in different targets")
    if phases["Apache-2.0.txt"]!=phases["NOTICE.txt"] or phases["LICENSE.txt"]!=phases["NOTICE.txt"]:
        raise ValueError("Missing in-app license text")
    terms=(RES/"terms.tsv").read_bytes()
    if terms!=(ROOT/ASSETS["terms.tsv"]).read_bytes() or terms.startswith(b"\xef\xbb\xbf"):
        raise ValueError("Stale or incorrectly encoded terminology")
    groups=set()
    for line in terms.decode("utf8").splitlines():
        if not line or line.startswith("#"):continue
        group,spelling,word=line.split("\t")
        if not re.fullmatch(r"[a-z]+(?:'[a-z]+)*",spelling) or len(word)!=spelling.count("'")+1 or not re.fullmatch(r"[\u3400-\u9fff]+",word):
            raise ValueError("Invalid terminology: "+line)
        groups.add(group)
    if groups!={"tech","office","engineering"}:
        raise ValueError("Expected technology, office and engineering terminology")
    with (RES/"pinyin.yym").open("rb") as f:
        magic,count,pool,items=struct.unpack("<4sIII",f.read(16))
        if magic!=b"YYM3" or not items or not 16+4*count<=pool<(RES/"pinyin.yym").stat().st_size:
            raise ValueError("Invalid mobile lexicon")
    if (RES/"joins.bin").stat().st_size%12:
        raise ValueError("Invalid joins table")
    for name,kind,stride in [("pairs.bin",b"YYB1",4),("triples.bin",b"YYT1",5)]:
        raw=(RES/name).read_bytes()
        if raw!=(ROOT/ASSETS[name]).read_bytes():
            raise ValueError("Stale probability table: "+name)
        magic,n,*offsets=struct.unpack_from("<4sI65537I",raw)
        if magic!=kind or len(raw)!=262156+n*stride or offsets[0] or offsets[-1]!=n or any(a>b for a,b in zip(offsets,offsets[1:])):
            raise ValueError("Invalid probability table: "+name)
    model=(RES/"sentence.bin").read_bytes()
    if model!=(ROOT/ASSETS["sentence.bin"]).read_bytes() or len(model)<16:
        raise ValueError("Stale or truncated sentence model")
    magic,v,h,version=struct.unpack_from("<4sIII",model)
    if (magic,v,h,version)!=(b"YYN1",6144,64,1) or len(model)!=16+14*v+12*h*(h+1)+4*v*h:
        raise ValueError("Invalid sentence model")
    tokens=struct.unpack_from(f"<{v}H",model,16)
    if tokens[:3]!=(0,1,2) or min(tokens[3:])<0x3400 or len(set(tokens))!=v:
        raise ValueError("Invalid sentence vocabulary")
    pairs=(RES/"association.bin").read_bytes()
    gap=(RES/"gap.bin").read_bytes()
    if len(gap)!=16+6144*490 or gap[:16]!=struct.pack("<4sIII",b"YYG1",6144,96,32) or gap[16:16+2*v]!=model[16:16+2*v]:
        raise ValueError("Invalid gap model")
    usage=(RES/"usage.bin").read_bytes()
    if len(usage)<8 or usage[:4]!=b"YYU1" or len(usage)!=8+9*struct.unpack_from("<I",usage,4)[0]:
        raise ValueError("Invalid usage table")
    for name in ("usage.bin","gap.bin","chat.tsv","idioms.tsv"):
        if (RES/name).read_bytes()!=(ROOT/ASSETS[name]).read_bytes():
            raise ValueError("Stale resource: "+name)
    if pairs!=(ROOT/ASSETS["association.bin"]).read_bytes() or len(pairs)!=8+2560*2560//2 or \
            struct.unpack_from("<4sI",pairs)!=(b"YYS1",2560):
        raise ValueError("Invalid sentence association table")
    print(f"Verified {items:,} lexical entries, {len(ids)} Xcode objects and {len(ASSETS)} assets")

def package():
    files={name:IOS/name for name in PROJECT}
    files.update({"Resources/"+name:RES/name for name in ASSETS})
    files["README.md"]=ROOT/"docs/ios.md"
    dest=ROOT/f"artifacts/Yuyan-{VERSION}-iOS-Source.zip"
    dest.parent.mkdir(exist_ok=True)
    with ZipFile(dest,"w") as z:
        for name,path in files.items():
            info=ZipInfo("Yuyan-iOS/"+name,(2026,1,1,0,0,0))
            info.compress_type=ZIP_DEFLATED
            z.writestr(info,path.read_bytes())
    with ZipFile(dest) as z:
        if z.testzip() or len(z.namelist())!=len(files):
            raise ValueError("Invalid iOS source archive")
    print(dest.name,dest.stat().st_size,"bytes")

if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--rebuild",action="store_true",help="Regenerate the shared mobile dictionary")
    parser.add_argument("--zip",action="store_true",help="Make a ready-to-open Xcode source archive")
    args=parser.parse_args()
    prepare(args.rebuild)
    verify()
    if args.zip:
        package()
