"""Verify the release file set against current resources. No signing credentials."""
from pathlib import Path
import hashlib
import zipfile

root=Path(__file__).resolve().parents[1]
artifacts=root/"artifacts"
files=[artifacts/("Yuyan-0.1.1-"+n) for n in ("Windows-x64-Setup.exe","Windows-x64-Portable.zip")]
files.extend(artifacts/("Yuyan-0.1.0-"+n) for n in ("Android.apk","iOS-Source.zip"))
setup,win,apk,ios=files
with zipfile.ZipFile(win) as w, zipfile.ZipFile(apk) as a, zipfile.ZipFile(ios) as i:
    for archive in (w,a,i):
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
    if win.read_bytes() not in setup.read_bytes():
        raise ValueError("Setup must contain the same payload as Portable")
    for name,path in [("LICENSE.txt","LICENSE"),("NOTICE.txt","NOTICE.md")]:
        verify(w,name,path)
    for name,path in [("pinyin.yym","out/mobile/pinyin.yym"),("follow.tsv","out/mobile/follow.tsv"),
                      ("syllables.txt","out/mobile/syllables.txt"),("joins.bin","out/data/joins.bin"),
                      ("symbols.tsv","data/symbols.tsv"),("qwen-context.tsv","data/qwen-context.tsv"),
                      ("LICENSE.txt","LICENSE"),("NOTICE.txt","NOTICE.md")]:
        verify(a,"assets/"+name,path)
        verify(i,"Yuyan-iOS/Resources/"+name,path)
    for name in ("pinyin.yym","joins.bin"):
        if a.getinfo("assets/"+name).compress_type!=zipfile.ZIP_STORED:
            raise ValueError("APK lookup tables must support mmap")
    for name in ("Keyboard.mm","App.m","Decoder.hpp","Yuyan.xcodeproj/project.pbxproj"):
        verify(i,"Yuyan-iOS/"+name,"mobile/ios/"+name)
    verify(w,"QuickStart.txt","docs/quickstart.md")
    print("Verified archives, desktop installer payload, shared data and notices.")
lines=[hashlib.sha256(p.read_bytes()).hexdigest()+"  "+p.name for p in files]
(artifacts/"SHA256SUMS.txt").write_text("\n".join(lines)+"\n",encoding="ascii",newline="\n")
(artifacts/"SHA256SUMS-Windows.txt").write_text("\n".join(lines[:2])+"\n",encoding="ascii",newline="\n")
print("\n".join(lines))
