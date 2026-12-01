# 知墨安卓 0.5.0-alpha07 验证记录

## 安装包和覆盖升级

键盘与更新器沿用已发布版本的同一证书，证书 SHA-256 为 `7255659277844f8204003c4c479f2d4c1131c969f97191eff61d61445c43dc31`。键盘主包请求权限为零，内置词库与两个 GRU 模型的摘要已校验，ARM64 与 x86_64 原生库通过 16 KB 对齐检查。[APK 审计](apk-audit.json)

| 安装包 | SHA-256 |
|---|---|
| ZhimoIME-0.5.0-alpha07.apk | `301830b7f522cfa05a3f5a16d07837e8bf629db722577d4d9cb33c537529df6f` |
| ZhimoHotwords-0.5.0-alpha07.apk | `9f452d4c94ad1fecda978a147e5c5ee1a960a24399d6318bac3471775501022b` |

在 Android 8 先安装 GitHub 发布的 0.4.0-alpha06 主包，写入测试词条、别名、选用次数、置顶标志与输入偏好，再覆盖安装本版并继续读写。[旧版覆盖升级记录](upgrade-0.5.0-alpha07.json)

在 Android 8 和 Android 15 上，两套安装包均经系统安装确认完成更新。使用本地测试源分别验证了更新提示、拒绝损坏下载、取消后重试与连续安装两个组件。[Android 8 更新](software-update-0.5.0-alpha07-emulator-5582-loopback.json) · [Android 15 更新](software-update-0.5.0-alpha07-emulator-5580-loopback.json)

公开发布后，在 Android 8 和 Android 15 上分别从已校验的 GitHub 原版 0.4.0-alpha06 键盘和更新器出发，点击主页的「软件更新」。两台模拟器均从 GitHub 公开更新源下载并经 Android 系统确认安装两个 0.5.0-alpha07 包，取消一次安装后也可重试。安装完成后重新打开更新页，两台均显示当前版本 0.5.0-alpha07 和「已是最新版本」。[Android 8 公网实测](software-update-0.5.0-alpha07-emulator-5582-github.json) · [Android 15 公网实测](software-update-0.5.0-alpha07-emulator-5580-github.json)

独立更新器实测下载到 17 条公开热词。在模拟器打开飞行模式后，在真实输入框从本地候选上屏，随后验证了 Android 定时任务刷新。[公开热词与离线上屏](live-hotwords-0.5.0-alpha07.json)

## 真实输入框与离线存储

| 系统 | 引擎与存储断言 | 输入场景 | 光标切换 | 手势与编辑 | 预设切换 | 配置文件断言 | 热解码 P50 / P95 |
|---|---:|---:|---:|---:|---:|---:|---|
| [API 26](verification-0.5.0-alpha07-emulator-5582/results.json) | 145 | 41 | 15 | 9 | 21 | 25 | 3 / 7 ms |
| [API 35](verification-0.5.0-alpha07-emulator-5580/results.json) | 145 | 41 | 15 | 9 | 21 | 25 | 5 / 10 ms |

两台模拟器都通过全拼和九键真实按键上屏、输入中切换预设、九键分词与重输、长按符号、选词撤销、密码框和隐身输入的存储审计。Java 核心测试通过 89 项断言。延迟为模拟器内 40 次热调用统计。[核心断言](core-tests-0.5.0-alpha07.txt) · [各套布局与截图](KEYBOARD_DESIGN.md)

在 Android 15 的系统文件选择器里，将自定义字号的微信布局导出至下载目录。切换到讯飞布局后分别取消和确认导入，核对所选预设和字号。还在 320 dp 宽竖屏及相应横屏下检查深色键盘的底部边界，实际使用全拼和九键上屏。[文件往返](verification-0.5.0-alpha07-emulator-5580/documents.json) · [深色窄屏](screenshots/keyboard-dark-narrow.png) · [深色横屏](screenshots/keyboard-dark-landscape.png)

## 配对候选评测

以下 98 条固定样例分别关闭、开启纠错，要求候选文字正确且消耗完整输入。九键误触的正确选项仍常需从候选栏点选。样例用于发现回归。日常准确率、长时间手感与耗电需要额外真机数据。[逐条结果](evaluation-0.5.0-alpha07-emulator-5580.json)

| 输入类别 | 样例数 | 首选命中，关 → 开 | 前五命中，关 → 开 |
|---|---:|---:|---:|
| 正常全拼 | 30 | 29 → 29 | 30 → 30 |
| 简拼 | 6 | 4 → 4 | 5 → 5 |
| 换位与重复 | 10 | 0 → 8 | 0 → 10 |
| 错键替换 | 7 | 0 → 3 | 0 → 7 |
| 漏键 | 7 | 1 → 2 | 2 → 6 |
| 多键 | 5 | 0 → 5 | 0 → 5 |
| 句中误触 | 4 | 0 → 4 | 0 → 4 |
| 九键误触 | 5 | 0 → 0 | 0 → 4 |
| 锁定音节后误触 | 1 | 0 → 0 | 0 → 1 |
| 显式音节边界 | 2 | 2 → 2 | 2 → 2 |
| 正常九宫格 | 15 | 10 → 10 | 15 → 15 |
| 九键锁定音节 | 3 | 3 → 3 | 3 → 3 |
| 会话上下文 | 3 | 2 → 2 | 3 → 3 |

较早版本的小米 15 真机与系统更新记录见[历史验证](https://github.com/rickcen01/ZhimoIME/blob/v0.4.0-alpha05/docs/VERIFICATION.md)。
