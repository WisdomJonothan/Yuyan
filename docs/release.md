## 语燕拼音 0.1.0

首个公开测试版。Windows 提供系统输入法和免注册试打版，安卓提供可安装 APK，iPhone 提供含词库的 Xcode 源码。

| 文件 | 使用方式 |
| --- | --- |
| Yuyan-0.1.0-Windows-x64-Setup.exe | Windows 10/11 x64。安装后按 Win + 空格选择语燕。保留原有输入法 |
| Yuyan-0.1.0-Windows-x64-Portable.zip | 完整解压后运行 Yuyan.exe，仅在试打窗口使用 |
| Yuyan-0.1.0-Android.apk | Android 8.0 以上。打开引导页启用键盘。九键 64426、全键 nihao 均可输入「你好」 |
| Yuyan-0.1.0-iOS-Source.zip | 解压后在 Mac 上用 Xcode 打开。iOS 版需自行编译签名，尚未完成 Apple SDK 编译和真机验证 |
| SHA256SUMS.txt | 上述四份文件的 SHA-256 |

Windows 可以用本机 Ollama 的 qwen3:0.6b 辅助同音词排序与建议，模型另下约 523 MB。手机只带预计算的联想表。基础输入无需账号或云服务。

Windows 安装包未做 Authenticode 签名。安卓包通过 v2 和 v3 签名校验，签名证书 SHA-256 为 `7b8b004484a959eff5cd4ebc7311a4f750fc4371945f08743430fd0e5ea6b9c6`。APK 已通过 Robolectric 验证，尚未做实体手机测试。

建议保留原键盘。九键长句、部分应用的候选框定位和系统兼容性仍需更多反馈。内置语音、手写和设备间同步暂未提供。

[Windows 上手](https://github.com/WisdomJonothan/Yuyan/blob/v0.1.0/docs/quickstart.md) · [Android 上手](https://github.com/WisdomJonothan/Yuyan/blob/v0.1.0/docs/android.md) · [iPhone 开发版](https://github.com/WisdomJonothan/Yuyan/blob/v0.1.0/docs/ios.md) · [隐私说明](https://github.com/WisdomJonothan/Yuyan/blob/v0.1.0/docs/privacy.md) · [实测报告](https://github.com/WisdomJonothan/Yuyan/blob/v0.1.0/docs/benchmarks.md)
