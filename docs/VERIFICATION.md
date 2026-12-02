# Android 0.16.1-alpha24 验证

## 打拼音时的候选栏

在 Android 8 的真实输入框检查六套预设。输入第一个拼音字母、继续输入、展开候选和出现联想时，候选栏都留给选词。九宫格另测首个数字、音节选择和展开。退格清空编码或关闭联想后，空闲工具栏重新出现，盾牌仍可在原位置开关隐身。另检查旧版保存过左端菜单的配置、异步查询尚未返回的空档以及旧词等待替换的状态。[候选与隐身专项](privacy-switch-alpha24-emulator-5592.json)

在合成编辑器重复点选首词「你好」12 次，文本框确认上屏 12 次。点选过程采样的 114 帧中，候选标题区空白 0 帧。反复输入和退格 24 次，采样的 86 帧中候选内容区空白 0 帧。[选词录屏测量](pick-frames-alpha24-emulator-5592.json) · [连续修改录屏测量](edit-frames-alpha24-emulator-5592.json)

![Android 8 模拟器里输入 nihao 的讯飞习惯键盘，首候选在 Q 上方](screenshots/iflytek-candidates-alpha24.png)

## 竖屏高度与按键

讯飞使用用户提供的同分辨率截图。搜狗使用官方安卓 26 键皮肤设计标注，微信、Gboard 和 SwiftKey 使用厂商公开键面的可见尺寸。测试在 Android 15 模拟器上从实际渲染的截图测量键帽与顶部间距，并另测窄屏、横屏和窗口宽度变化。公开图片记录的是特定布局与主题。[原图、量法与各套差异](KEYBOARD_DESIGN.md) · [键帽与窗口测量](profile-geometry-alpha24.json)

同一 1200 × 2670 像素模拟器使用手势导航。下表从输入法顶边量到屏幕底部，包含系统占用的 78 像素。SwiftKey 的整板高度变化很小，顶栏到 Q 键的距离从 154 变为 164 像素。

| 输入习惯 | alpha23 整板高度 | alpha24 整板高度 | alpha24 顶边到 Q 键帽 |
| --- | ---: | ---: | ---: |
| 搜狗 | 982 px | 933 px | 158 px |
| 微信 | 966 px | 1026 px | 220 px |
| Gboard | 933 px | 1011 px | 149 px |
| SwiftKey | 1013 px | 1012 px | 164 px |

切换到三键导航后，系统导航占用 156 像素。Gboard 空格底边到屏幕底端在两种模式下均为 206 像素，已扣除系统自己占用的空间。四套预设在 1200 像素宽时，上表引用的顶栏到 Q 键距离与缩放后的参考值相差均不足 1 像素。在 720 像素宽度也另行核对键帽与底部位置。

## 构建与更新

主机离线输入核心通过 124 项断言，Android 8 引擎和加密记忆通过 192 项。[引擎与记忆实测](verification-0.16.1-alpha24-emulator-5592/engine-vault.txt)

单包提供 ARM64 和 x86_64。[主机测试记录](core-tests-0.16.1-alpha24.txt) · [APK 审计](apk-audit.json) · [更新清单](../updates/android-single.json)

在 Android 8 上选 GitHub、Android 15 上选 GitLab，分别从公开发布的 alpha23 一键升级。两条路径都验证了取消后重试、一次系统安装确认、升级后显示最新版本，以及已安装 APK 的 SHA-256。[GitHub 更新实测](software-update-0.16.1-alpha24-emulator-5592-github.json) · [GitLab 更新实测](software-update-0.16.1-alpha24-emulator-5590-gitlab.json)

上一版的所有文件访问授权、动图字节比对与隐身记忆专项仍可查阅。[alpha23 验证记录](https://github.com/rickcen01/ZhimoIME/blob/6d385887e45e0940f54815480ace8aac98c690a2/docs/VERIFICATION.md)
