"""Regenerate the optional shortcut suggestions from the pinned Rime Ice character list."""
import re
from collections import defaultdict

from data import ROOT, ICE, entries, fetch


def main():
    fetch(ICE + "cn_dicts/8105.dict.yaml")
    best = {}
    for char, code, frequency in entries("8105.dict.yaml"):
        if re.fullmatch("[\u3400-\u9fff]", char) and re.fullmatch("[a-z]+", code):
            if char not in best or frequency > best[char][0]:
                best[char] = (frequency, code[0])
    groups = defaultdict(list)
    for char, (_, letter) in sorted(best.items()):
        groups[letter].append(char)
    (ROOT / "data/initials.tsv").write_text(
        "".join(f"{letter}\t{''.join(chars)}\n" for letter, chars in sorted(groups.items())),
        encoding="utf8", newline="\n")
    print(len(best), "character initials")


if __name__ == "__main__":
    main()
