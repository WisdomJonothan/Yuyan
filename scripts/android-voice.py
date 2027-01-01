"""Build the optional, offline Android flavor using pinned upstream artifacts."""
from pathlib import Path
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED
import hashlib
import os
import shutil
import sys
import urllib.request

CACHE = Path(os.environ.get("YUYAN_VOICE_CACHE") or ".cache/android-voice")
MAVEN = "https://repo.maven.apache.org/maven2/"
MODEL = "vosk-model-small-cn-0.22"
FILES = {
    "vosk.aar": (MAVEN+"com/alphacephei/vosk-android/0.3.75/vosk-android-0.3.75.aar",
                 "ab2f8b91ac8051561aa325546b35fed9a68b36b8121bac5c6fb927525c4adfad"),
    "jna.aar": (MAVEN+"net/java/dev/jna/jna/5.18.1/jna-5.18.1.aar",
                "7f053e3ec99e14dd71259c82c1c8a02738d64a13c31226b2acc170f3060951e0"),
    "model.zip": ("https://alphacephei.com/vosk/models/"+MODEL+".zip",
                  "3af8b0e7e0f835ae9d414ce5df580237a3cfb08d586c9fbbb0f7ff29ad5b14ba")
}
LIBS = {"vosk": "libvosk.so", "jna": "libjnidispatch.so"}
ABIS = ("arm64-v8a", "armeabi-v7a", "x86_64", "x86")

def ensure(name):
    url, expected = FILES[name]
    target = CACHE/name
    path = target
    if not path.exists():
        CACHE.mkdir(parents=True, exist_ok=True)
        path = target.with_suffix(".part")
        with urllib.request.urlopen(url, timeout=120) as source, path.open("wb") as sink:
            shutil.copyfileobj(source, sink)
    if hashlib.sha256(path.read_bytes()).hexdigest() != expected:
        raise ValueError("Unexpected checksum for "+str(path))
    if path != target:
        path.replace(target)
    return target

def prepare(stage):
    for lib in LIBS:
        with ZipFile(ensure(lib+".aar")) as archive:
            (stage/(lib+".jar")).write_bytes(archive.read("classes.jar"))
    ensure("model.zip")

def attach(stage):
    with ZipFile(stage/"base.apk", "a") as apk:
        def write(name, payload):
            apk.writestr(ZipInfo(name, (2026,1,1,0,0,0)), payload, compress_type=ZIP_DEFLATED)
        for lib, filename in LIBS.items():
            with ZipFile(ensure(lib+".aar")) as archive:
                for arch in ABIS:
                    path = arch+"/"+filename
                    write("lib/"+path, archive.read("jni/"+path))
        with ZipFile(ensure("model.zip")) as archive:
            entries = []
            for f in archive.infolist():
                if not f.is_dir():
                    name = f.filename.removeprefix(MODEL+"/")
                    data = archive.read(f)
                    entries.append(hashlib.sha256(data).hexdigest()+" "+name)
                    write("assets/speech/"+name, data)
            write("assets/speech.lst", ("\n".join(entries)+"\n").encode())
        write("assets/readings.tsv", Path("out/data/readings.tsv").read_bytes())
        write("assets/VOICE-NOTICE.txt", Path("mobile/android/voice/NOTICE.txt").read_bytes())

if __name__=="__main__":
    {"prepare":prepare, "attach":attach}[sys.argv[1]](Path(sys.argv[2]))
