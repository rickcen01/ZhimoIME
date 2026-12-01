# Android 0.12.1-alpha17 验证

专项验证使用知墨的隔离模拟器和合成的动图。测试来源包括系统文件选择器中可见的共享目录，以及测试 APK 提供的临时只读目录。各平台内部「添加到表情」对设备文件的实际影响不属于这些测试的结论。

使用知墨时可以在[表情指南](STICKERS.md)查找路径与导出按钮。目录比较与自动收录测试脚本覆盖无后缀文件、误报的 MIME 类型、旧文件与新增动图区分、撤销授权；界面脚本逐字节比对原始 GIF 和从系统文件选择器导出的副本。[目录比较与回归脚本](../tools/test_sticker_autocollect.py) · [文件选择器界面测试](../tools/test_sticker_path_ui.py)

目录比较按实际文件摘要核对内容，覆盖文件大小相同、没有修改时间却被原地替换的情况。专项测试也验证了非平台提供方使用不透明文档 ID 时只展示目录名、临时授权撤销和隐身时停止。Android 8 的回归另包含默认输入法复制文件、分享后返回、跨应用拖入及原件字节核对。

Android 15 的系统文件选择器实测中，独立写入程序创建了一张无后缀双帧 GIF。知墨显示了共享存储的绝对路径，新授权子目录后，随后写入的第二张 GIF 在打开表情库时自动入库。首张动图经界面导出，与原文件的 SHA-256 一致。[界面测试记录](sticker-path-ui-0.12.1-alpha17-emulator-5590.json) · [Android 8 回归](sticker-autocollect-0.12.1-alpha17-emulator-5592.json) · [Android 15 回归](sticker-autocollect-0.12.1-alpha17-emulator-5590.json)

主机端核心测试通过 90 项断言。APK 审计核对签名、随包模型、实际权限、原生库和安装包对齐。本版使用系统目录授权，无需申请读取全部图片或管理所有文件的权限。[核心测试](core-tests-0.12.1-alpha17.txt) · [安装包审计](apk-audit.json)

两台隔离模拟器先安装已发布的 alpha16，再通过知墨主页从公开更新源下载。Android 8 使用 GitHub，Android 15 使用 GitLab。两端都能在取消后重试，用一次系统安装确认升级到 alpha17，重开后显示已是最新版本。测试比对了已安装 APK 与发布文件的 SHA-256。[GitHub 升级记录](software-update-0.12.1-alpha17-emulator-5592-github.json) · [GitLab 升级记录](software-update-0.12.1-alpha17-emulator-5590-gitlab.json)

上一版自动收录、后台系统相册通知和两站升级的实测数据见[alpha16 验证记录](https://github.com/rickcen01/ZhimoIME/blob/5b2da8577c0a80ff98de3fd010da8746a1ba817d/docs/VERIFICATION.md)。
