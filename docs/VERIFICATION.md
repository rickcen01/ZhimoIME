# Android 0.11.0-alpha15 验证

本版新增系统快捷设置磁贴、一次屏幕收录、区域裁剪和离线中英文文字识别。测试使用隔离模拟器和专门的测试应用。测试应用显示两行中英文以及随时间交替的红蓝色块，提供普通窗口与 Android 安全窗口两种模式。

## 屏幕收录与隐私

验证从系统快捷设置开始，经过 Android 的共享授权界面、返回来源、再次打开磁贴、选择区域，最后读取实际输出。PNG 和 GIF 由独立解码器读取颜色、尺寸和帧数。文字用例在保存后检查加密库记录以及系统剪贴板哨兵的时间戳。系统安全窗口用同一可视图案作对照。[端到端脚本](../tools/test_screen_collection.py) · [屏幕收录使用方法](SCREEN_COLLECTION.md)

Android 8 与 Android 15 均从真实系统磁贴完成了五项测试。拒绝授权后没有采集服务运行。允许共享时，裁剪 PNG 包含来源色块，GIF 解码得到 12 帧并包含红蓝两种画面。OCR 识别的屏幕文字可存入遮罩预览的加密条目，系统剪贴板的内容和时间戳保持原样。在同一来源设置 FLAG_SECURE 后，裁剪结果没有来源色块。两个报告记录了被测 APK 摘要及实际导出文件尺寸。[Android 8 实测](screen-collection-0.11.0-alpha15-emulator-5592.json) · [Android 15 实测](screen-collection-0.11.0-alpha15-emulator-5590.json)

## 构建与测试依据

APK 提供 ARM64 与 x86_64 两种 ABI；引擎及中英文识别权重随包提供。构建审计核对签名、实际权限、模型哈希、APK 对齐和原生库 ELF 段对齐。主机测试包括用独立 GIF 解码器验证多帧像素、时序和循环属性。[签名与 APK 审计](apk-audit.json) · [模型与许可证](../third_party/ocr/README.md) · [核心测试](core-tests-0.11.0-alpha15.txt)

上一版本对原文件分享、系统文件选择器、长按选区，以及 GitHub、GitLab 的实际覆盖升级另有记录。[alpha14 验证记录](https://gitlab.com/rickcen01/ZhimoIME/-/blob/279242e/docs/VERIFICATION.md)
