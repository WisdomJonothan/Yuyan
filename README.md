<div align="center">

# 语燕拼音 · Yuyan

**说「通知小明，小是黄晓明的晓」，得到「通知晓明」。**

Windows、安卓九键与 26 键的离线中文输入法，提供 iOS 键盘扩展源码。

[在线试打](https://wisdomjonothan.github.io/Yuyan/)　·　[手机下载 0.1.15](https://github.com/WisdomJonothan/Yuyan/releases/tag/v0.1.15)　·　[做个人简码](https://wisdomjonothan.github.io/Yuyan/#phrases)　·　[隐私说明](docs/privacy.md)　·　[English](README.en.md)

[![在浏览器用九键 579927 打出路上注意安全](docs/try.png)](https://wisdomjonothan.github.io/Yuyan/#9-240)

</div>

## 手机上少切换、少重打

| 安卓操作 | 试一试 |
| --- | --- |
| 九键按错相邻数字 | 输入 64425，点「纠 你好」。空格仍选普通首项 |
| 26 键中英混输 | 输入 wifimima 或 fasongpdfwenjian，选「WiFi密码」或「发送PDF文件」 |
| 个人语音词典 | 改对名字后点「记住改法」，核对再保存。可在应用内限制为同句包含「项目」才替换 |
| 长段口述 | 录音时点「连续听写」，当次从 30 秒延长至 2 分钟，按识别到的停顿分段 |

## 手机上也可以说完再改

安卓九键和 26 键都可以选[离线语音版](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.15/Yuyan-0.1.15-Android-Voice.apk)。在中文键盘点「听写」，说「通知小明，明天下午三点开会」。停止后点「说修改指令」，说「小是黄晓明的晓」，或「把三点改成四点」。检查草稿，点「上屏」。[使用说明和限制](docs/android.md)

[![安卓语音草稿 · 确认人名后再上屏](docs/voice-android.png)](docs/android.md)

只打字可以选普通版。两版均无网络权限，普通版也不需要麦克风。担心误选被记住时，安卓和 iOS 均可在「个人学习」开启「选两次再记」。

## Windows 语音草稿

Windows 在托盘或「输入体验」打开「语音草稿」。试试「把三点改成四点」「章是弓长张」「把第二个小改成晓」。修改只在草稿里预览，可以撤销。点「暂存至 oyy + Tab」，回到自己的输入框，打 `oyy` 再按 Tab，只送入一次，不占剪贴板。

[![离线识别将是听成事，语燕仍从例词中找到晓](docs/voice-draft.png)](docs/quickstart.md)

**两个同音的人，能只改对其中一个吗？** 点「记住改法」，把「小明 → 晓明」的同句条件填成「项目」，再保存。下次听写「项目通知小明」会写成「项目通知晓明」，说「周末约小明」就保留原名。[查看语音词典](docs/voice-terms.png)

还可以说「给三体加书名号」「在下午前面换行」「结尾改成问号」。聊天时不想带句号，点一下「去掉末尾句号」。每步都可以撤销。

听写用 [Vosk](https://github.com/alphacep/vosk-api) 和 [NAudio](https://github.com/naudio/NAudio)，首次按需下载约 60 MB。中文语音在本机识别。简单口语整理可离线完成。选用本机 Qwen 断句时会逐字检查结果，改了字词就保留原稿。修改指令目前使用固定句式，真实口音与噪声表现有待验证。

## 说到一半，键盘接上

已经打出「画龙」，Windows 继续打 `dj`，按 Tab 补出「点睛」。安卓和 iOS 源码版的九键或 26 键可直接点「续」，重码时再多给一两个按键。三端共用 [1,061 条成语、俗语和常用表达](data/idioms.tsv)，只接缺少的部分。

## 先试三件事

1. **给家里报个平安。** 手机打 `579927` 或 `lszyaq`，点「续 路上注意安全」。相比 18 个全拼字母，简拼用 6 键，另点选一次。继续输入不打断，客户端的空格仍选普通首项。[直接试这句](https://wisdomjonothan.github.io/Yuyan/#9-240)
2. **打同一个 `huifu`。** 把前文从「运动后体力」换成「请及时」，看看「恢复」与「回复」怎样交换位置。[切换前文](https://wisdomjonothan.github.io/Yuyan/#context)
3. **选错了，别一直记着。** 在 Windows「词库与学习」里打开「选两次再记」。第一次照常上屏，同一编码再改选同一个词，才让它影响推荐。想撤销时搜拼音或汉字，点「只忘这一项」。[查看界面](docs/word-memory.png)

网页用项目的 1,428 条聊天短句和预计算联想表演示部分功能，省略了普通候选和整句解码。自己常发的话可以[在本页生成简码](https://wisdomjonothan.github.io/Yuyan/#phrases)，导成 TSV 带到 Windows 和安卓。导出文件是明文。

## 下载 · 手机 0.1.15 与 Windows 0.1.13

| 平台 | 包大小 | 开始使用 |
| --- | ---: | --- |
| [Windows 10 / 11 x64 安装版](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.13/Yuyan-0.1.13-Windows-x64-Setup.exe) | 约 33 MB | 需简体中文语言和管理员授权。安装后按 Win + 空格。[使用与卸载](docs/quickstart.md) |
| [Windows 免注册试打](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.13/Yuyan-0.1.13-Windows-x64-Portable.zip) | 约 33 MB | 解压运行 Yuyan.exe，在试打区输入，配置独立。[试用指南](docs/preview.md) |
| [Android 8.0+ 离线语音版](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.15/Yuyan-0.1.15-Android-Voice.apk) | 约 111 MB | 内置 Vosk，首次使用请授权麦克风，解压模型需约 69 MB。与普通版二选一。 |
| [Android 8.0+ 普通版](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.15/Yuyan-0.1.15-Android.apk) | 约 53 MB | 安装后打开语燕，按引导启用键盘。[安卓说明](docs/android.md) |
| [iOS 15+ 源码与词库](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.15/Yuyan-0.1.15-iOS-Source.zip) | 约 30 MB | 需 Mac 与 Xcode 自行编译签名，尚未通过 Apple SDK 构建和真机验证。[工程说明](docs/ios.md) |

[手机校验文件](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.15/SHA256SUMS.txt) · [Windows 校验文件](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.13/SHA256SUMS.txt) · Windows 安装包尚无 Authenticode 签名，系统可能提示未知发布者。首次使用建议保留原输入法。升级后若个别程序没有候选窗，保存草稿后完全重开该程序。

## 在手机和电脑上

- **安卓选错词**，用退格逐字删掉刚选的词，点「恢复按键」或「恢复拼音」重新选。九键锁定的读音也能找回来。需要输入框能正确回报光标位置。[适用范围](docs/android.md)
- **键盘上的小动作**，安卓中文键盘长按「。」输入小数点，长按「，」输入顿号。Windows 全拼可在「输入设置」开启分号选第二项。[这些改动来自哪些反馈](docs/feedback.md)

| 丹阙 · 九键 | 烟汀 · 26 键 |
| --- | --- |
| ![丹阙九键](docs/palace-nine.png) | ![烟汀全键盘](docs/mist-letters.png) |
| ![丹阙 Windows 候选窗](docs/candidate-palace.png) | ![烟汀 Windows 候选窗](docs/candidate-mist.png) |

- **安卓**可以在空格上滑动光标，九键能指定、撤销读音。长句里只改一处，保留前后文。[改字](docs/edit-character.png) · [单手模式](docs/pixel-hand.png) · [横屏](docs/mist-landscape.png)
- **Windows** 支持全拼、简拼、模糊音、七种双拼、中英混输、简繁切换。按 ↑ 改字、退格撤回、空格确认。试试 `uriyue` 拆字查「明」或 `v12+8*3` 算数。可[给个人短语配简码](docs/shortcuts.png)，右键候选可置顶。
- 两端都可关闭个人学习。安卓在「个人学习 → 管理已记住的词」中单条删除。Windows 可分别查看本次选词、句中偏好和已启用的长期记忆。暂不支持手写和云端同步。安卓语音版采用开源 Vosk 和离线普通话模型。

## 小模型放在哪里

手机内置约 51.7 万条词典记录和从 Qwen3 0.6B 预计算的 6,106 条前文联想，结合上下文、词频和整句模型排序。无需加载 0.6B 权重。安卓不申请网络权限，iOS 键盘无需完全访问。

Windows 基础输入可以完全离线。想让模型实时参与选词，可在本机 [Ollama](https://ollama.com/) 安装 [qwen3:0.6b](https://ollama.com/library/qwen3:0.6b)，额外约 523 MB。在「输入设置」检测服务。迟到的建议单独显示，按 Tab 采纳，保留原来的候选编号。[技术取舍](docs/design.md)

## 效果怎么测

[手机版验证与限制](docs/0.1.15.md) · [Windows 验证与限制](docs/0.1.13.md) · 用合成普通话给 Vosk 输入姓名示例，原始识别为「通知小明小事黄晓明的小」。语燕根据例词识别同音字后，草稿变为「通知晓明」。这个用例验证了纠正过程，无法据此推断日常听写准确率。

0.1.11 在 [80 条固定聊天任务](tests/chat-020.tsv)上，Windows 全拼和安卓九键各补回一条曾经漏掉的候选，完成 79 → 80 条。安卓 26 键保持 80 条。两版均完成的任务，操作数逐条不变。任务允许人工选词和改字，完成率不能换算成首选准确率。

[0.1.11 版本对照](https://github.com/WisdomJonothan/Yuyan/releases/tag/v0.1.11) · [复测方法](docs/evaluation-020.md) · [早期与其他输入法的本机对比](docs/benchmarks.md) · [长句回归记录](docs/evaluation-017.md)

这些结果还不足以判断哪款输入法在日常使用中更快。安卓完成模拟测试，仍需真机长时间验证。欢迎用虚构内容[提交一句不好打的话](https://github.com/WisdomJonothan/Yuyan/issues/new?template=typing.yml)，请勿上传聊天记录、密码或个人词库。

## 参与开发

[Windows / 安卓构建](docs/build.md) · [试打页与测试](docs/playground.md) · [开发交接](docs/handoff.md) · [来自用户反馈的设计取舍](docs/feedback.md)

项目按 [GPL-3.0](LICENSE) 开源。感谢 [librime](https://github.com/rime/librime)、[雾凇拼音](https://github.com/iDvel/rime-ice)、[万象拼音数据](https://github.com/amzxyz/rime-wanxiang-data)、[rime-stroke](https://github.com/rime/rime-stroke) 和 Qwen。第三方数据的来源与许可见 [NOTICE](NOTICE.md)。
