"""Build the v0.1.5 character tables using the two pinned training shards.

Only short aggregate counts are emitted. No user data, test cases, conversation
IDs or conversation text are stored in the on-device tables.
"""
import argparse
from collections import Counter
import gzip
import hashlib
import json
from pathlib import Path
import tempfile

import numpy as np
import context

BASE = ("https://huggingface.co/datasets/silver/lccc/resolve/"
        "5bd582fa28cd7143f2f9c852e08e23089d677c44/lccc_base_train.jsonl.gz")
DIGEST = "2162e0ed923fba62329cabf7e1493fbe59248afc94a62508e4abdea61e624627"


def sequences(dialogue, synthetic):
    for path, checksum in ((dialogue, DIGEST), (synthetic, context.SHA256)):
        digest = hashlib.sha256()
        with path.open("rb") as stream:
            for block in iter(lambda: stream.read(1 << 20), b""):
                digest.update(block)
        if digest.hexdigest() != checksum:
            raise ValueError("Unexpected shard " + str(path))
        with gzip.open(path, "rt", encoding="utf8") as stream:
            for line in stream:
                row = json.loads(line)
                if path == dialogue:
                    for turn in row:
                        yield from context.SEGMENT.findall(turn.replace(" ", ""))
                else:
                    for turn in row["messages"]:
                        if turn["role"] in ("user", "assistant"):
                            yield from context.SEGMENT.findall(turn["content"])


def collect(segments, raw):
    # Count triples centred on each Han character. Include the two boundary
    # markers, but never count across a speaker or punctuation boundary.
    with raw.open("wb") as dest:
        def batch(items):
            data = ("\x01" + "\x02\x01".join(items) + "\x02").encode("utf-16-le")
            c = np.frombuffer(data, dtype="<u2").astype(np.uint64)
            keys = (c[:-2] << 32) | (c[1:-1] << 16) | c[2:]
            keys[c[1:-1] > 2].tofile(dest)
        items = []
        for segment in segments:
            items.append(segment)
            if len(items) == 65536:
                batch(items)
                items.clear()
        if items:
            batch(items)
    keys = np.memmap(raw, dtype=np.uint64, mode="r+")
    keys.sort()
    pairs, triples = Counter(), Counter()
    for i in range(0, len(keys), 1000000):
        block = keys[i:i + 1000000]
        for group in (block >> 16, block[(block & 65535) == 2] & 0xffffffff):
            codes, freq = np.unique(group, return_counts=True)
            for k, n in zip(codes.tolist(), freq.tolist()):
                pairs[chr(k >> 16) + chr(k & 65535)] += n
        codes, freq = np.unique(block, return_counts=True)
        keep = freq >= 16
        # A frequent triple might straddle two blocks.
        keep[0] = keep[-1] = True
        for k, n in zip(codes[keep].tolist(), freq[keep].tolist()):
            triples[k] += n
    return pairs, triples


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, epilog=BASE + " " + context.SOURCE)
    parser.add_argument("dialogue", type=Path)
    parser.add_argument("synthetic", type=Path)
    parser.add_argument("--out", type=Path, default=Path(__file__).resolve().parents[1] / "data")
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=args.out) as tmp:
        pairs, triples = collect(sequences(args.dialogue, args.synthetic), Path(tmp) / "keys.raw")
        context.encode(pairs, args.out / "pairs.bin")
        context.triples(pairs, triples, args.out / "triples.bin")
