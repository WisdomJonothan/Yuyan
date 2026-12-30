# 0.1.4 选词与操作实测

旧版为 v0.1.3。把自动转换、知道目标后可做的修改、实际控件回放分开。三者分别回答「首选对不对」「错了能不能局部修」「这几件事到底少点了几次」。

## 安卓控件回放

用两版 Java 源码和各自签名 APK 的资源，在 Robolectric API 35、393 dp 宽、原生渲染的键盘上完成同一批 14 个任务。检查输出文字，计入字母或数字、展开、选择读音、改字和上屏。定位候选而滚动另外计。新版预先打开办公、工程和长期学习，不计开关、布局切换和输入法启动。按预定路径操作，未实测人手速度、寻找候选的时间或真实设备耗电。[逐项数据](android-replay.csv)和[可重放的用例](../mobile/tests/TouchReplay.java)。

| 任务 | 26 键旧 → 新 | 九键旧 → 新 |
| --- | ---: | ---: |
| 项目管理 | 5 → 5 | 5 → 5 |
| 需求评审 | 14 → 5 | 14 → 5 |
| 电气原理图 | 15 → 6 | 15 → 6 |
| 我们等会见 | 17 → 17 | 18 → 17 |
| 第一次选「共事」 | 9 → 9 | 9 → 9 |
| 重建键盘服务后再选「共事」 | 9 → 8 | 9 → 8 |
| 郑明今天去公司 | 27 → 28 | 29 → 29 |
| **共计** | **96 → 78** | **99 → 79** |

总点击 195 → 157，另有两次滚动变成零次。省下的 38 次里，36 次来自两个术语能用简拼。若去掉这两个术语，两种布局的其余十项合计 137 → 135。改姓时旧版需选前缀再提交余下文字，新版一次提交整句，26 键却多点一次。这个例子提示我们接下来应让用户直接点错字缩短路径。重建服务验证保存再加载，与重启整台设备有区别。

## Windows 操作回放

[同一测试程序](../tests/Workflow.cs)分别编译到两版引擎，键盘输入、选词、点击和翻页各算一次。设置入口、移动鼠标和阅读不计时。

| 任务 | 0.1.3 | 0.1.4 | 适用范围 |
| --- | ---: | ---: | --- |
| 60 个工作词 | 437 | 305 | 每词只开对应词库。预先知道简拼与全拼哪条路径更短，最多查五页，都没有再逐字打 |
| 10 个指定的错误句子 | 350 | 217 | 优先选择首页完整句，或点拼音改字，失败则取消后分段重打。新版 7 句可以局部修好 |
| 15 个第三页首字，重开进程再选一次 | 182 | 152 | 两版首次均 91 次。重开后旧版 91 次，新版启用长期学习后 61 次 |
| 同样 15 个字，第一次就手动置顶 | 167 | 167 | 两版都支持。首次 106 次，重开后 61 次 |

上表是构造任务的引擎回放，工作词是可实现的短路径估算。旧版和新版的试打配置、偏好文件均隔离。真实工作中不一定知道哪个拼法省事。个人学习的收益取决于同码目标是否稳定，临时改选可能影响下次首选。

## 整句自动解码

每题从空前文开始逐键输入，手机不用读音锁定、时间和个人学习，Windows 使用全拼并关闭实时模型。不开专业词库。每格依次为首选正确句数、前五包含目标的句数。安卓 Java 和 iOS C++ 核心在电脑上运行，两者各组计数相同。

| 样本 | 方式 | 0.1.3 首选 / 前五 | 0.1.4 首选 / 前五 | 改对 / 改错 | 首选每百字需改动 |
| --- | --- | ---: | ---: | ---: | ---: |
| 1,000 短句 | 九键 | 482 / 730 | 507 / 748 | 60 / 35 | 19.13 → 18.31 |
| 同上 | 26 键 | 670 / 888 | 691 / 900 | 44 / 23 | 9.09 → 8.38 |
| 同上 | Windows | 671 / 720 | 677 / 726 | 6 / 0 | 8.80 → 8.62 |
| 400 长句 | 九键 | 122 / 207 | 125 / 238 | 24 / 21 | 18.01 → 16.18 |
| 同上 | 26 键 | 215 / 317 | 229 / 328 | 27 / 13 | 8.02 → 7.26 |
| 同上 | Windows | 228 / 246 | 228 / 246 | 0 / 0 | 7.30 → 7.28 |
| **另留 1,500 长句** | **九键** | **479 / 793** | **522 / 871** | **113 / 70** | **17.60 → 15.21** |
| 同上 | 26 键 | 787 / 1177 | 838 / 1220 | 114 / 63 | 7.89 → 6.88 |
| 同上 | Windows | 761 / 803 | 765 / 807 | 4 / 0 | 8.30 → 8.22 |

改对和改错均逐题统计首选。最后一列是将首选改成目标文字的最少单字插入、删除和替换次数之和，除以目标总字数再乘 100。1,500 句共 18,454 字，九键所需文字修改从 3,247 降至 2,807，少 440 个。它不等同于实际退格、点按或用时。Windows 的自动提升很小。

### 样本和试验过程

- [短句](../tests/tatoeba-014.ids)长 4–10 字，[第一组长句](../tests/tatoeba-long.ids)长 11–15 字。都限单读音，按键不超过 48。首次验收九键首选 506 / 1,000 和 121 / 400。长句改错增加后继续调过参数，这两组仅作开发对照。
- [最终长句复核](../tests/tatoeba-long-check.ids)预留 1,500 条，长 11–15 字。允许某一读音占项目字表该字权重至少 98% 的多音字，直接用其主要读音，可能与真人读法不同。新版长句规则确定后才在这组上核对。不要将不同抽样条件的百分比直接比较。
- 三组均取自同一份 [Tatoeba 普通话导出](https://tatoeba.org/en/downloads)。只发布编号及内容校验，重放时核对。各组排除先前组和旧测试用过的九键码，组内不重复。测试和搭配表来自不同语料，未用测试题建词库。这些数据不代表全部真实聊天。下一轮须继续留新任务。
- 旧版 [55 条常用输入](../tests/typing.tsv)出现回退，九键首选 47 → 46，前五保持 53，其中「你在干什么」被「你在搞什么」挤到第二。另 60 条日常表达九键首选 39 → 47。两组都曾用于调试。
- 用 1,500 句测得电脑 Java 九键每键中位耗时约 0.22 → 0.36 毫秒，26 键约 0.12 → 0.15 毫秒。多项构建并行，耗时仅用于观察开销，不包含实际手机触控和绘制。

### 哪部分让九键长句更准

发布构建完成后，用[单独的对照程序](../mobile/tests/CompareModel.java)在相同 0.1.4 手机解码代码、词典、按键和空前文下切换打分表。一次给出完整按键串，完整配置的计数和逐键回放相同。本次只比较运行结果，未据此再次调参。每格依次为首选正确句数、前五命中句数、首选文字最少增删改总数。第三个值越小越好。

| 开启的打分表 | 1,500 长句九键 | 1,500 长句 26 键 | 1,000 短句九键 | 1,000 短句 26 键 |
| --- | ---: | ---: | ---: | ---: |
| 仅 Qwen 联想表 | 479 / 793 / 3247 | 787 / 1177 / 1456 | 482 / 730 / 1221 | 670 / 888 / 580 |
| 仅双字、三字表 | 510 / 856 / 2850 | 840 / 1216 / 1287 | 506 / 744 / 1154 | 692 / 897 / 530 |
| Qwen 联想表与双字表 | 508 / 854 / 2969 | 823 / 1214 / 1332 | 500 / 742 / 1167 | 681 / 898 / 556 |
| 全部开启 | 522 / 871 / 2807 | 838 / 1220 / 1270 | 507 / 748 / 1169 | 691 / 900 / 535 |

在前两张表已开的条件下，加入三字表后，九键长句多对 14 条，文字修改少 162 个。保留双字、三字表再加入 Qwen 联想表，九键长句多对 12 条，26 键长句却少对 2 条。短句里，Qwen 让九键多对 1 条，但文字修改多 15 个。这些差异不能直接相加。停用双字表也会关闭长句的额外分词权重，因此第一行同时改变了这两项条件。

下一步值得按候选有无明显歧义判断是否采纳联想。先保住 26 键的短词和原首选，再比较新长句的手动修改量。这里的 Qwen 是随包的稀疏表，手机不需要下载或运行模型权重。

### 手动纠错还有多大空间

用安卓实际改字逻辑，先去掉前五已经能找到的句子。知道目标及错误位置后，只从每个位置的前六个单字替换里选。1,500 条中，九键另有 43 条只需换一个字、53 条需换两个字，26 键对应 56 和 58 条。忽略定位与滚动，不计入自动成绩。长度不等或音节对不上的情形仍需要重新分词。全部改好也不能覆盖剩下的多数错误。

### 词库内覆盖

[三类专业词](../data/terms.tsv)共 664 条，每次只开对应类别。Windows、手机 26 键和九键都能用完整拼音首选，简拼都能在前五找到。手机启用前后简拼前五分别为九键 186 → 664、26 键 447 → 664，首选分别仍为 78 和 430。只算输入编码，全拼 8,389 键，首字母简拼 2,646 键，另需找词确认。逐个词单独测试长期记忆，九键点选后重新加载首选有 663 条。每个任务都清空偏好，容量只有 256，同码有覆盖，不能同时学会全部 664 条。词库命中不能用于推算未知词的准确率。

## 如何复测

先按[构建说明](build.md)准备 Windows 和手机的词库。下面的 PowerShell 命令从项目根目录运行，旧源码单独检出 v0.1.3。

```powershell
$py = .\scripts\build.ps1 -Target Python
foreach ($flag in '--validation','--long','--long-check') {
    & $py scripts/sample.py $flag
    if ($LASTEXITCODE) { throw $flag }
}
.\scripts\test.ps1 -Fuzz
.\out\Checks.exe --validation --long --long-check > out/win.log
.\scripts\compile.ps1 -Name Workflow.exe -Entry Yuyan.Workflow -Console -Extra tests\Workflow.cs
.\out\Workflow.exe
$javaSrc = 'mobile/android/src/io/github/wisdomjonothan/yuyan'
javac --release 8 -encoding UTF-8 -d out/bench "$javaSrc/Decoder.java" "$javaSrc/WordEditor.java" "$javaSrc/TermLexicon.java" "$javaSrc/PersonalWords.java" mobile/tests/UserEffort.java mobile/tests/TestDecoder.java
foreach ($name in '014','long','long-check') {
    java "-Dfile.encoding=UTF-8" -cp out/bench TestDecoder out/mobile out/data/joins.bin "out/tatoeba-$name.tsv" > "out/java-$name.log"
}
java "-Dfile.encoding=UTF-8" -cp out/bench io.github.wisdomjonothan.yuyan.UserEffort out/tatoeba-014.tsv out/tatoeba-long.tsv out/tatoeba-long-check.tsv
.\scripts\test-android-ui.ps1 -Replay -Apk artifacts\Yuyan-0.1.4-Android.apk
.\scripts\test-android-ui.ps1 -Replay -Legacy ..\Yuyan-013 -Apk artifacts\Yuyan-0.1.3-Android.apk
javac --release 8 -encoding UTF-8 -d out/bench "$javaSrc/Decoder.java" mobile/tests/CompareModel.java
java -cp out/bench CompareModel out/tatoeba-long-check.tsv
java -cp out/bench CompareModel out/tatoeba-014.tsv
```

旧版手机在单独目录用旧版 Decoder 和 TestDecoder 运行同一组 TSV。旧 Windows 在一次性测试目录里将待测样本作为 out/tatoeba.tsv，运行旧版 Checks.exe --external。将新版 Workflow.cs 和 tests/work-terms.tsv 放进旧版测试树，编译同一个 Workflow.exe 进行对照。比较完整输出日志时用下列命令。

```powershell
& $py scripts/compare-typing.py out/tatoeba-long-check.tsv out/old-long-check.log out/java-long-check.log --layout 9
& $py scripts/compare-typing.py out/tatoeba-long-check.tsv out/old-win-long-check.log out/win.log --layout win --old-name tatoeba
```

跨平台测试覆盖 Windows 168 种候选布局、5,000 次按键、32/64 位隔离输入，安卓 API 28 与 35 共 55 项模拟检查和单独的触控回放，iOS 解码、工程及资源检查。未执行本版 Windows 系统覆盖安装、实体手机测试或 Apple SDK 编译。
