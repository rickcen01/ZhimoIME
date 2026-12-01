# 知墨安卓 0.7.0-alpha09 验证记录

在独立的 Android 8.0（API 26）与 Android 15（API 35）x86_64 模拟器安装发行签名的主包，用前台测试应用的 Android 输入框接收上屏文字。下列两次完整回归使用与更新清单相同的主包 SHA-256。[界面前后实图](screenshots/keyboard-before-after.png) · [六套输入习惯](screenshots/keyboard-profiles.png)

## 键盘、手势与候选

| 系统 | 引擎及记忆断言 | 输入场景 | 光标切换 | 手势和编辑 | 新增触摸与字段场景 | 预设切换 | 布局文件断言 |
|---|---:|---:|---:|---:|---:|---:|---:|
| [Android 8](verification-0.7.0-alpha09-emulator-5582/results.json) | 145 | 41 | 15 | 9 | 15 | 21 | 25 |
| [Android 15](verification-0.7.0-alpha09-emulator-5580/results.json) | 145 | 41 | 15 | 9 | 15 | 21 | 25 |

- 给两个指针分别注入按下、移动和抬起事件，连续五次让后按的手指先抬起，编辑器逐字核对输出顺序。另测字母与空格重叠、单次 Shift 后的两指输入、A/L 最外侧、边界抖动、滑向邻键以及取消事件。[Android 8 触摸记录](verification-0.7.0-alpha09-emulator-5582/touch.txt) · [Android 15 触摸记录](verification-0.7.0-alpha09-emulator-5580/touch.txt)
- 九键上滑输入数字后，继续轻点九键组出「你好」。符号分类、邮箱、网址、带符号小数与电话号码逐项核对编辑器收到的实际字符。截屏采样检查工具栏、空格、退格和动作键确实画出了图形。[九宫格](screenshots/keyboard-t9.png) · [分类符号](screenshots/keyboard-symbols.png)
- 记录输入首字母前后字母键的上边界和工具按钮中心坐标。在默认竖屏，首排位置在 Android 8 为 1556 → 1556 px，在 Android 15 为 1430 → 1430 px。Android 15 另以 420 dpi 分别在 840 × 1800 px 和 1800 × 840 px 的深色屏幕上测试全拼、九键及底部导航避让。[Android 8 输入记录](verification-0.7.0-alpha09-emulator-5582/ime-ui.txt) · [Android 15 输入记录](verification-0.7.0-alpha09-emulator-5580/ime-ui.txt) · [窄屏与横屏](verification-0.7.0-alpha09-emulator-5580/viewport.json)
- 本机 Java 核心回归通过 89 项断言，Android 15 另用 98 条固定样例配对运行纠错开关。15 条普通九宫格样例中，预期词 10 条排第一、15 条进前五。另有 5 条九键误触样例，开启纠错后 4 条进前五、0 条排第一。日常用词与真实人群准确率需要独立评测。[核心断言](core-tests-0.7.0-alpha09.txt) · [逐条候选与分组结果](evaluation-0.7.0-alpha09-emulator-5580.json)

各模拟器执行 40 次已预热的本地解码。Android 8 的 P50/P95 为 3/7 ms，Android 15 为 10/47 ms。这是本轮共享宿主上的耗时。手机面板触感、双拇指长时间打字的速度及耗电仍待真机测量。[API 26 原始计时](verification-0.7.0-alpha09-emulator-5582/engine-vault.txt) · [API 35 原始计时](verification-0.7.0-alpha09-emulator-5580/engine-vault.txt)

## 私人剪贴板与升级

两台设备的独立前台应用先写入系统剪贴板，再用知墨私密复制、剪切、粘贴。前台应用仍读回自己写入的原文。另覆盖密文篡改、手动置顶、跨进程重开、超过 45 天的模拟记录、敏感输入禁用、选区被宿主截短时保留原文。每台通过 24 项存储断言、3 项覆盖安装后重开断言及 14 个界面场景。[Android 8 剪贴场景](verification-0.7.0-alpha09-emulator-5582/clipboard.txt) · [Android 15 剪贴场景](verification-0.7.0-alpha09-emulator-5580/clipboard.txt) · [私人剪贴板说明](PRIVATE_CLIPBOARD.md)

在 Android 8 安装真实的 0.6.0-alpha08 签名主包，写入词条、别名、选用次数、偏好和置顶剪贴内容，覆盖升级到本版后继续读写。Android 8 和 15 均通过本地测试源的损坏下载拒收、系统安装取消后重试和两个组件升级。[旧版数据升级](upgrade-0.7.0-alpha09.json) · [Android 8 更新器](software-update-0.7.0-alpha09-emulator-5582-loopback.json) · [Android 15 更新器](software-update-0.7.0-alpha09-emulator-5580-loopback.json)

两个签名附件公开后，分别从 GitHub 匿名下载并核对摘要，再更新主分支上的手机更新清单。在 Android 8、15 安装公开的 0.6.0-alpha08 主包和更新器，从主页进入「软件更新 → 一键更新」。两个系统均能取消安装、重试、通过 Android 安装确认升级两个组件。再次打开更新页显示当前版本 0.7.0-alpha09 和「已是最新版本」。[Android 8 公网升级](software-update-0.7.0-alpha09-emulator-5582-github.json) · [Android 15 公网升级](software-update-0.7.0-alpha09-emulator-5580-github.json)

Android 15 上的独立热词更新器下载了 19 条公开热词，随后打开飞行模式，从本地候选在输入框上屏。另清空测试快照，触发 Android 已登记的刷新任务，核对快照重新到达。[公开热词与定时刷新](live-hotwords-0.7.0-alpha09.json)

## 发布包

键盘主包请求权限为零。APK 审计检查了剪贴系统写入及监听调用、ContentProvider、备份开关、离线模型摘要和两种原生架构的 16 KB 对齐。两包沿用同一证书，SHA-256 为 `7255659277844f8204003c4c479f2d4c1131c969f97191eff61d61445c43dc31`。[APK 审计](apk-audit.json)

| 安装包 | SHA-256 |
|---|---|
| ZhimoIME-0.7.0-alpha09.apk | `811eddc3cc8f7ed3abf85ef9e8604f9cffb4b8b8e1d9100fa1871011077d90ca` |
| ZhimoHotwords-0.7.0-alpha09.apk | `7f13512b21f7adb288159f6f9c340ca1d7118ac1b1aaedc2f45e67a2e93c17f1` |

[0.6.0-alpha08 验证记录](https://github.com/rickcen01/ZhimoIME/blob/df656dd1f4783e47a6bafe935d514b08fb1248bd/docs/VERIFICATION.md) 保留了上一版私密剪贴板与公开更新的测试结果。
