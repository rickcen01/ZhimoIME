# 知墨安卓 0.9.0-alpha12 验证记录

Android 8.0（API 26）和 Android 15（API 35）的独立模拟器使用同一份签名 APK。输入、剪贴和图片接收用不同 UID 的测试应用操作真实 Android 编辑器。主包 SHA-256 为 `7ff8c63043ede25aa8c7cbeed5ccf76f3a1e387c0bedc94f852a9edd1e3ef824`。[APK 审计](apk-audit.json)

## 表情包与跨设备迁移

在 Android 15，把含两帧的 GIF 从另一个应用通过系统分享接口添加到本机库。一个声明支持 GIF 的编辑器在取得临时授权后读到了完整原图；测试应用仅知道表情 URI、还没取得授权时，Android 拒绝读取。用纯文字输入框点选同一张图，系统打开分享面板，点选其中的测试接收方，它也读到了与原图逐字节相同的 GIF。[直接发送和权限检查](verification-0.9.0-alpha12-emulator-5580/daily-media.txt) · [系统分享接收](verification-0.9.0-alpha12-emulator-5580/sticker-share-fallback.txt)

在 Android 8 也通过实际系统文件选择器从下载目录添加图片、导出 ZIP，然后从图库删除图片，再用「导入 ZIP」恢复。文件名及原始字节都保留。[系统文件选择器记录](sticker-picker-0.9.0-alpha12.json)

从第一台设备导出图库 ZIP，将实际文件移到 Android 8，导入两遍，确认重复图片被跳过。第二台设备从键盘向独立编辑器提交，还原的 GIF 与原文件逐字节一致。测试覆盖 Android 接口和本地迁移。微信、QQ、抖音、飞书不同版本的聊天框和账号收藏仍需真机验证。[跨设备摘要](sticker-transfer-0.9.0-alpha12.json) · [导入与查重](verification-0.9.0-alpha12-emulator-5582/sticker-import.txt) · [第二台设备接收原图](verification-0.9.0-alpha12-emulator-5582/transferred-media.txt) · [复现脚本](../tools/test_sticker_transfer.py)

## 键盘与联想

两台设备都用真实触摸点选「你好」，再点「关闭联想」。编辑器保留完整的「你好」。依次切换六种输入习惯，读取实际键帽和候选的屏幕坐标，六种默认排法都让 Q 的中心位于首候选下方。英文单击 Shift 后连续输入大写，再点恢复。数字面板输入 `120` 上屏为 `120`。0 与 2、5、8 同列，侧边退格、符号和返回可见。[键盘验证](verification-0.9.0-alpha12-emulator-5580/daily-keys.txt) · [大小写触摸](verification-0.9.0-alpha12-emulator-5582/ergonomics.txt) · [数字面板截图](screenshots/number-pad-alpha12.png)

| 每台模拟器的回归项目 | Android 8 | Android 15 |
|---|---:|---:|
| 引擎和记忆断言 | 145 | 145 |
| 输入框与界面场景 | 41 | 41 |
| 外部移动光标 / 键盘操作 / 多指与触摸 | 15 / 9 / 15 | 15 / 9 / 15 |
| 组词与符号 / 预设切换 / 布局文件 | 14 / 21 / 29 | 14 / 21 / 29 |
| 新增日常键盘场景 | 8 | 8 |

核心 Java 测试通过 89 项断言。Android 15 执行了 98 条既有候选配对样例，并从公开源取得 20 条热词，在飞行模式下上屏，恢复网络后触发定时刷新。此前专门测量的选词空白帧对照保留在 alpha11 的版本记录中。[Android 8 完整结果](verification-0.9.0-alpha12-emulator-5582/results.json) · [Android 15 完整结果](verification-0.9.0-alpha12-emulator-5580/results.json) · [核心测试](core-tests-0.9.0-alpha12.txt) · [候选样例](evaluation-0.9.0-alpha12-emulator-5580.json) · [联网热词与离线上屏](live-hotwords-0.9.0-alpha12.json) · [上版录屏记录](https://github.com/rickcen01/ZhimoIME/blob/v0.8.0-alpha11/docs/VERIFICATION.md)

## 私人剪贴板

两台设备分别通过 16 项存储断言和 3 项覆盖重开断言。一次保存后的 237 条记录可分页找到，末页 45 条；110 万个汉字的正文能完整取回。另验证置顶、敏感标记、重复条目、取消写入、篡改检测、从相同原文修复损坏密文，以及清空后移除加密库密钥。Android 8 先安装正式 alpha11，写入和置顶旧库条目，再用本版覆盖安装，核对正文、置顶和个人记忆。[存储用例](../app/src/androidTest/java/dev/zhimo/ime/ClipboardChecks.java) · [实包升级](upgrade-0.9.0-alpha12.json)

两台设备分别验证了 14 项私密面板操作，以及保留或清除系统副本的各 8 项场景。前台应用在键盘收起时普通复制，稍后仍可从知墨粘贴。来源标记为敏感的文字、从密码框明确复制的内容都能收存。禁用开关和进入隐身后会暂停。在真实系统复制一份 GIF 附件，加密保存并清除系统副本后，仍能从私人剪贴板发出字节一致的文件。普通复制先到 Android，清除前的读取窗口始终存在。[保留副本](verification-0.9.0-alpha12-emulator-5582/auto-clip.txt) · [清除副本](verification-0.9.0-alpha12-emulator-5580/auto-clear.txt) · [附件粘贴](verification-0.9.0-alpha12-emulator-5580/daily-media.txt) · [平台规则](https://developer.android.com/about/versions/10/privacy/changes#clipboard-data)

## 签名与更新

主包为 37,404,030 字节，沿用 alpha11 签名。审计核对了四项权限、禁用系统备份、媒体提供器未导出且支持单个 URI 的临时授权、网络与输入代码的依赖限制、模型摘要、两种 ABI 的 16 KB 对齐，以及测试代码未随包分发。[APK 审计](apk-audit.json) · [更新清单](../updates/android-single.json)

两台设备分别从较低版本的测试客户端进入「软件更新」，验证损坏下载被拒绝、取消后重试成功、单 APK 覆盖安装只出现一次系统安装确认。首次允许安装此来源由 Android 单独询问。[Android 8 本地测试源](software-update-0.9.0-alpha12-emulator-5582-loopback.json) · [Android 15 本地测试源](software-update-0.9.0-alpha12-emulator-5580-loopback.json)

公开发行后，分别在两台设备安装真实 alpha11，直接通过 GitHub HTTPS 检查和下载。取消一次后重试，均以一次系统安装确认覆盖成功。重开知墨显示「已是最新版本」。通过 Android 包管理器定位两台设备已安装的 APK，再分别取回计算摘要，均与本页顶部的发行 SHA-256 一致。[Android 8 公开升级](software-update-0.9.0-alpha12-emulator-5582-github.json) · [Android 15 公开升级](software-update-0.9.0-alpha12-emulator-5580-github.json)
