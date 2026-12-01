# Android 0.13.0-alpha18 验证

主机端的输入核心测试通过 90 项断言。发行构建复用已编译的输入引擎，APK 审计核对实际权限、两种 ABI、16 KiB 对齐、字典与模型哈希，以及覆盖升级所需的原签名。[核心测试](core-tests-0.13.0-alpha18.txt) · [APK 审计](apk-audit.json)

## 表情管理与输入

通过系统输入法在独立应用的编辑器里轻点表情，分别比对收到的两帧 GIF 和静态 PNG 的原始字节、MIME 和临时授权。只接受 PNG 的编辑器收到 GIF 点按时会留在键盘选择分享。另一组测试由编辑器声明支持 GIF，再主动拒绝，检查键盘提供的后续操作。[Android 8 记录](sticker-tap-0.13.0-alpha18-emulator-5592.json) · [Android 15 记录](sticker-tap-0.13.0-alpha18-emulator-5590.json)

表情管理测试在界面上执行多选、全选、取消确认和清空。在「清空」确认框已经显示后加入一张新图，再确认清空，验证新图仍在。存储测试另外检查一次删除 1,100 条、回滚、文件清理重试及手动重新添加。[管理测试代码](../app/src/androidTest/java/dev/zhimo/ime/StickerManagementChecks.java)

## 动图收录

缓存用例在隔离的 Android 8 和 Android 15 模拟器中运行，由合成应用产生可识别来源的图片文件。测试涵盖系统交付给知墨的字节和权限，不涉及登录微信或抖音，也不能据此判断某个客户端版本的收藏按钮会不会写出共享动图。[Android 图片键盘接口](https://developer.android.com/develop/ui/views/touch-and-input/image-keyboard) · [微信与抖音的收录范围](STICKERS.md)

两端均校验首次新写入的两帧 GIF、完整 WebP、覆写完成的 GIF、去重和撤销授权。测试带错后缀的文件，并排除不完整文件、静态图、开启前的存量和无关来源。首次入库和补写收录在测试里分别计时，期间没有主动打开知墨或调用扫描。Android 8 使用外部缓存目录，Android 15 使用带有来源应用归属的系统图片记录。[Android 8 跨应用记录](sticker-cache-writes-0.13.0-alpha18-emulator-5592.json) · [Android 15 跨应用记录](sticker-cache-writes-0.13.0-alpha18-emulator-5590.json)

Android 15 的权限界面用例从全新应用数据开始，依次验证默认关闭、拒绝、重新授权、重开后保留和主动关闭。[权限测试记录](sticker-cache-permission-0.13.0-alpha18-emulator-5590.json)

既有表情路径的回归覆盖目录授权、目录变化、原件摘要比对、跨应用复制与拖入，以及私人剪贴板对敏感复制的处理。[Android 8 回归](sticker-autocollect-0.13.0-alpha18-emulator-5592.json) · [Android 15 回归](sticker-autocollect-0.13.0-alpha18-emulator-5590.json)

## 从公开版本升级

两台模拟器先安装已发布的 alpha17，然后在知墨主页选择更新源。Android 8 通过 GitHub 升级，Android 15 通过 GitLab 升级。两端均验证取消后可重试、一次系统安装确认即可升级，以及安装后的 APK 与发布文件哈希一致。[GitHub 升级记录](software-update-0.13.0-alpha18-emulator-5592-github.json) · [GitLab 升级记录](software-update-0.13.0-alpha18-emulator-5590-gitlab.json)

上版的目录比较、单张原件导出及从 alpha16 升级的记录见 [alpha17 验证记录](https://github.com/rickcen01/ZhimoIME/blob/ee50b57f64eccad83347d9b54d8dea9d2e88e9ac/docs/VERIFICATION.md)。
