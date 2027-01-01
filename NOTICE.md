# 语燕第三方组件与许可

本项目以 GPL-3.0 开源。源码、构建脚本、修改记录和版本发布见 https://github.com/WisdomJonothan/Yuyan 。发行包附带许可证文本。感谢以下项目的维护者。

- librime 1.19.0，Copyright (c) 2014 RIME Developers。使用官方 Windows x64 MSVC 动态库，BSD-3-Clause 许可见 LICENSE-librime.txt。上游源码和依赖清单见 https://github.com/rime/librime/tree/1.19.0 。官方二进制包括 librime-lua、librime-octagram、librime-predict 插件。本项目的方案不依赖 Lua 执行用户脚本。
- 雾凇拼音 rime-ice，iDvel 及贡献者，GPL-3.0，版本 1b6b7d8f02889df9a7fb17e6597bcb4b3835c8f9。https://github.com/iDvel/rime-ice/tree/1b6b7d8f02889df9a7fb17e6597bcb4b3835c8f9 。引用简体字表、基础和扩展词典、七种双拼的拼写规则、部件拼音、中英混输词表。部件拼音源自 https://github.com/mirtlecn/rime_radical_pinyin 。各词表原始来源见相应文件头。构建过程中筛选、重新排序、编译并生成本地索引。
- 五笔画数据 rime-stroke，版本 f82e1d854e8bed022a743e6bbdeb798b6193ce07，LGPL-3.0。https://github.com/rime/rime-stroke/tree/f82e1d854e8bed022a743e6bbdeb798b6193ce07 。作者名单和许可证分别见 stroke-AUTHORS.txt 与 stroke-LICENSE.txt。语燕将笔画编码与拆字索引合并并按字频排序。码表说明及原始数据来源见上游 stroke.dict.yaml。
- 万象拼音数据，amzxyz 与项目贡献者。仅引用 [jichu.dict.yaml 词典](https://github.com/amzxyz/rime-wanxiang-data/tree/eec6c4d597d86b2eddf7df744e94e83a42921a6d/dicts)，按照 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) 使用。语燕去除声调、筛选词条，将词频与雾凇拼音合并并编译二进制索引。未引用万象的程序代码。参见[上游许可范围](https://github.com/amzxyz/rime-wanxiang-data/blob/eec6c4d597d86b2eddf7df744e94e83a42921a6d/LICENSE-SCOPE.md)。
- 字间搭配表 pairs.bin、triples.bin 由语燕对 [LCCC-base 训练集](https://huggingface.co/datasets/silver/lccc/tree/5bd582fa28cd7143f2f9c852e08e23089d677c44) 与 [DALabCommunity 的 Haidass-Chat-2.0-146M-Data](https://huggingface.co/datasets/DALabCommunity/Haidass-Chat-2.0-146M-Data/tree/1215c7d20ee5e1a8c0e7b4111a13b65278da9e77/zh) 第一份中文合成对话分片进行切分、计数、过滤和量化后生成。Haidass 数据采用 Apache License 2.0，随包附 Apache-2.0.txt，仓库见 [licenses/Apache-2.0.txt](licenses/Apache-2.0.txt)。不分发原始对话。处理代码见 scripts/dialogue.py 和 scripts/context.py。
- sentence.bin 是本项目在上述 LCCC-base 和 Haidass 中文训练分片上训练的字符级 GRU。训练脚本 scripts/sentence.py 仅提取 3–24 字汉字片段，训练后把输入投影折叠到字表，输入和输出行分别量化。未引入外部模型权重或打包 PyTorch。语料来源及许可同上。
- association.bin 由 scripts/association.py 对同一批语料中 4–24 字的片段统计、平滑和量化生成，记录同句中间隔至少一个字的有向搭配。上述两项共使用 35,267,173 个训练片段作为输入，合计 265,096,083 个汉字。来源与许可同上。
- 可选推理由独立安装的 Ollama 和 Qwen3 0.6B 提供。发行包不含模型权重、Ollama 或其运行库。手机词语联想表由此模型在公开词表的前缀上生成。模型说明及 Apache-2.0 许可见 https://ollama.com/library/qwen3:0.6b 。

词典和二进制的固定来源、校验值、处理代码见同版本 scripts/data.py 和 scripts/lexical.py。构建工具使用 LLVM-MinGW 和 .NET SDK。语燕与上述上游项目及其维护者没有隶属关系。

## LCCC

Wang et al., 2020, [A Large-Scale Chinese Short-Text Conversation Dataset](https://arxiv.org/abs/2008.03946). [CDial-GPT](https://github.com/thu-coai/CDial-GPT), [upstream license](https://github.com/thu-coai/CDial-GPT/blob/master/LICENSE).

MIT License

Copyright (c) 2020 lemon234071

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

## 0.1.7 随包数据

- gap.bin 是 scripts/gap.py 对上述两份对话分片自行训练的双向局部字符模型，使用与 sentence.bin 相同的字表、样本和许可。模型权重经量化。未包含第三方运行时。
- chat.tsv 是用 scripts/chat.py 统计上述训练数据中高频出现的日常短语，经过字符、内容、频率过滤和复核后生成的公共短语及拼音索引。拼音标注工具 pypinyin 0.55.0 不随输入法分发。
- usage.bin 使用 [Jieba 0.42.1](https://pypi.org/project/jieba/0.42.1/) 的 dict.txt 词频与词性，经过筛选、对数压缩及编码。处理代码见 scripts/usage.py。以下是[原许可](https://github.com/fxsjy/jieba/blob/master/LICENSE)。

The MIT License (MIT)

Copyright (c) 2013 Sun Junyi

Permission is hereby granted, free of charge, to any person obtaining a copy of
this software and associated documentation files (the "Software"), to deal in
the Software without restriction, including without limitation the rights to
use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of
the Software, and to permit persons to whom the Software is furnished to do so,
subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER
IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN
CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.

## 0.1.8 外观素材

公开版 assets/palace.jpg 和 assets/mist.jpg 为语燕使用 OpenAI 内置图像生成工具创作的红金水墨与暮色湖景。星轨和竹笺在各端用绘图代码实现，像素燕子为项目原创图形。安装包未包含第三方游戏角色、截图或用户的本地壁纸。

## 首字母、成语与语音

- data/initials.tsv 与 data/idioms.tsv 由语燕项目整理，拼音标注取自上文雾凇拼音的单字和基础词表。生成脚本为 scripts/initials.py 与 scripts/idioms.py，沿用 GPL-3.0。
- Windows 语音功能可按用户选择另行获取 [Vosk API](https://github.com/alphacep/vosk-api) 0.3.45 和 [vosk-model-small-cn-0.22](https://alphacephei.com/vosk/models)（Apache-2.0），以及 [NAudio](https://github.com/naudio/NAudio) 1.10.0（MIT）。可选组件从上游下载，未包含在应用安装包内，原组件及依赖的版权和许可归各自作者。
