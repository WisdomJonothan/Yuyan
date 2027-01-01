"""Build the curated offline idiom and proverb index (Python 3.10+).

Yuyan contributors, GPL-3.0. Hand-selected everyday expressions in display
priority order. Pronunciations adapted from the Rime Ice basic dictionary
and 8105 character table by iDvel and contributors (GPL-3.0).
https://github.com/iDvel/rime-ice/tree/1b6b7d8f02889df9a7fb17e6597bcb4b3835c8f9
The upstream file headers document their individual sources. Preserve
LICENSE and NOTICE.md when redistributing. No evaluation or user input.
Set YUYAN_CACHE to a populated data.py cache or pass --fetch to download.
"""
import argparse
from collections import defaultdict
import hashlib
import os
from pathlib import Path
import re
import urllib.request

ROOT = Path(__file__).resolve().parent.parent
CACHE = Path(os.environ.get("YUYAN_CACHE", ROOT / ".cache"))
VERSION = "1b6b7d8f02889df9a7fb17e6597bcb4b3835c8f9"
SOURCE = f"https://raw.githubusercontent.com/iDvel/rime-ice/{VERSION}/cn_dicts/"
HASHES = {
    "8105.dict.yaml": "1f9a42b91dea6982baee2551981780271aeffd78876662b9c9f324e56b37b120",
    "base.dict.yaml": "1de30492140ebe050d221f29af612f8ec3c1e8045487c8777c89c131c8e715cb",
}

# Keep full sayings intact. Users may remember just the opening clause.
PHRASES = """
画龙点睛 画蛇添足 一举两得 事半功倍 水到渠成 顺其自然 说到做到 全力以赴 量力而行 见机行事 一言为定 不见不散
说来话长 改天再聊 下不为例 好久不见 一路顺风 一路平安 万事如意 心想事成 新年快乐 恭喜发财 大吉大利 万事大吉
岁岁平安 阖家欢乐 身体健康 工作顺利 学业有成 前程似锦 马到成功 一帆风顺 旗开得胜 开门大吉 生意兴隆 财源广进
财源滚滚 步步高升 蒸蒸日上 事事顺心 春风得意 金榜题名 喜出望外 好事成双 喜气洋洋 福星高照 早日康复 生日快乐
百年好合 白头偕老 永结同心 早生贵子 花好月圆 天长地久 幸福美满 福如东海 寿比南山 吉星高照 诸事顺遂 平安喜乐
劳逸结合 早睡早起 注意安全 保重身体 不负所望 再接再厉 期待已久 如愿以偿 皆大欢喜 得偿所愿 亡羊补牢 守株待兔
掩耳盗铃 井底之蛙 坐井观天 刻舟求剑 拔苗助长 揠苗助长 叶公好龙 盲人摸象 自相矛盾 南辕北辙 狐假虎威 对牛弹琴
望梅止渴 杯弓蛇影 滥竽充数 破釜沉舟 卧薪尝胆 闻鸡起舞 愚公移山 精卫填海 夸父逐日 女娲补天 开天辟地 八仙过海
各显神通 神通广大 火眼金睛 腾云驾雾 三顾茅庐 草船借箭 负荆请罪 完璧归赵 纸上谈兵 四面楚歌 背水一战 指鹿为马
东山再起 班门弄斧 塞翁失马 退避三舍 破镜重圆 三人成虎 危言耸听 高山流水 囊萤映雪 程门立雪 悬梁刺股 铁杵成针
邯郸学步 东施效颦 走马观花 买椟还珠 画饼充饥 螳臂当车 惊弓之鸟 鹬蚌相争 渔翁得利 车水马龙 胸有成竹 毛遂自荐
一鸣惊人 洛阳纸贵 名落孙山 韦编三绝 一诺千金 请君入瓮 望洋兴叹 草木皆兵 如鱼得水 如虎添翼 龙飞凤舞 龙马精神
生龙活虎 虎头蛇尾 鸡飞狗跳 鸡毛蒜皮 鹤立鸡群 马不停蹄 蛛丝马迹 鸟语花香 心猿意马 骑虎难下 打草惊蛇 杀鸡取卵
害群之马 黔驴技穷 与虎谋皮 狼吞虎咽 一目了然 一模一样 一心一意 一丝不苟 一成不变 一声不吭 一清二楚 一无所知
一无所有 一视同仁 一马当先 一见钟情 一见如故 一拍即合 一针见血 一言难尽 一言不发 一言九鼎 一网打尽 一鼓作气
一举一动 一朝一夕 一蹴而就 一劳永逸 一波三折 一筹莫展 一塌糊涂 一落千丈 一刀两断 一往无前 一干二净 一如既往
一路走来 一石二鸟 一厢情愿 一笑而过 一应俱全 一以贯之 一知半解 一分为二 一举成名 一览无余 一笔勾销 一气呵成
一触即发 一步到位 一言一行 一往情深 一刻千金 两全其美 两败俱伤 两手空空 两小无猜 两情相悦 二话不说 独一无二
说一不二 举一反三 低三下四 三心二意 三思而行 三言两语 三番五次 三三两两 三长两短 三头六臂 三更半夜 三五成群
三天两头 四海为家 四通八达 四面八方 四平八稳 五花八门 五颜六色 五光十色 五湖四海 五体投地 五彩缤纷 六神无主
七上八下 七嘴八舌 七零八落 乱七八糟 横七竖八 八面玲珑 九牛一毛 九死一生 九霄云外 十全十美 十有八九 十万火急
十拿九稳 十指相扣 百发百中 百折不挠 百年一遇 百感交集 百里挑一 千方百计 千言万语 千变万化 千篇一律 千家万户
千真万确 千钧一发 千辛万苦 千丝万缕 千载难逢 万无一失 万不得已 万众一心 万事俱备 万象更新 成千上万 数不胜数
千山万水 千差万别 万水千山 实事求是 脚踏实地 兢兢业业 认真负责 任劳任怨 勤勤恳恳 尽心尽力 尽力而为 精益求精
专心致志 聚精会神 全神贯注 孜孜不倦 废寝忘食 坚持不懈 持之以恒 锲而不舍 半途而废 循序渐进 日积月累 熟能生巧
学以致用 学无止境 温故知新 勤能补拙 取长补短 扬长避短 融会贯通 触类旁通 迎刃而解 开卷有益 不耻下问 恍然大悟
豁然开朗 茅塞顿开 受益匪浅 获益良多 博学多才 见多识广 才华横溢 博大精深 名副其实 当之无愧 大开眼界 迎难而上
乘风破浪 勇往直前 知难而进 不屈不挠 发奋图强 厚积薄发 大器晚成 后来居上 脱颖而出 出类拔萃 出人头地 出人意料
青出于蓝 刮目相看 不甘示弱 任重道远 当务之急 未雨绸缪 有备无患 防患未然 居安思危 以防万一 顾全大局 深思熟虑
集思广益 群策群力 团结一致 齐心协力 同心协力 众志成城 同舟共济 同甘共苦 分工合作 并肩作战 统筹兼顾 有条不紊
井井有条 轻重缓急 来龙去脉 前因后果 前车之鉴 因地制宜 因人而异 对症下药 因材施教 因小失大 得不偿失 弄巧成拙
事倍功半 徒劳无功 功亏一篑 适得其反 无济于事 杯水车薪 急于求成 急中生智 灵机一动 随机应变 举足轻重 不可或缺
按部就班 按兵不动 量身定做 量体裁衣 与时俱进 日新月异 脱胎换骨 推陈出新 标新立异 别出心裁 独具匠心 与众不同
耳目一新 别具一格 事不宜迟 迫在眉睫 刻不容缓 争分夺秒 分秒必争 只争朝夕 争先恐后 先发制人 先来后到 理所当然
理所应当 毫无疑问 不言而喻 显而易见 众所周知 由此可见 可想而知 不可思议 难以置信 毋庸置疑 不容忽视 不可避免
无可厚非 无可奈何 无能为力 无话可说 无关紧要 无地自容 无中生有 无缘无故 无微不至 无所适从 无穷无尽 无时无刻
无忧无虑 无独有偶 无影无踪 无动于衷 不由自主 不知不觉 不约而同 不谋而合 不期而遇 不欢而散 不相上下 不以为然
不以为意 不动声色 不得而知 不可开交 不依不饶 不慌不忙 不紧不慢 不折不扣 不尽如人意 不可理喻 不计其数 不可多得
不知所措 不翼而飞 不知去向 不负众望 不绝于耳 不堪设想 不偏不倚 不得不说 不为所动 不可小觑 不闻不问 不明所以
不胜感激 情不自禁 迫不及待 来之不易 势在必行 在所难免 不足为奇 并非如此 此时此刻 此起彼伏 层出不穷 接二连三
源源不断 络绎不绝 连绵不断 经久不衰 自然而然 自始至终 自给自足 自由自在 自言自语 自作自受 自作多情 自讨苦吃
自得其乐 自力更生 时过境迁 物是人非 与日俱增 前所未有 史无前例 时不我待 机不可失 时不再来 好景不长 稍纵即逝
久而久之 总而言之 言归正传 换句话说 话说回来 说实在的 平心而论 就事论事 归根到底 归根结底 从头到尾 从始至终
突如其来 截然不同 大同小异 大相径庭 天壤之别 恰到好处 恰如其分 相辅相成 心平气和 心满意足 心甘情愿 心有余悸
心安理得 心血来潮 心旷神怡 心照不宣 心领神会 心服口服 心不在焉 心烦意乱 心神不宁 心急如焚 心惊胆战 心花怒放
心灵手巧 心地善良 心直口快 心口不一 欣喜若狂 兴高采烈 喜笑颜开 眉开眼笑 喜闻乐见 乐在其中 乐此不疲 苦尽甘来
破涕为笑 欢天喜地 欢呼雀跃 其乐融融 谈笑风生 笑逐颜开 忍俊不禁 哭笑不得 目瞪口呆 大吃一惊 哑口无言 垂头丧气
闷闷不乐 愁眉苦脸 泣不成声 恋恋不舍 依依不舍 念念不忘 魂牵梦萦 感激不尽 感同身受 难能可贵 美中不足 满载而归
流连忘返 回味无穷 忐忑不安 提心吊胆 惊慌失措 焦头烂额 手足无措 手忙脚乱 措手不及 大惊小怪 小题大做 铁石心肠
大发雷霆 恼羞成怒 气急败坏 怒气冲冲 暴跳如雷 和颜悦色 和蔼可亲 平易近人 落落大方 大方得体 温文尔雅 文质彬彬
彬彬有礼 诚心诚意 真心实意 推心置腹 将心比心 设身处地 善解人意 助人为乐 雪中送炭 锦上添花 成人之美 雪上加霜
幸灾乐祸 感恩戴德 礼尚往来 相亲相爱 相濡以沫 相敬如宾 青梅竹马 情投意合 情深意重 情同手足 形影不离 天作之合
一生一世 海枯石烂 天涯海角 朝夕相处 朝思暮想 难舍难分 冰释前嫌 重归于好 化险为夷 开门见山 直言不讳 畅所欲言
侃侃而谈 有说有笑 妙语连珠 绘声绘色 口若悬河 滔滔不绝 夸夸其谈 实话实说 有话直说 言出必行 言而有信 信守承诺
表里如一 说三道四 添油加醋 口是心非 理直气壮 据理力争 针锋相对 各抒己见 各有所长 各有千秋 各有利弊 见仁见智
众说纷纭 毫不犹豫 犹豫不决 左右为难 进退两难 随遇而安 泰然自若 镇定自若 从容不迫 宁缺毋滥 好自为之 适可而止
春暖花开 春回大地 风和日丽 万里无云 晴空万里 阳光明媚 春风化雨 百花齐放 花团锦簇 桃红柳绿 山清水秀 青山绿水
水天一色 海阔天空 碧海蓝天 风景如画 绿树成荫 美不胜收 美轮美奂 风光无限 风雨无阻 风雨同舟 风雨交加 风吹雨打
风吹草动 风平浪静 风起云涌 狂风暴雨 倾盆大雨 大雨滂沱 寒来暑往 冰天雪地 天寒地冻 银装素裹 秋高气爽 硕果累累
繁花似锦 夕阳西下 花开花落 岁月如梭 人山人海 热闹非凡 川流不息 摩肩接踵 目不暇接 琳琅满目 应有尽有 丰富多彩
热火朝天 灯火通明 风驰电掣 一望无际 一尘不染 天翻地覆 翻天覆地 翻来覆去 脚不沾地 走投无路 轻而易举 易如反掌
轻车熟路 得心应手 游刃有余 顺理成章 顺水推舟 水落石出 迎来送往 见怪不怪 司空见惯 习以为常 随心所欲 顺风顺水
忙里偷闲 早出晚归 起早贪黑 衣食住行 丰衣足食 安居乐业 安然无恙 身临其境 相安无事 家喻户晓 耳熟能详 脍炙人口
闻名遐迩 举世闻名 名不虚传 大名鼎鼎 名列前茅 遥遥领先 万事开头难 船到桥头自然直 车到山前必有路
车到山前必有路船到桥头自然直 世上无难事只怕有心人 有志者事竟成 功夫不负有心人 只要功夫深铁杵磨成针 冰冻三尺非一日之寒
千里之行始于足下 聚沙成塔 集腋成裘 不积跬步无以至千里 三人行必有我师焉 温故而知新 学而时习之不亦说乎
学而不思则罔思而不学则殆 学如逆水行舟不进则退 书到用时方恨少 书读百遍其义自见 读书破万卷下笔如有神 读万卷书行万里路
活到老学到老 书山有路勤为径学海无涯苦作舟 一分耕耘一分收获 一寸光阴一寸金寸金难买寸光阴 少壮不努力老大徒伤悲
一年之计在于春一日之计在于晨 一日之计在于晨 早起的鸟儿有虫吃 良好的开端是成功的一半 今日事今日毕 明日复明日明日何其多
一口吃不成胖子 心急吃不了热豆腐 欲速则不达 磨刀不误砍柴工 好记性不如烂笔头 听君一席话胜读十年书 失败是成功之母
吃一堑长一智 吃得苦中苦方为人上人 不经一事不长一智 前事不忘后事之师 百尺竿头更进一步 胜不骄败不馁 锲而不舍金石可镂
知己知彼百战不殆 工欲善其事必先利其器 差之毫厘谬以千里 千里之堤溃于蚁穴 牵一发而动全身 凡事预则立不预则废
万事俱备只欠东风 兵来将挡水来土掩 天时不如地利地利不如人和 谋事在人成事在天 尽人事听天命 尺有所短寸有所长
金无足赤人无完人 人无远虑必有近忧 人不可貌相海水不可斗量 强中更有强中手 山外有山人外有人 当局者迷旁观者清 百闻不如一见
耳听为虚眼见为实 真人不露相 姜还是老的辣 当断不断反受其乱 吃水不忘挖井人 滴水之恩当涌泉相报 谁言寸草心报得三春晖
路遥知马力日久见人心 患难见真情 海内存知己天涯若比邻 相见不如怀念 有朋自远方来不亦乐乎 远亲不如近邻 在家靠父母出门靠朋友
多个朋友多条路 天涯何处无芳草 天有不测风云人有旦夕祸福 祸不单行 福无双至祸不单行 塞翁失马焉知非福 塞翁失马安知非福
否极泰来 柳暗花明又一村 山重水复疑无路柳暗花明又一村 留得青山在不怕没柴烧 退一步海阔天空 忍一时风平浪静退一步海阔天空
好事多磨 好人有好报 好心办坏事 赠人玫瑰手有余香 助人为快乐之本 众人拾柴火焰高 人心齐泰山移 三个臭皮匠顶个诸葛亮
人多力量大 一个好汉三个帮 一个巴掌拍不响 独木不成林 近朱者赤近墨者黑 物以类聚人以群分 己所不欲勿施于人 言必信行必果
君子一言驷马难追 良药苦口利于病忠言逆耳利于行 说者无心听者有意 说出去的话泼出去的水 祸从口出病从口入 说曹操曹操到
话不投机半句多 见人说人话见鬼说鬼话 刀子嘴豆腐心 宰相肚里能撑船 无风不起浪 纸包不住火 若要人不知除非己莫为
巧妇难为无米之炊 有则改之无则加勉 知之为知之不知为不知 人非圣贤孰能无过 知错能改善莫大焉 一山不容二虎 初生牛犊不怕虎
明知山有虎偏向虎山行 不入虎穴焉得虎子 螳螂捕蝉黄雀在后 鹬蚌相争渔翁得利 桂林山水甲天下 八仙过海各显神通 不到黄河心不死
不到长城非好汉 不见棺材不落泪 不怕一万就怕万一 天下没有不散的筵席 天下没有免费的午餐 一方水土养一方人 靠山吃山靠水吃水
民以食为天 一粥一饭当思来之不易 瑞雪兆丰年 一场秋雨一场寒 朝霞不出门晚霞行千里 前人栽树后人乘凉 前人种树后人乘凉
有心栽花花不开无心插柳柳成荫 种瓜得瓜种豆得豆 十年树木百年树人 玉不琢不成器人不学不知义 桃李不言下自成蹊 机不可失时不再来
时光不等人 计划赶不上变化 条条大路通罗马 万变不离其宗 欲穷千里目更上一层楼 会当凌绝顶一览众山小 海上生明月天涯共此时
长风破浪会有时直挂云帆济沧海 春眠不觉晓处处闻啼鸟 春蚕到死丝方尽蜡炬成灰泪始干 百思不得其解 大事化小小事化了 说时迟那时快
雷声大雨点小 眼不见心不烦 八九不离十 三天打鱼两天晒网 一朝被蛇咬十年怕井绳 不打不相识 不管三七二十一 不怕慢就怕站
包在我身上 走一步看一步 既来之则安之 既往不咎 来得早不如来得巧 来而不往非礼也 天无绝人之路 此一时彼一时
是金子总会发光的 没有规矩不成方圆 不以成败论英雄 事实胜于雄辩 打铁还需自身硬 机会总是留给有准备的人 死马当作活马医
说起来容易做起来难 宁可信其有不可信其无 凡事都有两面性 大难不死必有后福 害人之心不可有防人之心不可无 船小好掉头
麻雀虽小五脏俱全 解铃还须系铃人 山不在高有仙则名 水不在深有龙则灵
有口皆碑 一去不复返 一言既出驷马难追 一叶障目不见泰山 一日不见如隔三秋 一着不慎满盘皆输 一日为师终身为父
一人做事一人当 一波未平一波又起 一手交钱一手交货 一方有难八方支援 一夫当关万夫莫开 一人之下万人之上 一石激起千层浪
一心不可二用 二人同心其利断金 三十六计走为上计 三十年河东三十年河西 三百六十行行行出状元 四海之内皆兄弟
五十步笑百步 十年磨一剑 十年寒窗无人问一举成名天下知 十步之内必有芳草 千里送鹅毛礼轻情意重 千军易得一将难求
千金难买我愿意 千里姻缘一线牵 读书百遍其义自见 人为财死鸟为食亡 宁为玉碎不为瓦全 君子之交淡如水 仁者见仁智者见智
人生自古谁无死留取丹心照汗青 安得广厦千万间大庇天下寒士俱欢颜 海阔凭鱼跃天高任鸟飞 天网恢恢疏而不漏 天道酬勤
雨过天晴 酒香不怕巷子深 好事不出门坏事传千里 大水冲了龙王庙 打破砂锅问到底 打开天窗说亮话 大丈夫能屈能伸
心有余而力不足 秀才不出门便知天下事 眼不见为净 说风就是雨 雷打不动 只可意会不可言传 此地无银三百两
当一天和尚撞一天钟 来日方长 风水轮流转 既生瑜何生亮 隔墙有耳 不在其位不谋其政 醉翁之意不在酒 身在曹营心在汉
不看僧面看佛面 成也萧何败也萧何 有福同享有难同当 人逢喜事精神爽 水至清则无鱼人至察则无徒 人有悲欢离合月有阴晴圆缺
人善被人欺马善被人骑 台上一分钟台下十年功 路见不平拔刀相助 只许州官放火不许百姓点灯 没有不透风的墙 百密一疏
皮之不存毛将焉附 大树底下好乘凉 秀才遇到兵有理说不清 小不忍则乱大谋 惺惺相惜 画虎不成反类犬 成事不足败事有余
眼高手低 王婆卖瓜自卖自夸 哑巴吃黄连有苦说不出 泥菩萨过河自身难保 外甥打灯笼照旧 小葱拌豆腐一清二白 竹篮打水一场空
八字还没一撇 骑驴看唱本走着瞧 十五个吊桶打水七上八下 黄鼠狼给鸡拜年没安好心 周瑜打黄盖一个愿打一个愿挨
孔夫子搬家净是书 猪八戒照镜子里外不是人 擀面杖吹火一窍不通 关公面前耍大刀 包公断案铁面无私 老鼠过街人人喊打
""".split()

# Contextual readings for words not fully covered by the word dictionary.
OVERRIDES = {
    "一针见血": "yi zhen jian xue",
    "心血来潮": "xin xue lai chao",
    "熟能生巧": "shu neng sheng qiao",
    "耳熟能详": "er shu neng xiang",
    "厚积薄发": "hou ji bo fa",
    "朝霞不出门晚霞行千里": "zhao xia bu chu men wan xia xing qian li",
    "学而时习之不亦说乎": "xue er shi xi zhi bu yi yue hu",
    "三百六十行行行出状元": "san bai liu shi hang hang hang chu zhuang yuan",
    "一着不慎满盘皆输": "yi zhao bu shen man pan jie shu",
}


def entries(name, fetch):
    path = CACHE / name
    if not path.exists() and fetch:
        with urllib.request.urlopen(SOURCE + name, timeout=60) as stream:
            payload = stream.read()
        if hashlib.sha256(payload).hexdigest() != HASHES[name]:
            raise ValueError(f"Unexpected upstream content: {name}")
        CACHE.mkdir(exist_ok=True, parents=True)
        path.write_bytes(payload)
    if not path.exists():
        raise FileNotFoundError(f"Missing {path}, run scripts/data.py or use --fetch")
    if hashlib.sha256(path.read_bytes()).hexdigest() != HASHES[name]:
        raise ValueError(f"Unexpected cached content: {name}")
    with path.open(encoding="utf-8-sig") as stream:
        for line in stream:
            fields = line.rstrip().split("\t")
            if len(fields) == 3 and fields[2].isdigit() and not fields[0].startswith("#"):
                yield fields[0], fields[1].split(), int(fields[2])


def build(fetch=False):
    if len(set(PHRASES)) != len(PHRASES) or not set(OVERRIDES).issubset(PHRASES):
        raise ValueError("Duplicate phrase or unused reading")
    letters = defaultdict(dict)
    for char, py, weight in entries("8105.dict.yaml", fetch):
        if len(char) == 1 and len(py) == 1:
            letters[char][py[0]] = weight
    # Longest matching subphrases disambiguate words within proverbs.
    spans = {p[i:j] for p in PHRASES for i in range(len(p)) for j in range(i+2,len(p)+1)}
    words = {}
    for text, py, weight in entries("base.dict.yaml", fetch):
        if text in spans and len(text)==len(py) and weight>words.get(text,(-1,))[0]:
            words[text] = weight, py
    for char, choices in letters.items():
        words[char] = 0, [max(choices, key=choices.get)]
    # Classical 说 is read as 悦 in the Analects. Don't affect modern defaults.
    letters["说"]["yue"] = 0
    result = []
    for text in PHRASES:
        if not re.fullmatch(r"[\u3400-\u9fff]{4,16}", text):
            raise ValueError(text)
        py = []
        if text in OVERRIDES:
            py = OVERRIDES[text].split()
        else:
            while len(py)<len(text):
                part = next(text[len(py):j] for j in range(len(text),len(py),-1) if text[len(py):j] in words)
                py.extend(words[part][1])
        if len(py)!=len(text) or not all(re.fullmatch("[a-z]+", s) and s in letters[c] for c,s in zip(text,py)):
            raise ValueError((text,py))
        result.append(text+"\t"+"'".join(py)+"\n")
    return "".join(result).encode("utf-8")


if __name__ == "__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--fetch", action="store_true", help="download missing pinned sources")
    parser.add_argument("--check", action="store_true", help="verify the committed TSV")
    args=parser.parse_args()
    target=ROOT/"data"/"idioms.tsv"
    data=build(args.fetch)
    if args.check:
        if target.read_bytes()!=data:
            raise SystemExit("Regenerated idiom list differs from the checked-in file")
    else:
        target.parent.mkdir(exist_ok=True, parents=True)
        target.write_bytes(data)
    print(len(PHRASES), "phrases,", len(data), "bytes,", hashlib.sha256(data).hexdigest())
