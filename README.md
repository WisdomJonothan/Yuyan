<div align="center">

<img src="mobile/ios/Assets.xcassets/AppIcon.appiconset/Icon.png" width="86" alt="语燕标志">

# 语燕拼音 · Yuyan

离线拼音输入法，支持 Windows、安卓九键和 26 键，提供 iPhone 键盘扩展源码。

[下载测试版](https://github.com/WisdomJonothan/Yuyan/releases) · [上手指南](docs/quickstart.md) · [性能实测](docs/benchmarks.md) · [隐私](docs/privacy.md) · [构建](docs/build.md)

</div>

### 同一个 huifu，在不同语境下选不同的词

打完「医生说我的身体正在逐渐」再输入 `huifu`，语燕可以根据前文把「恢复」排到「回复」前面。Windows 可用本机 Qwen3 0.6B 帮忙选词。未安装模型时，照常打拼音、选词、翻页。迟到的建议会单独标出，按 Tab 才采纳。

<p align="center">
  <img src="docs/candidate.png" alt="浅色候选窗，语境选词将恢复排在首位" width="400">
  <img src="docs/candidate-dark.png" alt="深色候选窗，语境选词将恢复排在首位" width="400">
</p>

## 下载公开测试版

| 平台 | 下载 | 开始使用 |
| --- | --- | --- |
| Windows 10 / 11 x64 | [0.1.2 安装程序 · 21.2 MB](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.2/Yuyan-0.1.2-Windows-x64-Setup.exe) | 需要简体中文语言和管理员授权。安装后按 Win + 空格选择语燕 |
| Windows 免注册试打 | [0.1.2 便携包 · 21.2 MB](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.2/Yuyan-0.1.2-Windows-x64-Portable.zip) | 解压运行 Yuyan.exe。仅在试打页输入，不注册系统输入法 |
| Android 8.0+ | [签名 APK · 34.2 MB](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.0/Yuyan-0.1.0-Android.apk) | 打开引导页，在系统设置启用后选为键盘。[安卓说明](docs/android.md) |
| iOS 15+ 开发版 | [Xcode 源码与词库 · 15.7 MB](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.0/Yuyan-0.1.0-iOS-Source.zip) | 需在 Mac 上用 Xcode 构建、签名。尚无可直接安装的 IPA。[iPhone 说明](docs/ios.md) |

请核对 [Windows 0.1.2 校验清单](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.2/SHA256SUMS-Windows.txt) 或 [手机 0.1.0 校验清单](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.0/SHA256SUMS.txt)。Windows 安装程序没有 Authenticode 签名，系统可能提示未知发布者。安卓通过独立应用签名分发。首次试用建议保留原输入法。

从 Windows 0.1.0 或 0.1.1 升级时，如果原先打开的应用打不出字，先保存内容，完全退出该应用再打开。加载 0.1.2 组件后，可在后续兼容升级时连接新安装目录中的后台。[升级说明](docs/0.1.2.md)

## 手机键盘

| 九键 · 64426 | 26 键 · shurufa |
| --- | --- |
| ![九键输入你好](docs/digits.png) | ![26 键输入输入法](docs/shurufa.png) |

上图来自安卓 API 35 的原生绘制测试。两种布局均支持切换中英文、选词、数字、符号、表情和滑动空格移动光标。九键可以指定第一个音节，减少数字重码。安卓另有分词、置顶、单手模式、编辑面板和快捷短语。

手机内置约 51.7 万条词典记录和约 0.9 MB 的预计算 Qwen 联想表。整套输入流程可离线使用，手机不会加载 0.6B 权重。安卓没有申请联网权限，iOS 键盘无需完全访问。安卓已通过模拟框架测试，尚缺真机长时间验证。iOS 只验证过解码核心、静态语法和工程结构，尚未在 Apple SDK 上构建。

## 电脑输入

<img src="docs/screen0.png" alt="Windows 试打和模型状态" width="810">

- 支持全拼、简拼、常见误拼、模糊音、七种双拼、简繁转换、中英混输和中文标点。
- 空格选首项，数字 1–5 或鼠标选词，右击完整中文候选可置顶。轻按 Shift 切换中英文。
- `uriyue` 拆字查「明」，`v12+8*3` 计算，`orq` 输入日期。支持笔画、金额大写、表情、符号和快捷短语导入导出。
- 想启用模型，先安装 [Ollama](https://ollama.com/)，在「输入设置」里检测、下载 [qwen3:0.6b](https://ollama.com/library/qwen3:0.6b)，或运行 `ollama pull qwen3:0.6b`。另需约 523 MB 模型文件。程序仅连接本机服务，可在设置里停用。
- 系统输入需要后台托盘进程，安装器可选登录时启动。可在 Windows 已安装的应用中卸载。详见 [快捷操作与卸载](docs/quickstart.md)。

## 效果和局限

在 120 条项目自编的同音词题上，混合词库单独首选命中 58 条。每隔 60 ms 输入一个字母时，加入实时模型和词频排序，首选命中 96 条。停顿至 350 ms 且有建议就按 Tab 时命中 108 条。样本聚焦同音词，不能代表普通文章或主流产品的总体表现。

另外抽取 250 条外部短句做完整句子转换，电脑首选命中 172 条，手机 26 键 162 条、九键 104 条。九键长句是当前主要短板。

在本机 60 句快速输入对照中，Windows 0.1.1 空格到提交的中位耗时为 17–18 毫秒，已安装的微信输入法为 120 毫秒。整句首选分别命中 52 和 57 句，微信输入法的按键分发长尾耗时也更低。测试方法、范围和偏差见[实测报告](docs/benchmarks.md)。结果不代表其他机型、软件版本或所有输入场景。

语燕没有内置语音识别、手写、跨设备同步或云词库。Windows 系统提供的语音和剪贴板可另行调用。切勿用真实密码、私密消息作为测试或问题报告。

## 参与开发

- [技术取舍与相关研究](docs/design.md) · [Windows / Android 构建](docs/build.md) · [iOS 构建](docs/ios.md)
- [反馈问题](https://github.com/WisdomJonothan/Yuyan/issues) 时请附系统版本、键盘布局、可公开的复现拼音、预期候选和实际候选。可以用虚构文字复现。
- 代码按 [GPL-3.0](LICENSE) 开源。感谢 [librime](https://github.com/rime/librime)、[雾凇拼音](https://github.com/iDvel/rime-ice)、[万象拼音数据](https://github.com/amzxyz/rime-wanxiang-data)、[rime-stroke](https://github.com/rime/rime-stroke) 和 Qwen。第三方数据保留各自许可，见 [NOTICE](NOTICE.md)。
