# Android 0.15.1-alpha22 验证

## 讯飞习惯的 26 键竖屏布局

同一台手机的两张 1200 × 2670 截图分别提供了旧版知墨与讯飞的浅色键面。用键帽纯色区的外接矩形比较大小和落点。宿主笔记应用的编辑工具条不计入键盘高度。发布包的几何检查使用 Android 15 模拟器、520 dpi、手势导航、默认键盘尺寸和默认系统字号，输入框使用多行文本。原始手机截图仅用于本机测量。

| 项目 | 用户图中的旧知墨 | 用户图中的讯飞 | 知墨 alpha22 |
| --- | ---: | ---: | ---: |
| 键盘上边缘 y | 1659 | 1641 | 1641 |
| Q 键帽顶部 y | 1854 | 1784 | 1784 |
| A 键帽顶部 y | 2039 | 1965 | 1965 |
| Z 键帽顶部 y | 2224 | 2146 | 2146 |
| 空格键帽顶部 y | 2414 | 2327 | 2327 |
| Q 键帽高度 | 167 | 155 | 155 |
| 空格键帽宽度 | 449 | 295 | 296 |

35 个键帽逐一比较，新版每个键帽的左边缘最多相差 1 px，顶边均吻合，宽度最多相差 2 px，高度最多相差 1 px。直接在讯飞原图的 Q、A、Z、回车、逗号、句号中心坐标注入真实触摸，编辑器收到了 `qaz，。`。工具栏和底部自有区域根据系统已经占用的导航空间计算。底部私人剪贴板在隐身时禁用，打开时使用安全窗口。[模拟器实拍键面](screenshots/iflytek-geometry-alpha22.png) · [逐键坐标与视口记录](profile-geometry-alpha22.json) · [重跑工具](../tools/test_profile_geometry.py)

## 其他预设与系统差异

搜狗、微信、Gboard、SwiftKey 各用一张对应产品的安卓 QWERTY 原图，度量普通字母键的宽高、横向键距和纵向行距。尺寸比较以键距为单位。默认主题和语言不同会改变个别键面，例如知墨有本地剪贴板和隐身入口。字体通过设备的 Android 字体栈绘制，系统手势条由 Android 绘制，实际视听触感由手机的字体、扬声器、系统音效主题等共同决定。[原图、来源与比例](KEYBOARD_DESIGN.md)

六套预设的 26 键和九宫格均在实际编辑框中完成输入与选词。在 720 × 1500 窄屏和 1800 × 840 横屏核对了讯飞字母触点。另向同一键盘视图依次分配 400、320、280、400 dp 可用宽度，检查行高、单手布局、组词状态、正在显示的工具面板和符号分页。[视口与尺寸记录](profile-geometry-alpha22.json)

## 连续删除反馈

Android 8 模拟器的专用测试编辑框预置文本。以实际触摸长按退格，同时计数编辑框删掉的字符和输入法主线程发给 Android 音频服务的播放请求。测试通过系统服务跟踪计数。音轨音色和扬声器响度应以具体手机为准。[重跑工具](../tools/test_delete_feedback.py)

同样长按 1.05 秒，两版都删了 11 个字符，旧版请求播放 1 次，新版 11 次。轻点仍为 1 次。松手、取消触摸或向外滑出后，再观察 510 毫秒，字符数与请求数均稳定。分别关闭知墨按键音和系统音效后，两项均删了 11 个字符、请求播放 0 次。[旧版对照](delete-feedback-alpha21-emulator-5592.json) · [新版六种手势及设置](delete-feedback-alpha22-emulator-5592.json)

主机输入核心通过 124 项断言，Android 8 引擎与加密记忆通过 192 项。Android 15 另外实测了 14 项组词、回车及符号操作。[输入核心](core-tests-0.15.1-alpha22.txt) · [引擎与记忆](verification-0.15.1-alpha22-emulator-5592/engine-vault.txt) · [组词与符号](verification-0.15.1-alpha22-emulator-5590/composition-symbols.txt)

## 发布包

APK 包含 ARM64 与 x86_64 引擎。已核对签名证书、权限、模型摘要及 16 KiB 对齐。[APK 审计](apk-audit.json) · [更新清单](../updates/android-single.json) · [上一版拼音纠错的完整验证](https://github.com/rickcen01/ZhimoIME/blob/388c24abb862c87408c6e5ce2b542ad0b34e1cc7/docs/VERIFICATION.md)

Android 8 使用 GitHub，Android 15 使用 GitLab，均从公开 alpha21 在应用内升级至 alpha22。两次测试都验证了取消系统安装后成功重试、只安装一个 APK 以及安装包摘要。[GitHub 更新记录](software-update-0.15.1-alpha22-emulator-5592-github.json) · [GitLab 更新记录](software-update-0.15.1-alpha22-emulator-5590-gitlab.json)
