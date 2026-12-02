# 大规模中文拼音词表

## 发布数据

首版使用万象数据仓库提交 `92b32292f36285a8ddf98efcfb8b371fddc0b225` 的十二张原始拼音表。基础与多音词、地名、名人及艺人、化学、药品、医学、物种、诗词、方言和台风名称均在项目自行维护的 `dicts/` 目录。逐表检查了文件头，未见独立的许可声明。仓库的许可范围说明对自行维护的词库和拼音数据采用 CC BY 4.0。原作者与贡献者的署名、数据改编方式、上游 Git 对象、每表 SHA-256 及筛选前后行数随发布清单提供。数据库制作工具由知墨维护。[上游词表目录](https://github.com/amzxyz/rime-wanxiang-data/tree/92b32292f36285a8ddf98efcfb8b371fddc0b225/dicts) · [许可范围](https://github.com/amzxyz/rime-wanxiang-data/blob/92b32292f36285a8ddf98efcfb8b371fddc0b225/LICENSE-SCOPE.md) · [首版生成记录](../../updates/extended-lexicon.json)

这批数据去重后有 2,132,740 个汉字词形，连同多音词的不同读法共有 2,136,698 条词形与拼音记录。排序使用上游权重，缺少权重的多音词按最低权重处理。全拼与九宫格索引指向同一批记录，维度、索引行或输入法可组合的句子均不计入词条总数。

## 千万规模数据的口径

| 数据 | 上游提供的内容 | 对输入法的意义 |
| --- | --- | --- |
| 腾讯 AI Lab 中文词向量 0.2.0 | 2021 年 12 月发布，超过 1,200 万个词和短语，每条带 100 或 200 维向量 | 原文件提供词形和语义向量。制作拼音词包还需读音与输入排序权重。上游许可段同时提及研究用途和 CC BY 3.0，知墨此次发行采用许可范围明确的万象词表。[官方数据说明](https://ailab.tencent.com/ailab/nlp/en/embedding.html) |
| 清华 THUOCL | 按领域整理词条，数值 DF 表示有多少篇文档出现该词 | 可作领域覆盖评估。文档频次与输入法选词频次的分母不同。[项目说明](https://github.com/thunlp/THUOCL) |
| Google Books 简体中文 Ngram | 带年代及出现次数的语料统计，汇编以 CC BY 3.0 许可发布 | 单词频率可用于评估书面用语，二元或多元记录表示语料中相邻词序列。将每条相邻序列都算作独立词条会夸大词库规模。[一元统计](https://storage.googleapis.com/books/ngrams/books/20200217/chi_sim/chi_sim-1-ngrams_exports.html) · [二元统计](https://storage.googleapis.com/books/ngrams/books/20200217/chi_sim/chi_sim-2-ngrams_exports.html) |
| DomainWordsDict | 作者报告收集 68 个领域、共 916 万个词 | 作者主页可核对规模描述。本次审查未找到覆盖这些数据的明确再分发许可，未将其列入发布数据。[作者仓库](https://github.com/liuhuanyong/DomainWordsDict) |

## 版本分发

扩展包使用连续 gzip 数据流，每片最大 8 MiB。GitHub 发布在独立的词库预发布标签 `lexicon-<version>`，GitLab 的同名独立标签只包含分片。两端的 `main` 分支只增加版本清单。GitHub 普通 Git 超过 100 MiB 的文件会被拒收。GitLab.com 免费方案会拒收 100 MiB 及以上的新文件。分片也允许中断后单独重试。GitHub Release 允许每个附件小于 2 GiB。GitLab.com 另支持单个 5 GB 的 Generic Package，本项目沿用现有 GitLab Git 发布凭据与公开下载标签。[GitHub 仓库限制](https://docs.github.com/en/repositories/working-with-files/managing-large-files/about-large-files-on-github) · [GitHub Release 限制](https://docs.github.com/en/repositories/releasing-projects-on-github/about-releases) · [GitLab Free Git 限制](https://docs.gitlab.com/user/free_push_limit/) · [GitLab.com 包大小](https://docs.gitlab.com/user/gitlab_com/#package-registry-limits)

首版分片合计约 131 MiB。GitLab 的独立标签仍占项目存储空间，GitLab.com Free 的仓库与 LFS 合计额度为 10 GiB。后续大量版本的 SQLite 排布或压缩内容变化时，应根据实际占用评估迁移 Generic Package 的时机。[GitLab.com 存储限制](https://docs.gitlab.com/user/gitlab_com/#account-and-limit-settings)

在已有最新分片的工作区运行 `python tools/publish_extended_lexicon.py`，可以离线校验所有分片、连续 gzip 和解压数据库的大小与 SHA-256。维护者使用 `--publish --target both` 发布缺失附件，工具再匿名逐片回读校验。同版本已有附件内容冲突会使发布失败。使用 `--verify-remote --target both` 可独立重查已发布版本。

GitHub 周更任务先发布并验证新分片，再提交 `updates/extended-lexicon.json`。默认只需 GitHub Actions 内置令牌。有镜像写权限的维护者可配置仓库密钥 `LEXICON_GITLAB_TOKEN`，其权限只需足以推送目标标签和 `main`。未配置时，GitLab 保持上次完成发布的版本。
