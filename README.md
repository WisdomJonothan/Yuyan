<div align="center">

# 语燕拼音 · Yuyan

**常说的话少按几键，手滑一次可以不算数。**

Windows、安卓九键与 26 键的离线中文输入法，提供 iOS 键盘扩展源码。

[在线试打](https://wisdomjonothan.github.io/Yuyan/)　·　[下载 0.1.11](https://github.com/WisdomJonothan/Yuyan/releases/tag/v0.1.11)　·　[做个人简码](https://wisdomjonothan.github.io/Yuyan/#phrases)　·　[隐私说明](docs/privacy.md)　·　[English](README.en.md)

[![在浏览器用九键 579927 打出路上注意安全](docs/try.png)](https://wisdomjonothan.github.io/Yuyan/#9-240)

</div>

## 先试三件事

1. **给家里报个平安。** 手机打 `579927` 或 `lszyaq`，点「续 路上注意安全」。相比 18 个全拼字母，简拼用 6 键，另点选一次。继续输入不打断，客户端的空格仍选普通首项。[直接试这句](https://wisdomjonothan.github.io/Yuyan/#9-240)
2. **打同一个 `huifu`。** 把前文从「运动后体力」换成「请及时」，看看「恢复」与「回复」怎样交换位置。[切换前文](https://wisdomjonothan.github.io/Yuyan/#context)
3. **选错了，别一直记着。** 在 Windows「词库与学习」里打开「选两次再记」。第一次照常上屏，同一编码再改选同一个词，才让它影响推荐。想撤销时搜拼音或汉字，点「只忘这一项」。[查看界面](docs/word-memory.png)

网页用项目的 1,428 条聊天短句和预计算联想表演示部分功能，省略了普通候选和整句解码。自己常发的话可以[在本页生成简码](https://wisdomjonothan.github.io/Yuyan/#phrases)，导成 TSV 带到 Windows 和安卓。导出文件是明文。

## 下载 0.1.11

| 平台 | 包大小 | 开始使用 |
| --- | ---: | --- |
| [Windows 10 / 11 x64 安装版](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.11/Yuyan-0.1.11-Windows-x64-Setup.exe) | 约 33 MB | 需简体中文语言和管理员授权。安装后按 Win + 空格。[使用与卸载](docs/quickstart.md) |
| [Windows 免注册试打](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.11/Yuyan-0.1.11-Windows-x64-Portable.zip) | 约 33 MB | 解压运行 Yuyan.exe，在试打区输入，配置独立。[试用指南](docs/preview.md) |
| [Android 8.0+ 签名 APK](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.11/Yuyan-0.1.11-Android.apk) | 约 53 MB | 安装后打开语燕，按引导启用键盘。[安卓说明](docs/android.md) |
| [iOS 15+ 源码与词库](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.11/Yuyan-0.1.11-iOS-Source.zip) | 约 30 MB | 需 Mac 与 Xcode 自行编译签名，尚未通过 Apple SDK 构建和真机验证。[工程说明](docs/ios.md) |

[校验 SHA-256](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.11/SHA256SUMS.txt) · Windows 安装包尚无 Authenticode 签名，系统可能提示未知发布者。首次使用建议保留原输入法。升级后若个别程序没有候选窗，保存草稿后完全重开该程序。

## 在手机和电脑上

| 丹阙 · 九键 | 烟汀 · 26 键 |
| --- | --- |
| ![丹阙九键](docs/palace-nine.png) | ![烟汀全键盘](docs/mist-letters.png) |
| ![丹阙 Windows 候选窗](docs/candidate-palace.png) | ![烟汀 Windows 候选窗](docs/candidate-mist.png) |

- **安卓**可以在空格上滑动光标，九键能指定、撤销读音。长句里只改一处，保留前后文。[改字](docs/edit-character.png) · [单手模式](docs/pixel-hand.png) · [横屏](docs/mist-landscape.png)
- **Windows** 支持全拼、简拼、模糊音、七种双拼、中英混输、简繁切换。按 ↑ 改字、退格撤回、空格确认。试试 `uriyue` 拆字查「明」或 `v12+8*3` 算数。可[给个人短语配简码](docs/shortcuts.png)，右键候选可置顶。
- 两端都可关闭个人学习。安卓在「个人学习 → 管理已记住的词」中单条删除。Windows 可分别查看本次选词、句中偏好和已启用的长期记忆。没有内置语音识别、手写和云端同步。

## 小模型放在哪里

手机内置约 51.7 万条词典记录和从 Qwen3 0.6B 预计算的 6,106 条前文联想，结合上下文、词频和整句模型排序。无需加载 0.6B 权重。安卓不申请网络权限，iOS 键盘无需完全访问。

Windows 基础输入可以完全离线。想让模型实时参与选词，可在本机 [Ollama](https://ollama.com/) 安装 [qwen3:0.6b](https://ollama.com/library/qwen3:0.6b)，额外约 523 MB。在「输入设置」检测服务。迟到的建议单独显示，按 Tab 采纳，保留原来的候选编号。[技术取舍](docs/design.md)

## 效果怎么测

0.1.11 在 [80 条固定聊天任务](tests/chat-020.tsv)上，Windows 全拼和安卓九键各补回一条曾经漏掉的候选，完成 79 → 80 条。安卓 26 键保持 80 条。两版均完成的任务，操作数逐条不变。任务允许人工选词和改字，完成率不能换算成首选准确率。

[版本对照](docs/0.1.11.md) · [复测方法](docs/evaluation-020.md) · [早期与其他输入法的本机对比](docs/benchmarks.md) · [长句回归记录](docs/evaluation-017.md)

这些结果还不足以判断哪款输入法在日常使用中更快。安卓完成模拟测试，仍需真机长时间验证。欢迎用虚构内容[提交一句不好打的话](https://github.com/WisdomJonothan/Yuyan/issues/new?template=typing.yml)，请勿上传聊天记录、密码或个人词库。

## 参与开发

[Windows / 安卓构建](docs/build.md) · [试打页与测试](docs/playground.md) · [开发交接](docs/handoff.md) · [来自用户反馈的设计取舍](docs/feedback.md)

项目按 [GPL-3.0](LICENSE) 开源。感谢 [librime](https://github.com/rime/librime)、[雾凇拼音](https://github.com/iDvel/rime-ice)、[万象拼音数据](https://github.com/amzxyz/rime-wanxiang-data)、[rime-stroke](https://github.com/rime/rime-stroke) 和 Qwen。第三方数据的来源与许可见 [NOTICE](NOTICE.md)。
