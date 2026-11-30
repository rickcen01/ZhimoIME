# 四端隐私输入法技术研究与选型

> 2026-11-30 前期研究笔记。四端方案及性能目标属于当时的设计提议。安卓端的实际选择见[设计初衷与实现](../DESIGN.md)。

研究日期：2026 年 11 月 30 日。目标平台：Android、iPhone、Windows、macOS。目标产品：开源、本地处理、低延迟、中文输入准确、能逐渐适应个人习惯，且记忆由使用者掌控。

建议先用 **Rime 建立四端一致的离线输入基线，同时用 Sime 的小型神经排序器做对照实验**。把常规输入、个人词库、短期上下文和可选的大模型辅助分成独立模块。先让输入法在断网、低内存和模型不可用时仍然好用，再增加长期语义记忆与生成能力。

这是根据公开源码、论文及系统接口形成的工程选型；资料包没有进行四端编译、手机实测或独立准确率比赛。文中的产品性能数值若标为“目标”，就是后续验收条件。项目自测和论文结果不能直接当作这款新产品能达到的性能。

## 目前最值得采纳的判断

1. **中文输入首先是受按键约束的解码问题。** 用户输入拼音，期待候选忠实于拼音；用户请求续写，才允许模型扩展内容。把两种交互混在一起，会产生看似聪明却频繁改错意思的体验。
2. **个性化不必从微调大模型开始。** 选词次数、近期使用、个人术语、可撤销的短语学习和轻量重排，能以更低成本实现“越用越顺手”。
3. **共同引擎不等于共同键盘界面。** 四端可以统一词典格式、用户数据、候选协议与测试用例；系统输入接口和触摸交互应分别适配。
4. **iOS 要最早验证。** 它对键盘扩展的内存、网络、共享容器和宿主交互有独立限制，最容易推翻“桌面方案直接移植到手机”的假设。
5. **隐私是可检查的行为。** 开源、有离线模型、没有广告，都不能单独证明没有网络请求或没有敏感日志。需要同时检查发布包权限、代码路径、数据落盘和更新机制。

## 传统技术仍然承担核心工作

### 输入方式与算法层次

| 层次 | 典型技术 | 对这个产品的作用 |
|---|---|---|
| 编码方式 | 全拼、双拼、简拼、注音、五笔、仓颉、笔画 | 满足不同输入习惯；优先复用成熟方案与码表 |
| 按键解释 | 音节切分、拼写代数、模糊音、九键展开 | 区分 `xian` 与 `xi'an`，处理缩写和键位歧义 |
| 候选召回 | Trie、压缩词典、DAWG、音节图 | 从字词库快速找到所有合理候选 |
| 整句解码 | 动态规划、Viterbi、beam search、WFST | 综合词边界与上下文，找到高分的整句路径 |
| 语言模型 | 字或词 n-gram、回退与平滑 | 以小内存、低延迟估计哪些词更容易连在一起 |
| 用户适配 | 用户词典、频次与近期权重、纠错偏好 | 优先出现本人常用的人名、术语和表达 |
| 文字后处理 | OpenCC、标点、中英空格、Unicode分段 | 保持地区用词、混输和删除操作正确 |

Rime 提供模块化 C++ 引擎、YAML 方案及拼写代数；libime、libpinyin、Mozc 则适合对照阅读解码和预测架构。Mozc 是日文输入项目，主要借鉴工程组织，不能把它的词典直接当中文拼音词库。[Rime](https://github.com/rime/librime)、[libime](https://github.com/fcitx/libime)、[libpinyin](https://github.com/libpinyin/libpinyin)、[Mozc](https://github.com/google/mozc)

一个可以解释清楚的排序框架是：

```text
候选分数 = 编码匹配分 + 通用语言分 + 个人偏好分 + 当前上下文分 - 纠错代价
```

这里是设计分解，不要求所有引擎都用相同公式。模糊音和误触应有代价；明确完整输入通常应胜过需要大幅纠错的猜测。分数需要按输入方式和候选长度校准，不能直接相加不同模型的原始 logits。

### 常被忽略的传统难点

- **召回先于排序。** 正确答案没进入候选集合，再强的重排模型也无法把它排第一。应分别测 Top-K 召回和 Top-1 排序。
- **九键不只是把字母换成数字。** 多音节、数字串、英文及候选分词存在大量歧义，需要专门的解码、界面消歧和训练分布。
- **双拼需要方案一致性。** 用户长期形成的键位习惯比自动切换到所谓最优方案更重要。四端同步方案名、版本及用户覆盖规则。
- **词库越大不一定越准。** 错音、低质量热词和重复词条可能挤占正常候选；词频、来源和更新验证比纯数量更重要。
- **简繁转换要考虑词组与地区。** 字符逐字替换不足以处理地区用词，也可能改变专业术语。[OpenCC](https://github.com/BYVoid/OpenCC)
- **触屏要利用触点信息。** 触点坐标、相邻键距离、长按和滑行轨迹可提供噪声模型；物理键盘则主要处理误击、交换和漏击。Google 的 FST 工作提供了移动键盘解码参考。[论文](https://arxiv.org/abs/1704.03987)
- **文本不是简单的字符数组。** Emoji 组合、肤色修饰、代理对和组合音标要求按适合接口的字素边界操作，尤其不能把删除一次实现为删一个字节。[Unicode文本分段](https://www.unicode.org/reports/tr29/)

## 智能技术的发展与适用范围

| 技术 | 适合解决什么 | 主要限制 | 建议 |
|---|---|---|---|
| n-gram 加用户词频 | 高频词、短句、近期用词 | 长距离语义较弱 | 必备的快速基线 |
| 小型 GRU 或 Transformer 重排 | 在已有候选里判断语义、口语搭配 | 上限受候选召回限制 | 第一阶段智能升级 |
| 神经拼音转汉字 | 整句转换、上下文消歧 | 简拼、错拼和九键需要专门训练 | 作为对照路线 |
| 受约束的大模型解码 | 使用大模型语义，同时遵守拼音 | 多字 token、纠错路径及延迟复杂 | 桌面实验，保留回退 |
| 检索增强的个性化 | 用户术语、本人明确保存的事实 | 误检索、跨场景泄漏、删除一致性 | 先可解释的本地检索 |
| 自由生成与润色 | 补句、改写、语气变化 | 可能改变事实和意图 | 用户主动触发 |
| 本地微调或 LoRA | 长期风格适配 | 耗电、过拟合、难以彻底遗忘 | 延后验证 |
| 联邦学习加差分隐私 | 面向大量用户改进公共模型 | 需要服务器、隐私预算及安全聚合 | 不作为个人产品首版前提 |

2015 年已有把神经语言模型转换为回退 n-gram 的研究，说明“智能训练、轻量部署”并非新概念。2022 年的 GPT 拼音研究则揭示：完整拼音表现好，不代表简拼也好。2024 年 GeneInput 把错拼、九键、缩写和辅助生成纳入更统一的任务。2025 年 Google 的工作关注如何用合成纠错数据适配真实移动输入场景。[2015论文](https://aclanthology.org/Y15-1052/)、[2022论文](https://aclanthology.org/2022.acl-long.133/)、[GeneInput](https://aclanthology.org/2024.findings-acl.218/)、[2025纠错研究](https://aclanthology.org/2025.acl-industry.78/)

### 两个最有参考价值的近期实例

**Sime：值得优先复现的小模型路线。** 仓库把字典与 n-gram 解码的 Top 10 候选送入 GRU，增加约 8.64 MiB 模型数据，并在加载失败时回退。作者在 10,627 条固定测试上报告整句正确率从 52.34% 到 57.41%。这是该项目自己的实验，不能据此断言优于所有商业输入法；资料包已保存训练流程、评测报告和随源码发布的模型。[Sime训练与部署](https://github.com/Ismantic/Sime/blob/57aefac2636a25511ade9c5b18b2a01eb48637da/pipeline/gru/GRU_TRAINING.md)

**HuoziIME：值得借鉴的记忆研究，尚不能等同成熟四端产品。** ACL 2026 论文研究分层记忆和缓存复用；在天玑 9000、12 GB RAM 的 Android 设备上报告冷启动首候选 800–1700 ms、额外峰值 RAM 约 1.12 GB。200 条记忆测试的 Retrieval@4 为 89.5%，拒绝无效记忆为 71.3%，体验反馈仅 4 位参与者。这不足以证明普遍的瞬时响应或可靠的敏感信息拒绝。[正式论文](https://aclanthology.org/2026.acl-demo.32/)

另外，HuoziIME 下载快照的主 manifest 声明了 INTERNET 和明文流量许可，记忆组件以 JSONL 文件存储记录。因此“端侧推理”不能直接写成“应用没有网络能力”或“记忆已加密”。这是源码观察，不是发现实际外传的结论。[项目源码](https://github.com/Shan-HIT/HuoziIME)

### 模型选择应服从输入负载

资料包保存了 Qwen3 0.6B/1.7B、Qwen3.5 0.8B/2B、中文 BGE 小模型、Qwen3 Embedding 0.6B、SenseVoiceSmall 的官方模型卡与配置，并固定了 Hugging Face revision。

Qwen3.5 小模型属于本次查到的较新代表，其配置包含多模态及混合注意力结构；不能仅凭“0.8B”就假定它比纯文本模型更适合键盘。需要核对运行时支持、裁剪方式、量化误差、首候选延迟与实际内存。[Qwen3.5 0.8B模型卡](https://huggingface.co/Qwen/Qwen3.5-0.8B)

不建议在每次按键都重新对整个历史做大模型推理。一般先用原生 CPU 跑小型排序器；较复杂的生成再评估 llama.cpp、MNN 或平台加速。GPU/NPU 的启动和数据传输成本可能抵消小模型计算收益，是否启用要用实际设备测量。[llama.cpp](https://github.com/ggml-org/llama.cpp)、[MNN](https://github.com/alibaba/MNN)、[ONNX Runtime移动部署](https://onnxruntime.ai/docs/tutorials/mobile/)

## 四个平台的真实边界

| 平台 | 系统接口与建议宿主 | 必须验证的事项 |
|---|---|---|
| Android | InputMethodService、InputConnection；Kotlin/Java 加 JNI | 输入生命周期、触屏体验、密码与禁止学习标志、备份、进程重建 |
| iPhone | UIInputViewController、textDocumentProxy；Swift/Objective-C++ | 扩展内存、有限上下文、完全访问、共享容器、安全输入框、宿主禁用第三方键盘 |
| Windows | TSF COM 组件与候选 UI；C++，必要时独立引擎进程 | 32/64 位应用、ARM64、组合态与编辑会话、DPI、终端、远程桌面 |
| macOS | InputMethodKit；Swift/Objective-C++ | 标记文本、焦点变化、候选位置、Apple Silicon、签名与分发 |

平台事实来源：[Android开发指南](https://developer.android.com/develop/ui/views/touch-and-input/creating-input-method)、[Apple键盘开发](https://developer.apple.com/documentation/uikit/creating-a-custom-keyboard)、[Windows IME要求](https://learn.microsoft.com/en-us/windows/apps/develop/input/input-method-editor-requirements)、[InputMethodKit](https://developer.apple.com/documentation/inputmethodkit)。

Apple 官方说明键盘扩展有随设备变化的内存限制，超限会终止进程；因此不应宣称所有 iPhone 有同一个固定的扩展内存额度。无完全访问时，键盘可访问自身沙箱，并只读宿主应用的共享容器；启用完全访问会开放共享写入与网络等能力。安全文本框和某些电话输入框使用系统键盘，宿主应用也能禁止第三方键盘。[内存限制](https://developer.apple.com/documentation/uikit/creating-a-custom-keyboard)、[完全访问](https://developer.apple.com/documentation/uikit/configuring-open-access-for-a-custom-keyboard)、[输入框限制](https://developer.apple.com/documentation/uikit/configuring-a-custom-keyboard-interface)

所以四端承诺应是：**基础输入、词库格式、记忆控制和配置语义一致，增强能力按平台说明**。不能保证所有 App 都能使用第三方键盘，也不能默认读到聊天双方的完整历史。大模型能力可在桌面和较强 Android 设备先行；iOS 的核心键盘需要在不依赖常驻宿主大模型服务时也能独立工作。

## 底座方案比较

| 路线 | 优势 | 需要承担的代价 | 当前建议 |
|---|---|---|---|
| Rime 核心加自有四端宿主 | 方案生态成熟，四端有参考实现，核心 BSD | 默认交互需产品化；前端和词库许可证并不都随核心一致 | 主基线 |
| Sime 核心加四端宿主 | C++20，小型重排完整，已有移动和桌面前端 | 项目较新；Windows/iOS 需要实际移植验证 | 重点对照，允许后续胜出 |
| libime/Fcitx 路线 | 统计解码扎实，Android/Linux 参考丰富 | 苹果和 Windows 宿主及依赖裁剪要额外投入 | 算法和性能参考 |
| 青简/水杉等完整产品分支 | 能看到现代共享运行时及多平台工程 | 产品定位、默认联网、许可和快速变动要逐项判断 | 架构参考，先不盲目整体 fork |
| 完全从零写引擎 | 接口、许可与行为都可自行控制 | 词库、纠错和兼容性的长尾成本高 | 第一版不优先 |

本次 GitHub release 接口返回 librime 最新 release 为 1.18.0，发布时间 2026-11-25；源码归档固定的是研究当天默认分支提交，**并非自动等同该 release**。调研过的项目逐一列在[固定提交索引](projects.md)中。进入安卓版的原生组件另有[归档摘要与取回记录](../../third_party/sources.lock.json)。[librime release](https://github.com/rime/librime/releases/tag/1.18.0)

选型最终应由共同测试集决定。保留统一 `EngineAdapter`，让 Rime 与 Sime 使用同一批按键轨迹、同一套指标和同样的记忆策略。只在功能、兼容性和性能证据足够后切换底座，避免过早锁死。

## 语音与手写

语音优先研究 sherpa-onnx 的流式识别与 whisper.cpp 的离线对照；VAD、分段、标点、噪声和麦克风 UI 同样影响体验。运行时开源不代表每一个语音权重采用相同许可。SenseVoiceSmall 的模型卡明确指向独立的 MODEL_LICENSE，不能直接套用推理库许可。[sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx)、[whisper.cpp](https://github.com/ggml-org/whisper.cpp)、[SenseVoiceSmall](https://huggingface.co/FunAudioLLM/SenseVoiceSmall)

iOS 键盘扩展的麦克风限制要求单独设计交互；不能承诺与 Android 同样的直接录音流程。应优先验证系统允许的宿主辅助路径及其生命周期，不以长期后台录音维持键盘能力。[Apple完全访问说明](https://developer.apple.com/documentation/uikit/configuring-open-access-for-a-custom-keyboard)

手写可以研究字符分类和笔迹识别，但应区分代码许可、模型权重许可和训练数据授权。Sime 的 F-Droid 构建排除了可选手写识别器，理由正是训练数据再分发条件；这比“模型卡上写 Apache 就全部可用”的判断更可靠。[F-Droid记录](https://f-droid.org/en/packages/com.shiyu.sime/)

## 隐私问题如何转成产品要求

Citizen Lab 在 2024 年对多个云拼音键盘发现了可泄露传输按键的漏洞，并记录了披露与修复进展。它证明的是当时特定版本和传输方案的风险，不能推导所有输入法现在都在监控用户。对本产品最直接的启发是：让核心候选生成不需要发送按键，明确控制本地数据与可选联网功能。[研究原文](https://citizenlab.ca/research/vulnerabilities-across-keyboard-apps-reveal-keystrokes-to-network-eavesdroppers/)

“只在本机”仍需要处理备份、日志、剪贴板、模型记忆和设备遗失。普通输入模式不保存完整逐键日志；密码、验证码及禁止学习场景不进入用户词库；长期事实由用户可见地保存；导出和同步采用可审计的加密方案。

无网络权限是 Android 上有价值的约束，但不是防止所有外泄的完整证明，仍需检查导出的组件和跨应用 IPC。Apple 完全访问是能力开关，不等于应用正在上传，但它改变了可以给用户承诺的技术保证。

本地输入法也不能阻止当前接收文字的聊天软件或网站处理已上屏文字，或抵抗已被完全控制的操作系统。产品应把保护边界说清楚，避免用“绝对隐私”替代可检验的行为。

下一步阅读：[四端架构与隐私记忆设计](cross-platform.md)、[实施路线与评测计划](evaluation-plan.md)。
