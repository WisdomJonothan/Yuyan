"""Regenerate the two blind 0.1.10 Tatoeba tests, retaining only IDs and hashes.

Use --out to redirect the generated TSV files. Neither group is part of the
input engine, training material, tuning, or the chat shortcut table. The
clause sample removes exactly one internal full-width comma before encoding.
"""
import argparse
import bz2
from collections import defaultdict
from pathlib import Path
import re
import urllib.request

from data import ROOT, CACHE, OUT, FILES, entries, fetch
from sample import SOURCE, digest

TESTS = ROOT / "tests"
GROUPS = {"clauses": 1000, "extended": 250}
PRIOR = ("", "-extra", "-release", "-014", "-long", "-long-check",
         "-recall", "-messages", "-sentence", "-chat", "-rank", "-talk",
         "-strict", "-remaining", "-everyday")
KEYS = str.maketrans("abcdefghijklmnopqrstuvwxyz", "22233344455566677778889999")


def digits(code):
    return code.replace("'", "").lower().translate(KEYS)


def source():
    CACHE.mkdir(exist_ok=True, parents=True)
    fetch(next(url for url in FILES if url.endswith("/8105.dict.yaml")))
    path = CACHE / SOURCE.rsplit("/", 1)[-1]
    if not path.exists():
        with urllib.request.urlopen(SOURCE, timeout=70) as response:
            path.write_bytes(response.read())
    weights = defaultdict(dict)
    for char, syllable, weight in entries("8105.dict.yaml"):
        if len(char) == 1 and weight > 0 and re.fullmatch("[a-z]+", syllable):
            weights[char][syllable] = weight
    # Use the same dominant reading as previous tests when removing their
    # codes. Require at least 98% dictionary weight for every new character.
    main = {ch: max(w, key=w.get) for ch, w in weights.items()}
    strict = {ch for ch, w in weights.items() if 100 * w[main[ch]] >= 98 * sum(w.values())}
    previous = {}
    for suffix in PRIOR:
        for row in (TESTS / ("tatoeba" + suffix + ".ids")).read_text("ascii").splitlines():
            number, checksum = row.split()
            previous[int(number)] = checksum
    seen = set()
    for file in ("typing", "holdout", "chat-017", "chat-020", "homophones", "context-extra", "work-terms"):
        for row in (TESTS / (file + ".tsv")).read_text("utf8").splitlines():
            for field in row.split("\t"):
                if re.fullmatch("[a-z']+", field):
                    seen.add(digits(field))
    pools = {key: {} for key in GROUPS}
    with bz2.open(path, "rt", encoding="utf8") as rows:
        for line in rows:
            number, lang, text, *_ = line.strip().split("\t")
            if lang != "cmn":
                continue
            n = int(number)
            text = text.strip("。！？")
            if n in previous:
                if digest(text) != previous.pop(n):
                    raise ValueError(f"Older sample changed at {n}")
                seen.add(digits("".join(main[ch] for ch in text)))
                continue
            if 12 <= len(text) <= 16 and re.fullmatch(r"[\u4e00-\u9fff]+，[\u4e00-\u9fff]+", text):
                group = "clauses"
                clean = text.replace("，", "")
            elif re.fullmatch(r"[\u4e00-\u9fff]{16,19}", text):
                group = "extended"
                clean = text
            else:
                continue
            if not strict.issuperset(clean):
                continue
            code = "".join(main[ch] for ch in clean)
            if len(code) <= 48:
                pools[group][n] = (code, clean)
    if previous:
        raise ValueError("Previously evaluated sentences are missing from the cached source")
    return pools, seen


def generate(freeze, output):
    output.mkdir(exist_ok=True, parents=True)
    pools, seen = source()
    for group, count in GROUPS.items():
        pool = pools[group]
        ids = TESTS / ("tatoeba-" + group + ".ids")
        if freeze:
            chosen, used = [], set(seen)
            for n in sorted(pool, key=lambda k: digest(f"yuyan-020/{group}/{k}")):
                code, text = pool[n]
                key = digits(code)
                if key not in used:
                    chosen.append(f"{n} {digest(text)}")
                    used.add(key)
                if len(chosen) == count:
                    break
            if len(chosen) != count:
                raise ValueError("Insufficient unseen codes for " + group)
            with ids.open("x", encoding="ascii", newline="\n") as f:
                f.write("\n".join(chosen) + "\n")
        result = []
        for row in ids.read_text("ascii").splitlines():
            number, checksum = row.split()
            code, text = pool[int(number)]
            if digest(text) != checksum or digits(code) in seen:
                raise ValueError("Modified or duplicate test sentence " + number)
            seen.add(digits(code))
            result.append(code + "\t" + text)
        if len(result) != count:
            raise ValueError("Incomplete test file " + ids.name)
        (output / (ids.stem + ".tsv")).write_text("\n".join(result) + "\n", encoding="utf8", newline="\n")
        print(group, len(result), "distinct nine-key codes")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--freeze", action="store_true", help="Create IDs once before evaluation")
    parser.add_argument("--out", type=Path, default=OUT)
    options = parser.parse_args()
    generate(options.freeze, options.out)
