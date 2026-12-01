# Android 0.10.0-alpha14 验证

本版使用同一份签名 APK 验证 Android 8.0（API 26）和 Android 15（API 35）。完整包名为 `dev.zhimo.ime`，版本号 14。权限、签名和 APK 的 SHA-256 可在构建审计中核对。[安装包审计](apk-audit.json) · [单包版本清单](../updates/android-single.json)

## 私密选区与表情原文件

独立测试应用生成有两帧的 GIF、WebP 和 PNG 动图，通过文件分享、多文件分享及「打开方式」交给知墨。测试样本含错误扩展名与无扩展名。测试从知墨公开的 Android 入口取回文件，逐字节对比，并把实际导出的 ZIP 从 Android 15 转移到 Android 8 后再次核对。[复现脚本](../tools/test_sticker_transfer.py)

文字用例在 Android 原生编辑框长按选中文字，再通过系统菜单保存。另一个用例从文本分享入口保存带换行和表情的文字，随后用键盘粘贴。测试在操作前写入独立的系统剪贴板标记，操作后核对标记内容和时间戳。

Android 15 的原生文字框直接显示「存入知墨」。Android 8 的测试文字框只显示系统「分享」，需要从分享菜单选择知墨。

三个两帧动图在两个系统的文件选择器中均按原文件返回，接收应用无法写入。导入同一 ZIP 两次后，表情库仍只有三个文件。[逐文件 SHA-256](sticker-transfer-0.10.0-alpha14.json) · [Android 8 文件选择记录](verification-0.10.0-alpha14-emulator-5582/sticker-picker.txt) · [Android 15 文件选择记录](verification-0.10.0-alpha14-emulator-5580/sticker-picker.txt)

两条文字保存路径均已验证粘贴结果和系统剪贴板标记。[Android 8 选区分享记录](verification-0.10.0-alpha14-emulator-5582/private-intents.txt) · [Android 15 选区记录](verification-0.10.0-alpha14-emulator-5580/private-intents.txt)

测试使用系统文件选择器、系统分享流程以及独立的测试编辑器和接收应用。微信、QQ、抖音、飞书各版本的菜单、附件样式和动画播放表现仍取决于具体客户端。[使用说明](STICKERS.md)

## 键盘回归

两个系统分别通过 145 项引擎与加密库断言、41 个主要输入界面场景，以及九宫格、触摸、候选、六套布局、私人剪贴板和系统副本清除的专项测试。两个结果文件中的 APK 摘要与发布清单一致。[Android 8 记录](verification-0.10.0-alpha14-emulator-5582/results.json) · [Android 15 记录](verification-0.10.0-alpha14-emulator-5580/results.json) · [89 项核心断言](core-tests-0.10.0-alpha14.txt)

## 已发布版本的覆盖升级

两台模拟器先安装公开版 alpha13。Android 8 通过 GitHub、Android 15 通过 GitLab，在知墨内更新到 alpha14。两条路径都验证了取消安装后重试、一次系统安装确认、升级后显示「已是最新版本」，并从设备取回已安装的 APK 核对 SHA-256。[GitHub 实际升级记录](software-update-0.10.0-alpha14-emulator-5582-github.json) · [GitLab 实际升级记录](software-update-0.10.0-alpha14-emulator-5580-gitlab.json)

## 过往验证

上一版本包含 GitLab、GitHub 更新源的失败重试、签名校验、取消安装及公开覆盖升级记录。[alpha13 验证记录](https://gitlab.com/rickcen01/ZhimoIME/-/blob/v0.9.1-alpha13/docs/VERIFICATION.md)
