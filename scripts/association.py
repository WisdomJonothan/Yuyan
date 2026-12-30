"""Non-adjacent, directional character associations within a single turn.

Use the same token IDs as the local recurrent model. The three special tokens
are ignored when ranking. All counts are for the pinned training shards only.
"""
import argparse
from pathlib import Path
import struct
import numpy as np
from sentence import VOCAB, MAX_LENGTH

K = 2560


def collect(folder):
    with (folder/"sentence.bin").open("rb") as f:
        if f.read(16) != struct.pack("<4sIII", b"YYN1", VOCAB, 64, 1):
            raise ValueError("Mismatched sentence model")
        chars = np.fromfile(f, dtype="<u2", count=VOCAB)
    ids = np.zeros(65536, dtype=np.int16)
    ids[chars] = np.arange(VOCAB)
    counts = np.zeros((VOCAB,VOCAB), dtype=np.uint32)
    for n in range(4, MAX_LENGTH+1):
        raw = np.fromfile(folder/f"{n}.raw", dtype="<u2").reshape(-1,n)
        for start in range(0,len(raw),32768):
            chunk = ids[raw[start:start+32768]]
            # Keep order. Adjacent transitions already have their own table.
            for i in range(n-2):
                np.add.at(counts, (chunk[:,i:i+1],chunk[:,i+2:]), 1)
    return counts


def encode(counts, dest):
    # Estimate expected counts using the full vocabulary. Very rare pairs
    # shrink towards independence. Pack two quarter-nat bins into one byte.
    x = counts.astype(np.float64)
    expected = np.outer(x.sum(1)[:K], x.sum(0)[:K])/x.sum()
    lift = np.log((x[:K,:K]+10)/(expected+10))
    bins = (np.clip(np.rint(lift*4), -7, 8)+7).astype(np.uint8).ravel()
    with dest.open("wb") as f:
        f.write(struct.pack("<4sI",b"YYS1",K))
        (bins[0::2] | (bins[1::2] << 4)).tofile(f)


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("folder",type=Path)
    args = p.parse_args()
    encode(collect(args.folder),args.folder/"association.bin")
