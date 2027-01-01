# 0.1.10 测试记录

比较对象为 0.1.9 与 0.1.10。主要看三件事：整句能否排在第一位，打完一句要几次操作，候选窗收到重复通知时是否还重画。测试使用公开数据和自编任务，关闭在线服务，不启用 Ollama。以下数字不代表市售输入法的排名。

## 能少打多少次

同一份 [80 句聊天任务](../tests/chat-020.tsv) 包括取快递、见面、交通、家务等场景。测试程序知道目标句，逐键输入，看到完整目标即可选择。早选、翻页、改字和补全结果都需要实际提交到测试编辑器。点击数只在两版都成功的任务中求和。滚动另计，不统计阅读和寻找候选的时间。

| 测试 | 两版完成数 | 0.1.9 操作 | 0.1.10 操作 | 变少 / 相同 / 变多 |
| --- | ---: | ---: | ---: | ---: |
| Windows 全拼 | 各 79/80 | 2422 | 2413 | 4 / 75 / 0 |
| 安卓 26 键 | 各 80/80 | 2526 | 2505 | 13 / 67 / 0 |
| 安卓九键 | 各 79/80 | 2525 | 2510 | 9 / 70 / 0 |

Windows 的 Tab 采纳从 16 次增加到 19 次。例子「我把票放在你桌上了」原来会把「票放」识别成「票房」，新版全拼已排在首位，使用 Tab 提前提交还可从 29 次按键降到 27 次。Windows 另一组 [36 句短聊](../tests/chat-017.tsv) 两版均完成，操作数从 401 降至 392。

安卓回放使用 Robolectric API 35、393 × 844 dp 竖屏，检查按钮是否可见、文字是否完整，以及点选后的输出。新版 26 键采纳 13 次补全，九键采纳 9 次。九键两版都另需 2 次滚动。九键和 Windows 都有一例没有完成，目标「下了地铁就给你打哦」的无分隔拼音以 `dao` 结尾，可读作一个音节或 `da'o`。保留原任务和失败记录。已知目标的模拟操作不能估算真人何时留意到提示或误选率。

## Windows 整句候选

[逐键测试](../tests/Recall.cs) 输入完整拼音，分别统计首选、前五、前二十。完成数还允许分段选词、换回原顺序和局部改字，取可完成路径中操作较少的一条。这里没有提前选择 Tab。

| 样本 | 首选命中 旧 → 新 | 前五 旧 → 新 | 前二十 旧 → 新 | 完成 旧 → 新 |
| --- | ---: | ---: | ---: | ---: |
| 分句 1000 条 | 532 → 538 | 664 → 664 | 751 → 751 | 984 → 984 |
| 长句 250 条 | 107 → 107 | 140 → 140 | 159 → 159 | 245 → 245 |
| 自编聊天 80 条 | 67 → 69 | 73 → 73 | 74 → 74 | 79 → 79 |

分句样本逐条核对，8 条由错变对，2 条由对变错。两组外部样本来自 [Tatoeba 普通话语料](https://tatoeba.org/en/downloads)。分句组移除句中唯一一个中文逗号，长句组为 16–19 字。拼音最多 48 个字母，按词典权重排除读音不确定的字，按九键编码排除重复。仓库只保留编号和摘要。这些限制会改变样本难度。

另测了一套未发布的九键排序。分句首选从 424 增至 430，但长句从 90 降至 87，首选与目标的累计编辑距离也从 504 上升到 525。此次保留原来的普通候选排序。安卓与 iOS 本轮改进集中在独立的补全提示。

## Windows 候选窗

[回放工具](../tests/PopupMotion.cs) 在非交互桌面打开真实候选窗，固定光标靠近屏幕下沿，使用丹阙皮肤。下表采用同一轮两版的同步更新中位耗时，包括布局、请求重绘、Update 及消息处理，不测显示器实际帧率。

| 操作 | 次数 | 0.1.9 | 0.1.10 |
| --- | ---: | ---: | ---: |
| 内容相同，重复通知 | 20 | 13.34 ms | 1.13 ms |
| 宽度相同，改变文字 | 20 | 14.10 ms | 11.77 ms |
| 长短候选交替 | 40 | 13.69 ms | 11.12 ms |
| 增减补全提示 | 40 | 44.93 ms | 20.10 ms |
| 隐藏后重新显示 | 20 | 50.20 ms | 32.33 ms |

两轮测试中，重复通知触发的重绘次数都从 20 降到 0，真正换字时两版都重绘了 20 次。补全提示显隐时，第一候选的点击位置均未移动。新版提前在不可见位图上绘制一次，本轮耗时 272.87 ms，完成之后首次显示耗时 50.24 ms。刚启动时可能来不及预绘，不能把后一个数字当成冷启动速度。系统负载和字体缓存会影响耗时。

## 复测步骤

先按[构建说明](build.md)准备词库与依赖。在同一机器上分别构建两个版本，均使用 0.1.10 的测试文件和相同的输入集。下面命令在新版根目录运行。旧版测试请把 `-Extra` 中的测试源和样本文件指向新版的绝对路径。

```powershell
$py = .\scripts\build.ps1 -Target Python
& $py scripts\sample_020.py
.\scripts\compile.ps1 -Name Recall.exe -Entry Yuyan.Recall -Console -Extra tests\Recall.cs
.\out\Recall.exe --keys --multi out\tatoeba-clauses.tsv out\tatoeba-extended.tsv tests\chat-020.tsv
.\scripts\compile.ps1 -Name Motion.exe -Entry Yuyan.Motion -Console -Extra tests\PopupMotion.cs
.\out\Motion.exe palace edge warm
.\scripts\compile.ps1 -Name Chat.exe -Entry Yuyan.Chat -Console -Extra tests\Recall.cs,tests\Chat.cs
.\out\Chat.exe tests\chat-020.tsv tests\chat-017.tsv > win-new.log
$env:YUYAN_CHAT_TASKS = (Resolve-Path tests\chat-020.tsv).Path
.\scripts\test-android-ui.ps1 -Chat -Apk artifacts\Yuyan-0.1.10-Android.apk > phone-new.log
.\scripts\test-android-ui.ps1 -Chat -Legacy ..\Yuyan-0.1.9 -Apk artifacts\Yuyan-0.1.9-Android.apk > phone-old.log
Remove-Item Env:YUYAN_CHAT_TASKS
& $py scripts\compare_chat.py tests\chat-020.tsv win-old.log win-new.log
& $py scripts\compare_chat.py tests\chat-020.tsv phone-old.log phone-new.log
```

安卓 84 项界面测试覆盖 API 28 和 35，包含使用本地词库资源的模拟测试。Windows 通过 264 组外观和布局检查、5000 次固定序列按键及 32/64 位适配层测试。iOS 在 Windows 上检查了 C++ 核心、工程和资源。安卓和 iOS 均无真机测试数据，iOS 未使用 Apple SDK 编译。
