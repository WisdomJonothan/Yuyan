# 试打页

[在线试打](https://wisdomjonothan.github.io/Yuyan/) · [做个人简码](https://wisdomjonothan.github.io/Yuyan/#phrases)

用 Python 3.10+ 在仓库根目录执行以下命令，输出目录需要为空。构建仅使用仓库里的文件。测试使用 Node.js 22 或更高版本，无第三方包。

```sh
python scripts/site.py --out out/site
node --test tests/site.cjs
```

浏览器打开 `out/site/index.html` 即可离线试用。部署时仅将生成目录的内容放到 gh-pages 分支根目录，保留 .nojekyll 和许可文件。不要把本机目录、用户词库或设置文件复制进去。更新发布版本后需重新构建，核对下载链接和校验清单。

## 三个数据来源

- `data/chat.tsv` 按词表顺序匹配首字母、首音节加首字母、尚未输完的全拼。保留两个短句建议。网页不执行普通词库解码，不排除与普通首选重复的项，也不提供客户端额外的整句补全。可试打的短句数取决于同码竞争。分享链接的编号按当前词表顺序生成。
- `data/qwen-context.tsv` 演示安卓端两个给定候选的联想打分。没有在网页里运行大模型。无可区分的前文时显示平局。
- `data/initials.tsv` 是 7,977 个常用汉字的建议首字母，由 `python scripts/initials.py` 从固定版本的[雾凇拼音](https://github.com/iDvel/rime-ice) 8105 字表按频次生成。构建脚本与 Windows 词库使用同一份源文件和 SHA-256 校验，来源见 [NOTICE](../NOTICE.md)。多音字可能需要手动修改。

个人短语只存在当前页面，可导出明文 UTF-8 TSV，在 Windows「快捷短语」或安卓「导入电脑短语」中导入。Windows 合并同码会覆盖，安卓可先选择保留哪条。文件不会上传。详见[隐私说明](privacy.md)。
