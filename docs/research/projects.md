# 项目对比与源码阅读地图

> 2026-11-30 前期研究笔记。四端方案及性能目标属于当时的设计提议。安卓端的实际选择见[设计初衷与实现](../DESIGN.md)。

下表链接到调研时阅读的固定提交。P0 表示先读，P1 表示重点对照，P2 表示专项参考。表中记录来自当时的源码阅读。已经用于知墨安卓构建的组件另有[构建说明](../BUILDING.md)和[设备验证记录](../VERIFICATION.md)。

## 项目清单

| 项目 | 类别与优先级 | 重点用途 | 授权线索 | 固定提交 |
|---|---|---|---|---|
| rime/librime | 核心引擎 / P0 | 四端共享中文输入引擎和用户词典 | BSD-3-Clause | [492eec0fb620](https://github.com/rime/librime/tree/492eec0fb6201fa0cf07fe0efd817398392525aa) |
| hchunhui/librime-lua | 核心引擎 / P0 | 候选过滤和原型扩展 | BSD-3-Clause | [40a921789af8](https://github.com/hchunhui/librime-lua/tree/40a921789af817afbd8691a2f2a08b63812f1cc0) |
| lotem/librime-octagram | 核心引擎 / P1 | Rime语言模型插件 | BSD-3-Clause | [57d18b9f58e5](https://github.com/lotem/librime-octagram/tree/57d18b9f58e5284bd891d559f6bdd16cf60341e9) |
| rime/weasel | 系统接入 / P0 | Windows TSF与候选窗口 | GPL-3.0 | [78ca35b4d2ba](https://github.com/rime/weasel/tree/78ca35b4d2bacd8066ac4379b8ba5b2182b5ada7) |
| rime/squirrel | 系统接入 / P0 | macOS InputMethodKit | GPL-3.0 | [5304e300cf5c](https://github.com/rime/squirrel/tree/5304e300cf5c57eb25b0541440aaf3c9921168b6) |
| rime/home | 知识文档 / P0 | Rime配置与生态文档 | MIT | [780020480ce9](https://github.com/rime/home/tree/780020480ce980feae14b857f01e4ec7123ff7ce) |
| osfans/trime | 系统接入 / P0 | Android Rime键盘实现 | GPL-3.0 | [cdfd0958ee0b](https://github.com/osfans/trime/tree/cdfd0958ee0b2d76081a667ea70f54b37c3cfaa2) |
| imfuxiao/Hamster | 系统接入 / P0 | iOS Rime键盘扩展 | MIT范围声明与历史GPL贡献，见LICENSING.md | [1ff7f757529d](https://github.com/imfuxiao/Hamster/tree/1ff7f757529df4fcc2bfff46a91557071efb29b0) |
| fcitx5-android/fcitx5-android | 系统接入 / P1 | Android输入框架与插件设计 | LGPL-2.1 | [0f4ef1d597e3](https://github.com/fcitx5-android/fcitx5-android/tree/0f4ef1d597e399f72e6e1e7a684e990259eded60) |
| gurecn/YuyanIme | 系统接入 / P1 | 中文移动输入功能和九键体验 | BSD-3-Clause | [678f44e5cfa2](https://github.com/gurecn/YuyanIme/tree/678f44e5cfa26edee85ec936e3ab449a917a7e71) |
| iDvel/rime-ice | 词库方案 / P0 | 中文词库、双拼、混输与配置 | GPL-3.0 | [927e1cf1d3ee](https://github.com/iDvel/rime-ice/tree/927e1cf1d3eeb9bf4be85e3f684dba4dd485b6f6) |
| amzxyz/rime_wanxiang | 词库方案 / P1 | 现代Rime方案、纠错与语言模型集成 | CC-BY-4.0 | [7931868d0102](https://github.com/amzxyz/rime_wanxiang/tree/7931868d0102d74f14007dbd0c19dfc21c077e1c) |
| fcitx/libime | 传统算法 / P1 | 拼音图、词典和统计语言模型 | LGPL-2.1-or-later，按文件核对 | [53df6a248793](https://github.com/fcitx/libime/tree/53df6a248793f9a00c1769e658630de313f3e419) |
| libpinyin/libpinyin | 传统算法 / P1 | 拼音解析、整句解码和用户模型 | GPL-3.0 | [45d9d443ec79](https://github.com/libpinyin/libpinyin/tree/45d9d443ec79dd0438dee170e053db90eabb7acf) |
| chewing/libchewing | 传统算法 / P2 | 注音输入与词句选择 | LGPL-2.1 | [3ac468e53d9a](https://github.com/chewing/libchewing/tree/3ac468e53d9ad8b09429cbf5fd20e18b7402eb0c) |
| google/mozc | 传统算法 / P2 | 日文输入中成熟的转换与预测架构 | BSD式代码许可及词典等附加条款 | [022575cac15d](https://github.com/google/mozc/tree/022575cac15d137e593cda8899f9aeeaecde8c90) |
| kpu/kenlm | 传统算法 / P1 | 高效n-gram训练与查询 | LGPL-2.1-or-later及文件级例外 | [4cb443e60b7b](https://github.com/kpu/kenlm/tree/4cb443e60b7bf2c0ddf3c745378f76cb59e254e5) |
| BYVoid/OpenCC | 语言基础 / P0 | 简繁与地区词汇转换 | Apache-2.0 | [1a06fa49541d](https://github.com/BYVoid/OpenCC/tree/1a06fa49541db0e24bebd6a314e4500957b28ad2) |
| florisboard/florisboard | 键盘交互 / P1 | Android布局、手势和输入体验 | Apache-2.0 | [5e84280e09ea](https://github.com/florisboard/florisboard/tree/5e84280e09eae7156f20bca74e5c7e84c5b34053) |
| HeliBorg/HeliBoard | 键盘交互 / P1 | 离线键盘交互与隐私设计 | GPL-3.0 | [106386356f0f](https://github.com/HeliBorg/HeliBoard/tree/106386356f0ff5b13ab6617bca4d1cea4d9513e6) |
| Shan-HIT/HuoziIME | 智能与记忆 / P0 | 2026端侧LLM输入法与分层记忆研究 | GPL-3.0 | [63f249e711f6](https://github.com/Shan-HIT/HuoziIME/tree/63f249e711f6501169e6baafec7e12318b3c765b) |
| Ismantic/Sime | 智能与记忆 / P1 | 离线中文键盘与GRU候选重排 | Apache-2.0 | [57aefac2636a](https://github.com/Ismantic/Sime/tree/57aefac2636a25511ade9c5b18b2a01eb48637da) |
| qingjian-team/qingjian | 新兴跨平台项目 / P1 | Rust输入引擎与本地模型集成 | GPL-3.0 | [0a1d1664d4be](https://github.com/qingjian-team/qingjian/tree/0a1d1664d4bee22686507b5a48f5104e4d47b5de) |
| metasequoiaime/msime | 新兴跨平台项目 / P1 | 共享Rust运行时与多平台原生宿主 | GPL-3.0 | [a15708c6e5b7](https://github.com/metasequoiaime/msime/tree/a15708c6e5b76c73959ea6bb21ca33d318bf42ff) |
| ggml-org/llama.cpp | 端侧推理 / P1 | 量化文本模型推理和性能基线 | MIT | [2924a0e26b10](https://github.com/ggml-org/llama.cpp/tree/2924a0e26b10f75e3f970443d5fca204cea4cae1) |
| alibaba/MNN | 端侧推理 / P1 | 移动端神经网络与LLM部署 | Apache-2.0 | [0ee4c4f650ee](https://github.com/alibaba/MNN/tree/0ee4c4f650eed32ffeec0a779a3953c2d4670924) |
| k2-fsa/sherpa-onnx | 语音输入 / P1 | 跨平台离线流式语音识别 | Apache-2.0 | [f5c335b4f9e6](https://github.com/k2-fsa/sherpa-onnx/tree/f5c335b4f9e6ea8a2271e593b02e715d32a02244) |
| ggml-org/whisper.cpp | 语音输入 / P2 | 离线语音识别对照基线 | MIT | [9f255e3bcee6](https://github.com/ggml-org/whisper.cpp/tree/9f255e3bcee6300e98c70815cb2b6ff95b30135a) |
| spirit-wang/Generative-Input | 研究评测数据 / 资料入口 | GeneInput论文关联仓库；本次快照只有README，没有公开数据或模型文件 | 仅README，未见顶层许可 | [9e24efdc2b8f](https://github.com/spirit-wang/Generative-Input/tree/9e24efdc2b8f0a65b2f63d232f58b6263cf2f5b1) |
| Ismantic/SimeApp | 系统接入 / P1 | Sime引擎独立的Android和macOS前端 | Apache-2.0 | [0825ff314eac](https://github.com/Ismantic/SimeApp/tree/0825ff314eac8b8ce68074b83fd2aaec8f4c2047) |
| Tencent/ncnn | 端侧推理 / P1 | Sime微型GRU所用的移动CPU运行时 | BSD-3-Clause，见上游 LICENSE.txt | [e8a008917ed6](https://github.com/Tencent/ncnn/tree/e8a008917ed6e477b14abf48ccb3a95fe6a778f6) |
| cooelf/OpenIME | 研究评测数据 / P1 | 经典神经拼音输入研究、公开语料入口及模型代码 | 未见顶层许可，第三方代码另核对 | [20c60197b580](https://github.com/cooelf/OpenIME/tree/20c60197b580ce8d55d856067080860c360bce76) |
| amzxyz/rime-wanxiang-data | 语言模型训练 / P1 | 原RIME-LMDG现已迁移；万象词库、语言模型及构建工具 | 数据CC BY 4.0；原创程序需另获许可 | [92b32292f362](https://github.com/amzxyz/rime-wanxiang-data/tree/92b32292f36285a8ddf98efcfb8b371fddc0b225) |

## 第一轮源码阅读顺序

先看引擎接口和提交学习，再看四端宿主；完成这轮以后再进入模型与长记忆。文件链接均定位到当时阅读的上游版本。

- [Rime C接口](https://github.com/rime/librime/blob/492eec0fb6201fa0cf07fe0efd817398392525aa/src/rime_api.h)：理解会话、按键、候选和提交边界。
- [Rime主引擎](https://github.com/rime/librime/blob/492eec0fb6201fa0cf07fe0efd817398392525aa/src/rime/engine.cc)：看输入流水线如何组织各组件。
- [Rime整句翻译](https://github.com/rime/librime/blob/492eec0fb6201fa0cf07fe0efd817398392525aa/src/rime/gear/script_translator.cc)：看编码图、词典和句子候选。
- [Rime学习入口](https://github.com/rime/librime/blob/492eec0fb6201fa0cf07fe0efd817398392525aa/src/rime/gear/memory.cc)：追踪确认输入如何进入学习。
- [Rime用户词典](https://github.com/rime/librime/blob/492eec0fb6201fa0cf07fe0efd817398392525aa/src/rime/dict/user_dictionary.cc)：看频次、时间权重、删除标记与持久化。
- [Windows宿主](https://github.com/rime/weasel/tree/78ca35b4d2bacd8066ac4379b8ba5b2182b5ada7/WeaselTSF)：研究TSF服务与编辑会话。
- [macOS宿主](https://github.com/rime/squirrel/blob/5304e300cf5c57eb25b0541440aaf3c9921168b6/sources/SquirrelInputController.swift)：研究标记文本与候选交互。
- [Android宿主](https://github.com/osfans/trime/tree/cdfd0958ee0b2d76081a667ea70f54b37c3cfaa2/app/src/main)：研究服务生命周期、键盘和Rime桥接。
- [iOS宿主](https://github.com/imfuxiao/Hamster/blob/1ff7f757529df4fcc2bfff46a91557071efb29b0/HamsterKeyboard/HamsterKeyboardInputViewController.swift)：研究扩展与输入控制器；同时读授权历史。
- [Sime解码](https://github.com/Ismantic/Sime/blob/57aefac2636a25511ade9c5b18b2a01eb48637da/src/sime.cc)：对照另一种本地引擎实现。
- [Sime小模型](https://github.com/Ismantic/Sime/blob/57aefac2636a25511ade9c5b18b2a01eb48637da/src/gru_reranker.cc)：看Top-K候选上的残差重排。
- [Sime训练入口](https://github.com/Ismantic/Sime/blob/57aefac2636a25511ade9c5b18b2a01eb48637da/pipeline/gru/README.md)：看当前公开训练流水线与数据要求。
- [Sime运行时资源](https://github.com/Ismantic/Sime/blob/57aefac2636a25511ade9c5b18b2a01eb48637da/save/README.md)：已含词典、统计模型、GRU和上游摘要清单。
- [Sime敏感输入处理](https://github.com/Ismantic/SimeApp/blob/0825ff314eac8b8ce68074b83fd2aaec8f4c2047/Android/app/src/main/java/com/shiyu/sime/SimeService.java)：查看密码和禁止个性化学习标志。
- [水杉共享运行时](https://github.com/metasequoiaime/msime/tree/a15708c6e5b76c73959ea6bb21ca33d318bf42ff/crates/input-runtime)：看焦点取消、会话与候选代次。
- [水杉C接口](https://github.com/metasequoiaime/msime/tree/a15708c6e5b76c73959ea6bb21ca33d318bf42ff/crates/host-api)：看跨平台ABI组织与内存释放。
- [青简语言模型](https://github.com/qingjian-team/qingjian/tree/0a1d1664d4bee22686507b5a48f5104e4d47b5de/crates/qingjian-lm)：看统计模型和本地模型组织。
- [HuoziIME记忆存储](https://github.com/Shan-HIT/HuoziIME/blob/63f249e711f6501169e6baafec7e12318b3c765b/yuyansdk/src/main/java/com/yuyan/imemodule/llm/memory/LongTermMemoryStore.kt)：研究记忆记录、删除与派生索引；别把参考实现当作加密存储。
- [HuoziIME后台工作](https://github.com/Shan-HIT/HuoziIME/blob/63f249e711f6501169e6baafec7e12318b3c765b/yuyansdk/src/main/java/com/yuyan/imemodule/llm/memory/IdleMemoryWorker.kt)：研究输入优先和记忆维护的协调。
- [万象范围说明](https://github.com/amzxyz/rime-wanxiang-data/blob/92b32292f36285a8ddf98efcfb8b371fddc0b225/LICENSE-SCOPE.md)：先核对程序代码和数据许可的差异。

## 重要选型区别

Rime已有跨平台前端，但把它们拼在一起不会自动得到一致的产品体验。Sime是引擎与前端分仓，Windows/iOS仍需自行验证。水杉当前源码提供多平台宿主，但手机仍在测试阶段，默认使用统计也和本项目的离线优先目标不同。青简的Android为预览版，不能当作已有完整四端覆盖。

FlorisBoard、HeliBoard主要用于阅读触屏键盘、布局、交互和隐私策略；它们不能直接替代完整的中文拼音解码引擎。Mozc用于借鉴成熟输入产品的工程结构。OpenIME用于算法与历史评测阅读，其旧工具链不应成为新产品的基础依赖。

安卓发布版随包采用的组件可在签名包中逐项核对。[第三方资源与修改范围](../../third_party/README.md) · [锁定的提交与归档摘要](../../third_party/sources.lock.json)
