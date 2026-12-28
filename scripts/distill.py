"""Optional offline build step. No user input, test cases or cloud models.

Generate sparse next-token scores using a local qwen3:0.6b model and
dictionary-derived contexts only. The checked-in table is sufficient to build
and run both applications. Regeneration is not required for users.
"""
import http.client
import json
import math
import re
from pathlib import Path

from data import ROOT, CACHE, entries

MODEL="qwen3:0.6b"
INTRO="聊天记录：\n我："
HAN=re.compile(r"[\u4e00-\u9fff]{1,4}")

def prefixes():
    chars={}
    words={}
    for name,table in [("8105",chars),("base",words)]:
        for text,spelling,count in entries(name+".dict.yaml"):
            if HAN.fullmatch(text):
                table[text]=max(count,table.get(text,0))
    head=set()
    for line in (ROOT/"data/daily.dict.yaml").read_text(encoding="utf-8").splitlines():
        if "\t" not in line:continue
        word=line.split("\t")[0]
        for i in range(2,min(len(word),4)+1):head.add(word[:i])
    pool=set(sorted(chars,key=chars.get,reverse=True)[:1250])
    pool.update(sorted(words,key=words.get,reverse=True)[:4700])
    pool.update(head)
    return sorted(pool),chars.keys()|words.keys()

class Ollama:
    def __init__(self):
        self.conn=http.client.HTTPConnection("127.0.0.1",11434,timeout=35)
    def post(self,route,body):
        self.conn.request("POST","/api/"+route,json.dumps(body).encode(),{"Content-Type":"application/json"})
        response=self.conn.getresponse()
        data=json.loads(response.read())
        if response.status!=200: raise RuntimeError("Local Ollama unavailable or unsupported")
        return data
    def model(self):
        data=self.post("show",{"model":MODEL})
        if data.get("remote_model") or data.get("remote_host"):raise RuntimeError("A local model is required.")
    def top(self,prefix):
        data=self.post("generate",{"model":MODEL,"prompt":INTRO+prefix,"raw":True,"stream":False,
            "logprobs":True,"top_logprobs":20,"keep_alive":"3m",
            "options":{"num_predict":1,"num_ctx":512,"repeat_penalty":1.0,"temperature":0}})
        return data["logprobs"][0]["top_logprobs"]

def main():
    model=Ollama()
    model.model()
    contexts,vocab=prefixes()
    out=CACHE/"distilled-v1.tsv"
    existing={}
    if out.exists():
        for line in out.read_text(encoding="utf8").splitlines():
            existing[line.split("\t")[0]]=line
    with out.open("a",encoding="utf8",newline="\n") as partial:
        for i,ctx in enumerate(contexts):
            if ctx in existing:continue
            values=[ctx]
            for tok in model.top(ctx):
                text=tok["token"]
                if text in vocab and HAN.fullmatch(text) and text!=ctx and tok["logprob"]>=-6.2:
                    values.append(text+"="+str(max(1,round(255*math.exp(tok["logprob"]*.5)))))
            existing[ctx]="\t".join(values)
            print(existing[ctx],file=partial)
            if i%250==0:
                partial.flush()
                print(i,"/",len(contexts),flush=True)
    with (ROOT/"data/qwen-context.tsv").open("w",encoding="utf8",newline="\n") as dst:
        for ctx in contexts:
            if "\t" in existing[ctx]:print(existing[ctx],file=dst)
    print("Done",len(contexts))

if __name__=="__main__":main()
