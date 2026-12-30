# 语燕拼音 0.1.8 实测

本轮优先缩短等待时间。候选排序、用户记词规则和聊天短句沿用 0.1.7。此前长句首选和省键数的变化见[上轮实测](evaluation-017.md)。

## Windows 连打与停顿

旧版每次按键都停止再启动 WinForms 计时器，会反复创建和销毁隐藏的计时窗口。新版只更新一个计时器的截止时间。停顿 145 毫秒后在输入线程检查是否仍应复查，取消和继续输入会使过期回调失效。启动时先在内存里走一次输入、回复和候选显示准备，不上屏，不学习。

在同一台电脑用[相同的测试程序](../tests/Transport.cs)对照旧、新计时和预热方式。走 Windows 消息循环、独立测试通道、离线引擎和候选显示数据的生成。没有算屏幕绘制、第三方应用收到文字的时间、系统文本服务和可选的 Ollama。表中“较慢”取第 95 百分位，即约 95% 的输入没有超过这个时间。

[36 句聊天](../tests/chat-017.tsv)按键间隔 60 毫秒，合计 514 键。两次均有 35 句直接提交正确。

| Windows 回放 | 原来 | 现在 |
| --- | ---: | ---: |
| 较慢按键 | 12.00 毫秒 | 5.13 毫秒 |
| 每句第一键中位数 | 10.59 毫秒 | 4.35 毫秒 |
| 空格确认中位数 | 10.19 毫秒 | 3.77 毫秒 |
| 较慢的空格确认 | 48.17 毫秒 | 22.78 毫秒 |
| 另测进程刚启动的第一键 | 37.22 毫秒 | 59.18 毫秒 |

第一键的单次冷启动结果有退步。再用 22 毫秒间隔按旧、新、新、旧顺序各测两遍，较慢按键由 12.17–18.39 毫秒降到 4.50–4.88 毫秒。快速输入和其他构建同时进行时仍有长尾，不能承诺每一键都更快。

另用允许提前选词、Tab 和改字的回放，在新抽的 1,000 条短句里两版均完成 988 句，总操作均为 20,376 次。36 句固定聊天任务仍然用 401 次。没有观察到额外省键。

## 手机逐键对照

切分时，某段编码一旦在有序词典中找不到对应前缀，继续向右加字母也不会找到整词，解码器可以停止查这条分支。退格、修改中段和锁定读音后要重新计算。安卓还对联想词频做了预处理，iOS 减少了临时候选复制。

从 [Tatoeba 普通话](https://tatoeba.org/en/downloads) 中排除前几轮的九键编码，保留原有的字数和 48 键上限。按 80% 的主要读音门槛只剩 [48 条长句](../tests/tatoeba-remaining.ids)，全部使用，样本很小。按 98% 门槛另抽 [1,000 条短句](../tests/tatoeba-everyday.ids)，两组数字编码也互不重合。读音门槛是词典权重估算。

| 新题 | 0.1.7 九键首选 | 0.1.8 九键首选 | 0.1.8 全键首选 | 0.1.8 Windows 首选 |
| --- | ---: | ---: | ---: | ---: |
| 1,000 条短句 | 564 | 564 | 726 | 666 |
| 48 条长句 | 25 | 25 | 29 | 25 |

手机两种键盘的 43,810 次前缀输入中，Java 版逐项核对结果一致，包括每个候选的顺序、文字、读音和消费的编码长度。iOS 的 C++ 解码器在桌面回放，两组新题的首选、前五和前二十计数与 Java 相同。iOS 尚未在 Xcode 构建或真机测试。

### 按键耗时和内存分配

在一个桌面 JVM 中按句交替先测旧版或新版。先测以前的 400 条长句，再测新短句，最后测剩下的长句。每键分配是线程分配的临时字节数，不等于键盘常驻内存或耗电。

| 逐键回放 | 按键中位数（毫秒） | 较慢按键（毫秒） | 每键分配（字节） |
| --- | ---: | ---: | ---: |
| 400 长句 · 九键 | 1.880 → 1.199 | 4.641 → 2.884 | 92,440 → 90,096 |
| 400 长句 · 26 键 | 0.214 → 0.155 | 2.155 → 1.497 | 42,768 → 41,393 |
| 新 1,000 短句 · 九键 | 0.309 → 0.366 | 2.451 → 2.452 | 73,775 → 72,428 |
| 新 1,000 短句 · 26 键 | 0.090 → 0.085 | 1.395 → 1.321 | 33,665 → 32,829 |
| 新 48 长句 · 九键 | 1.098 → 1.035 | 2.638 → 2.465 | 95,886 → 93,350 |
| 新 48 长句 · 26 键 | 0.155 → 0.130 | 5.906 → 5.647 | 40,975 → 39,446 |

新短句九键的中位数慢了约 0.06 毫秒。并行编译时再测，换测试顺序后，1,000 短句的九键较慢按键分别为 3.45 → 3.41 和 3.24 → 2.92 毫秒，26 键约 1.02 → 0.98 和 1.65 → 1.97 毫秒。每键分配量下降更稳定。还需要手机真机验证连续输入、掉帧与耗电。

## 如何复测

按[构建说明](build.md)准备数据。两个版本放在独立文件夹。下列命令在 0.1.8 的 PowerShell 工作目录执行。默认上一级的 Yuyan-017 是 0.1.7 源码目录。

```powershell
python scripts/sample.py --long
python scripts/sample.py --remaining
python scripts/sample.py --everyday
$java = "mobile/android/src/io/github/wisdomjonothan/yuyan"
$bench = "out/bench"
New-Item -ItemType Directory -Force $bench | Out-Null
foreach ($file in "Decoder.java","SentenceModel.java") {
    $text = [IO.File]::ReadAllText("../Yuyan-017/$java/$file")
    $text = $text.Replace("package io.github.wisdomjonothan.yuyan;","package before;")
    [IO.File]::WriteAllText("$bench/$file",$text)
}
javac --release 11 -encoding UTF-8 -d $bench "$bench/Decoder.java" "$bench/SentenceModel.java" "$java/Decoder.java" "$java/SentenceModel.java" mobile/bench/CompareLookup.java
java -Xms260m -Xmx320m "-XX:ActiveProcessorCount=4" -cp $bench CompareLookup out/tatoeba-long.tsv out/tatoeba-everyday.tsv out/tatoeba-remaining.tsv
.\scripts\compile.ps1 -TestPipe -Name Timing.exe -Entry Yuyan.Transport -Extra tests\Transport.cs -Console
.\out\Timing.exe --legacy-latency 60
.\out\Timing.exe --latency 60
```

[比较程序](../mobile/bench/CompareLookup.java)会在候选不一致时停止。普通整句命中、聊天操作数使用[上一版测法](evaluation-017.md)，把测试文件换成本页的新题。安卓控件测试见[构建说明](build.md)。
