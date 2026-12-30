"""Train an offline character language model. Only the two pinned public
training shards are read. Run data preparation separately from GPU training.
"""
import argparse
from collections import defaultdict
from pathlib import Path
import math
import struct
import time

import numpy as np
import dialogue

VOCAB = 6144
MAX_LENGTH = 24


def prepare(dialog, synthetic, dest):
    # Use lengths instead of padding during training. Never cross a speaker
    # boundary. The markers 1 and 2 indicate real sentence boundaries.
    dest.mkdir(parents=True, exist_ok=True)
    counts = np.zeros(65536, dtype=np.int64)
    buffers = defaultdict(list)
    def flush(n):
        x = np.frombuffer("".join(buffers[n]).encode("utf-16-le"), dtype="<u2")
        counts[:] += np.bincount(x, minlength=len(counts))
        with (dest / f"{n}.raw").open("ab") as f:
            x.tofile(f)
        buffers[n].clear()
    if list(dest.glob("*.raw")):
        raise FileExistsError("Use an empty folder for the training data")
    for s in dialogue.sequences(dialog, synthetic):
        n = len(s)
        if not 3 <= n <= MAX_LENGTH:
            continue
        buffers[n].append(s)
        if len(buffers[n]) >= 32768:
            flush(n)
    for n in buffers:
        flush(n)
    print("Han characters:", int(counts.sum()))
    np.save(dest/"counts.npy", counts)


def train(folder, epochs, device):
    """Noise-contrastive language model. One forward GRU carries the entire
    left context. The final EOS likelihood lets the suffix change which
    earlier reading wins. No vocabulary-wide softmax is needed at runtime.
    """
    import torch
    from torch import nn
    from torch.nn import functional as F
    torch.manual_seed(1693)
    rng = np.random.default_rng(1693)
    torch.set_num_threads(3)
    torch.backends.cuda.matmul.allow_tf32 = True
    counts = np.load(folder/"counts.npy")
    alphabet = np.concatenate(([0, 1, 2], np.argsort(-counts, kind="stable")[:VOCAB-3]))
    ids = np.zeros(65536, dtype=np.int16)
    ids[alphabet] = np.arange(VOCAB)
    datasets = {}
    plan = []
    for n in range(3, MAX_LENGTH+1):
        raw = np.fromfile(folder/f"{n}.raw", dtype="<u2").reshape(-1, n)
        # Shuffle across topics, and keep only the compact index on GPU.
        rng.shuffle(raw, axis=0)
        datasets[n] = torch.from_numpy(ids[raw]).to(device)
        batch = 128 * max(1, 128//(n+1))
        for i in range(0, len(raw)-batch+1, batch):
            plan.append((n, i, batch))
    h, negatives = 64, 128
    freq = np.bincount(ids, weights=counts, minlength=VOCAB)
    freq[2] = sum(len(rows) for rows in datasets.values())
    noise = np.maximum(freq, 1) ** .85
    noise /= noise.sum()
    cdf = torch.tensor(np.cumsum(noise), dtype=torch.float32, device=device)
    cdf[-1] = 1
    embed = nn.Embedding(VOCAB, 96, device=device)
    memory = nn.GRU(96, h, device=device)
    output = nn.Embedding(VOCAB, h, device=device)
    bias = nn.Embedding(VOCAB, 1, device=device)
    nn.init.normal_(output.weight, std=.05)
    nn.init.constant_(bias.weight, -math.log(negatives))
    params = list(nn.ModuleList([embed, memory, output, bias]).parameters())
    optimizer = torch.optim.AdamW(params, lr=.006, weight_decay=.002, fused=device=="cuda")

    @torch.no_grad()
    def export(path):
        # Fold the constant input projection into each character row.
        inputs = F.linear(embed.weight, memory.weight_ih_l0, memory.bias_ih_l0)
        offset = bias.weight[:, 0].cpu().numpy() + np.log(noise*negatives)
        with path.open("wb") as f:
            f.write(struct.pack("<4sIII", b"YYN1", VOCAB, h, 1))
            alphabet.astype("<u2").tofile(f)
            offset.astype("<f4").tofile(f)
            for w in (memory.weight_hh_l0, memory.bias_hh_l0):
                w.cpu().numpy().astype("<f4").tofile(f)
            for w in (inputs, output.weight):
                x = w.cpu().numpy()
                scale = np.maximum(np.max(np.abs(x), axis=1)/127, 1e-8)
                scale.astype("<f4").tofile(f)
                np.rint(x/scale[:, None]).astype("i1").tofile(f)

    start = time.monotonic()
    print("batches", len(plan), "sentences", int(freq[2]), flush=True)
    step = 0
    for epoch in range(epochs):
        rng.shuffle(plan)
        for n, i, batch in plan:
            if step % 200 == 0:
                phase = step/(len(plan)*epochs)
                optimizer.param_groups[0]["lr"] = .001 + .005 * (.5+.5*math.cos(phase*math.pi))
            row = datasets[n][i:i+batch].t().long()
            bos = torch.ones((1,batch), device=device, dtype=torch.long)
            labels = torch.cat((row, bos+1)).flatten()
            states, _ = memory(embed(torch.cat((bos,row))))
            states = states.flatten(0,1)
            positive = (states*output(labels)).sum(-1) + bias(labels).flatten()
            # Groups of 128 contexts share independently drawn negatives.
            sample = torch.rand((len(labels)//128, negatives), device=device)
            choices = torch.searchsorted(cdf, sample)
            negative = torch.bmm(states.reshape(-1,128,h),output(choices).transpose(1,2))
            negative = negative + bias(choices).transpose(1,2)
            loss = F.softplus(-positive).mean() + negatives*F.softplus(negative).mean()
            optimizer.zero_grad(set_to_none=True)
            loss.backward()
            torch.nn.utils.clip_grad_norm_(params, 2)
            optimizer.step()
            step += 1
            if step % 500 == 0 or step in (1, 100):
                value = loss.item()
                if not math.isfinite(value):
                    raise FloatingPointError("Non-finite training loss")
                print(step, round(value,4), round(time.monotonic()-start,1), flush=True)
            if step in (500, 2000) or step % 5000 == 0:
                export(folder/f"step-{step}.bin")
        export(folder/f"epoch-{epoch+1}.bin")
    export(folder/"sentence.bin")


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("folder", type=Path)
    p.add_argument("--prepare", nargs=2, type=Path, metavar=("LCCC", "HAIDASS"))
    p.add_argument("--epochs", type=int, default=2)
    p.add_argument("--device", default="cuda", choices=("cpu", "cuda"))
    args = p.parse_args()
    if args.prepare:
        prepare(*args.prepare, args.folder)
    elif args.epochs > 0:
        train(args.folder, args.epochs, args.device)
