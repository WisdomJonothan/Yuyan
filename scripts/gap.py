"""Bidirectional four-neighbour character model, trained only on the
prepared dialogue shards from sentence.py. At inference the quantized
rows are added and clipped. There is no framework or softmax dependency.
"""
import argparse
from pathlib import Path
import math
import struct
import time
import numpy as np
from sentence import VOCAB, MAX_LENGTH

H = 96
GROUP = 128


def train(folder, dest, device):
    import torch
    from torch import nn
    from torch.nn import functional as F
    torch.manual_seed(717)
    rng = np.random.default_rng(717)
    torch.set_num_threads(3)
    torch.backends.cuda.matmul.allow_tf32 = True
    counts = np.load(folder/"counts.npy")
    alphabet = np.concatenate(([0, 1, 2], np.argsort(-counts, kind="stable")[:VOCAB-3]))
    ids = np.zeros(65536, dtype=np.int16)
    ids[alphabet] = np.arange(VOCAB)
    datasets, plan = {}, []
    for n in range(3, MAX_LENGTH+1):
        raw = np.fromfile(folder/f"{n}.raw", dtype="<u2").reshape(-1,n)
        rng.shuffle(raw, axis=0)
        datasets[n] = torch.from_numpy(ids[raw]).to(device)
        batch = GROUP * (128//n)
        plan.extend((n,i,batch) for i in range(0, len(raw)-batch+1, batch))
    rng.shuffle(plan)
    freq = np.bincount(ids, weights=counts, minlength=VOCAB)
    noise = np.maximum(freq,1)**.8
    noise /= noise.sum()
    cdf = torch.tensor(np.cumsum(noise), dtype=torch.float32, device=device)
    cdf[-1] = 1
    # Position-specific affine transforms of a shared token embedding.
    # Each row can be materialized once, leaving only integer arithmetic
    # in the keyboard's loop over possible substitutions.
    embed = nn.Embedding(VOCAB, H, device=device)
    project = nn.Linear(H, 4*H, device=device)
    output = nn.Embedding(VOCAB,H,device=device)
    bias = nn.Embedding(VOCAB,1,device=device)
    nn.init.normal_(embed.weight,std=.35)
    nn.init.normal_(output.weight,std=.08)
    nn.init.constant_(bias.weight,-math.log(GROUP))
    params = list(nn.ModuleList([embed,project,output,bias]).parameters())
    optimizer = torch.optim.AdamW(params, lr=.006, weight_decay=.002, fused=device=="cuda")

    @torch.no_grad()
    def export(path):
        rows = project(embed.weight).view(VOCAB,4,H).transpose(0,1).contiguous().cpu().numpy()
        off = bias.weight[:,0].cpu().numpy() + np.log(noise*GROUP)
        out = output.weight.cpu().numpy()
        scales = np.maximum(np.abs(out).max(axis=1)/127,1e-8)
        with path.open("wb") as f:
            f.write(struct.pack("<4sIII",b"YYG1",VOCAB,H,32))
            alphabet.astype("<u2").tofile(f)
            off.astype("<f4").tofile(f)
            scales.astype("<f4").tofile(f)
            np.clip(np.rint(rows*32),-127,127).astype("i1").tofile(f)
            np.rint(out/scales[:,None]).astype("i1").tofile(f)

    start=time.monotonic()
    print("batches",len(plan),flush=True)
    for step,(n,i,batch) in enumerate(plan,1):
        if step==1 or step%200==0:
            optimizer.param_groups[0]["lr"]=.0006+.0054*(.5+.5*math.cos(math.pi*step/len(plan)))
        row=datasets[n][i:i+batch].long()
        pad=torch.ones((batch,2),device=device,dtype=torch.long)
        x=project(embed(torch.cat((pad,row,pad+1),dim=1))).view(batch,n+4,4,H)
        x=x.clamp(-3.96,3.96)
        states=F.hardtanh(x[:,:n,0]+x[:,1:n+1,1]+x[:,3:n+3,2]+x[:,4:,3]).reshape(-1,H)
        labels=row.reshape(-1)
        positive=(states*output(labels)).sum(-1)+bias(labels).flatten()
        sample=torch.rand((len(labels)//GROUP,GROUP),device=device)
        choices=torch.searchsorted(cdf,sample)
        negative=torch.bmm(states.view(-1,GROUP,H),output(choices).transpose(1,2))
        negative=negative+bias(choices).transpose(1,2)
        loss=F.softplus(-positive).mean()+GROUP*F.softplus(negative).mean()
        optimizer.zero_grad(set_to_none=True)
        loss.backward()
        torch.nn.utils.clip_grad_norm_(params,2)
        optimizer.step()
        if step in (1,100) or step%500==0:
            value=loss.item()
            if not math.isfinite(value):
                raise FloatingPointError("Non-finite training loss")
            print(step,round(value,4),round(time.monotonic()-start,1),flush=True)
        if step in (1000,4000,10000):
            export(dest.with_suffix(f".{step}.bin"))
    export(dest)


if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("folder",type=Path)
    p.add_argument("dest",type=Path)
    p.add_argument("--device", default="cuda")
    args=p.parse_args()
    train(args.folder,args.dest,args.device)
