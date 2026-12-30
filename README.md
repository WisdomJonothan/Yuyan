<div align="center">

<img src="mobile/ios/Assets.xcassets/AppIcon.appiconset/Icon.png" width="86" alt="语燕标志">

# 语燕拼音 · Yuyan

离线拼音输入法，支持 Windows、安卓九键和 26 键，提供 iPhone 键盘扩展源码。

[下载 0.1.6](https://github.com/WisdomJonothan/Yuyan/releases/tag/v0.1.6) · [上手指南](docs/quickstart.md) · [本版实测](docs/evaluation-016.md) · [隐私](docs/privacy.md) · [构建](docs/build.md)

</div>

## 0.1.6 · 整句选词、记住人名、一次改多处

打「帮我带杯咖啡」时，语燕会把「杯」和「被」分别放回整句话里比较。电脑和手机共用一份离线模型和一张搭配表，合计约 5 MB。输错了可以直接改字，模型也不会把你锁定的读音换掉。

| Windows · 同时改动的位置带下划线 | Windows · 把记住的人名放回整句话 |
| --- | --- |
| ![修改两处代词](docs/multiple.png) | ![句中优先使用李明](docs/preferred.png) |

- **Windows** 点拼音或按 ↑。选中整句或逐处改，退格逐步撤销，空格确认。按减号可切回原顺序分段选。
- **安卓** 九键点「纠音」，26 键点「改字」。同一个字反复错，点「同改」。其他位置还要改，点「再改」。确认前可以撤销。
- **iPhone 源码** 在纠错面板里点「联改」，核对后再提交。需要 Mac 和 Xcode。
- **记住人名** 先开启个人学习。在手机改字面板修对一个名字后点「记词」，选择首尾并核对读音。下次换个句子，仍可用到这个名字。记录保存在本机，隐私模式暂停使用。

| 安卓 · 同时改两处 | 安卓 · 选择要记住的几个字 |
| --- | --- |
| ![同改预览](docs/linked-edit.png) | ![记住词语和读音](docs/remember-range.png) |

科技、办公、工程三个可开关的专业词库共 664 条。开启科技词库后，可用 `sdxx` 或九键 `7399` 选「深度学习」。个人学习默认关闭，最多保存 256 条。

[词库与学习设置](docs/screen5.png) · [试打步骤](docs/preview.md) · [版本说明](docs/0.1.6.md)

| 安卓九键 · 星湾 | 安卓 26 键 · 云岫 |
| --- | --- |
| ![星湾九键与纠音入口](docs/orbit-nine.png) | ![云岫全键盘及长按提示](docs/peaks-letters.png) |

<img src="docs/screen4-peaks.png" alt="Windows 候选窗外观设置及云岫预览" width="750">

[星湾竖排](docs/screen4-orbit-vertical.png) · [暮紫大字](docs/screen4-violet.png) · [青瓷全键](docs/celadon-letters.png) · [暮紫九键](docs/violet-nine.png) · [局部纠音](docs/correct-reading.png)

## 能少打多少次

上次 1,500 条长句，手机九键首选从 **37.6% 提到 43.8%**。这批题参与了方案比较。确定模型后，另测 1,000 条长句和 1,000 条短句，每句必须全部正确。下表都是新题。

| 输入方式 | 长句首选 0.1.5 → 0.1.6 | 短句首选 | 长句首选每百字需改动 |
| --- | ---: | ---: | ---: |
| 手机九键 | 36.7% → 42.1% | 51.5% → 55.8% | 14.07 → 12.28 |
| 手机 26 键 | 56.0% → 62.4% | 67.3% → 71.0% | 7.31 → 5.71 |
| Windows 全拼 | 48.4% → 53.0% | 62.8% → 65.7% | 9.26 → 8.16 |

- 九键新长句还有 234 句在整句候选里找不到，另有 345 句找得到但没排第一。首选进步中有 86 句改对、32 句改错。
- 安卓模拟键盘上，两版都完成的 26 项姓名和纠错任务中，算上首次记词，点击 491 → 464 次。另测的 44 项普通日常任务均完成 40 项，点击数持平。
- Windows 两版均能完成的 970 句新长句，打完全拼后选词、翻页和改字操作 2,050 → 1,927 次。包括输入拼音，合计 35,860 → 35,737 次。回放已知答案，未测真人速度。

[样本、回退与按键耗时](docs/evaluation-016.md) · [豆包输入法的公开资料与启发](docs/context-015.md) · [上次测试](docs/evaluation-015.md)

### 同一个 huifu，在不同语境下选不同的词

打完「医生说我的身体正在逐渐」再输入 `huifu`，语燕可以根据前文把「恢复」排到「回复」前面。Windows 可用本机 Qwen3 0.6B 帮忙选词。未安装模型时，照常打拼音、选词、翻页。迟到的建议会单独标出，按 Tab 才采纳。

<p align="center">
  <img src="docs/candidate.png" alt="浅色候选窗，语境选词将恢复排在首位" width="400">
  <img src="docs/candidate-dark.png" alt="深色候选窗，语境选词将恢复排在首位" width="400">
</p>

## 下载 0.1.6

| 平台 | 下载 | 开始使用 |
| --- | --- | --- |
| Windows 10 / 11 x64 | [安装程序](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.6/Yuyan-0.1.6-Windows-x64-Setup.exe) | 需要简体中文语言和管理员授权。安装后按 Win + 空格选择语燕 |
| Windows 免注册试打 | [便携包](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.6/Yuyan-0.1.6-Windows-x64-Portable.zip) | 解压运行 Yuyan.exe。仅在试打页输入，不注册系统输入法 |
| Android 8.0+ | [签名 APK](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.6/Yuyan-0.1.6-Android.apk) | 打开引导页，在系统设置启用后选为键盘。[安卓说明](docs/android.md) |
| iOS 15+ 开发版 | [Xcode 源码与词库](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.6/Yuyan-0.1.6-iOS-Source.zip) | 需在 Mac 上用 Xcode 构建、签名。尚无可直接安装的 IPA。[iPhone 说明](docs/ios.md) |

请核对 [0.1.6 校验清单](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.6/SHA256SUMS.txt)。Windows 安装程序没有 Authenticode 签名，系统可能提示未知发布者。安卓沿用 0.1.0 的包名和签名。首次试用建议保留原输入法。Windows 便携包单独保存设置，可与系统版同时运行。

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
- 想另外启用本机大模型，先安装 [Ollama](https://ollama.com/)，在「输入设置」里检测、下载 [qwen3:0.6b](https://ollama.com/library/qwen3:0.6b)，或运行 `ollama pull qwen3:0.6b`。另需约 523 MB 模型文件。程序仅连接本机服务，可在设置里停用。
- 系统输入需要后台托盘进程，安装器可选登录时启动。可在 Windows 已安装的应用中卸载。详见 [快捷操作与卸载](docs/quickstart.md)。

## 效果和局限

早期版本在 120 条项目自编的同音词题上，混合词库单独首选命中 58 条。每隔 60 ms 输入一个字母时，加入实时模型和词频排序，首选命中 96 条。停顿至 350 ms 且有建议就按 Tab 时命中 108 条。样本聚焦同音词，不能代表普通文章或主流产品的总体表现。

在本机 60 句快速输入对照中，Windows 0.1.1 空格到提交的中位耗时为 17–18 毫秒，已安装的微信输入法为 120 毫秒。整句首选分别命中 52 和 57 句，微信输入法的按键分发长尾耗时也更低。测试方法、范围和偏差见[实测报告](docs/benchmarks.md)。结果不代表其他机型、软件版本或所有输入场景。

语燕没有内置语音识别、手写、跨设备同步或云词库。Windows 系统提供的语音和剪贴板可另行调用。切勿用真实密码、私密消息作为测试或问题报告。

## 参与开发

- [技术取舍与相关研究](docs/design.md) · [Windows / Android 构建](docs/build.md) · [iOS 构建](docs/ios.md)
- [反馈问题](https://github.com/WisdomJonothan/Yuyan/issues) 时请附系统版本、键盘布局、可公开的复现拼音、预期候选和实际候选。可以用虚构文字复现。
- 代码按 [GPL-3.0](LICENSE) 开源。感谢 [librime](https://github.com/rime/librime)、[雾凇拼音](https://github.com/iDvel/rime-ice)、[万象拼音数据](https://github.com/amzxyz/rime-wanxiang-data)、[rime-stroke](https://github.com/rime/rime-stroke) 和 Qwen。第三方数据保留各自许可，见 [NOTICE](NOTICE.md)。
