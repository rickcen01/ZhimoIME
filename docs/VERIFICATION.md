# Android 0.16.2-alpha25 验证

## 连续退格与声音

在同一台 Android 8 专用模拟器上测量旧版 alpha24，单点一次退格有一次系统音效调用，一次长按删除 11 个字符，也向系统发出了 11 次音效请求。这项计数可以定位代码调用，但无法证明系统最后实际输出了几声。[alpha24 对照记录](delete-feedback-alpha24-as-baseline-emulator-5592.json)

alpha25 的首下使用系统删除音，每次定时连删单独播放一个随包的 32 ms 声音样本。声道使用界面操作音类型，播放采用知墨的按键音量。发行包审计校验样本与源码逐字节相同并以可直接读取的格式打包。[按键反馈实现](../app/src/main/java/dev/zhimo/ime/KeyFeedback.java) · [构建审计](../tools/audit_apk.py) · [离线核心检查](core-tests-0.16.2-alpha25.txt)

在 Android 15 专用模拟器从音频输出接口直接采样。旧版对照中一次长按删了 13 个字符，从波形可分出 11 个脉冲。这台模拟器上仍有声音。手机上整段安静的具体原因需要对应机型的测量。[alpha24 音频对照](delete-render-baseline-alpha24-emulator-5590.json)

在同一台 Android 15 模拟器上测试正式包，单点退格删 1 字，实际输出 1 声。长按删 14 字，音频中分出 14 次独立脉冲。首声为系统删除音，后续 13 声都与随包的 32 ms 波形匹配。关闭知墨按键音后长按删 14 字，输出 0 声。试听保留原始录取电平，截取的是长按后半段的连续短音。[输出测量记录](delete-render-alpha25-emulator-5590.json) · [试听实录](samples/delete-hold-alpha25.wav)

在 Android 8 实际输入框复核单点、连续删除、松手、滑出、取消和删除尚未上屏的拼音。系统静音、关闭系统触摸音、关闭知墨按键音和音量调为零时，长按仍能删除，音效请求和本地音轨启动均为零。样本未就绪时，也单独验证了一次系统删除音回退。[手势、静音与回退记录](delete-feedback-alpha25-emulator-5592.json)

## 覆盖更新

Android 8 选 GitHub，Android 15 选 GitLab，分别从公开版 alpha24 升到 alpha25。两个来源均核对了取消后重试、一次系统安装确认、版本显示以及安装后 APK 的 SHA-256。[GitHub 一键更新](software-update-0.16.2-alpha25-emulator-5592-github.json) · [GitLab 一键更新](software-update-0.16.2-alpha25-emulator-5590-gitlab.json)

## 以前的验证

六套键盘的候选栏、各厂商参考高度、原版对照图和逐帧录屏在 alpha24 归档中。alpha23 另有动图授权、收录和隐身词库的实测。[alpha24 键盘与候选栏](https://github.com/rickcen01/ZhimoIME/blob/0b9e521805ff94083754d1e5748dc9ac27bc0c59/docs/VERIFICATION.md) · [alpha23 动图与隐身](https://github.com/rickcen01/ZhimoIME/blob/6d385887e45e0940f54815480ace8aac98c690a2/docs/VERIFICATION.md)
