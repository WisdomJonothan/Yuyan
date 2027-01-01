<div align="center">

<img src="mobile/ios/Assets.xcassets/AppIcon.appiconset/Icon.png" width="86" alt="语燕标志">

# 语燕拼音 · Yuyan

离线拼音输入法，支持 Windows、安卓九键和 26 键，提供 iPhone 键盘扩展源码。

[下载 0.1.10](https://github.com/WisdomJonothan/Yuyan/releases/tag/v0.1.10) · [上手指南](docs/quickstart.md) · [本版实测](docs/evaluation-020.md) · [隐私](docs/privacy.md) · [构建](docs/build.md)

</div>

## 0.1.10 · 少重画，少按几次键

Windows 候选窗会跳过重复的显示请求。两轮独立桌面测试中，同样内容连续送达 20 次，重绘次数均从 20 降到 0。真正改变文字时每次都会更新。离线整句选词也会复查跨词边界，比如「我把票放在你桌上了」中的「票放」。

安卓九键和 26 键可以根据末尾音节提前补全聊天句子。80 条模拟聊天任务与 0.1.9 对照，26 键完成 80 条，九键完成 79 条，共同完成的任务分别少点 21 次和 15 次。[逐项结果与复测方法](docs/evaluation-020.md)

### 丹阙与烟汀

| 丹阙 · 九键 | 烟汀 · 26 键 |
| --- | --- |
| ![浅金与朱红山水](docs/palace-nine.png) | ![雾中墨松、湖面与船灯](docs/mist-letters.png) |
| ![丹阙候选窗](docs/candidate-palace.png) | ![烟汀候选窗](docs/candidate-mist.png) |

从 0.1.9 起，Windows 候选窗首次出现时短暂淡入，继续打字直接换字。靠近屏幕底部时，补全提示往上展开。固定光标下让提示显隐 40 次，首选点击位置上下跳动从 40 次降到 0 次。另一次长短候选交替，窗口改变宽度从 40 次降到 1 次。[离屏测试方法与限制](docs/evaluation-019.md)

丹阙提亮了水墨和暖红按键，保留浅金首选。电脑可继续使用个人底图，手机九键和全键采用相同配色。

### 0.1.8 输入性能回顾

Windows 在停顿后复查候选，复用同一个计时器。按 60 毫秒间隔回放 36 句聊天，较慢按键的处理耗时（第 95 百分位）从 12.00 降到 5.13 毫秒。两次都直接打对 35 句。这里没有计入宿主应用和屏幕绘制，冷启动第一键仍有波动。

手机解码遇到词典中不存在的前缀就跳过无效查找。对新抽的 1,000 条短句和 48 条长句，两版在两种布局下共 43,810 次逐键对照，候选内容和顺序一致。每键内存分配减少，速度因场景而异。[实测与复测方法](docs/evaluation-018.md)

电脑和手机有十一种外观。Windows 系统版选「丹阙」后，可以把个人 JPEG 图片放在 `%LOCALAPPDATA%\Yuyan\palace.jpg`，重启语燕即可使用。背景在加载时柔化，个人图片原件不变。移走图片并重启即可恢复内置背景。

[丹阙设置](docs/screen4-palace.png) · [烟汀设置](docs/screen4-mist.png) · [横屏](docs/mist-landscape.png) · [单手键盘](docs/pixel-hand.png) · [原画与制作记录](docs/artwork-018.md)

### 常用的话，看到就能选

安卓和 iPhone 可以打首字母、首音节加后面的首字母，或者照常打全拼。遇到想说的话，直接点上方的「续」。比如打 `lszyaq` 或九键 `579927`，点「续 路上注意安全」。继续打字会更新提示，空格仍然选择普通首选。

| 安卓九键 · 路上注意安全 | 安卓 26 键 · 我也是 |
| --- | --- |
| ![星湾九键补全](docs/chat-nine.png) | ![聊天建议与原首选分开显示](docs/chat-hints.png) |

Windows 全拼输入 `xie`，看到「谢谢你」可按 Tab。相邻字母顺序打反时也可以核对后按 Tab。短句和纠错提示只在本机计算，隐私模式下停用。

| 直接确认短句 | 相邻字母打反 |
| --- | --- |
| ![提前提示谢谢你](docs/windows-chat.png) | ![Tab 选择我马上到](docs/windows-typo.png) |

三端共用 1,428 条离线聊天短句。手机还加入了左右文评分和独立词频表，结合前后几个字比较写法。人名会保留原文和读音。在手机改字面板可点「记词」选中姓名，下次换句话也可优先用它。长期学习默认关闭，最多 256 条。

- Windows 点拼音或按 ↑，选带下划线的整句或逐处改，退格逐步撤销，空格确认。
- 安卓九键点「纠音」，26 键点「改字」。同一个字反复错，点「同改」。其他位置还要改，点「再改」。iPhone 源码提供「联改」。
- 科技、办公、工程三个可开关的词库共 664 项。打开科技后，输入 `sdxx` 或九键 `7399` 选「深度学习」。

[学习与词库](docs/screen5.png) · [改两处](docs/multiple.png) · [选中姓名](docs/remember-range.png) · [试打步骤](docs/preview.md) · [版本说明](docs/0.1.10.md)

| 安卓九键 · 星湾 | 安卓 26 键 · 云岫 |
| --- | --- |
| ![星湾九键与纠音入口](docs/orbit-nine.png) | ![云岫全键盘及长按提示](docs/peaks-letters.png) |

<img src="docs/screen4-peaks.png" alt="Windows 候选窗外观设置及云岫预览" width="750">

[星湾竖排](docs/screen4-orbit-vertical.png) · [暮紫大字](docs/screen4-violet.png) · [青瓷全键](docs/celadon-letters.png) · [暮紫九键](docs/violet-nine.png) · [局部纠音](docs/correct-reading.png)

## 0.1.6 到 0.1.7 的省键效果

36 句固定聊天任务，两版都按相同的全拼顺序输入，目标出现时可提前确认。

| 按键和点击 | 0.1.6 | 0.1.7 | 节省 |
| --- | ---: | ---: | ---: |
| 安卓九键 | 505 | 435 | 13.9% |
| 安卓 26 键 | 483 | 422 | 12.6% |
| Windows 全拼 | 464 | 401 | 13.6% |

换到新抽的 1,000 条短句，Windows 共同完成 991 句，总操作 20,603 → 20,358，约省 1.2%。每句故意按反两个相邻字母时，可直接确认的句子 125 → 412。安卓另一组 44 项日用和误键任务仍完成 40 项，多点 3 次，少滚动 8 次。

## 0.1.6 到 0.1.7 的长句整句首选

上次 1,000 条九键长句首选 **42.1% → 44.3%**，前五 63.6% → 68.5%。全部候选里缺答案的从 234 句降到 189 句。表中是另外固定的新题，按整句一字不差计分。

| 两版逐键回放 | 九键首选 | 26 键首选 | Windows 首选 |
| --- | ---: | ---: | ---: |
| 原读音标准剩余 138 条长句 | 60 → 69 | 86 → 87 | 76 → 76 |
| 放宽多音字筛选的 900 条长句 | 360 → 383 | 558 → 575 | 474 → 484 |
| 1,000 条短句 | 562 → 569 | 735 → 740 | 658 → 670 |

手机数据来自解码器和模拟控件。九键复查候选有额外耗时，未验证手机真机速度。详见[实测、回退与复测步骤](docs/evaluation-017.md) · [上次测试](docs/evaluation-016.md)。

### 同一个 huifu，在不同语境下选不同的词

打完「医生说我的身体正在逐渐」再输入 `huifu`，语燕可以根据前文把「恢复」排到「回复」前面。Windows 可用本机 Qwen3 0.6B 帮忙选词。未安装模型时，照常打拼音、选词、翻页。迟到的建议会单独标出，按 Tab 才采纳。

<p align="center">
  <img src="docs/candidate.png" alt="浅色候选窗，语境选词将恢复排在首位" width="400">
  <img src="docs/candidate-dark.png" alt="深色候选窗，语境选词将恢复排在首位" width="400">
</p>

## 下载 0.1.10

| 平台 | 下载 | 开始使用 |
| --- | --- | --- |
| Windows 10 / 11 x64 | [安装程序](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.10/Yuyan-0.1.10-Windows-x64-Setup.exe) | 需要简体中文语言和管理员授权。安装后按 Win + 空格选择语燕 |
| Windows 免注册试打 | [便携包](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.10/Yuyan-0.1.10-Windows-x64-Portable.zip) | 解压运行 Yuyan.exe。仅在试打页输入，不注册系统输入法 |
| Android 8.0+ | [签名 APK](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.10/Yuyan-0.1.10-Android.apk) | 打开引导页，在系统设置启用后选为键盘。[安卓说明](docs/android.md) |
| iOS 15+ 开发版 | [Xcode 源码与词库](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.10/Yuyan-0.1.10-iOS-Source.zip) | 需在 Mac 上用 Xcode 构建、签名。尚无可直接安装的 IPA。[iPhone 说明](docs/ios.md) |

请核对 [0.1.10 校验清单](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.10/SHA256SUMS.txt)。Windows 安装程序没有 Authenticode 签名，系统可能提示未知发布者。安卓沿用 0.1.0 的包名和签名。首次试用建议保留原输入法。Windows 便携包单独保存设置，可与系统版同时运行。

升级 Windows 版后，若之前打开的应用无法输入，先保存内容，再完全退出并重新打开应用。[升级说明](docs/0.1.2.md)

## 手机键盘

| 十一种外观 | 纠音时先预览，确认才上屏 |
| --- | --- |
| ![手机皮肤选择](docs/skin-picker.png) | ![第三个音节改为站](docs/correct-reading.png) |

两种布局都支持滑动空格修改正在输入的拼音，改中间一个字母时可保留末尾。九键能连续指定读音，也能逐个撤销。安卓另有局部纠音、分词、置顶、单手模式、编辑面板和快捷短语。截图来自安卓 API 35 原生绘制测试。

手机内置约 51.7 万条词典记录、预计算 Qwen 联想表和约 9 MB 的二字、三字搭配表。新增的左右文模型和词频表合计约 4.3 MB。整套输入流程可离线使用，手机不会加载 0.6B 权重。安卓没有申请联网权限，iOS 键盘无需完全访问。安卓已通过模拟框架测试，尚缺真机长时间验证。iOS 只验证过解码核心、静态语法和工程结构，尚未在 Apple SDK 上构建。

## 电脑输入

<img src="docs/screen0.png" alt="Windows 试打和模型状态" width="810">

- 支持全拼、简拼、常见误拼、模糊音、七种双拼、简繁转换、中英混输和中文标点。
- 空格选首项，数字 1–5 或鼠标选词，右击完整中文候选可置顶。轻按 Shift 切换中英文。
- `uriyue` 拆字查「明」，`v12+8*3` 计算，`orq` 输入日期。支持笔画、金额大写、表情、符号和快捷短语导入导出。
- 想另外启用本机大模型，先安装 [Ollama](https://ollama.com/)，在「输入设置」里检测、下载 [qwen3:0.6b](https://ollama.com/library/qwen3:0.6b)，或运行 `ollama pull qwen3:0.6b`。另需约 523 MB 模型文件。程序仅连接本机服务，可在设置里停用。
- 系统输入需要后台托盘进程，安装器可选登录时启动。可在 Windows 已安装的应用中卸载。详见 [快捷操作与卸载](docs/quickstart.md)。

## 效果和局限

早期版本在 120 条项目自编的同音词题上，混合词库单独首选命中 58 条。每隔 60 ms 输入一个字母时，加入实时模型和词频排序，首选命中 96 条。停顿至 350 ms 且有建议就按 Tab 时命中 108 条。样本聚焦同音词，不能代表普通文章或主流产品的总体表现。

在本机 60 句快速输入对照中，Windows 0.1.1 空格到提交的中位耗时为 17–18 毫秒，已安装的微信输入法为 120 毫秒。整句首选分别命中 52 和 57 句，微信输入法的按键分发长尾耗时也更低。测试方法、范围和偏差见[实测报告](docs/benchmarks.md)。结果不代表其他机型、软件版本或所有输入场景。

语燕没有内置语音识别、手写、跨设备同步或云词库。Windows 系统提供的语音和剪贴板可另行调用。切勿用真实密码、私密消息作为测试或问题报告。

## 参与开发

- [开发交接](docs/handoff.md) · [技术取舍与相关研究](docs/design.md) · [Windows / Android 构建](docs/build.md) · [iOS 构建](docs/ios.md)
- [反馈问题](https://github.com/WisdomJonothan/Yuyan/issues) 时请附系统版本、键盘布局、可公开的复现拼音、预期候选和实际候选。可以用虚构文字复现。
- 代码按 [GPL-3.0](LICENSE) 开源。感谢 [librime](https://github.com/rime/librime)、[雾凇拼音](https://github.com/iDvel/rime-ice)、[万象拼音数据](https://github.com/amzxyz/rime-wanxiang-data)、[rime-stroke](https://github.com/rime/rime-stroke) 和 Qwen。第三方数据保留各自许可，见 [NOTICE](NOTICE.md)。
