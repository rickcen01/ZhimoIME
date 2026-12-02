# Android 0.15.0-alpha21 验证

## 重复输入与模糊音

在同一台 Android 15 模拟器对比正式签名的 alpha20 和 alpha21。两版使用相同词典、空个人历史、空前文和关闭的热词。目标词必须上屏时能消耗整串按键。下表给出目标词进入首选、前二和前五的项目数。每行是一组固定样本。同一个词在独立组内有三种输入，样本数不能直接换算为日常使用准确率。

| 用例 | 项数 | 首选（旧 → 新） | 前二（旧 → 新） | 前五（旧 → 新） |
| --- | ---: | ---: | ---: | ---: |
| 用户原例、重复、混合误键、整句和对照 | 33 | 15 → 22 | 21 → 28 | 25 → 32 |
| 独立常用词，两遍都打错 | 16 | 5 → 10 | 7 → 10 | 9 → 12 |
| 同组常用词，只打错一遍 | 16 | 6 → 10 | 12 → 13 | 12 → 13 |
| 同组常用词，两遍都打对 | 16 | 15 → 15 | 16 → 16 | 16 → 16 |
| Android 8 补充用例，单词、整句、显式分隔和正常拼写 | 37 | 14 → 22 | 26 → 29 | 29 → 32 |

独立组的 16 个常用词在查看版本结果前确定。48 项中首选从 26 增至 35，前二从 35 增至 39。16 项正确拼写的原首选逐项保持一致。[33 项输入](../tools/fixtures/pinyin-repeat.tsv) · [旧版](repeat-alpha20-emulator-5590.json) · [新版](repeat-alpha21-emulator-5590.json) · [独立词表](../tools/fixtures/pinyin-repeat-heldout.tsv) · [独立旧版](repeat-heldout-alpha20-emulator-5590.json) · [独立新版](repeat-heldout-alpha21-emulator-5590.json)

| 输入 | 正式版实测 |
| --- | --- |
| `buchuobuchuo` | 旧版显示「不辍不辍、不丑不丑」，「不错不错」未列出。新版前二依次为「不错不错、不辍不辍」。 |
| `buchuo` | 「不辍」第一，「不错」第二。 |
| `buchuobucuo`、`bucuobuchuo`、`buchuobucou` | 只多打一个 `h`，或一遍多了 `h`、另一遍敲反 `uo`，均首选「不错不错」。 |
| `buchuobuchuobuchuo` | 首选「不错不错不错」。 |
| `zhegezhendebuchuo`、`wojuedebuchuobuchuo` | 首选分别为「这个真的不错」「我觉得不错不错」。 |

有些歧义还解不开。空历史输入 `liangxiliangxi` 时首选是「联系联系」，想打的「练习练习」未进入候选；输入 `sulisuli` 时也没有「梳理梳理」。整句 `haixiangzaicanshiyici` 的「还想再尝试一次」仍未找回。[37 项输入](../tools/fixtures/pinyin-phonetic-phrases.tsv) · [Android 8 旧版](phonetic-phrases-alpha20-emulator-5592.json) · [Android 8 新版](phonetic-phrases-alpha21-emulator-5592.json)

## 本机记忆与实际键盘

Android 15 通过实际输入法设置关闭纠错，逐键输入并核对「不辍不辍」，回车保留原始字母。开启后重复触摸同一串按键，点「不错不错」一次即可上屏整句。重启进程后，检查了加密词库中保存的原始按键与完整读音；也实际点选了「不辍不辍」。[输入框实测](repeat-input-ui-0.15.0-alpha21-emulator-5590.json)

Android 8 另用真实 Keystore 词库写入测试偏好 `liangxi → 练习`，重载后输入 `liangxiliangxi`，确认首选「练习练习」。只看候选时词库仍只有单词记录，选中整句后才生成独立记录。跨应用和关闭纠错时均不会据此生成这个短语。引擎与加密词库通过 192 项断言，主机核心通过 124 项。[Android 8 断言](verification-0.15.0-alpha21-emulator-5592/engine-vault.txt) · [核心断言](core-tests-0.15.0-alpha21.txt)

## 已有快打与简拼

上一版的 39 项快打用例，两版首选均为 35 项、前二均为 37 项。另有 60 项固定的常用词与邻键、换位对照，两版首选均为 49 项、前二均为 56 项。`yiqiam` 的「以前」继续排第一。两组以及这次的 33 项、48 项都逐条比较了普通候选顺序与纠错占位。26 键的自动修正最多出现在前两个位置。[39 项结果](fast-input-alpha21-emulator-5590.json) · [60 项旧版](fast-heldout-alpha20-emulator-5590.json) · [60 项新版](fast-heldout-alpha21-emulator-5590.json)

74 项历史简拼、混拼、漏键、音节分隔与九宫格样本按原始口径对照，首选 52 → 53，前五 69 → 69，前九 72 → 72。唯一排名变化是 `zengme` 的「怎么」从第二升至第一。旧版来自 Android 15 存档，本版在 Android 8 运行。[本版结果](short-input-alpha21-emulator-5592.json) · [上版完整验证记录](https://github.com/rickcen01/ZhimoIME/blob/9ffde71bdaafbf78a660e0db3656f2b12ef02ab6/docs/VERIFICATION.md)

## 耗时与发布包

候选耗时为模拟器预热后每项三次的引擎查询时间，排除触摸、去抖和绘制。33 项定向样本的中位数为 8.864 → 8.262 毫秒，P95 为 19.488 → 18.708 毫秒。48 项独立样本的中位数为 12.172 → 16.036 毫秒，P95 为 22.363 → 43.206 毫秒。Android 8 的 37 项中位数为 5.219 → 5.354 毫秒，P95 为 18.099 → 18.521 毫秒。新增搜索需要额外计算，模拟器之间的竞争也会影响长尾耗时。[基准工具](../tools/benchmark_short_input.py)

为复核 48 项那一轮较高的 P95，又在同一模拟器依次运行旧版、新版、新版、旧版。每版合并 288 次预热查询后，中位数为 12.737 → 12.773 毫秒，P95 为 23.681 → 24.682 毫秒。以上保留了首轮观察与交错复测两组数据。[逐次查询耗时与安装包摘要](repeat-paired-timing-alpha21-emulator-5590.json)

签名 APK 包含 ARM64 与 x86_64 引擎，已核对模型、签名证书、权限、16 KiB 对齐与发布清单。安装包 SHA-256 为 `5d88a7010fbcb8a3c69f682a8498cd503caab4b6336328c758832d31e073ea43`。[APK 审计](apk-audit.json) · [更新清单](../updates/android-single.json) · [算法与来源](research/pinyin-short-input.md)

两条公开更新路径均已用正式 alpha20 客户端验证。Android 8 选择 GitHub，Android 15 选择 GitLab，两端都在取消后成功重试，只需一次系统安装确认，升级后的应用包摘要与发布清单一致。[GitHub 应用内升级](software-update-0.15.0-alpha21-emulator-5592-github.json) · [GitLab 应用内升级](software-update-0.15.0-alpha21-emulator-5590-gitlab.json)
