# 语燕拼音 0.1.3 快速体验

下载地址 https://github.com/WisdomJonothan/Yuyan/releases/tag/v0.1.3

以下操作都可以用虚构文字完成。

## Windows

完整解压 Yuyan-0.1.3-Windows-x64-Portable.zip，运行其中的 Yuyan.exe。试用版只在「输入体验」里处理按键，可与已安装的正式版同时运行。打开「候选窗外观」，试试云岫和星湾、三档字号以及横竖排。

- 打 shi，按两次等号，再按 1 选择第三页首字。再打 shi，检查该字是否排到前面。记忆只在本次运行保留。需要长期保留的常用词可以右击完整候选置顶。
- 在「输入体验」里打 shurufa，左右方向键改拼音，空格确认。若已启用本机模型，晚到的建议可按 Tab 选择，翻回上一页时原候选不会突然换号。
- 关闭窗口会缩至托盘。点「退出语燕」结束试用。试用版数据位于 %LOCALAPPDATA%\YuyanPreview，无需注册或卸载系统输入法。

如需在其他应用中使用，请下载 Yuyan-0.1.3-Windows-x64-Setup.exe。安装会升级现有语燕，需要管理员权限，文件未做 Authenticode 签名。尚未在用户系统上执行升级测试。请先保留原输入法和旧安装包。试用窗口里的设置不会写入系统版。

## Android

安装 Yuyan-0.1.3-Android.apk，打开语燕，先在系统键盘设置启用，再选它作为输入法。此包沿用 0.1.0 的应用签名。建议保留原键盘。

- 点工具栏的「皮肤」，试试有飞燕和远山的「云岫」或月光下的「星湾」，点「完成」。有联想词时先点 × 回到工具栏。
- 试按 4268439426，点「纠音」，选「高铁站」一行，再点首选确认。点「撤销」可以回到原来的候选。
- 九键打 64426，点 ni，再选 gan 或 hao，比较「你敢」和「你好」。点已选拼音尾部的 × 回退一个音节，点数字串取消全部限定。再按 62 可以接着打「你好吗」。
- 26 键打 nixao，在空格键上向左滑两格，删掉 x，补 h。末尾 ao 会留下。九键打错数字也能这样改。没有待选拼音时，滑空格移动正文光标。
- 电脑可导出 TSV 短语文件。在手机点「导入电脑短语」，核对冲突后手动保存。也能导出回电脑。明文文件只放在可信位置。
- 在设置里保存一行 wdr 我到了，26 键打 wdr 或九键打 937 都能点选。九键保留原首选。隐私模式暂停个人短语、置顶和选词记忆。

## iPhone

提供包含词库的 Xcode 工程，需在 Mac 上签名、编译和安装。进入键盘的皮肤面板换色。九键可以连续限定音节，两个布局都支持滑动空格修改待选拼音。具体操作见 iPhone 源码包内的 README。

## 开发者复测

按构建文档生成词库及依赖后，在 PowerShell 运行以下命令可额外生成测试包。安卓测试包使用单独的包名和开发签名，可与正式 APK 共存。

```powershell
.\scripts\package.ps1 -Preview
.\scripts\android.ps1 -Preview -SkipData
.\scripts\test-android-ui.ps1 -Apk artifacts\Yuyan-Android-Preview.apk
$py = .\scripts\build.ps1 -Target Python
& $py scripts\ios.py --zip
& $py scripts\check-release.py --preview
```

安卓试用包的更新需保留本机 .cache/preview.p12。不要将密钥存入版本库。
