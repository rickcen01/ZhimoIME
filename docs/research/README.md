# 开发依据与研究资料

知墨从一份覆盖 Android、iOS、Windows 和 macOS 的前期调研起步。这里把当时的中文笔记、固定版本源码和论文原文整理成可以从 GitHub 直接阅读的索引。安卓版的选型理由贯穿在一次按键到上屏的实例中。[设计初衷与实现](../DESIGN.md)

## 安卓版实际采用了什么

| 项目或资料 | 在知墨中的用途 | 从哪里核对 |
|---|---|---|
| Sime | 随包提供的拼音词典、统计解码和小型 GRU 候选重排 | [上游固定提交](https://github.com/Ismantic/Sime/tree/57aefac2636a25511ade9c5b18b2a01eb48637da) · [本仓库模型及许可说明](../../third_party/sime/save/README.md) |
| ncnn | 在手机 CPU 上运行上述 GRU | [上游固定提交](https://github.com/Tencent/ncnn/tree/e8a008917ed6e477b14abf48ccb3a95fe6a778f6) · [本仓库算子选择](../../app/src/main/cpp/CMakeLists.txt) |
| pypinyin 0.55.0、公开热榜归档 | 前者在开发时生成离线读音表，后者为可选更新器提供公开榜单 | [读音表生成脚本](../../tools/make_hotword_readings.py) · [pypinyin 0.55.0](https://github.com/mozillazg/python-pinyin/tree/v0.55.0) · [热榜项目](https://github.com/solarhell/hot-search-crawler) |
| 拼音拼写纠错研究 | 参考“按键误差与语言模型共同打分”的方法。知墨自己实现字母和九宫格数字的词典搜索 | [1999 年拼音纠错研究](https://www.microsoft.com/en-us/research/publication/spelling-correction-in-pinyin-input/) · [IJCAI 2011 的 CHIME](https://ijcai.org/proceedings/2011/424) · [知墨纠错源码](../../app/src/main/cpp/correction.cpp) |
| Android 输入与隐私接口 | 输入法服务与编辑框通信，读取禁止个性化学习的标志，保护本地密钥 | [输入法开发](https://developer.android.com/develop/ui/views/touch-and-input/creating-input-method) · [EditorInfo](https://developer.android.com/reference/android/view/inputmethod/EditorInfo) · [Android Keystore](https://developer.android.com/privacy-and-security/keystore) |

发行包采用的上游提交、模型摘要、修改范围和许可另有逐项记录。[第三方说明](../../third_party/README.md) · [来源锁定清单](../../third_party/sources.lock.json) · [随包许可证](../../app/src/main/assets/licenses.txt)

## 七份前期研究笔记

| 想弄清的问题 | 阅读入口 |
|---|---|
| 为什么先考虑传统解码，再给候选加小模型？ | [技术研究与选型](selection.md) |
| 手机和电脑可以共享哪一部分？哪些记忆应该由用户控制？ | [四端架构与可控个人记忆](cross-platform.md) |
| Rime、Sime 和其他开源项目分别值得看哪些代码？ | [项目对比与源码阅读地图](projects.md) |
| 哪些论文谈移动键盘纠错、上下文和个性化？ | [论文导读与证据边界](papers.md) |
| 怎样测首选命中、误纠、延迟和遗忘？ | [实施路线与评测计划](evaluation-plan.md) · [原创合成样例](examples/README.md) |
| 怎么追踪程序、词典、模型和训练数据各自的授权？ | [许可证与数据边界](licensing.md) |
| 到哪里找系统接口、隐私研究和候选模型的原始说明？ | [官方文档与模型资料索引](sources.md) |

研究笔记保留了四端规划、待验证的性能目标和未采用的方案。安卓发布版的开发回归集共有 98 条，并另有设备测试，均可从测试记录查到条件和结果。[安卓架构](../ARCHITECTURE.md) · [发布验证](../VERIFICATION.md)
