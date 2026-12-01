# 知墨安卓 0.7.1-alpha10 验证记录

主包与更新清单的 SHA-256 一致。在 Android 8.0 和 Android 15 独立模拟器中，用前台应用的输入框接收实际文字，分别检查候选位置、回车、符号、选词记忆和加密剪贴板。

## 连续组词的前后对照

在同一台 Android 15 模拟器上安装上一版与本版的发行包。两次均使用知墨默认布局、全新应用数据和普通输入框。待 `ni` 出现中文候选后，交替加 `h` 和退格 12 轮，共 24 次编辑。录屏逐帧检查候选行中段的文字像素。下图截取两版相同的 `nih` 输入时刻。[录屏检测脚本](../tools/test_candidate_frames.py)

![旧版插入正在找词提示，本版在相同编码下继续显示候选](screenshots/candidate-frames-compare.png)

| 实际安装包 | 录到的帧数 | 候选中段空白帧数 | 最长连续空白 |
|---|---:|---:|---:|
| [0.7.0-alpha09](candidate-frames-0.7.0-alpha09.json) | 94 | 24 | 3 帧 |
| [0.7.1-alpha10](candidate-frames-0.7.1-alpha10.json) | 106 | 0 | 0 帧 |

采样区为原始 1080 × 2160 px 屏幕中的 (464, 1346) 到 (777, 1416)。视频缩放为 540 × 1080，取区域中灰度低于 120 的像素，少于 12 个记为空白。两个版本采用同一规则。Android 录屏按实际绘制输出，所以帧数不同。这项测试测量指定区域在这段操作里是否闪空，真机上的整机帧率和触摸延迟另需测量。

## 真实输入框

| 系统 | 引擎和记忆 | 输入场景 | 光标切换 | 手势编辑 | 触摸与字段 | 组词与符号 | 布局切换 | 配置文件断言 | 热解码 P50/P95 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---|
| [Android 8](verification-0.7.1-alpha10-emulator-5582/results.json) | 145 | 41 | 15 | 9 | 15 | 14 | 21 | 29 | 3/7 ms |
| [Android 15](verification-0.7.1-alpha10-emulator-5580/results.json) | 145 | 41 | 15 | 9 | 15 | 14 | 21 | 29 | 4/9 ms |

- 讯飞习惯下，首候选触摸区包含 Q 的横向中心，工具在首词右边。按住一个候选，在抬手前继续打字，核对编辑器仍保留新的拼音。软回车提交原始字母、原始九键数字，普通实体回车与数字小键盘回车均能提交原文，保留大小写和拼音分隔符。在搜索框按一次提交原文，再按才执行搜索。[Android 8](verification-0.7.1-alpha10-emulator-5582/details.txt) · [Android 15](verification-0.7.1-alpha10-emulator-5580/details.txt) · [讯飞习惯组词截图](screenshots/keyboard-iflytek-composing.png)
- 数学符号翻页后直接插入积分号，横滑翻页不会连带输入手指落下的符号。通过分类表跳到序号，连续点选和最近符号都经编辑器核对。密码输入框检查 ASCII 分类和最近记录隐藏。深色模式另测 840 × 1800 px 竖屏和 1800 × 840 px 横屏，核对第一页与下一页的输入结果、首选位置及底行避让系统导航区。[符号库截图](screenshots/keyboard-symbol-library.png) · [窄屏](screenshots/keyboard-symbols-narrow.png) · [横屏](screenshots/keyboard-symbols-landscape.png) · [尺寸记录](verification-0.7.1-alpha10-emulator-5580/symbol-viewports.json)
- 两台模拟器各通过 24 项加密剪贴存储、3 项覆盖安装重开、14 项剪贴界面测试。Android 8 从真实的 0.7.0-alpha09 覆盖升级，核对原来的加密词条、偏好、私密剪贴正文与置顶状态。两台设备的本地更新源也验证了损坏包拒收和取消安装后重试。[Android 8 剪贴](verification-0.7.1-alpha10-emulator-5582/clipboard.txt) · [旧版数据升级](upgrade-0.7.1-alpha10.json) · [Android 8 更新器](software-update-0.7.1-alpha10-emulator-5582-loopback.json) · [Android 15 更新器](software-update-0.7.1-alpha10-emulator-5580-loopback.json)
- 核心 Java 测试通过 89 项断言。Android 15 跑了 98 条原有候选配对回归，独立更新器取回 20 条公开热词，在飞行模式下从候选上屏，并验证定时刷新。[核心测试](core-tests-0.7.1-alpha10.txt) · [逐条候选](evaluation-0.7.1-alpha10-emulator-5580.json) · [热词测试](live-hotwords-0.7.1-alpha10.json)

## 发行包

在 Android 8.0 和 Android 15 上分别安装 GitHub 公开的 0.7.0-alpha09 主包与更新器，从知墨主页进入「软件更新」。两台模拟器都从公开地址发现本版，取消一次后重试，经系统确认升级两个组件，重新打开显示「已是最新版本」。[Android 8 公开更新记录](software-update-0.7.1-alpha10-emulator-5582-github.json) · [Android 15 公开更新记录](software-update-0.7.1-alpha10-emulator-5580-github.json)

主键盘请求权限为零。两个组件沿用证书 `7255659277844f8204003c4c479f2d4c1131c969f97191eff61d61445c43dc31`，模型摘要、arm64-v8a 和 x86_64 两种架构的 16 KB 对齐已核验。[APK 审计](apk-audit.json)

| 安装包 | SHA-256 |
|---|---|
| ZhimoIME-0.7.1-alpha10.apk | `75bcd548d150e6d1dbd7738b354eebf1ee3d9eff6cc6cb7c48516edc78e21e8d` |
| ZhimoHotwords-0.7.1-alpha10.apk | `506cee582a30019a224151bfbc07dcdac8ca795c65ca74b898d7ff0505aba2e3` |

[上一版验证记录](https://github.com/rickcen01/ZhimoIME/blob/v0.7.0-alpha09/docs/VERIFICATION.md) 保存了布局、触摸及剪贴板的历史测试。
