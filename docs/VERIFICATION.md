# 知墨安卓 0.6.0-alpha08 验证记录

## 私人剪贴板

两台模拟器均在独立的前台测试应用里先写入系统剪贴板，再执行知墨的私密复制、剪切和粘贴。前台应用读回的仍是它原先写入的文字。它的 UID 与键盘不同，无法读取键盘的剪贴文件，也无法在自己的 Android Keystore 中找到键盘的密钥。[设计及边界](PRIVATE_CLIPBOARD.md)

| 系统 | 加密存储断言 | 覆盖安装后重开 | 真实输入框剪贴场景 |
|---|---:|---:|---:|
| Android 8 | [24](verification-0.6.0-alpha08-emulator-5582/clipboard-store.txt) | [3](verification-0.6.0-alpha08-emulator-5582/clipboard-reopen.txt) | [14](verification-0.6.0-alpha08-emulator-5582/clipboard.txt) |
| Android 15 | [24](verification-0.6.0-alpha08-emulator-5580/clipboard-store.txt) | [3](verification-0.6.0-alpha08-emulator-5580/clipboard-reopen.txt) | [14](verification-0.6.0-alpha08-emulator-5580/clipboard.txt) |

- 存储测试覆盖空格、换行、表情、去重、置顶、条数和字节上限、密文篡改以及手动清空后专用密钥被删除。用人工构造的接近 2 MiB 的记录验证完整读回，超过容量的新增请求保留旧记录。
- 把测试文件的修改时间设为 45 天以前，退出进程，再用同一发布 APK 覆盖安装。重新打开后，测试条目的正文和置顶状态均保留。
- 真实输入框验证手动收存、敏感来源拒收、无被动历史、密码框及隐身禁用、保护窗口标志、无障碍预览隐藏，以及编辑器截短返回选区时原文保留。

## 输入与升级

| 系统 | 引擎与记忆断言 | 输入场景 | 光标切换 | 手势与编辑 | 布局预设 | 配置文件断言 | 热解码 P50 / P95 |
|---|---:|---:|---:|---:|---:|---:|---|
| [API 26](verification-0.6.0-alpha08-emulator-5582/results.json) | 145 | 41 | 15 | 9 | 21 | 25 | 10 / 30 ms |
| [API 35](verification-0.6.0-alpha08-emulator-5580/results.json) | 145 | 41 | 15 | 9 | 21 | 25 | 4 / 9 ms |

两台模拟器均通过六套布局切换、全拼及九键上屏、隐身输入、快速选词与退格。实体键盘英文输入连续八轮执行“输入 abc、退格、输入 z”，在编辑器逐字核对结果。解码延迟为各设备 40 次热调用的模拟器数据。Java 核心测试通过 89 项断言，另在 Android 15 对 98 条固定样例执行纠错开关配对评测。[核心断言](core-tests-0.6.0-alpha08.txt) · [候选评测](evaluation-0.6.0-alpha08-emulator-5580.json)

在 Android 8 从公开的 0.5.0-alpha07 签名 APK 写入词条、选用次数、别名、置顶标志和偏好，覆盖升级后继续读写。Android 8 和 15 还通过本地测试源走完更新器流程，验证了损坏下载拒收、系统安装取消后重试和两个组件更新。[旧版覆盖升级](upgrade-0.6.0-alpha08.json) · [Android 8 更新](software-update-0.6.0-alpha08-emulator-5582-loopback.json) · [Android 15 更新](software-update-0.6.0-alpha08-emulator-5580-loopback.json)

独立更新器实测下载到 18 条公开热词。在模拟器开启飞行模式后，从键盘本地候选上屏，并验证定时刷新。[公开热词实测](live-hotwords-0.6.0-alpha08.json)

公开发布后，在 Android 8 和 15 分别安装 GitHub 原版 0.5.0-alpha07 键盘和更新器，从知墨主页点「软件更新 → 一键更新」。两台设备均从公开更新源下载两个组件，经 Android 安装确认升级至 0.6.0-alpha08。取消后可重试，重新打开更新页可见当前版本和「已是最新版本」。[Android 8 公网实测](software-update-0.6.0-alpha08-emulator-5582-github.json) · [Android 15 公网实测](software-update-0.6.0-alpha08-emulator-5580-github.json)

## 发布包

键盘主包请求权限为零，没有对外分享剪贴内容的 ContentProvider，生产 DEX 中没有系统剪贴板写入或监听调用。两包签名证书 SHA-256 为 `7255659277844f8204003c4c479f2d4c1131c969f97191eff61d61445c43dc31`。已验证模型摘要及两种架构的 16 KB 对齐。[APK 审计](apk-audit.json)

| 安装包 | SHA-256 |
|---|---|
| ZhimoIME-0.6.0-alpha08.apk | `f0144a9a7368a7ec17d8b2e4969d3f9baa85413f16f3224804fc0bee57a83f63` |
| ZhimoHotwords-0.6.0-alpha08.apk | `5658c6120ddfb80abc5c5706c1986253584e281a75fe62197b1c6984b26b7793` |

前一版的深色窄屏与横屏输入、配置文件往返及设备历史见[0.5.0-alpha07 验证记录](https://github.com/rickcen01/ZhimoIME/blob/dbd0b2406ba9/docs/VERIFICATION.md)。
