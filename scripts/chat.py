"""Build chat completions from the existing sentence.py prepare output.

Only the audited vocabulary is shipped. No user data or test fixtures are
read. Training fragments are counted independently, with no cross-turn joins.
Python 3.9+, pypinyin 0.55.0.
"""
from collections import Counter
from pathlib import Path
import argparse
import hashlib
import re

from pypinyin import lazy_pinyin

# Closed everyday vocabulary: greetings, thanks, support, reactions, plans,
# food, weather, commuting and family routines. Exclude names, identifiers,
# promotions and spam. Repeated characters and fragments are reviewed below.
CHARS = set("""
我你他她它大家咱们谁您亲爱爸妈孩子宝贝朋友同学同事小伙伴老哥姐妹兄弟
是什么怎么哪儿里谁为啥时候多久几天晚早中午上午下明昨后夜半今天现在这那
啊呀吧吗呢哦啦了的地得快慢哈嘻嘿嗯哎哇嘛呢哟哒喂行好没事可有一二三点
时候已经先刚才还就再刚等会要来去回到家在路上班工作学习见面一起吃饭喝水
睡觉着觉休息加油注意安全身体开心快乐高兴祝福恭喜发顺利平安新年生日节日
谢谢辛苦客气用不对起意思道理知道明白懂看见听说笑想认觉也是非常太真棒美
喜欢值得确实放关心热照顾理解希望相信努力坚持别急紧张担想怕难过生气多给
帮忙问找看一下记忘了吧打电话发消息收到回复联系时间安排好去哪方便能不能
今天天气晴雨雪冷暖风大外边公车站学校公司门口出发回去走接送开车近远到了
有空一起聊玩的买书读拿带回穿衣服喝茶咖啡奶午饭早餐晚餐周末好梦见谢夸奖
支持期待羡慕好听漂亮可爱厉害哈哈算行挺够最太真很都总应当该可能肯定其实
如果然后但所以因为真别特别只要希望还是可也对更比才新老样子似乎已经变成
感觉确实猜发现错问题情况需要让怎样什么原因大概样子等着记得看看谢谢感谢
好久相见就是和跟问东西看电影拍照片视频音乐有趣开玩笑直接真的当然好的呀
欢迎回来准备出门到达地方谢谢关心好好早点休息工作学习开会着急忙完等等
今天辛苦收到了开心好的知道放心告诉没关系算了愿望顺其自然继续加油互相理解
""".replace("\n",""))
QUOTAS = {3: 480, 4: 460, 5: 300, 6: 180, 7: 100, 8: 50}

def acceptable(s):
    return (set(s) <= CHARS and not re.search(r"(.)\1\1|(..)\2\2",s)
            and not s.endswith(("因为","但是","的话","觉得很","之前","之后","或者")))

def frequent(folder,n):
    buf=(folder/f"{n}.raw").read_bytes()
    if len(buf)%(n*2):
        raise ValueError(f"Truncated raw shard {n}")
    counts=Counter(buf[i:i+2*n] for i in range(0,len(buf),2*n))
    top=sorted(((c,b.decode("utf-16-le")) for b,c in counts.items() if c>=50),reverse=True)
    return top[:3000]

# Exclude ambiguous fragments, personal advances, spam and quotations
# identified in the release review. This is a negative filter, not a list
# of answers added to the training data.
SKIP = set("""
不了不了 啊哈哈 哇哈哈 你走开 你不懂 你够了 你变了 你等着 你才是 我不是 你不是 真服了
看起来 看来这 那是你 你来啊 的感觉 比如我 一边去 你还小 别说话 真相了 那可不
太可怕了 送你上去 吓我一跳 手都在抖 这思路对 生快生快 一路走好 后有爱心
应当找回 哪里哪里 就你话多 送我上去 就知道吃 回复我的 这就去 就这么发
一直都是 我们一起 以后再说 亲爱的 我不爱你 不爱你了 不喜欢你 你爱我吗
你不爱我了 等我时间哈 如果再加上 就不告诉你 我就这么发 你最喜欢谁 你什么意思
关你什么事 你是哪里的 我不爱你了 你喜欢我吗 后来的我们 我们更希望 不喜欢你了
算完刚好是 想问好用么 帮你算好了 这思路对路 你就说这是 这思路挺对 我想上热门
我不喜欢你 你可以这样 我就这么回 你们都过啥啊 爱我你怕了吗 是我说的要走
就你知道的多 怎么哪都有你 该吃吃该喝喝 你不爱我了吗 如果还是不行 你就当没看见
谁给你的自信 想你想你想我 时间过的真快 时间过的好快 厉害了我的姐 你知道的太多了
已经不是不能吃 要是实在不放心 昨天已经发啦哇 是你是你就是你 他们在害怕什么
这爱情我不看好 直接顺着加就行 好片会有排片的 你就不要想起我 关你们什么事啊
我们要去的地方 你知道得太多了 需要的来找我拿 我们聊点别的什么 谁还要关注特开心
那就祝今后的我们 你在我心中是最美 你真的已经很棒了 你知道我在等你吗 新的一周继续爱你
你是不是不爱我了 你快乐所以我快乐 最美的不是下雨天 现在和你在一起的 不好意思我现在才
""".split())
RISK = re.compile(r"么么|宝贝|亲爱的|爱你|爱我|喜欢你|喜欢我|爱情|都在一起|不听我|话不|想你|死|钱|热门|身体不好|我好帅|小哥哥|哈哈哈|喝热水")

def spelling(text):
    parts=lazy_pinyin(text)
    for i,c in enumerate(text):
        if c=="嗯":
            parts[i]="en"
        elif c=="谁":
            parts[i]="shei"
        elif c=="着" and text[:i].endswith("睡不"):
            parts[i]="zhao"
    if len(text)!=len(parts) or not all(re.fullmatch("[a-z]+",s) for s in parts):
        raise ValueError(text)
    return "'".join(parts)

def compile_chat(get_rows):
    rows=[]
    for n,quota in QUOTAS.items():
        approved=[(c,s) for c,s in get_rows(n) if c>=50 and acceptable(s)][:quota]
        rows.extend((c,s) for c,s in approved if s not in SKIP and not RISK.search(s))
    return "".join(f"{s}\t{spelling(s)}\t{c}\n" for c,s in sorted(rows,reverse=True)).encode("utf8")

if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder",type=Path,help="Output of sentence.py prepare")
    parser.add_argument("--out",type=Path,default=Path(__file__).resolve().parents[1]/"data"/"chat.tsv")
    args=parser.parse_args()
    table=compile_chat(lambda n: frequent(args.folder,n))
    # A new corpus or a change of pinyin backend needs a fresh content review.
    if hashlib.sha256(table).hexdigest()!="107db74801de884962f722f419f508241d36c33de517d3c0938c213fa2ce48d5":
        raise ValueError("Chat completions differ from the reviewed table")
    args.out.write_bytes(table)
    print(table.count(b"\n"),"chat completions")