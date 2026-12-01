# 知墨安卓 0.8.0-alpha11 验证记录

Android 8.0（API 26）与 Android 15（API 35）的独立模拟器安装同一份签名主包。输入、选词及剪贴板测试使用另一个应用的真实输入框。

## 点选候选时的闪动

在同一台 Android 15 模拟器上分别安装 alpha10 和 alpha11，每轮输入 `nihao`、从触屏点「你好」，再从编辑器核对收到的文字。两次均使用 1080 × 2160 px 屏幕，逐帧检查原屏 (129, 1288) 到 (259, 1327) 的组词栏区域，少于 12 个深色像素记为一帧空白。Android 录屏按绘制时机输出，因此两次总采样帧数不同。[复现脚本](../tools/test_candidate_frames.py)

| 实际安装版本 | 采样帧 | 组词栏采样区空白帧 | 成功上屏 |
|---|---:|---:|---:|
| [0.7.1-alpha10](pick-frames-0.7.1-alpha10.json) | 226 | 12 | 12 / 12 |
| [0.8.0-alpha11](pick-frames-0.8.0-alpha11.json) | 190 | 0 | 12 / 12 |

![点选后的一帧，左为旧版短暂切回工具栏，右为新版保留候选行](screenshots/pick-transition-alpha11.png)

在知墨、讯飞、搜狗、微信、Gboard、SwiftKey 六套习惯中分别点选，检查编辑器收到「你好」且键盘随后显示联想。这里测量的是输入事件、编辑器结果和画面。马达强度、扬声器音量和长时间打字的感受仍需在具体手机上判断。[Android 8](verification-0.8.0-alpha11-emulator-5582/candidate-profiles.txt) · [Android 15](verification-0.8.0-alpha11-emulator-5580/candidate-profiles.txt) · [六套习惯的组词界面](screenshots/composing-profiles-alpha11.png)

## 输入与私人剪贴板

| 系统 | 引擎和记忆 | 输入框与界面 | 触摸 | 组词与符号 | 布局切换 | 私人剪贴板 | 自动收存 | 收存后清除 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| [Android 8.0](verification-0.8.0-alpha11-emulator-5582/results.json) | 145 | 41 | 15 | 14 | 21 | 14 | 8 | 8 |
| [Android 15](verification-0.8.0-alpha11-emulator-5580/results.json) | 145 | 41 | 15 | 14 | 21 | 14 | 8 | 8 |

开启一次「自动收存」后，前台测试应用在键盘收起时复制普通文字，再打开私人剪贴板可见该条目。分别检查保留系统粘贴、收存后清除副本、跳过敏感标记、密码框与隐身时暂停，以及关闭开关后停止收存。通过文字选择菜单直接保存时，前台测试应用读到的系统剪贴板仍是原来的内容。普通复制到清除之间，其他有权限的应用仍可能读取原文。[Android 8 自动收存](verification-0.8.0-alpha11-emulator-5582/auto-clip.txt) · [Android 15 清除副本](verification-0.8.0-alpha11-emulator-5580/auto-clear.txt) · [Android 剪贴板访问规则](https://developer.android.com/about/versions/10/privacy/changes#clipboard-data)

两台系统各验证 24 项加密存储操作、3 项覆盖重开和 15 个编辑器光标切换场景。前台应用以不同 UID 运行，无法读取知墨的剪贴文件和 Keystore 密钥。Android 8 从 alpha10 覆盖升级后，原有词条、输入偏好、剪贴正文与置顶状态都可继续使用。[存储验证](verification-0.8.0-alpha11-emulator-5580/clipboard-store.txt) · [跨应用界面](verification-0.8.0-alpha11-emulator-5580/clipboard.txt) · [旧版覆盖升级](upgrade-0.8.0-alpha11.json)

核心 Java 测试通过 89 项断言。Android 15 执行了 98 条既有候选配对样例，主包从公开源取得 20 条热词，在飞行模式下选词上屏，恢复网络后完成系统调度的刷新。[核心测试](core-tests-0.8.0-alpha11.txt) · [逐条候选](evaluation-0.8.0-alpha11-emulator-5580.json) · [热词与离线上屏](live-hotwords-0.8.0-alpha11.json)

## 单 APK 更新

在两台模拟器上从较低版本的单包测试客户端进入「软件更新」。本地测试源先返回损坏 APK，客户端校验失败。取消一次系统安装后再试，实际发行主包覆盖成功，都只需一次系统安装确认。首次允许安装此来源由 Android 单独询问。随后通过包管理器核对设备中只装了知墨主包。[Android 8](software-update-0.8.0-alpha11-emulator-5582-loopback.json) · [Android 15](software-update-0.8.0-alpha11-emulator-5580-loopback.json)

发行公开后，在 Android 15 用较低版本的单包测试客户端，直接通过 GitHub HTTPS 检查、下载并覆盖安装公开的签名主包。一次系统安装确认完成升级，重开应用显示「已是最新版本」。Android 8 另安装实际发布过的 alpha10 主包和更新器，从它原有的按钮升级。旧客户端依次安装新主包和最后一次迁移包，出现两次确认，重开的是已内置更新的知墨。alpha10 用户从发布页直接覆盖主包即可跳过这段旧流程。两条路径均验证了取消后重试。[Android 15 公开单包更新](software-update-0.8.0-alpha11-emulator-5580-github.json) · [Android 8 真实旧版迁移](software-update-0.8.0-alpha11-emulator-5582-github.json)

主包 SHA-256 为 `5a619e5961dc94d573edaee41dc610bcbe769c3c5064638f442cb5f1a75af78a`，沿用旧版证书。审计检查了四项权限、禁用备份、无导出内容提供器、联网代码对输入及剪贴接口的依赖限制、模型摘要，以及两个 ABI 的 16 KB 对齐。[APK 审计](apk-audit.json) · [单包更新清单](../updates/android-single.json) · [上一版验证记录](https://github.com/rickcen01/ZhimoIME/blob/v0.7.1-alpha10/docs/VERIFICATION.md)
