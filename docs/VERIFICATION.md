# Android 0.12.0-alpha16 验证

## 表情原文件与相册自动收录

测试在独立的 Android 8 和 Android 15 模拟器上进行。知墨与测试来源应用各自使用独立的 UID。测试使用双帧 GIF、动态 WebP 和 APNG，通过读取最终入库文件逐字节核对动画。目录测试覆盖两份独立的只读授权、递归读取、部分写入稍后重试、增量跳过、删除和撤销授权。[复现脚本](../tools/test_sticker_autocollect.py)

两个版本均完成复制普通图片、敏感图片只进私人剪贴板、系统副本清除、分享文件后返回、按内容去重，以及两个应用之间的真实拖放。拖放结束后验证了临时读取授权已经释放。[Android 8 记录](sticker-autocollect-0.12.0-alpha16-emulator-5592.json) · [Android 15 记录](sticker-autocollect-0.12.0-alpha16-emulator-5590.json)

Android 15 后台测试由另一个应用向系统相册发布 GIF。表情面板关闭，系统自然触发目录检查，2350 毫秒后第一次收录完成。对输入和输出分别计算的 SHA-256 完全相同。删除表情后再次变更源媒体，文件没有重新进入表情库。[实际相册通知记录](sticker-folder-job-0.12.0-alpha16-emulator-5590.json)

主机端通过 90 项断言。APK 审计核对了签名、随包模型、两种 ABI 和实际权限。本版沿用既有签名与权限；授权相册通过 Android 系统目录选择器读取。[核心回归](core-tests-0.12.0-alpha16.txt) · [发布包审计](apk-audit.json)

上一版的系统屏幕收录、文字识别和升级测试见 [alpha15 验证记录](https://github.com/rickcen01/ZhimoIME/blob/113c7984ad3bc4c532071145fa56677a5f5843ae/docs/VERIFICATION.md)。
