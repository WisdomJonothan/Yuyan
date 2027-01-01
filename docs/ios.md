# 语燕拼音 · iPhone 开发版

## 聊天短句

输入首字母、首音节加后续首字母或未完成全拼，可选择独立的短句建议。试打 lszyaq 或九键 579927。短句提示可关闭，在隐私模式、锁定读音、移动到编码中间或纠错期间隐藏。

提供 iOS 15 及以上的引导应用、系统键盘扩展和离线词库。开发环境为 Windows，已在 Windows 测试 C++17 解码器并校验工程引用和资源。UIKit 部分还未在 Xcode 编译或在 iPhone 上实测。当前提供源码包，尚无签名 IPA 或 TestFlight 版本。

## 打开工程

- 下载 [0.1.10 源码与词库](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.10/Yuyan-0.1.10-iOS-Source.zip)。解压后，在 Mac 的 Xcode 中打开 `Yuyan-iOS/Yuyan.xcodeproj`。词库已随包提供，无需安装 Ollama、CocoaPods 或 Python。
- 从 [Git 仓库](https://github.com/WisdomJonothan/Yuyan) 构建时，在仓库根目录用 Python 3.10 以上执行 `python3 scripts/ios.py`，再打开 `mobile/ios/Yuyan.xcodeproj`。首次生成会获取校验过的词典。修改数据后可加 `--rebuild` 重新编译词库，加 `--zip` 制作源码包。

## 编译、签名和试打

1. 选择 Yuyan 方案及一台 iPhone 模拟器。真机开发时，在项目 Build Settings 中把 `YUYAN_IDENTIFIER` 改为自己的唯一标识，在两个目标的 Signing & Capabilities 选择同一开发团队。键盘的标识会自动附加 `.keyboard`。
2. 按 Run 安装应用。进入「设置 → 通用 → 键盘 → 键盘 → 添加新键盘」，选择语燕拼音。
3. 回到引导页点试打框，长按地球键选择语燕。模拟器需显示软件键盘。26 键输入 `nihao`，九键输入 `64426`，空格选「你好」。
4. 点击上方的九键或 26 键切换布局。按 ⌄ 展开候选，长按删除可连续退格。点击「中」切换英文，双击上档键锁定大写。
5. 在键盘设置里切换隐私模式、联想和高度。词库读入失败时仍可输入英文和数字。系统会在安全输入框或禁用第三方键盘的应用中切回系统键盘。[Apple 键盘扩展说明](https://developer.apple.com/library/archive/documentation/General/Conceptual/ExtensibilityPG/CustomKeyboard.html)

0.1.10 可在键盘「设置」里选择跟随系统、浅色、深色、青瓷、暮紫、云岫、星湾、丹阙、星轨、竹笺或烟汀。皮肤只存到键盘扩展。九键输入 64426 后依次点 ni 和 hao，可继续打 62。点 ↶ 撤销最后一个音节，点输入串回到末尾。26 键也能分词。输入过程中滑动空格或点拼音条里的左右箭头可以移动拼音光标。长按删除键删到待选拼音开头会停下。没有待选拼音时滑动空格移动正文光标。安卓的 TSV 快捷短语交换暂未移植到 iOS。

## 在句中记词和修改多处

主动开启本机学习后，在改字面板点「记词」，选取 2–6 字的范围，确认显示的文字和读音。明确记下的词或重复确认的短词可在同读音的句子里优先出现。设置中可单独忘记一个词。遇到多处错字，点「联改」查看同时改动的位置，核对后确认或撤销。

## 纠错和工作词汇

展开长句候选，每页竖屏显示 5 条、横屏 3 条。看标色处找差异，点整句旁的「改」再选错字。可以换一个字，或连相邻的字一起换。核对后点「上屏」。

- 整句里有错字时，点「纠错」，选择位置和替换词，预览后再上屏。可以撤回修改。
- 键盘设置下的「词库与学习」可分别启用科技、办公、工程。打开科技库后，打 sdxx 或九键 7399，点选「深度学习」。简拼保留原首选。
- 长期学习默认关闭，开启后最多保留 256 条主动选过的 2–6 字短词和对应输入码。同码会覆盖旧偏好。关闭后保留记录，可单独清除。iOS 的文字写入接口没有成功回执，扩展只能检查是否仍在同一非敏感输入框。

从工程所在目录运行模拟器编译检查用以下命令。

```sh
xcodebuild -project Yuyan.xcodeproj -scheme Yuyan -configuration Debug -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO build
```

## 数据与测试

键盘无需「允许完全访问」。键盘独立存储布局、高度、联想和隐私开关。默认只在扩展进程内保留偏好。隐私模式会清除会话记忆，暂停长期学习和上屏后联想。键盘只使用自己上屏的近期汉字进行联想，无需读取宿主文档或剪贴板。手机使用预计算的稀疏 Qwen 联想表，不在设备上加载 0.6B 模型。

解码器使用映射的 YYM3 拼音词库、词频表和本地联想表。测试从完整仓库根目录运行。

```sh
python3 scripts/ios.py
c++ -O2 -std=c++17 mobile/tests/IOSDecoder.cpp -o out/ios-decoder
out/ios-decoder mobile/ios/Resources tests/typing.tsv tests/holdout.tsv
```

真机验证应覆盖竖屏、横屏、应用切换、低内存恢复、第三方键盘禁用场景、连续删除和联想开关。可通过系统的键盘列表移除语燕或卸载引导应用。

来源、许可和致谢见应用内「开源许可与致谢」、源码包的 `Resources/NOTICE.txt` 和 `Resources/LICENSE.txt`。[Apple 开发与签名指南](https://developer.apple.com/documentation/xcode/running-your-app-on-simulated-or-physical-devices)

## 选一套新皮肤

在「皮肤」面板里切换「丹阙」「烟汀」「星轨」「竹笺」。丹阙用柔和的暗红与浅金，烟汀以墨松、湖面和舟灯为背景，星轨有像素燕子与夜空，竹笺用浅纸色和青竹。九键和 26 键可以共用同一个主题。切换外观不会改变词库和个人学习选项。
