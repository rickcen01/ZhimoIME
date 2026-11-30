# 官方文档与模型资料索引

研究阶段查阅的系统接口、研究机构报告和模型卡均链接到发布者。安卓端当前打包的运行时模型、文件摘要及许可，集中在[第三方资源说明](../../third_party/README.md)。开源项目的固定提交见[项目地图](projects.md)，论文全文入口见[论文导读](papers.md)。

## 系统输入接口

- 安卓版的记忆与更新分别使用系统密钥和安装会话，构建步骤用到 SDK Manager。[Android Keystore](https://developer.android.com/privacy-and-security/keystore) · [PackageInstaller](https://developer.android.com/reference/android/content/pm/PackageInstaller) · [SDK Manager](https://developer.android.com/tools/sdkmanager) · [GitHub Releases](https://docs.github.com/en/repositories/releasing-projects-on-github/managing-releases-in-a-repository)
- [Android输入法开发](https://developer.android.com/develop/ui/views/touch-and-input/creating-input-method) · [Android InputConnection](https://developer.android.com/reference/android/view/inputmethod/InputConnection) · [Android EditorInfo与禁止个性化学习标志](https://developer.android.com/reference/android/view/inputmethod/EditorInfo) · [Android备份控制](https://developer.android.com/identity/data/autobackup)
- [Apple键盘扩展与内存限制](https://developer.apple.com/documentation/uikit/creating-a-custom-keyboard) · [Apple键盘和安全输入框限制](https://developer.apple.com/documentation/uikit/configuring-a-custom-keyboard-interface) · [Apple完全访问与共享容器权限](https://developer.apple.com/documentation/uikit/configuring-open-access-for-a-custom-keyboard) · [macOS InputMethodKit](https://developer.apple.com/documentation/inputmethodkit) · [Apple App Store审核规范](https://developer.apple.com/app-store/review/guidelines/)
- [Windows Text Services Framework](https://learn.microsoft.com/en-us/windows/win32/tsf/using-text-services-framework) · [Windows IME要求](https://learn.microsoft.com/en-us/windows/apps/develop/input/input-method-editor-requirements) · [Windows官方IME示例说明](https://github.com/microsoft/Windows-classic-samples/blob/main/Samples/IME/README.md)

## 隐私、文本与词典

- [2024云拼音输入传输漏洞研究](https://citizenlab.ca/research/vulnerabilities-across-keyboard-apps-reveal-keystrokes-to-network-eavesdroppers/) · [Gboard私密联邦分析](https://research.google/blog/improving-gboard-language-models-via-private-federated-analytics/) · [2025合成数据与联邦域适配](https://research.google/blog/synthetic-and-federated-privacy-preserving-domain-adaptation-with-llms-for-mobile-applications/)
- [Unicode文本分段与组合字符](https://www.unicode.org/reports/tr29/) · [CC-CEDICT词典与授权说明](https://www.mdbg.net/chinese/dictionary?page=cedict) · [SQLite FTS5本地检索](https://www.sqlite.org/fts5.html) · [SQLCipher加密存储设计](https://www.zetetic.net/sqlcipher/design/)
- [Rime输入方案设计](https://github.com/rime/home/wiki/RimeWithSchemata) · [Rime定制指南](https://github.com/rime/home/wiki/CustomizationGuide) · [Rime用户词典管理](https://github.com/rime/home/wiki/UserGuide) · [Sime F-Droid构建与权限资料](https://f-droid.org/en/packages/com.shiyu.sime/)

## 端侧推理、语音和手写的调研资料

- [ONNX Runtime移动部署](https://onnxruntime.ai/docs/tutorials/mobile/) · [ONNX Runtime量化](https://onnxruntime.ai/docs/performance/model-optimizations/quantization.html) · [ExecuTorch端侧运行时](https://docs.pytorch.org/executorch/stable/intro-how-it-works.html) · [Google LiteRT运行时](https://ai.google.dev/edge/litert) · [Apple Core ML](https://developer.apple.com/documentation/coreml)
- [sherpa-onnx离线语音](https://k2-fsa.github.io/sherpa/onnx/index.html) · [sherpa-onnx预训练语音模型目录](https://k2-fsa.github.io/sherpa/onnx/pretrained_models/index.html) · [SenseVoice模型权重单独许可](https://github.com/modelscope/FunASR/blob/main/MODEL_LICENSE) · [ML Kit数字墨迹识别参考](https://developers.google.com/ml-kit/vision/digital-ink-recognition)
- [HuoziIME预印本记录](https://arxiv.org/abs/2604.14159) · [HuoziIME正式论文记录](https://aclanthology.org/2026.acl-demo.32/)

## 模型卡与词库

早期调研查看了下列模型的配置、适用任务和许可，作为文本生成、语义检索及语音输入的备选。每个链接定位到当时查看的模型卡版本。知墨安卓输入时运行的小模型是前面列出的 Sime GRU。

| 发布者与模型 | 调研用途 | 固定版本 |
|---|---|---|
| Qwen/Qwen3-0.6B | 较成熟的轻量文本生成基线 | [模型卡 c1899de289a0](https://huggingface.co/Qwen/Qwen3-0.6B/blob/c1899de289a04d12100db370d81485cdf75e47ca/README.md) |
| Qwen/Qwen3-1.7B | 桌面和较强Android设备的对照模型 | [模型卡 70d244cc86cc](https://huggingface.co/Qwen/Qwen3-1.7B/blob/70d244cc86ccca08cf5af4e1e306ecf908b1ad5e/README.md) |
| Qwen/Qwen3.5-0.8B | 2026较新小模型；多模态结构需核对运行时支持 | [模型卡 2fc06364715b](https://huggingface.co/Qwen/Qwen3.5-0.8B/blob/2fc06364715b967f1860aea9cf38778875588b17/README.md) |
| Qwen/Qwen3.5-2B | 2026较新桌面辅助模型候选 | [模型卡 15852e8c1636](https://huggingface.co/Qwen/Qwen3.5-2B/blob/15852e8c16360a2fea060d615a32b45270f8a8fc/README.md) |
| BAAI/bge-small-zh-v1.5 | 中文本地记忆检索的小型嵌入模型 | [模型卡 7999e1d33597](https://huggingface.co/BAAI/bge-small-zh-v1.5/blob/7999e1d3359715c523056ef9478215996d62a620/README.md) |
| Qwen/Qwen3-Embedding-0.6B | 嵌入质量与资源成本的对照 | [模型卡 97b0c614be4d](https://huggingface.co/Qwen/Qwen3-Embedding-0.6B/blob/97b0c614be4d77ee51c0cef4e5f07c00f9eb65b3/README.md) |
| FunAudioLLM/SenseVoiceSmall | 离线中文语音识别候选，核对权重许可 | [模型卡 3847d57b6bdf](https://huggingface.co/FunAudioLLM/SenseVoiceSmall/blob/3847d57b6bdf2dd8875cb1508d2af43d80a16bf7/README.md) |

万象简体 LTS 统计语言模型是调研中的另一个词库选项。对应的发布页保留了版本、资产和上游说明。[万象模型发布页](https://github.com/amzxyz/rime-wanxiang-data/releases/tag/LTS)
