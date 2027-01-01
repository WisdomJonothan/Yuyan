# 从源码构建语燕

以下命令在 Windows x64 的 PowerShell 7.2 或更新版本中运行。进入仓库根目录，按目标准备工具。单独构建 Android 可以跳过 Windows 的编译工具。构建脚本只生成本地产物，不注册输入法、不安装应用，也不上传文件。

| 目标 | 预检 | 构建并测试 |
| --- | --- | --- |
| Windows | `./scripts/build.ps1 -Target Windows -CheckOnly` | `./scripts/build.ps1 -Target Windows` |
| Android | `./scripts/build.ps1 -Target Android -CheckOnly` | `./scripts/build.ps1 -Target Android` |
| 同时构建两端 | `./scripts/build.ps1 -Target All -CheckOnly` | `./scripts/build.ps1 -Target All` |

预检只核对工具路径和基本环境。它不会下载数据、编译或创建签名。两端共用 Python 3.10+，脚本优先尝试 `py -3.11`，再尝试默认 Python 3 启动器和 PATH。可设置 `YUYAN_PYTHON` 为指定的 `python.exe` 完整路径。用下面的命令查看实际版本。

```powershell
$py = .\scripts\build.ps1 -Target Python
& $py --version
```

首次构建会从 GitHub 获取词库等上游资源并核对 SHA-256。缓存默认在 `.cache`，可以把 `YUYAN_CACHE` 设为其他磁盘的绝对路径。公共中间产物保存在 `out`。已经在同一份源码下构建过词库，且本次未改数据、索引生成器或资源格式时，传入 `-SkipData` 可跳过词库生成。不要在同一个工作目录并发构建。推理模型和 Ollama 都不是构建依赖。

## Windows

准备 .NET Framework 4.8 x64、.NET SDK 8 或更新版本、支持 7z 解包的 `tar.exe` 和 [LLVM-MinGW 20261215](https://github.com/mstorsjo/llvm-mingw/releases/tag/20261215) 的 UCRT x86_64 工具包。编译器需要同时提供 i686 和 x86_64 两个目标。本项目使用 SDK 自带的 Roslyn 编译桌面应用，运行时使用 .NET Framework。

将工具包解压到 `.cache\llvm-mingw-20261215-ucrt-x86_64`，或将 `LLVM_MINGW` 设置为解压后包含 `bin` 的目录。下面的流程会生成 Rime 方案和索引，编译两种位数的 TSF 组件、测试程序和桌面端，运行引擎回归和随机按键测试，最后打包。

```powershell
.\scripts\build.ps1 -Target Windows
Get-FileHash .\artifacts\*Windows* -Algorithm SHA256
```

安装程序 `*-Windows-x64-Setup.exe`、免注册试打版 `*-Windows-x64-Portable.zip` 和 Windows 校验清单在 `artifacts`。打包脚本不会自动添加 Authenticode 签名。

### 复测 Windows

```powershell
.\scripts\test.ps1 -Fuzz
.\scripts\test-windows.ps1 -Mode local
.\scripts\test-windows.ps1 -Mode local -Benchmark -Delay 7
```

`local` 通过测试专用管道在 x64 和 x86 进程中输入合成样例，仅测试适配层、进程间通信和引擎。若要检查实际注册版本，先安装并运行语燕，再在未锁屏且可短暂切换焦点的桌面运行 `.\scripts\test-windows.ps1 -Mode yuyan`。注册版测试需独立窗口成功激活并上屏「你好」。激活失败、空结果或中断的记录不能用来比较准确率。

需要测实时模型时，先启动本机 Ollama 并准备 `qwen3:0.6b`。第一条命令评估等待推理完成后的候选，第二条按时间间隔回放按键。

```powershell
.\scripts\test.ps1 -Model
.\scripts\test.ps1 -Replay
```

可选的外部样本来自 [Tatoeba](https://tatoeba.org/en/downloads)。生成器使用仓库中的句子编号和哈希校验，遇到不匹配会失败。请勿将不同样本集的分数直接对比。

```powershell
$py = .\scripts\build.ps1 -Target Python
& $py scripts\sample.py
if ($LASTEXITCODE -eq 0) { .\scripts\test.ps1 -External }
```

## Android

需要 JDK 17 和 Android SDK 的 `platforms;android-36`、`build-tools;36.0.0`。在 SDK Manager 安装这两项，设置 `JAVA_HOME` 为 JDK 根目录，`ANDROID_HOME` 为 SDK 根目录。若采用非标准目录，可分别设置 `ANDROID_JAR` 为平台的 `android.jar` 完整路径、`ANDROID_BUILD_TOOLS` 为含 `aapt2.exe` 和 `lib` 的构建工具目录。

```powershell
# 已通过 Android Studio 安装 SDK 时的常见位置
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
.\scripts\build.ps1 -Target Android -CheckOnly
.\scripts\build.ps1 -Target Android
```

这个流程使用 `javac`、D8、AAPT2、zipalign 和 apksigner，自动执行九键与二十六键解码测试、签名及对齐验证，并列出 APK 权限。调试包在 `artifacts\Yuyan-0.1.14-Android-debug.apk`，调试密钥在 `.cache\debug.p12`。调试密钥仅用于开发。每次运行都会创建独立的临时打包目录并在退出时清理本次目录。构建中断时可以保留之前验证通过的 APK。

离线语音版加 `-Voice`，例如 `.\scripts\android.ps1 -Voice -SkipData`。首次构建会下载并核对 Vosk Android 0.3.75、JNA 5.18.1 和 vosk-model-small-cn-0.22 的 SHA-256。可用 YUYAN_VOICE_CACHE 指定缓存，离线时在其中预放 vosk.aar、jna.aar 和 model.zip。版本与摘要见 [android-voice.py](../scripts/android-voice.py)。构建时执行 TestVoicePack，验证实际 APK 中的模型首次解压、文件损坏恢复、复用与改字。仅语音版合入录音权限。两版正式包共用原密钥，均需加 `-Release`。

### 界面回归

首次运行需要 PATH 中的 Maven 3.9、网络连接和容纳 Robolectric 依赖的磁盘空间。测试使用 APK 中的资源及本地编译的 Java 源码，在 Robolectric 的 Android API 28 和 35 环境执行。它无法覆盖真机触控、厂商系统和电池消耗。

```powershell
.\scripts\test-android-ui.ps1
```

可传 `-Qa` 将测试依赖和编译目录放到其他磁盘的专用目录。对正式包运行时，用 `-Apk` 指定对应 APK。

### 使用自己的签名构建

准备仓库外的 PKCS#12 密钥库，别名为 `yuyan`，私钥和密钥库使用相同密码。可用 JDK 的 `keytool -genkeypair` 创建。更新同一应用必须保留原签名，请备份密钥和密码，不要提交到仓库。下面的命令交互读取凭据，在当前构建进程使用。

```powershell
$env:YUYAN_KEYSTORE = Read-Host '密钥库完整路径'
$password = Read-Host '密钥库密码' -AsSecureString
try {
    $env:YUYAN_STORE_PASS = [System.Net.NetworkCredential]::new('', $password).Password
    .\scripts\build.ps1 -Target Android -Release
} finally {
    $env:YUYAN_STORE_PASS = $null
    $password.Dispose()
}
.\scripts\test-android-ui.ps1 -Apk 'artifacts\Yuyan-0.1.14-Android.apk'
```

独立脚本 `.\scripts\android.ps1 -Release -SkipData` 使用相同的签名参数，适合复用现有移动词库。调试包和正式包签名不同，不能直接覆盖安装。不同签名、SDK 和词库版本生成的文件校验值可能不同。

## 发布前核对

Android 和 iOS 源码包使用 0.1.14，Windows 保持 0.1.13。Windows 便携包与注册版的进程和设置分开，不含注册所需的组件。独立开发测试包的命令见[试用指南](preview.md)。

在两份安卓正式包均已生成后，执行以下命令打包 iOS 源码、验证手机资源并生成三份文件的清单。若需检查 Windows、安卓普通版和 iOS 的跨端资源一致性，可另行构建 Windows 后去掉 `--mobile`。后者会覆盖当前校验清单。

```powershell
$py = .\scripts\build.ps1 -Target Python
& $py scripts\ios.py --zip
& $py scripts\check-release.py --mobile
```


## 可选复现字间搭配表

仓库已包含 pairs.bin 和 triples.bin，普通构建无需下载对话或安装 NumPy。要独立复现，请取 [LCCC-base 训练集](https://huggingface.co/datasets/silver/lccc/blob/5bd582fa28cd7143f2f9c852e08e23089d677c44/lccc_base_train.jsonl.gz)和 [Haidass 中文首个分片](https://huggingface.co/datasets/DALabCommunity/Haidass-Chat-2.0-146M-Data/blob/1215c7d20ee5e1a8c0e7b4111a13b65278da9e77/zh/haidass_zh_part_00.jsonl.gz)，在已安装 NumPy 的 64 位 Python 3.11 环境运行。脚本先核对文件摘要，再生成统计表。临时排序文件约 2.26 GB，另需数 GB 内存。请将输入文件放在仓库外或 .cache 目录中。

```powershell
python scripts/dialogue.py .cache/lccc_base_train.jsonl.gz .cache/haidass_zh_part_00.jsonl.gz --out out/rebuilt
foreach ($f in "pairs.bin","triples.bin") {
    if ((Get-FileHash "out/rebuilt/$f").Hash -ne (Get-FileHash "data/$f").Hash) { throw $f }
}
```

从旧版升级构建目录时，先运行一次 scripts/data.py 以生成 Windows 需要的 out/data/readings.tsv。交互复测见[操作与准确率记录](evaluation-017.md)。版权和修改说明见 [NOTICE](../NOTICE.md)。

## 可选复现离线整句模型

正常编译直接用 data/sentence.bin 和 data/association.bin。若要重新训练，沿用上文两份压缩包，使用 64 位 Python 3.11、NumPy 和 PyTorch 2.5.1。训练和打字分开进行，手机不需要 Python 或 GPU。

```powershell
python scripts/sentence.py out/training --prepare .cache/lccc_base_train.jsonl.gz .cache/haidass_zh_part_00.jsonl.gz
python scripts/sentence.py out/training --epochs 2 --device cuda
Copy-Item out/training/epoch-1.bin data/sentence.bin -Force
python scripts/association.py out/training
Copy-Item out/training/association.bin data/association.bin -Force
```

首先在空目录生成按字数分组的临时文件。随后训练前向 GRU，按轮输出检查点和最后一轮的 sentence.bin。0.1.6 至 0.1.13 发布使用第一轮 epoch-1.bin。最后用同一份字符编号表统计同句内有先后关系、间隔至少一个字的搭配。两轮的字表相同，请勿混用不同字表。CPU 训练可指定 --device cpu，耗时较长。模型训练设置固定随机种子，驱动、硬件和浮点计算顺序仍可能影响权重。发布包校验请以仓库里随版本提供的二进制文件为准。

Windows 将两份数据嵌入程序。发布前运行 out/Checks.exe --require-model，避免开发构建缺模型时按兼容方式回退。Android 和 iOS 在加载词库时检查资源格式。复测 0.1.7 的提升需要准备 0.1.6 对照版本和 0.1.7 正式包。0.1.8 的速度比较请看[新回放](evaluation-018.md)。

## 0.1.7 的可选数据生成

正式构建可直接使用仓库内 data 文件。复做词频时，下载 [Jieba 0.42.1 的源代码压缩包](https://pypi.org/project/jieba/0.42.1/#files) 到 .cache，脚本核对摘要，仅读取其中的 dict.txt。复做短句表时额外安装 pypinyin 0.55.0。复做左右文模型时使用上文准备好的对话分片、相同字表及 PyTorch 环境，输出目录也会产生三个中途检查点。

```powershell
python scripts/usage.py .cache/jieba-0.42.1.tar.gz data/usage.bin
python scripts/chat.py out/training --out data/chat.tsv
python scripts/gap.py out/training out/gap.bin --device cuda
Copy-Item out/gap.bin data/gap.bin -Force
```

Windows 复测使用 out/Checks.exe --require-model --require-chat，确保打包时包含短句表。Java 和 iOS 还会读取 usage.bin 和 gap.bin。模型训练和复测输入应当分开，普通安装不需要外部语料或机器学习框架。
