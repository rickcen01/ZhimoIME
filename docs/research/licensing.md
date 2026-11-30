# 源码 词库 模型和训练数据的授权边界

> 2026-11-30 前期研究笔记。四端方案及性能目标属于当时的设计提议。安卓端的实际选择见[设计初衷与实现](../DESIGN.md)。

这份资料包用于本地研究，不把第三方资料统一重新授权。制作公开产品时，应按具体组件、文件和发行方式保留原有许可与署名。GitHub 自动识别的标签只作线索；以下结论以下载快照中的原文为依据，是选材记录，不是发布合规认证。

## 最影响选型的事实

| 对象 | 本次核对结果 | 对项目的影响 |
|---|---|---|
| librime | 核心 BSD-3-Clause | 适合作共享引擎候选；仍需检查依赖 |
| Weasel、Squirrel、Trime | 各自采用 GPL 系列许可 | 参考接口与直接复用代码是不同的工程选择 |
| Hamster | LICENSE、README、LICENSING.md 对 MIT 与历史 GPL 贡献作范围说明 | 不能把整个仓库简单当作没有历史问题的 MIT 代码包 |
| Sime、SimeApp | 根许可 Apache-2.0；Sime/save 声明运行时模型按该仓库许可分发 | 适合小模型对照；手写组件及训练数据要另核对 |
| 雾凇拼音 | 根许可 GPL-3.0 | Rime核心的BSD不会覆盖词库/方案自身许可 |
| 万象方案 | 根许可 CC BY 4.0 | 保留数据来源与署名，检查所取文件的边界 |
| 万象数据仓库 | 原创数据按CC BY 4.0；LICENSE-SCOPE明确原创程序未获独立复制、修改、再分发或商业使用许可 | 可作为研究参考，不能按“全仓开源程序”直接集成其原创工具 |
| libime、libchewing、KenLM | LGPL相关条款，细节与例外各自不同 | 结合静态/动态链接、修改和分发方式单独处理 |
| OpenIME | 本次快照未见顶层授权文件，含旧OpenNMT相关代码 | 先作研究参考，不能推断整仓代码和外部语料都无限制可用 |
| GeneInput关联仓库 | 本次仅README，无公开数据文件和顶层授权文件 | 只计资料入口，不计已下载训练数据 |
| SenseVoiceSmall | 模型卡指向独立MODEL_LICENSE | 不可用Apache推理框架许可替代权重条款 |
| HeliBoard | GPL代码，另有AOSP和图标等许可证 | 手势库、图标和程序分别盘点 |

Hamster 的历史贡献授权迁移以 [LICENSING.md](https://github.com/imfuxiao/Hamster/blob/1ff7f757529df4fcc2bfff46a91557071efb29b0/LICENSING.md) 和 [LICENSE.txt](https://github.com/imfuxiao/Hamster/blob/1ff7f757529df4fcc2bfff46a91557071efb29b0/LICENSE.txt) 为准。不要只凭仓库首页的 MIT 字样选择四端产品的整体许可证。

万象数据仓库的细分说明见 [LICENSE-SCOPE.md](https://github.com/amzxyz/rime-wanxiang-data/blob/92b32292f36285a8ddf98efcfb8b371fddc0b225/LICENSE-SCOPE.md) 和 [NOTICE.md](https://github.com/amzxyz/rime-wanxiang-data/blob/92b32292f36285a8ddf98efcfb8b371fddc0b225/NOTICE.md)。这个范围不应不加核对地推广到不同仓库、历史版本或每个发布附件；需要保留你实际采用版本的依据。[官方范围说明](https://github.com/amzxyz/rime-wanxiang-data/blob/92b32292f36285a8ddf98efcfb8b371fddc0b225/LICENSE-SCOPE.md)

## 数据层不要遗漏

代码、模型结构、训练程序、模型权重、原始语料、清洗后的语料、词库、字体与图标分别建立来源记录。“从网页能下载”“模型作者写了开源”“代码使用Apache”都不能替代其他层的授权。

资料包包含 Sime 随源码发布的运行时模型；其 `save/README.md` 的授权声明已保留。但训练语料来源、个人信息去除和下游分发条件仍需按产品用途核验，不能把作者的训练说明当成完整数据权利证明。

Sime 的 F-Droid 页面说明可选手写识别器因训练数据再分发条件而被排除。CASIA 官方申请条款页面本次通过 HTTPS 和官方 HTTP 地址均未成功取回，已记录访问失败；资料包不声称已核实该数据完整条款，也没有批量下载该数据。[F-Droid说明](https://f-droid.org/en/packages/com.shiyu.sime/)

CC-CEDICT 资料、Unicode资料和各Rime词库可能有各自的署名与共享条款。训练与产品发布时，应把数据来源附在实际资源包中，避免只在开发者笔记里保留。

## 开源与隐私分别验收

水杉当前README/PRIVACY说明匿名使用与崩溃统计默认开启，虽然声明不携带输入正文；这意味着它不应被归为“默认完全不联网”的底座。青简说明本地处理、可选云联想默认关闭，同时另有更新检查。这些事实支持功能边界判断，不构成对任何项目实际外传输入的指控。[水杉隐私说明](https://github.com/metasequoiaime/msime/blob/a15708c6e5b76c73959ea6bb21ca33d318bf42ff/PRIVACY.md)、[青简说明](https://github.com/qingjian-team/qingjian)

即使采用完全开源的依赖，发布时仍要验证最终二进制、依赖下载、统计开关、模型更新和数据落盘。反过来，一个运行在本地的闭源组件也不能满足本项目“可审计且可自行构建”的目标。

## 发布前应形成的记录

每个组件保留：名称、固定版本/commit、官方来源、下载摘要、实际使用文件、适用许可、依赖、改动、分发位置及署名要求。对权重再加训练来源说明和模型卡，对数据再加数据来源与去重/去隐私处理说明。

开源产品可以选择不同许可证，但跨到 iOS App Store、二进制签名、应用商店分发和静态链接时，应检查具体条款的相容性。不能简单写“GPL不能上iOS”或“开源所以任何渠道都能随便上架”。

当前应优先推进授权边界清楚、技术可验证的组合；对混合许可或缺失授权的内容保留阅读与比较价值，不让它们悄悄进入产品分发清单。
