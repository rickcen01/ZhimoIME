# Android 0.29.0-alpha43 验证

[英文与自适应实测脚本](../tools/test_english_touch.py)使用模拟器内的独立编辑器，应用安装后先核对已安装 APK 与本地签名包的 SHA-256。测试从空白触控模型开始，直接注入合成点击，未使用个人聊天或真实打字记录。

| 测试 | Android 8 | Android 15 |
|---|---|---|
| 英文混输、全键、九宫格、隐身、纠正及重置 | [18 项](verification-0.29.0-alpha43-emulator-5592/english-touch.txt) | [19 项](verification-0.29.0-alpha43-emulator-5590/english-touch.txt) |
| 隐藏键盘、删除、九宫格记忆、剪贴板、GIF | [回归结果](daily-regressions-0.29.0-alpha43-emulator-5592.json) | [回归结果](daily-regressions-0.29.0-alpha43-emulator-5590.json) |

- 在两个模拟器上，初始状态下轻点 W 左边缘得到 W。连续两次退格重按 Q 后，相同位置得到 Q，W 中心仍得到 W。密码框和禁止学习的输入框保持初始判定，重置学习后普通输入框也恢复 W。
- 注入三行有规律的偏移后，同次输入期间 Q 的位置不变。切换到下一个编辑器，Q 的按键区域由 106 × 147 px 变为 111 × 152 px。清除校准后对照原始尺寸和纵向位置，并在 Android 15 核实空格底部与系统导航区的边界。该对照只检验校准逻辑，不能据此推断真实打字速度或误触率。
- [277 项核心断言](core-tests-0.29.0-alpha43.txt)覆盖词表、前缀、缺字、换位、候选保序、边界限制、行宽守恒、触控模型持久化等。Android 15 同时检查了 [yiqiam](fast-input-ui-0.29.0-alpha43-emulator-5590.json)、[buchuobuchuo](repeat-input-ui-0.29.0-alpha43-emulator-5590.json) 和 [简拼记忆](short-input-ui-0.29.0-alpha43-emulator-5590.json)。
- 固定上游词表重新生成的离线前缀树与 APK 内文件逐字节一致。安装包审计验证英文词库摘要和发布签名。较 alpha42 未新增权限。

[键盘尺寸和底部导航对照](profile-geometry-0.29.0-alpha43.json)使用空白触控模型。对照 1200 × 2670 的讯飞参考图，原始键帽和默认略宽键帽的键盘顶边均为 1641 px，各行的顶部误差为 0 px。两种设置的最大键宽差分别为 2 px 和 7 px。还检查了 720 × 1500 窄屏和 1800 × 840 横屏的触点、单手模式和窗口缩放。搜狗、微信、Gboard、SwiftKey 四套布局在手势导航与三键导航下的底排均位于导航区上方。

[Android 8 从 GitHub 更新](software-update-0.29.0-alpha43-emulator-5592-github.json) 和 [Android 15 从 GitLab 更新](software-update-0.29.0-alpha43-emulator-5590-gitlab.json) 均从已发布的 alpha42 覆盖至 alpha43，核对了更新提醒、安装取消后重试、单包安装、安装后的摘要和最新版显示。

# Android 0.28.1-alpha42 验证

[重启前后单次复制对照脚本](../tools/test_cold_copy.py) 在独立的测试编辑器中收起键盘，暂时禁止测试输入法读取系统剪贴板，调用 Android 文字选区的复制操作一次。在不切换默认输入法的前提下，用相同签名的同一 APK 覆盖安装，确认进程已重启。恢复读取后打开另一个输入框，检查私人列表、系统副本及粘贴结果。

| 测试环境 | alpha41 | alpha42 |
|---|---|---|
| Android 8 | [第二次复制才入库](cold-copy-0.28.0-alpha41-emulator-5592.json) | [复制一次即可粘贴原文](cold-copy-0.28.1-alpha42-emulator-5592.json) |
| Android 15 | [第二次复制才入库](cold-copy-0.28.0-alpha41-emulator-5590.json) | [复制一次即可粘贴原文](cold-copy-0.28.1-alpha42-emulator-5590.json) |

两台模拟器另外各验证了 8 次隐藏键盘时的常规复制、通知缺失后恢复、拒绝清除后恢复、后续新副本保护和撤销清除开关。[Android 8 剪贴板交付](clipboard-delivery-0.28.1-alpha42-api26.json) · [Android 15 剪贴板交付](clipboard-delivery-0.28.1-alpha42-api35.json) · [核心回归](core-tests-0.28.1-alpha42.txt)

验证保留系统副本时，手动删除私人记录后重启，以及关闭自动收存期间复制后再启用并重启。两种情况下都没有把之前的系统原文加入私人列表。[Android 8 记录](cold-copy-retention-0.28.1-alpha42-emulator-5592.json) · [Android 15 记录](cold-copy-retention-0.28.1-alpha42-emulator-5590.json)

[Android 15 跨应用与隐私回归](first-copy-0.28.1-alpha42-api35.json) 包括复制后切换应用、再次复制相同文字、密码预览遮挡、隐身暂停、系统副本保留与清除。

[Android 8 从 GitHub 更新](software-update-0.28.1-alpha42-emulator-5592-github.json) 和 [Android 15 从 GitLab 更新](software-update-0.28.1-alpha42-emulator-5590-gitlab.json) 均从已发布的 alpha41 覆盖至 alpha42，核对了更新提醒、安装取消后重试、单包安装、安装后的摘要和最新版显示。

# Android 0.28.0-alpha41 验证

在同一台 Android 15 测试模拟器上，用已发布的 alpha40 和本版签名 APK 分别运行测试编辑器。编辑器在读取光标前文字时延迟 220 毫秒，按住退格 1.32 秒，松开后继续观察 1.45 秒。表中是本次运行的计数，具体速度取决于编辑器和设备。

| 编辑操作 | alpha40 | alpha41 |
|---|---|---|
| 「你好」上屏并显示联想后点一次退格 | 你好 | 你 |
| 「你好」上屏后关闭联想 | 你好 | 你好 |
| 慢输入框长按退格，松手时已经删除 | 5 次 | 4 次 |
| 松手后继续删除 | 6 次 | 0 次 |

使用 [日常场景测试脚本](../tools/test_daily_regressions.py) 验证隐藏键盘后重新输入、加密记忆查询、九宫格简拼和混拼上屏、剪贴板重开、显示顺序与表情预览。[Android 15 结果](daily-regressions-0.28.0-alpha41-emulator-5590.json) · [Android 8 结果](daily-regressions-0.28.0-alpha41-emulator-5592.json) · [工具栏和面板切换](toolbar-panels-0.28.0-alpha41-api35.json)

Android 8 在重新绑定输入法时曾出现键盘已显示、UiAutomation 暂时找不到按键的现象。测试编辑器会在等待超时前尝试收起并重新显示一次。最终测试中两台模拟器均能连续通过日常场景。

全键盘回归覆盖 [yiqiam 和 yiqianming](fast-input-ui-0.28.0-alpha41-emulator-5590.json)、[buchuobuchuo 的纠错与原读音](repeat-input-ui-0.28.0-alpha41-emulator-5590.json)、[混拼选词与重开记忆](short-input-ui-0.28.0-alpha41-emulator-5590.json)。[核心测试](core-tests-0.28.0-alpha41.txt) 包含已锁定音节、应用范围与个人简拼排序检查。

Android 15 上隐藏键盘后执行 8 次单次复制，逐条核对收存的原文。观察到复制至系统副本清除耗时 177–658 毫秒。测试也覆盖监听通知缺失、暂时无法清除、系统副本被换成新内容和撤销清除开关。这段时间内系统剪贴板仍可能被其他有权的应用读取。[剪贴板测试记录](clipboard-delivery-0.28.0-alpha41-api35.json)

[18 项表情交付和分享检查](wechat-sticker-0.28.0-alpha41-emulator-5590.json) 使用独立的模拟接收应用。用双帧 GIF 核对了原文件字节、显示名、只读授权，明确拒收时只尝试一次。真实微信如何展示、是否需要人工确认，取决于微信版本和输入框。这次测试没有发送真实微信消息。[Android 8 的当前聊天测试](wechat-current-gif-0.28.0-alpha41-emulator-5592.json) 另外覆盖 6 种输入框响应，包括接收原件、拒收、手动按图片插入和不支持富媒体的纯文字输入框。

在 [Android 8 经 GitHub](software-update-0.28.0-alpha41-emulator-5592-github.json) 和 [Android 15 经 GitLab](software-update-0.28.0-alpha41-emulator-5590-gitlab.json) 两台模拟器上，从已发布的签名 alpha40 直接更新至 alpha41。两端均通过更新提醒、系统安装取消后重试、单包安装一次确认、重开显示最新版及已安装包 SHA-256 核对。

# Android 0.27.0-alpha40 验证

在 Android 8 和 Android 15 上分别安装知墨和测试编辑器。编辑器声明接收 `image/*`、`video/*` 和 `application/*`，与微信 8.0.80 在实机上的声明一致。轻点知墨里的一张双帧 GIF 后，接收端逐字节比对原件，核对显示名、长度和格式，并确认 Android 只授权读取选中的文件。接收端拒绝交付时只收到一次请求，知墨停留在表情面板。在只接收通配图片的编辑框内，手动选择「按图片插入」才提交图片。静态 PNG 与明确接收 `image/gif` 的编辑框也分别核对了原始字节。[Android 8 的六种输入行为](wechat-current-gif-0.27.0-alpha40-emulator-5592.json) · [Android 15 的六种输入行为](wechat-current-gif-0.27.0-alpha40-emulator-5590.json) · [可复现的键盘操作](../tools/test_sticker_tap.py) · [接收端的字节和授权检查](../app/src/androidTest/java/dev/zhimo/ime/QaWeChatEditor.java)

真实微信的旧版图片路径、转发表现和当前会话的系统确认已有单独记录。alpha40 的自动验证使用合成接收端，未在真实会话中确认新文件路径最终显示的消息样式。[微信 8.0.80 的逐项实测](research/sticker-internals-tencent.md#微信聊天输入框实测) · [179 项核心断言](core-tests-0.27.0-alpha40.txt)

另用独立接收器验证了从表情库主动选择微信转发和贴图号的操作。批量分享核对了 GIF 与 PNG 的顺序、单张发送、九张上限，以及十张分两组时返回表情库后的选择状态。[Android 8 的表情分享回归](wechat-sticker-regression-0.27.0-alpha40-emulator-5592.json) · [Android 15 的 18 项微信入口与回归检查](wechat-sticker-0.27.0-alpha40-emulator-5590.json)

两台模拟器分别从 GitHub、GitLab 下载并覆盖更新已签名的 alpha39。两种来源均实测了取消后重试、一次系统安装确认、已安装 APK 摘要校验，以及重新打开时显示 alpha40 已是最新版本。[Android 8 从 GitHub 更新](software-update-0.27.0-alpha40-emulator-5592-github.json) · [Android 15 从 GitLab 更新](software-update-0.27.0-alpha40-emulator-5590-gitlab.json)

# Android 0.26.1-alpha39 验证

在 Android 8 和 Android 15 的专用模拟器上分别安装公开的 alpha38 和本次发布包。键盘保持收起，测试应用保持前台焦点，逐条复制八段带换行和 emoji 的文字。计时从发起复制到来源应用读到公共剪贴板为空，包括本机加密写入与系统清除。两台模拟器均逐字读回了所有正常复制的内容。

| 环境 | 正常复制中位数（旧版） | 正常复制中位数（新版） | 漏报后恢复读取至新版清除 | 恢复写入至新版清除 |
|---|---:|---:|---:|---:|
| Android 8 | 47.5 ms | 112 ms | 374 ms | 2254 ms |
| Android 15 | 207 ms | 164.5 ms | 616 ms | 870 ms |

漏报测试只复制一次，之后恢复知墨的读取资格并停留在原应用。清除重试测试则暂时禁止系统清除，依次复制两段不同的文字再恢复写入。旧版在两台模拟器的两种异常场景中等待 4.5 秒均未自行恢复。新版均自行收存并清除，进程重启后核对了每条原文及条数。正常复制的耗时受模拟器负载影响，两组各八次，Android 8 的这组中位数高于旧版。[Android 8 新版](clipboard-delivery-0.26.1-alpha39-api26.json) · [Android 8 旧版](clipboard-delivery-0.26.0-alpha38-api26.json) · [Android 15 新版](clipboard-delivery-0.26.1-alpha39-api35.json) · [Android 15 旧版](clipboard-delivery-0.26.0-alpha38-api35.json)

还测试了清除前被新文字覆盖、时间戳相同但正文不同、撤销清除授权，以及在最后一次权限检查期间复制新文字。以上情形均保留了较新的系统内容或用户选择保留的副本。[可复现的测试](../tools/test_clipboard_delivery.py)

两台模拟器各通过 31 项首次复制与隐私回归检查，并验证了 19 项加密库写入和重开断言。隐身或关闭自动收存时跨过两个补查周期，系统副本仍保留。图片回归核对了五份文件的原始字节、动画帧数，以及含不可读附件时保留系统副本的行为。输入引擎的 179 项核心断言通过。[Android 8 剪贴板回归](first-copy-0.26.1-alpha39-api26.json) · [Android 15 剪贴板回归](first-copy-0.26.1-alpha39-api35.json) · [图片回归脚本](../tools/test_copied_images.py) · [输入核心断言](core-tests-0.26.1-alpha39.txt)

旧版主页在两台模拟器上都发现了更新。分别从 GitLab 和 GitHub 下载，取消后重试并确认一次系统安装，重新打开知墨显示 alpha39 已是最新版。两个已安装 APK 的摘要均与公开签名包相同。[Android 15 从 GitLab 更新](software-update-0.26.1-alpha39-emulator-5590-gitlab.json) · [Android 8 从 GitHub 更新](software-update-0.26.1-alpha39-emulator-5592-github.json)

# Android 0.26.0-alpha38 验证

核对腾讯签名的微信 8.0.80 安卓安装包，确认「发送给朋友」接受多图分享，客户端对这个入口提示每次最多九张。两套安卓系统使用独立接收应用验证键盘勾选 GIF 和 PNG、取消后重选的顺序、长按预选、空选择和第十张的处理。逐项核对原文件字节、名称、图片类型、文件地址和临时只读授权。只声明单图分享的好友入口不会出现「多选」。[微信的多图分享入口](research/sticker-internals-tencent.md#好友分享多张原图)

在表情库全选十张内容各异的双帧 GIF，取消分组对话框后再次选择。第一组一次收到九张，返回表情库仍保留十张勾选，末组通过单图接口收到最后一张。另回归键盘直接插入、好友单图与贴图号等原有路径。这里验证到跨应用交付，使用测试接收端，真实好友会话的消息展示由微信处理。[Android 8 分享验证](wechat-sticker-0.26.0-alpha38-emulator-5592.json) · [Android 15 分享验证](wechat-sticker-0.26.0-alpha38-emulator-5590.json)

两台模拟器还验证了表情管理的选择与删除、普通输入框的 GIF 和 PNG 插入、拒收后选择分享，以及原文件和图片分享。[Android 8 表情回归](sticker-tap-0.26.0-alpha38-emulator-5592.json) · [Android 15 表情回归](sticker-tap-0.26.0-alpha38-emulator-5590.json) · [179 项核心断言](core-tests-0.26.0-alpha38.txt)

用已发布的 alpha37 分别从 GitLab 和 GitHub 取消后重试，一次系统确认即完成单 APK 升级。重新打开显示 alpha38 已是最新版本，已安装文件的 SHA-256 与公开下载一致。[Android 15 从 GitLab 更新](software-update-0.26.0-alpha38-emulator-5590-gitlab.json) · [Android 8 从 GitHub 更新](software-update-0.26.0-alpha38-emulator-5592-github.json)

# Android 0.25.0-alpha37 验证

核对腾讯分发的微信 Android 8.0.80 安装包，确认「发送给朋友」与「分享为贴图」各自登记的图片分享入口。后者的英文名称是 WeChat Photo Accounts。聊天对方收到的消息样式、能否加入微信表情收藏，仍由微信客户端处理，本次未使用登录账号互发消息。[微信清单、资源与来源](research/sticker-internals-tencent.md#相册的分享为贴图与聊天动图)

Android 8 和 Android 15 分别使用独立测试应用接收同一张双帧 GIF，验证直接插入、微信普通输入框与主动拒收后的好友分享、长按选贴图号、从表情库指定两个入口，以及其他应用、密码框、好友入口停用后的行为。接收端逐字节核对原件、文件名、图片类型及单文件临时只读授权。[Android 8 微信入口](wechat-sticker-0.25.0-alpha37-emulator-5592.json) · [Android 15 微信入口](wechat-sticker-0.25.0-alpha37-emulator-5590.json)

两套系统另行回归普通输入框的 GIF、PNG、格式不匹配、拒收、长按，以及系统面板的图片和原文件分享。[Android 8 表情回归](sticker-tap-0.25.0-alpha37-emulator-5592.json) · [Android 15 表情回归](sticker-tap-0.25.0-alpha37-emulator-5590.json) · [179 项核心断言](core-tests-0.25.0-alpha37.txt)

用已发布的 alpha36 在知墨主页分别选择 GitLab 和 GitHub，取消一次安装后重试。两台模拟器均用一次系统确认完成单 APK 升级，再打开时显示 alpha37 已是最新版本。两份已安装文件的 SHA-256 均与发布包一致。[Android 15 从 GitLab 升级](software-update-0.25.0-alpha37-emulator-5590-gitlab.json) · [Android 8 从 GitHub 升级](software-update-0.25.0-alpha37-emulator-5592-github.json)

# Android 0.24.0-alpha36 验证

Android 8 与 Android 15 的独立测试应用分别通过系统分享面板点选「存入知墨」，发送扩展名为 .bin 的 GIF。两套系统各检查了 24 组单项／多项格式匹配、内容文件的打开方式与网页链接的处理边界。随后转发混合附件、HTML、带网址的说明文字和单独链接，再对照表情库及加密私人剪贴板中的 GIF、内嵌 APNG、PDF、自定义二进制文件、空文件和全部文字，核对原始字节与去重结果。各通过 32 项存储与诊断断言。[Android 8 结果](forward-receive-0.24.0-alpha36-api26.json) · [Android 15 结果](forward-receive-0.24.0-alpha36-api35.json)

同一个接收页连续收到两次转发时，两份都能分别确认。测试还覆盖来源缺少读取授权、只有卡片私有字段、敏感转发不覆盖上一次诊断、主动清除诊断，以及诊断不含合成测试的文件名和正文。测试使用独立应用构造这些情形。[测试入口](../tools/test_copied_images.py) · [179 项核心断言](core-tests-0.24.0-alpha36.txt)

两套系统还回归了原有的选中文字私存、分享文字、自动收录 WebP 后返回来源，以及重复收录去重。系统剪贴板复制的五份图片逐字节一致，帧数为 2、2、2、1、1。

在已发布的 alpha35 上分别选择 GitLab 和 GitHub，通过主页「软件更新」安装 alpha36。两条路径均验证了取消后重试、单 APK 覆盖安装及安装后的最新版本提示，下载摘要与发布包一致。[GitLab 升级](software-update-0.24.0-alpha36-emulator-5590-gitlab.json) · [GitHub 升级](software-update-0.24.0-alpha36-emulator-5592-github.json)

# Android 0.23.0-alpha35 验证

在 Android 8 和 Android 15 的独立模拟器上，用已发布的 alpha34 打开含 2000 条合成记忆的加密库，再覆盖安装 alpha35。通过常用语、自动学习和隐藏纠错的正常写入接口增至 10,003 条。重启后逐页核对全部 ID，验证最早普通词的全拼、简拼、九宫格召回，以及置顶、使用次数、编码别名和应用隔离。管理页实际显示 10,003 条，可以前后翻页并搜索最早的词。[Android 8 容量与迁移](memory-capacity-0.23.0-alpha35-api26.json) · [Android 15 容量与迁移](memory-capacity-0.23.0-alpha35-api35.json)

验证还覆盖了超过旧库 8 MiB 限制的记忆、连续撤销和删除，以及旧文件认证失败后保留原件、恢复有效文件后重试、已经迁移的库不会重复导入。所有测试均使用虚构数据。

两台模拟器分别从已发布的 alpha34 主页选择 GitLab 和 GitHub，完成取消后重试及一次系统安装确认。重新打开均显示最新版本，已安装 APK 的摘要与公开下载一致。[GitLab 一键更新](software-update-0.23.0-alpha35-emulator-5590-gitlab.json) · [GitHub 一键更新](software-update-0.23.0-alpha35-emulator-5592-github.json)

# Android 0.21.0-alpha33 验证

小米 15（Android 17）在同一个试打框分别切换讯飞小米版 8.1.8526 和知墨 alpha32，交替轻点 Q 和退格各三次，再输入 hao 选「好」。讯飞的三类操作都由系统播放预设 7，知墨旧版「标准」的字键和退格播放 THUD，选词播放 CLICK。在同机以触摸用途请求安卓公开的 EFFECT_TICK，系统实际播放了 TICK。设备数字输出录音与试听参照均为 0，无法据此判断外放声音或机械声。测试结束后恢复原输入法和声音设置。[两款输入法的实机对照](haptic-comparison-xiaomi15-alpha32.json) · [效果选择及降级方式](KEYBOARD_DESIGN.md)

在 Android 15 模拟器的 alpha32 设置页选择 40 毫秒后再选「标准」，覆盖安装 alpha33，确认自动切到「轻巧点按」。Q 键、设置预览和成功点选「你好」各播放一次 TICK，基元强度参数均为 0.40。持续退格删掉 11 个字，记录到 6 次轻点，抬指后观察 500 毫秒无新增退格和触感。分别关闭安卓键盘振动和系统触感后，均无新请求。另用 11 个设置用例核对新装、旧版自动长振、手选时长和开关的升级结果。[升级前](light-tap-0.20.0-alpha32-api35.json) · [升级后](light-tap-0.21.0-alpha33-api35.json) · [核心测试](core-tests-0.21.0-alpha33.txt)

在 Android 8 模拟器打开系统触摸音效，知墨选择「轻巧点按」后，字键、候选、符号和连续退格的数字输出峰值均为 0。打开知墨按键音再按 Q，峰值为 4816，选择纯振动后回到 0。Android 15 的落指、双指交错、滑动与取消触摸回归也通过，32 次抬指到编辑器收到字符的中位数为 3 毫秒。[键音录制](vibration-only-0.21.0-alpha33-api26.json) · [触控回归](touch-response-0.21.0-alpha33-api35.json)

Android 15 通过 GitLab、Android 8 通过 GitHub，从旧版知墨的主页「一键更新」覆盖安装本版。两个来源都能在取消后重新安装，只需一次系统安装确认，再打开显示已是最新版本。两个已安装 APK 的 SHA-256 与发行包一致。[GitLab 更新](software-update-0.21.0-alpha33-emulator-5590-gitlab.json) · [GitHub 更新](software-update-0.21.0-alpha33-emulator-5592-github.json)

# Android 0.20.0-alpha32 验证

另在 Android 15 的旧版真实设置页选择「仅选词确认」并关闭「按键轻触反馈」，覆盖安装后重新打开设置页，选项和关闭状态均保留。

在 Android 15 模拟器上，先用公开版 alpha31 选择「强劲短振」并开启键音，实际按 Q 记录到 26 毫秒的脉冲。覆盖安装 alpha32 后，首次按 Q 记录到 60 毫秒。设置页分别选 40、80 和 100 毫秒，试振均使用所选时长。在 100 毫秒档按 Q 和点选「你好」，两者各记录到一次 100 毫秒的脉冲。长按删除 11 字期间记录到 6 次分隔的振动，松手后的 500 毫秒内没有新增振动或退格。分别关闭系统触感和键盘振动后，均无振动请求。记录来自系统振动服务，实际马达的体感取决于设备。[升级前](long-vibration-0.19.1-alpha31-api35.json) · [升级后](long-vibration-0.20.0-alpha32-api35.json)

在 Android 8 模拟器上保持系统触摸音开启，从可正常播放键音的 alpha31 覆盖升级。分别录制按 Q、点选「你好」、通过分类菜单输入符号、长按删除和调整振动时长。这些操作在 alpha32 的数字音频输出峰值均为 0。单独打开按键音后再次按 Q 能录到键音，选择 100 毫秒振动及随后敲键时再次录到 0。[录音测量](vibration-only-0.20.0-alpha32-api26.json) · [核心测试](core-tests-0.20.0-alpha32.txt)

Android 15 使用 GitLab，Android 8 使用 GitHub，分别从上一版主页执行「一键更新」。取消安装后可重试，覆盖安装只需一次系统确认，重新打开显示已是最新版本。两个设备上的已安装 APK 与发行摘要一致。[GitLab 更新](software-update-0.20.0-alpha32-emulator-5590-gitlab.json) · [GitHub 更新](software-update-0.20.0-alpha32-emulator-5592-github.json)

# Android 0.19.1-alpha31 验证

在 Android 8 关闭系统「触摸音效」，用两版公开签名 APK 从知墨的设置页选择「清脆短音」，再回到键盘按 Q。alpha30 没有音频输出，alpha31 当场选音、点「试听按键音」和实际按 Q 均录到清晰波形，PCM16 绝对峰值分别为 4785、4792、4805。系统原声在同一条件下、以及手动关闭知墨按键音后，均录到 0。用旧版设置覆盖升级时，只选过音色的用户按 Q 录到 4799，明确关闭过声音的用户录到 0。数据取自模拟器的数字音频输出。[旧版波形结果](feedback-selection-0.19.0-alpha30-api26.json) · [新版波形与升级结果](feedback-selection-0.19.1-alpha31-api26.json) · [复测脚本](../tools/test_feedback_selection.py)

Android 15 使用两个全新安装的 alpha30 设置状态分别测试覆盖升级。仅在旧版设置里选择「清脆短音」时，旧版的按键音开关仍关闭，覆盖安装 alpha31 后自动开启。在旧版明确开启再关闭按键音时，同样覆盖安装后开关保持关闭。

在 Android 15 专用模拟器上，从知墨触感关闭的状态选择「清脆加强」。alpha30 的开关保持关闭，系统也没有收到试振请求。alpha31 当场开启触感，试振和实际 Q 键各触发一次满幅点击。选择「强劲短振」后，设置预览、Q 键以及点选「你好」各触发一次 26 毫秒的满幅脉冲。关闭系统键盘振动后，按 Q 和点设置预览均未产生请求，设置页提示开启系统触感和键盘振动。以上参数来自安卓振动服务，手机马达的实际振幅需由设备测量。[alpha30 振动记录](haptic-settings-0.19.0-alpha30-api35.json) · [alpha31 振动记录](haptic-settings-0.19.1-alpha31-api35.json)

在 Android 15 采集模拟器输出的 48 kHz 音频。轻点删除 1 个字录到 1 声，长按删除 14 个字录到 14 声，每声均与 APK 内置的退格音匹配。关闭知墨按键音后，长按仍删除 14 个字，录到 0 声。Android 8 上，系统触摸音关闭时连删 11 字，观察到 11 次本地播放。在响铃静音、知墨音量为零、关闭按键音这三种情况下，各删除 11 字，均未发出声音请求。[连续退格波形](delete-render-0.19.1-alpha31-api35.json) · [删除与落指路由记录](delete-feedback-0.19.1-alpha31-api26.json)

两台专用模拟器均从公开签名的 0.19.0-alpha30 打开「一键更新」，在取消系统安装后重试成功，重新打开显示最新版。Android 15 走 GitLab，Android 8 走 GitHub，回读安装包的 SHA-256 均与发行包一致。[GitLab 更新](software-update-0.19.1-alpha31-emulator-5590-gitlab.json) · [GitHub 更新](software-update-0.19.1-alpha31-emulator-5592-github.json)

# Android 0.19.0-alpha30 验证

Android 15 专用模拟器在同一 1080 像素宽的竖屏、讯飞布局和测试程序下对照 alpha29 与 alpha30。下表列出注入相同触摸动作后，编辑器、系统振动服务和截图的观测结果。[旧版记录](touch-response-0.18.2-alpha29-api35.json) · [新版记录](touch-response-0.19.0-alpha30-api35.json)

| 实测项目 | alpha29 | alpha30 |
|---|---:|---:|
| Q 键可见键帽宽度 | 92 px | 96 px，关闭「略宽键帽」后为 92 px |
| 原左右外沿外一像素的两个触点命中数 | 0/2 | 2/2 |
| 键缝与错位行边缘的六个触点命中数 | 6/6 | 6/6 |
| 由 Q 滑向 W，位置更新与第二指按 E 同时送达 | qe | we |
| 逗号、句号、数字 5 发出触感请求 | 抬指 | 落指 |
| 32 次英文轻点，抬指至编辑器收到文字的中位数 / 第 95 百分位 | 6 / 24 ms | 4 / 24 ms |

两个版本各测 32 次的耗时包含模拟器调度和编辑器回调。此次最终测量的中位数降低，两版第 95 百分位相同；先前重复测量的中位数有波动，不能据此推断文字上屏普遍提速。新版在长按逗号、上滑输入副字符和取消触摸时均保留相应行为。模拟马达报告的默认点击为满幅 CLICK 基元，关闭系统键盘振动后没有新振动请求。物理振幅、扬声器和蓝牙音频延迟需要在相应手机上测量。[测试脚本](../tools/test_touch_response.py)

Android 8 使用模拟器输出的 48 kHz 单声道 PCM，按住约 0.21 秒以区分落指和抬指。新版逗号和数字 5 在抬指之前已有波形，候选在成功选词后有确认音；关闭按键音时没有有效波形。单点删除发出一次系统音请求，长按的后续退格逐次启动短音；松开、移出、取消和四种关音情形均经过验证。[旧版音频](typing-feedback-0.18.2-alpha29-api26.json) · [新版音频](typing-feedback-0.19.0-alpha30-api26.json) · [连续删除](delete-feedback-0.19.0-alpha30-api26.json)

同一 Android 8 模拟器和英文字母键先预热一次，保持布局连续短按 8 次，从注入落指到客户机音频出现首个显著波形的中位数为旧版 118.65 ms、新版 95.3 ms。另一个逐项测试中，单独点字母和空格时旧版先出声。以上是不同操作节奏下的客机测量，不能换算为手机的扬声器延迟。[旧版连续短按](typing-warm-0.18.2-alpha29-api26.json) · [新版连续短按](typing-warm-0.19.0-alpha30-api26.json)

切换到「系统原声」后，Q、空格、逗号与数字 5 仅落指、随后取消，各产生一次系统音请求，编辑器保持为空。切回「清脆短音」后，相同手势各启动一次本地音轨。Android 15 上重启知墨后仍保留选择。[系统原声音频](typing-system-tone-0.19.0-alpha30-api26.json) · [音色选择与重启](tone-settings-0.19.0-alpha30-api35.json)

使用上一版公开签名 APK 0.18.2-alpha29，从知墨主页检查更新。Android 15 选择 GitLab，Android 8 选择 GitHub。两个设备均在首次取消安装后成功重试，只需一次安装确认，重开主页显示「已是最新版本」。从两个设备回读已安装的 APK，SHA-256 均为 `ec989d497da568101399e3530d91699d6145f6721832c7c35a089ebe95f03291`。[GitLab 覆盖更新](software-update-0.19.0-alpha30-emulator-5590-gitlab.json) · [GitHub 覆盖更新](software-update-0.19.0-alpha30-emulator-5592-github.json)

# Android 0.18.2-alpha29 验证

在 Android 15 专用模拟器上暂时限制知墨读取系统剪贴板，在独立编辑器按一次系统「复制」后立即切到 Android 设置。恢复读取并回到编辑器，旧版 alpha28 的私人剪贴板仍为空。同一套测试在 alpha29 找回第一次复制的文字。测试分别覆盖保留和清除系统副本、面板已打开时恢复读取、已删除的条目再次打开时仍然消失，以及主动重新复制同样文字后移到最近位置。[旧版复现](first-copy-baseline-0.18.1-alpha28-api35.json) · [新版 Android 15 记录](first-copy-0.18.2-alpha29-api35.json)

在密码框中复制一条未被来源标记敏感的测试文字，切到普通框后才恢复读取。开启敏感收存时，库内只有一条正确的原文，列表预览显示「敏感内容」。关闭自动收存或开启隐身期间复制的文字在恢复后仍保留于系统，私人列表也没有新增。[复测脚本](../tools/test_first_copy.py) · [179 项核心断言](core-tests-0.18.2-alpha29.txt)

同一套 31 项检查也在 Android 8.0 模拟器上全部通过。两台模拟器使用相同的正式 APK 和测试 APK，记录包含每个安装包的 SHA-256。[Android 8 检查](first-copy-0.18.2-alpha29-api26.json) · [发行包审计](apk-audit.json)

从已发布的 alpha28 分别选择 GitHub 和 GitLab，在两台模拟器完成应用内覆盖更新。首次并行访问公开源时遇到网络中断，重试后两边均可下载，经一次系统安装确认更新至 alpha29，已安装 APK 的摘要一致。[Android 8 · GitHub](software-update-0.18.2-alpha29-emulator-5592-github.json) · [Android 15 · GitLab](software-update-0.18.2-alpha29-emulator-5590-gitlab.json)

# Android 0.18.1-alpha28 验证

在 Android 8.0 模拟器中切换知墨、讯飞、搜狗、微信、Gboard 和 SwiftKey 六种输入习惯，分别在同一屏幕坐标点两次表情和私人剪贴板。六种布局均在第二次点击后显示原键盘。打开表情后点编辑可直接切换，在编辑面板用实体按键输入 `n` 后可看到拼音候选。另有 29 项隐私检查通过，包含密码框、禁止个性化输入框以及九宫格候选展开。核心测试的 179 项断言通过。[六种布局和隐私检查](toolbar-panels-0.18.1-alpha28-api26.json) · [核心测试记录](core-tests-0.18.1-alpha28.txt)

Android 15 模拟器通过 20 项面板交互断言。在讯飞习惯、手势导航下，输入 `nihao` 后点底部剪贴板，再点原位置，候选栏重新显示「你好」。另外验证了工具子页与表情包详情的收起行为、重选表情分类，以及进入、直接切走或收起私人剪贴板时的安全窗口标记。[面板实点记录](toolbar-panels-0.18.1-alpha28-api35.json) · [复测脚本](../tools/test_toolbar_panels.py)

使用公开的 alpha27 在 Android 8.0 选择 GitHub、Android 15 选择 GitLab，均能在知墨主页发现新版、取消后重新安装，并通过一次系统确认覆盖更新至 alpha28。两台模拟器上安装的 APK 摘要均与发布清单一致。[GitHub 更新记录](software-update-0.18.1-alpha28-emulator-5592-github.json) · [GitLab 更新记录](software-update-0.18.1-alpha28-emulator-5590-gitlab.json)

# Android 0.18.0-alpha27 验证

## 百万词条规模与资源

从万象的十二张原表筛选、校验汉字与拼音并去重，保留 2,132,740 个不同词语、2,136,698 个词语与读音组合。全拼、首字母和九宫格索引指向同一批记录。17 个下载分片共 137,321,798 字节，解压后的 SQLite 为 312,111,104 字节。正式 APK 中只携带扩展库清单。[来源、逐表计数和摘要](../updates/extended-lexicon.json) · [发行包审计](apk-audit.json)

Android 8 的正式包从公开发布源下载分片。点击暂停后留下一个已校验的 8 MiB 分片；重启进程后继续下载，该分片的修改时间保持不变。再次重启后重新核对整库 SHA-256，查到「白颈长尾雉」。在设置里移除扩展库后，数据库与分片缓存均被清理，原有小词库仍能查到「大语言模型」。[分阶段实测记录](extended-download-0.18.0-alpha27-api26.json)

GitHub 与 GitLab 两端已分别匿名下载全部 17 个分片并核对长度和摘要。用于每周检查扩展词库的工作流也在发布后运行成功。[GitHub 数据发布](https://github.com/rickcen01/ZhimoIME/releases/tag/lexicon-1796024275) · [GitLab 数据标签](https://gitlab.com/rickcen01/ZhimoIME/-/tags/lexicon-1796024275) · [工作流记录](https://github.com/rickcen01/ZhimoIME/actions/runs/46874073167)

## 安卓实际候选

在 Android 15 专用模拟器上，从扩展库固定抽取 48 个同时不在原生单词表与内置社区词库中的词。对同一目标分别输入完整拼音、首个音节全拼加其余首字母、漏键、相邻换位和锁住首音节的九宫格编码。两组均保留基础解码器和 24,000 条精选词库，开启扩展库的一组额外查询磁盘索引。表中统计目标词进入前五的次数。

| 输入方式 | 扩展库关闭 | 扩展库开启 |
|---|---:|---:|
| 全拼 | 29/48 | 47/48 |
| 混拼 | 7/48 | 34/48 |
| 漏一个字母 | 16/48 | 32/48 |
| 相邻换位 | 15/48 | 21/48 |
| 锁住首音节的九宫格 | 18/48 | 47/48 |

在真实编辑框逐键输入 `jiangfyhdcm`，可以点选「江枫渔火对愁眠」并完整上屏。同样的简写在隐身模式下未显示这条扩展词。原有 7 个常用词对照在两组中全部进入前五。[编辑器上屏记录](extended-input-0.18.0-alpha27-api35.json)

该模拟器上打开已安装索引用了 10 ms。两个补充词库合计查询耗时中位数 1.579 ms、P95 5.258 ms，计时排除了原生解码与绘制。抽样专门覆盖旧词表缺口；日常输入的命中率取决于实际语料。[逐项原始排名及耗时](extended-ranking-0.18.0-alpha27-api35.json) · [可复现测评](../tools/evaluate_community_lexicon.py) · [179 项离线回归](core-tests-0.18.0-alpha27.txt)

## 单包覆盖升级

Android 8 通过 GitHub、Android 15 通过 GitLab，分别从已发布的 alpha26 升至 alpha27。两次都验证了取消后重新安装、一次系统安装确认、界面上的新版本号与安装后文件的 SHA-256。[GitHub 实测](software-update-0.18.0-alpha27-emulator-5592-github.json) · [GitLab 实测](software-update-0.18.0-alpha27-emulator-5590-gitlab.json)

## Android 0.17.0-alpha26 验证

## 词库更新与离线输入

正式包内的万象快照有 24,000 条读音记录，压缩后 275,927 字节。构建审计核对清单、词包 SHA-256 和 APK 签名。Android 8 专用模拟器实测从包内读索引、安装模拟新版、重启读回、拒绝重复版本、保留有效版本，以及磁盘缓存损坏后恢复随包词表。离线核心通过 170 项断言，Android 解码与记忆库通过 192 项断言。[词包清单](../updates/community-lexicon.json) · [打包审计](apk-audit.json) · [更新存储验证代码](../app/src/androidTest/java/dev/zhimo/ime/CommunityStorageCheck.java) · [Android 解码与记忆记录](verification-0.17.0-alpha26-emulator-5592/engine-vault.txt)

Android 15 专用模拟器从公开归档下载抖音榜单，再开启飞行模式。输入 `weizhe` 后，点选带「热榜」标记的第三候选，实际写入「为这口中国味道打call」。相同按键在隐身模式和宿主声明禁止学习的字段中均未显示热榜候选。[实测记录](live-hotwords-0.17.0-alpha26.json) · [测试程序](../tools/test_live_hotwords.py)

## 社区词候选排名

从词包里抽取原生词表没有单独收录的 48 条读音，种子固定为 20261202。对每条读音生成全拼、首音节全拼加其余首拼、中间少一个字母、相邻两字母换位。在 Android 15 的同一份原生解码结果上比较叠加社区词库前后，使用空上下文和空历史。

| 输入方式 | 原先目标词进入前五 | 启用后进入前五 |
|---|---:|---:|
| 全拼 | 45/48 | 48/48 |
| 混拼 | 25/48 | 45/48 |
| 漏一个字母 | 26/48 | 38/48 |
| 相邻字母换位 | 34/48 | 38/48 |

输入 `chengxsf` 得到「成像算法」、`shadni` 得到「闪迪」，两者从完整候选列表里缺席升至第四。Android 8 的真实编辑框也验证了 `chengxsf`：隐身时展开列表未见「成像算法」，退出隐身后逐键输入，点选后编辑框收到完整文字。另一组 7 个常用对照在两种配置下都进前五。这组实验衡量指定词库缺口的召回能力。索引就绪后，额外匹配时间的中位数为 0.273 ms，P95 为 1.699 ms，仅统计社区词库层。[真实输入框记录](community-input-ui-0.17.0-alpha26-emulator-5592.json) · [逐条排名和方法](community-ranking-0.17.0-alpha26-api35.json) · [复现实验](../tools/evaluate_community_lexicon.py)

## 双源词库下载

Android 15 实际从 GitHub 和 GitLab 分别匿名取回清单与词包。两次都通过客户端大小、SHA-256 和 24,000 条记录的读取校验。发布后在 GitHub 运行了每周检查所用的同一工作流，执行成功。[工作流运行记录](https://github.com/rickcen01/ZhimoIME/actions/runs/46870108239)

Android 8 经 GitHub、Android 15 经 GitLab，从公开 alpha25 一键覆盖更新到 alpha26。两次均验证系统安装确认、取消后重试、新版本显示与安装后 APK 摘要。[GitHub 覆盖安装](software-update-0.17.0-alpha26-emulator-5592-github.json) · [GitLab 覆盖安装](software-update-0.17.0-alpha26-emulator-5590-gitlab.json)

## Android 0.16.2-alpha25 验证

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
