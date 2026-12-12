# 本版本实际使用的第三方资源

知墨在下列固定版本的 Sime 上增加了本地拼音音节前缀索引、简拼与误键的联合检索，以及使用现有拼音 GRU 对分数接近的同音纠错词重排。知墨还修正了候选搜索队列替换状态时的计数与堆位置更新。词典和模型继续使用表中版本。[简拼与纠错设计](../docs/research/pinyin-short-input.md)

alpha21 在同一棵词典音节树上加入模糊音匹配，并在 Android 解码器里比较重复两三次的词段。两处改动复用上述本地词典与统计语言模型。Rime 的拼写运算文档和拼音转汉字联合纠错研究用于分析音节规则与候选排序。[研究记录与原始出处](../docs/research/pinyin-short-input.md#一个合法拼音为什么也可能需要纠错)

| 组件 | 固定提交 | 使用范围 | 许可 |
|---|---|---|---|
| Ismantic/Sime | [57aefac2636a](https://github.com/Ismantic/Sime/tree/57aefac2636a25511ade9c5b18b2a01eb48637da) | C++ 解码引擎、词典、统计模型、GRU 权重 | [Apache-2.0](sime/LICENSE) · [模型分发说明](sime/save/README.md) |
| AOSP LatinIME 美式英语词表 | [127336e9f29d](https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/127336e9f29d69607eab55982324b210279ae8c5/dictionaries/) | 过滤、合并、补充常用词并重排，生成离线英文前缀树。[转换脚本](../tools/build_english.py) | [Apache-2.0 与署名](../app/src/main/assets/licenses.txt) |
| Tencent/ncnn | [e8a008917ed6](https://github.com/Tencent/ncnn/tree/e8a008917ed6e477b14abf48ccb3a95fe6a778f6) | CPU 推理运行时，仅编译本版模型需要的算子与布局支持 | [BSD-3-Clause](ncnn/LICENSE.txt) |
| pypinyin 与单字/词组读音数据 | [0.55.0](https://github.com/mozillazg/python-pinyin/tree/v0.55.0) | 热词导入时的离线注音，用仓库脚本生成压缩读音表 | [MIT 与读音数据署名](../app/src/main/assets/licenses.txt) |
| Gradle wrapper | [8.9](https://docs.gradle.org/8.9/userguide/gradle_wrapper.html) | 构建启动器，分发包 SHA-256 已固定 | Apache-2.0 |
| Tesseract4Android、Tesseract 与 tessdata_fast | [4.9.0 与模型来源、逐文件摘要](ocr/README.md) | 用户所选图像区域的本机简中、英文识别 | [Apache-2.0 及原生依赖许可](../app/src/main/assets/ocr/licenses) |

Sime、ncnn 来源快照从工作区既有研究包复制。本地在 Sime 的两个头文件中增加了词条数和只读词典/评分器访问方法，供安卓纠错实现复用相同模型。保存了实际构建所需的源码子集，未复制训练语料、训练流水线、演示应用、GPU 后端或额外手写识别器。Sime 的原始 CMake 仍保留上游下载回退逻辑；知墨的 CMake 显式指定这里的本地 ncnn，构建不使用该回退下载。

运行时实际打包 `sime.dict`、`sime.cnt`、`gru.embedding.i8`、两组 `gru.*.ncnn.bin/param` 以及摘要清单和说明。`emoji.txt`、`sime.ft.dict.txt` 保留在来源快照中，但未打入 APK，也没有启用繁简转换。符号键盘上的通用字符与表情由系统字体绘制。

模型逐文件摘要来自 `sime/save/MANIFEST.sha256`。应用部署时验证所用模型 SHA-256。上游声明的模型授权不等于本项目重新训练或独立审计了全部训练数据；当前预览版保留上游的权重、来源和声明，不将其他研究包资料混入分发物。

热词读音表由 `tools/make_hotword_readings.py` 从 [pypinyin 0.55.0](https://github.com/mozillazg/python-pinyin/tree/v0.55.0) 生成。Android 直接使用已提交的压缩表，常规构建不需要 Python 拼音依赖。

[来源锁定清单](sources.lock.json)保留官方仓库链接、固定提交和原始归档摘要。原生推理只启用 CPU 路径，保留运行时指令集检测，避免将开发机支持的指令误当成所有目标设备的最低要求。
