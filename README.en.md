# Yuyan · 语燕拼音

An offline Chinese Pinyin input method for Windows and Android, with an iOS keyboard extension available as source.

[Try the keyboard](https://wisdomjonothan.github.io/Yuyan/) · [Mobile v0.1.15](https://github.com/WisdomJonothan/Yuyan/releases/tag/v0.1.15) · [Windows v0.1.13](https://github.com/WisdomJonothan/Yuyan/releases/tag/v0.1.13) · [简体中文](README.md)

Windows can remember corrections you explicitly save in the [voice dictionary](docs/voice-terms.png). An optional keyword limits a replacement to the same sentence. You can also remove a final period or dictate punctuation edits. In full Pinyin, enable the optional semicolon shortcut to pick the second candidate.

Choose one Android APK. The 111 MB [offline voice edition](https://github.com/WisdomJonothan/Yuyan/releases/download/v0.1.15/Yuyan-0.1.15-Android-Voice.apk) bundles Vosk and a Mandarin model. Tap 听写 to record for up to 30 seconds, optionally extend the current recording to 2 minutes with 连续听写, then speak a correction and review the [draft](docs/voice-android.png) before inserting it. The 53 MB standard edition omits microphone permission. Both work offline. Android microphone capture has yet to be tested on a physical device.

On Android, try 64425 on T9 and tap 纠 你好 to correct one adjacent digit. In Chinese QWERTY, type wifimima to pick WiFi密码. Both suggestions leave the space bar unchanged. The voice edition lets you explicitly save corrections with optional same-sentence keywords. Both mobile keyboards support a second confirmation before a manually chosen word is learned.

On Android, backspace over a freshly committed Chinese word and tap the restore button to recover the original Pinyin or T9 keys. This needs a text field that reports cursor changes. Long-press the Chinese full stop for a decimal point or the comma for a list separator.

[![Typing 路上注意安全 with six digits](docs/try.png)](https://wisdomjonothan.github.io/Yuyan/#9-240)

Windows now has an offline Mandarin voice editor. Dictate a name, then describe the character you meant, review the correction and insert the draft once with `oyy` and Tab. [Vosk](https://github.com/alphacep/vosk-api) and NAudio are a separate ~60 MB download. The rule-based editor also supports targeted substitutions, undo and optional local Qwen punctuation. Windows, Android and iOS share 1,061 idioms and everyday phrases for context-aware completions.

Type **579927** on the nine-key pad or **lszyaq** on the letter keyboard. Tap the suggestion to enter 路上注意安全 (“Stay safe on the way”). The playground isolates 1,428 chat phrases and the mobile context table. It also builds personal shortcut files locally. TSV exports are plain text.

- **Windows 10/11 x64** supports full Pinyin and seven double-Pinyin layouts. You can require a second deliberate selection before a word affects ranking, inspect the source of a personal preference and forget just that entry. The portable build only types in its own window. The installer is unsigned.
- **Android 8+** offers T9 and QWERTY layouts, syllable corrections and personal phrases without internet permission. Testing so far uses simulated keyboards.
- **iOS 15+** requires a Mac and Xcode for building and signing. Apple SDK and on-device testing are pending.

Mobile ranking uses a local dictionary, sentence scoring and precomputed Qwen3 0.6B associations. Windows can optionally use a local Ollama instance. A late suggestion needs explicit acceptance.

See the [build guide](docs/build.md), [iOS instructions](docs/ios.md), [privacy notes](docs/privacy.md), [benchmark limitations](docs/0.1.13.md) and [source licenses](NOTICE.md). Most documentation is in Chinese. When reporting an issue, please use a fictional example and leave out personal input data.
