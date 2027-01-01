"""Build the public, fully static short-phrase playground. No network or user files."""
import argparse
import json
import re
import shutil
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def build(dest):
    dest.mkdir(parents=True, exist_ok=True)
    if any(dest.iterdir()):
        raise ValueError("Please choose an empty output directory.")
    for directory, files in [
        ("web", ["index.html", "style.css", "app.js", "engine.js", "shortcuts.js", "swallow.svg"]),
        ("licenses", ["Apache-2.0.txt"]),
        ("assets", ["palace.jpg", "mist.jpg"]),
        (".", ["LICENSE", "NOTICE.md"]),
    ]:
        for name in files:
            shutil.copyfile(ROOT / directory / name, dest / name)
    text = (ROOT / "src/Program.cs").read_text("utf8")
    version = re.search(r'const string Version\s*=\s*"(\d+\.\d+\.\d+)"', text)[1]
    manifest = (ROOT / "mobile/android/AndroidManifest.xml").read_text("utf8")
    mobile = re.search(r'android:versionName="(\d+\.\d+\.\d+)"', manifest)[1]
    data = {"version": mobile, "windowsVersion": version}
    for key, name in [("phrases", "chat"), ("hints", "qwen-context"), ("initials", "initials")]:
        data[key] = (ROOT / "data" / (name+".tsv")).read_text("utf8").strip()
    (dest / "words.js").write_text("const YUYAN=" + json.dumps(data, ensure_ascii=False) + ";\n",
                                   encoding="utf8", newline="\n")
    (dest / ".nojekyll").touch()
    print("Yuyan", mobile, "Windows", version, len(data["phrases"].splitlines()), "phrases", dest)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, default=ROOT / "out/site")
    build(parser.parse_args().out)
