# 万象社区拼音词包

词语、读音和词频取自 amzxyz 与万象拼音贡献者维护的 `dicts/jichu.dict.yaml`。万象将其原创词典数据以 CC BY 4.0 发布。知墨筛选词条、合并去调后的相同读音、保留多音、限制词频上界，生成的词包继续按 CC BY 4.0 提供。[上游项目](https://github.com/amzxyz/rime-wanxiang-data) · [授权范围](https://github.com/amzxyz/rime-wanxiang-data/blob/wanxiang/LICENSE-SCOPE.md) · [数据许可](https://creativecommons.org/licenses/by/4.0/)

每版保留 24,000 条由 2 至 8 个汉字组成的词。生成器为视频与直播、社交、游戏、电商及科技等话题保留名额，再补充高频日常用语，并从万象中优先收录知墨内置 Sime 单词表尚缺的高频写法。每条拼音都要通过知墨的音节表校验。输出排序基于万象词频，适合在本地查全拼、简拼和纠错候选。词频来源为上游语料统计，与抖音实时搜索热度各自独立。[选词规则](../../tools/make_community_lexicon.py)

清单记录来源文件、精确 Git 提交、上游 UTC 日期、源文件与压缩词包的 SHA-256。压缩文件内为 UTF-8 TSV，每行依次为词语、单引号分隔的无调拼音、正整数词频。字母 v 表示 ü。[当前版本清单](../../updates/community-lexicon.json) · [生成的词包](../../app/src/main/assets/community-lexicon.tsv.gz)

使用 Python 3.11 或更高版本，在仓库根目录运行下列命令。第一条命令按清单固定的上游提交逐字节复现当前词包。第二条查询万象 `wanxiang` 分支，并在所选词或权重变化时更新词包与清单。可指定 `--cache-dir` 复用已获取的源文件。

```sh
python tools/make_community_lexicon.py
python tools/make_community_lexicon.py --update
```

GitHub 工作流每周一 UTC 03:19 检查一次。上游授权说明或许可证变更时，生成器会停止，等待维护者核对。发布使用普通快进推送，并发提交会让这次推送失败，维护者可重跑工作流。GitLab 镜像随仓库同步取得同一词包。[工作流](../../.github/workflows/community-lexicon.yml)

## 可选的大词库

大词库单独下载，保留万象简体基础、多音、地名、人物、化学、药品、医学、物种、诗词、方言和台风名称共 12 张原表。每一张均来自万象自行维护的 `dicts/`，适用上游原创数据的 CC BY 4.0。知墨保留一字一音且拼音受支持的 2 至 16 字条目，将 ü 记作 v，去掉声调，合并相同词语与拼音，取其中最高词频。原方言表缺少词频的条目取 1。多音读法各自保留。[上游词库说明](https://github.com/amzxyz/rime-wanxiang-data/blob/wanxiang/README.md) · [授权范围](https://github.com/amzxyz/rime-wanxiang-data/blob/wanxiang/LICENSE-SCOPE.md)

2026-11-30 的 12 张原表共 2,166,394 行，其中 2,164,686 行通过校验。去重后共有 **2,132,740 个词语、2,136,698 个词语与读音组合**。这里的词语也包括专业名词、诗句和日常短语。上游在 2026-10-15 调整了结构，撤销独立联想表，此版沿用现行表。清单逐表记录原始行数、通过校验的行数、Git blob 和源文件 SHA-256。[上游结构调整](https://github.com/amzxyz/rime-wanxiang-data/commit/1f413b4bea5196f0b9c59234569d74934a445954) · [大词库清单](../../updates/extended-lexicon.json)

首版的三个磁盘索引分别用于全拼、首字母和九宫格数字，共用一张 SQLite 词表。数据库占 312,111,104 字节，gzip 压缩后为 137,321,798 字节，按 8 MiB 切成 17 份。清单同时校验每份文件、拼接后的压缩流和解压后的整个数据库。数据附件随清单中的版本发布。[生成器](../../tools/make_extended_lexicon.py)

```sh
python tools/make_extended_lexicon.py --update
python tools/make_extended_lexicon.py --materialize
```

第一条检查上游指定词表，只在数据发生变化时生成新版。第二条从清单固定的提交重建已发布分片。为逐字节复现，使用清单所列 SQLite 和 zlib 版本，首版使用 Windows 的 CPython 3.12.10。两条命令都可添加 `--source-dir` 读取已有的上游源码目录，生成器会校验各文件。正常编译 Android 应用时不需要生成大词库。
