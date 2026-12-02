# Android 0.14.1-alpha20 验证

## 快打后的候选

同一台 Android 15 模拟器分别安装正式签名的 alpha19 和 alpha20。给每个预设目标词或短句输入相同按键，使用空个人历史和空上下文，关闭热词。只有覆盖整串按键才计为命中。开发用例之外还在 Android 8 上测了 20 个不同的常用词，每词比较正确拼音、一次邻键替换、一次相邻换位，选择误键的随机种子固定为 20261201。[39 组定向用例](../tools/fixtures/pinyin-fast-typing.tsv) · [独立词表、误键生成规则及种子](../tools/fixtures/pinyin-fast-heldout.tsv)

| 用例 | 项数 | 首选（旧 → 新） | 前二（旧 → 新） | 前五（旧 → 新） |
| --- | ---: | ---: | ---: | ---: |
| 快打、原例和正常输入对照 | 39 | 24 → 35 | 25 → 37 | 31 → 38 |
| 独立常用词，随机邻键替换 | 20 | 11 → 14 | 11 → 17 | 18 → 17 |
| 同组独立词，随机相邻换位 | 20 | 14 → 17 | 14 → 19 | 20 → 19 |
| 同组独立词，正确拼音 | 20 | 18 → 18 | 20 → 20 | 20 → 20 |

39 项中有 25 项是定向错拼，目标词进入前二的从 13 项增至 25 项。其余 14 项正常输入和简拼的首选逐项保持一致。

`yiqiam` 的「以前」从第 6 升到第 1，新版前三项依次为「以前」「一千」「一千名」。`yiqina` 的「以前」从第 3 升到第 1。`zaijina` 的「再见」从第 8 升到第 1，后面是「在建」「在济南」。`zemen` 的「怎么」从未检出升到第 1。39 项定向用例与 60 项独立用例逐项对照了关闭纠错后的完整常规候选顺序，99 项均保留原有次序，自动纠错均限于前两个位置。[定向旧版明细](fast-input-alpha19-emulator-5590.json) · [定向新版明细](fast-input-alpha20-emulator-5590.json)

两个纠错位置有取舍。独立组的 40 项错拼里，前二命中从 25 增至 36，前五从 38 降至 36。`xiaosi` 本身可以完整拼出「笑死」，两版都将它排第一，意图若是打「消息」，旧版第 3，新版未列出。独立组 20 项无错输入的第一候选逐项相同。[独立组旧版明细](fast-heldout-alpha19-emulator-5592.json) · [独立组新版明细](fast-heldout-alpha20-emulator-5592.json)

39 项定向用例预热后各查询三次，候选计算中位数从 6.298 毫秒变为 5.494 毫秒，P95 从 13.299 毫秒变为 11.248 毫秒。这些数字不含触摸事件与绘制。独立组 60 项的查询中位数为 4.031 → 4.232 毫秒，P95 为 9.103 → 8.888 毫秒。模拟器负载和个人手机硬件会影响耗时。[基准工具](../tools/benchmark_short_input.py)

额外检查了 57 项中英混输、正常输入与误键。24 项固定随机误触的首选由 10 增至 18，前五由 18 增至 23。另 33 项对照首选保持一致。在 `dianuing` 和 `yaowing` 这类结尾像英文的输入中，保留原首选，「电影」「邀请」均从第 3 升到第 2。`dixhi` 的「地址」从第 7 退出了候选。最后的中英混输修正参考了其中两项，因此这一组计为开发补充对照。[固定用例](../tools/fixtures/pinyin-fast-generalization.tsv) · [旧版明细](fast-generalization-alpha19-emulator-5590.json) · [新版明细](fast-generalization-alpha20-emulator-5590.json)

## 兼容性和输入框实测

重跑 alpha19 的两组历史用例。74 项原始样本的首选 / 前五 / 前九从 51 / 68 / 72 变为 52 / 69 / 72。原先留出的 24 项从 11 / 17 / 17 变为 11 / 16 / 16。双错输入 `diubqi` 的「对不起」旧版第 5，新版未列出。[74 项结果](short-input-alpha20-emulator-5590.json) · [24 项结果](short-heldout-alpha20-emulator-5590.json) · [alpha19 基线](https://github.com/rickcen01/ZhimoIME/blob/v0.14.0-alpha19/docs/SHORT_INPUT_EVALUATION.md)

Android 15 在测试应用的独立编辑框中切换「离线拼音纠错」。关闭后 `yiqiam` 显示普通解码，打开后从屏幕逐个触摸六个字母，点选「以前」成功上屏。输入完整的 `yiqianming`，按空格仍上屏「一千名」。Android 8 的引擎与加密词库通过 169 项断言，包括中英混输、单音节、词后续接及已锁九宫格。主机输入核心通过 114 项断言。[编辑器实测](fast-input-ui-0.14.1-alpha20-emulator-5590.json) · [Android 8 断言](verification-0.14.1-alpha20-emulator-5592/engine-vault.txt) · [核心断言](core-tests-0.14.1-alpha20.txt)

## 安装包

签名 APK 包含 ARM64 和 x86_64 两种原生引擎，已核对签名证书、16 KiB 对齐、权限和随包模型 SHA-256。[APK 审计](apk-audit.json) · [快打纠错原理与研究出处](research/pinyin-short-input.md)

Android 8 的 GitHub 更新源与 Android 15 的 GitLab 更新源均从正式 alpha19 完成应用内覆盖升级。两端都验证了主动取消后重试、一次系统安装确认和升级后的 APK 哈希。[GitHub 应用内升级](software-update-0.14.1-alpha20-emulator-5592-github.json) · [GitLab 应用内升级](software-update-0.14.1-alpha20-emulator-5590-gitlab.json)
