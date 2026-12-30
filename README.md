<div align="center">

<img src="mobile/ios/Assets.xcassets/AppIcon.appiconset/Icon.png" width="86" alt="语燕标志">

# 语燕拼音 · Yuyan

离线拼音输入法，支持 Windows、安卓九键和 26 键，提供 iPhone 键盘扩展源码。

[下载 0.1.5](https://github.com/WisdomJonothan/Yuyan/releases/tag/v0.1.5) · [上手指南](docs/quickstart.md) · [性能实测](docs/benchmarks.md) · [隐私](docs/privacy.md) · [构建](docs/build.md)

</div>

## 0.1.5 · 长句先找整句，再点错字

想打「帮我带杯咖啡」，首选却是「被」？Windows 先看标出差异的整句。要分段选，在有补充整句的首页点「原顺序」或按减号。

| 直接选第三条 | 保留原顺序入口 |
| --- | --- |
| ![Windows 候选中的杯](docs/windows-sentence.png) | ![切回原顺序](docs/windows-original.png) |

安卓九键和 26 键都能展开整句，按组跳转。挑最接近的一句，点右侧「改」，可以换单字或相邻两个字，确认后直接上屏。iPhone 键盘源码也加入了分页和局部替换。

| 看整句差异 | 挑一处改 |
| --- | --- |
| ![星湾整句对比](docs/compare-sentences.png) | ![单字和双字候选](docs/change-word.png) |

**三个可开关的词库**共 664 条，覆盖科技、办公和工程。打开科技后，输入 `sdxx` 或九键 `7399` 选「深度学习」。简拼保留原首选。另可主动开启本机学习，记住常用短词，最多 256 条，能暂停、能清除。

[词库与学习设置](docs/screen5.png) · [安卓逐字替换](docs/edit-character.png) · [试打步骤](docs/preview.md) · [版本说明](docs/0.1.5.md)

| 安卓九键 · 星湾 | 安卓 26 键 · 云岫 |
| --- | --- |
| ![星湾九键与纠音入口](docs/orbit-nine.png) | ![云岫全键盘及长按提示](docs/peaks-letters.png) |

<img src="docs/screen4-peaks.png" alt="Windows 候选窗外观设置及云岫预览" width="750">

[星湾竖排](docs/screen4-orbit-vertical.png) · [暮紫大字](docs/screen4-violet.png) · [青瓷全键](docs/celadon-letters.png) · [暮紫九键](docs/violet-nine.png) · [局部纠音](docs/correct-reading.png)

## 能少打多少次

在上次 1,500 条长句上，九键首选从 **34.8% 到 40.0%**，所有整句候选里找不到答案的从 456 句降到 346 句。开发时看过这批题，另留出 1,500 条长句做验证。以下是新题，计数均为整句完全一致。

| 新长句 | 首选正确 0.1.4 → 0.1.5 | 前五命中 | 前二十命中 | 首选每百字需改动 |
| --- | ---: | ---: | ---: | ---: |
| 手机九键 | 496 → 564 | 837 → 921 | 990 → 1,088 | 16.05 → 14.09 |
| 手机 26 键 | 804 → 850 | 1,202 → 1,248 | 1,276 → 1,339 | 7.50 → 6.97 |
| Windows 全拼 | 756 → 759 | 789 → 1,035 | 789 → 1,161 | 8.46 → 8.37 |

- 新长句九键首选仍只有 **37.6%**。整张表能直接选到 1,129 句，漏掉 371 句。若知道要打什么，从前 20 条中挑一句改一个位置，另外 215 句能拼回。这个上限没有扣除查找时间。
- 安卓模拟键盘的 44 项日常和纠错任务，完成 39 → 40 项。共同完成的 39 项合计点击 712 → 700，另多 6 步滚动。Windows 两版都能完成的 1,473 条新长句，输入全拼后的选词、翻页与改字操作 3,642 → 3,116。未测真人打字速度。

[逐项回放、样本与回退](docs/evaluation-015.md) · [语燕的技术路线和豆包公开资料](docs/context-015.md) · [上次测试](docs/evaluation-014.md)

### 同一个 huifu，在不同语境下选不同的词

打完「医生说我的身体正在逐渐」再输入 `huifu`，语燕可以根据前文把「恢复」排到「回复」前面。Windows 可用本机 Qwen3 0.6B 帮忙选词。未安装模型时，照常打拼音、选词、翻页。迟到的建议会单独标出，按 Tab 才采纳。

<p align="center">
  <img src="docs/candidate.png" alt="浅色候选窗，语境选词将恢复排在首位" width="400">
  <img src="docs/candidate-dark.png" alt="深色候选窗，语境选词将恢复排在首位" width="400">
</p>

## 下载 0.1.5

| 平台 | 下载 | 开始使用 |
| --- | --- | --- |
| Windows 10 / 11 x64 | [安装程序](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.5/Yuyan-0.1.5-Windows-x64-Setup.exe) | 需要简体中文语言和管理员授权。安装后按 Win + 空格选择语燕 |
| Windows 免注册试打 | [便携包](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.5/Yuyan-0.1.5-Windows-x64-Portable.zip) | 解压运行 Yuyan.exe。仅在试打页输入，不注册系统输入法 |
| Android 8.0+ | [签名 APK](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.5/Yuyan-0.1.5-Android.apk) | 打开引导页，在系统设置启用后选为键盘。[安卓说明](docs/android.md) |
| iOS 15+ 开发版 | [Xcode 源码与词库](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.5/Yuyan-0.1.5-iOS-Source.zip) | 需在 Mac 上用 Xcode 构建、签名。尚无可直接安装的 IPA。[iPhone 说明](docs/ios.md) |

请核对 [0.1.5 校验清单](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.5/SHA256SUMS.txt)。Windows 安装程序没有 Authenticode 签名，系统可能提示未知发布者。安卓沿用 0.1.0 的包名和签名。首次试用建议保留原输入法。Windows 便携包单独保存设置，可与系统版同时运行。

升级 Windows 版后，若之前打开的应用无法输入，先保存内容，再完全退出并重新打开应用。[升级说明](docs/0.1.2.md)

## 手机键盘

| 七种外观 | 纠音时先预览，确认才上屏 |
| --- | --- |
| ![手机皮肤选择](docs/skin-picker.png) | ![第三个音节改为站](docs/correct-reading.png) |

两种布局都支持滑动空格修改正在输入的拼音，改中间一个字母时可保留末尾。九键能连续指定读音，也能逐个撤销。安卓另有局部纠音、分词、置顶、单手模式、编辑面板和快捷短语。截图来自安卓 API 35 原生绘制测试。

手机内置约 51.7 万条词典记录、约 0.9 MB 的预计算 Qwen 联想表和约 9 MB 的二字、三字搭配表。整套输入流程可离线使用，手机不会加载 0.6B 权重。安卓没有申请联网权限，iOS 键盘无需完全访问。安卓已通过模拟框架测试，尚缺真机长时间验证。iOS 只验证过解码核心、静态语法和工程结构，尚未在 Apple SDK 上构建。

## 电脑输入

<img src="docs/screen0.png" alt="Windows 试打和模型状态" width="810">

- 支持全拼、简拼、常见误拼、模糊音、七种双拼、简繁转换、中英混输和中文标点。
- 空格选首项，数字 1–5 或鼠标选词，右击完整中文候选可置顶。轻按 Shift 切换中英文。
- `uriyue` 拆字查「明」，`v12+8*3` 计算，`orq` 输入日期。支持笔画、金额大写、表情、符号和快捷短语导入导出。
- 想启用模型，先安装 [Ollama](https://ollama.com/)，在「输入设置」里检测、下载 [qwen3:0.6b](https://ollama.com/library/qwen3:0.6b)，或运行 `ollama pull qwen3:0.6b`。另需约 523 MB 模型文件。程序仅连接本机服务，可在设置里停用。
- 系统输入需要后台托盘进程，安装器可选登录时启动。可在 Windows 已安装的应用中卸载。详见 [快捷操作与卸载](docs/quickstart.md)。

## 效果和局限

早期版本在 120 条项目自编的同音词题上，混合词库单独首选命中 58 条。每隔 60 ms 输入一个字母时，加入实时模型和词频排序，首选命中 96 条。停顿至 350 ms 且有建议就按 Tab 时命中 108 条。样本聚焦同音词，不能代表普通文章或主流产品的总体表现。

在本机 60 句快速输入对照中，Windows 0.1.1 空格到提交的中位耗时为 17–18 毫秒，已安装的微信输入法为 120 毫秒。整句首选分别命中 52 和 57 句，微信输入法的按键分发长尾耗时也更低。测试方法、范围和偏差见[实测报告](docs/benchmarks.md)。结果不代表其他机型、软件版本或所有输入场景。

语燕没有内置语音识别、手写、跨设备同步或云词库。Windows 系统提供的语音和剪贴板可另行调用。切勿用真实密码、私密消息作为测试或问题报告。

## 参与开发

- [技术取舍与相关研究](docs/design.md) · [Windows / Android 构建](docs/build.md) · [iOS 构建](docs/ios.md)
- [反馈问题](https://github.com/WisdomJonothan/Yuyan/issues) 时请附系统版本、键盘布局、可公开的复现拼音、预期候选和实际候选。可以用虚构文字复现。
- 代码按 [GPL-3.0](LICENSE) 开源。感谢 [librime](https://github.com/rime/librime)、[雾凇拼音](https://github.com/iDvel/rime-ice)、[万象拼音数据](https://github.com/amzxyz/rime-wanxiang-data)、[rime-stroke](https://github.com/rime/rime-stroke) 和 Qwen。第三方数据保留各自许可，见 [NOTICE](NOTICE.md)。
