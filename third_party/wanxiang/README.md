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
