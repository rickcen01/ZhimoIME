# 开发依据与研究资料

[聊天中点「添加到表情」时发生了什么，以及知墨能否取得动图原件](sticker-platforms.md)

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

## 跨应用收录的可用数据

| 来源应用开放的内容 | Android 接口 | 知墨可以取得的结果 |
|---|---|---|
| 允许选择文字或分享文件 | 系统选区、分享面板、带读取授权的内容 URI | 直接保存所选文字，或者得到来源交付的原文件，包括完整动画。 |
| 只显示可见文字或播放画面 | 用户从快捷设置发起一次 MediaProjection，单次授权并返回来源 | 对裁剪区域做离线 OCR，或将可见像素生成 PNG / 短 GIF。原编码、原分辨率、隐藏帧及平台收藏 ID 无法从可见像素还原。 |
| 页面使用系统安全窗口或播放受保护的视频 | Android 合成器按来源的安全标志保护画面 | 输出可能留黑或留空，可用的内容取决于来源提供的选区和文件接口。 |

跨窗口拖放需要来源主动启动全局拖放并授权读取文件。在没有拖放或导出操作的聊天气泡中，系统快捷磁贴可以由用户直接启动。Android 14 起系统要求每个投屏会话单独授权，支持单应用共享的设备可进一步缩小范围。识别引擎选用随包分发的 Tesseract 和简体中文、英文模型，以便在断网时完成处理。[Android 跨窗拖放](https://developer.android.com/develop/ui/views/touch-and-input/drag-drop/multi-window) · [屏幕投影生命周期](https://developer.android.com/media/grow/media-projection) · [系统安全窗口](https://developer.android.com/security/fraud-prevention/activities#flag_secure) · [OCR 来源与许可](../../third_party/ocr/README.md)
