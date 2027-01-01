"""Verify the release file set against current resources. No signing credentials."""
import argparse
from pathlib import Path
import hashlib
import zipfile

root=Path(__file__).resolve().parents[1]
artifacts=root/"artifacts"
cli=argparse.ArgumentParser()
cli.add_argument("--preview",action="store_true",help="Verify local trial packages separately from the release")
preview=cli.parse_args().preview
files=[artifacts/("Yuyan-0.1.13-"+n) for n in ("Windows-x64-Setup.exe","Windows-x64-Portable.zip")]
files.append(artifacts/("Yuyan-Android-Preview.apk" if preview else "Yuyan-0.1.13-Android.apk"))
files.append(artifacts/"Yuyan-0.1.13-iOS-Source.zip")
setup,portable,apk,ios=files
payload=root/"out/payload.zip"
with zipfile.ZipFile(payload) as w, zipfile.ZipFile(apk) as a, zipfile.ZipFile(ios) as i, zipfile.ZipFile(portable) as z:
    for archive in (w,a,i,z):
        if archive.testzip() or len(set(archive.namelist()))!=len(archive.namelist()):
            raise ValueError("Corrupt or duplicate ZIP entries")
        for path in archive.namelist():
            if ".." in Path(path).parts or Path(path).is_absolute() or path.lower().endswith((".p12",".jks",".dpapi","settings.json",".user.yaml",".pdb",".log",".mobileprovision")):
                raise ValueError(path)
    def verify(z,name,path):
        if z.read(name)!=(root/path).read_bytes():
            raise ValueError("Stale release file "+name)
    for name in ("Yuyan.exe","Yuyan.dll","Yuyan32.dll","Profile.exe","rime.dll","data/build/yuyan.table.bin","data/joins.bin"):
        verify(w,name,"out/"+name)
    if payload.read_bytes() not in setup.read_bytes():
        raise ValueError("Setup does not contain the current system IME")
    expected=set(w.namelist())-{"Yuyan.dll","Yuyan32.dll","Profile.exe"}
    if set(z.namelist())!=expected:
        raise ValueError("Unexpected portable package contents")
    verify(z,"Yuyan.exe","out/preview/Yuyan.exe")
    for art in ("palace.jpg", "mist.jpg"):
        painting=(root/"assets"/art).read_bytes()
        if not painting.startswith(b"\xff\xd8") or any(painting not in folder.read("Yuyan.exe") for folder in (z,w)):
            raise ValueError("Missing built-in artwork "+art)
    verify(z,"QuickStart.txt","docs/preview.md")
    verify(a,"assets/idioms.tsv","data/idioms.tsv")
    if z.read("Yuyan.exe")==w.read("Yuyan.exe"):
        raise ValueError("Portable app must be compiled in practice-only mode")
    for name in expected-{"Yuyan.exe","QuickStart.txt"}:
        if z.read(name)!=w.read(name):raise ValueError("Stale portable dependency "+name)
    for name,path in [("Apache-2.0.txt","licenses/Apache-2.0.txt"),("LICENSE.txt","LICENSE"),("NOTICE.txt","NOTICE.md")]:
        verify(w,name,path)
    for name,path in [("pinyin.yym","out/mobile/pinyin.yym"),("follow.tsv","out/mobile/follow.tsv"),
                      ("syllables.txt","out/mobile/syllables.txt"),("joins.bin","out/data/joins.bin"),
                      ("triples.bin","data/triples.bin"),("terms.tsv","data/terms.tsv"),("pairs.bin","data/pairs.bin"),
                      ("sentence.bin","data/sentence.bin"),
                      ("association.bin","data/association.bin"),
                      ("chat.tsv","data/chat.tsv"),("gap.bin","data/gap.bin"),
                      ("usage.bin","data/usage.bin"),
                      ("palace.jpg","assets/palace.jpg"),("mist.jpg","assets/mist.jpg"),
                      ("symbols.tsv","data/symbols.tsv"),("qwen-context.tsv","data/qwen-context.tsv"),
                      ("Apache-2.0.txt","licenses/Apache-2.0.txt"),("LICENSE.txt","LICENSE"),("NOTICE.txt","NOTICE.md")]:
        verify(a,"assets/"+name,path)
        verify(i,"Yuyan-iOS/Resources/"+name,path)
    for name in ("pinyin.yym","joins.bin","pairs.bin","triples.bin","sentence.bin","association.bin","gap.bin","usage.bin"):
        if a.getinfo("assets/"+name).compress_type!=zipfile.ZIP_STORED:
            raise ValueError("APK lookup tables must support mmap")
    for name in ("Keyboard.mm","App.m","Decoder.hpp","Editing.hpp","Chat.hpp","SentenceModel.hpp","Yuyan.xcodeproj/project.pbxproj"):
        verify(i,"Yuyan-iOS/"+name,"mobile/ios/"+name)
    verify(w,"QuickStart.txt","docs/quickstart.md")
    verify(i,"Yuyan-iOS/README.md","docs/ios.md")
    if preview:
        trial=artifacts/"Yuyan-Windows-x64-Preview.zip"
        if trial.read_bytes()!=portable.read_bytes():raise ValueError("Stale preview archive")
        files.append(trial)
    print("Verified archives, desktop installer payload, shared data and notices.")
lines=[hashlib.sha256(p.read_bytes()).hexdigest()+"  "+p.name for p in files]
if preview:
    (artifacts/"SHA256SUMS-Preview.txt").write_text("\n".join(lines)+"\n",encoding="ascii",newline="\n")
else:
    (artifacts/"SHA256SUMS.txt").write_text("\n".join(lines)+"\n",encoding="ascii",newline="\n")
    (artifacts/"SHA256SUMS-Windows.txt").write_text("\n".join(lines[:2])+"\n",encoding="ascii",newline="\n")
print("\n".join(lines))
