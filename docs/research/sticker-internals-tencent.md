# 微信和 QQ 怎样把一张动图加入自己的表情面板

聊天里已有一张会动的表情。长按并点「添加到表情」后，最明确的变化是下次打开这个账号的表情面板，就能再选中它。要解释这一步，可以分别看组成动画的素材、面板里供人辨认的预览，以及「这个用户添加过这张表情」的记录。

## 微信

微信《隐私保护指引》第 1.27 条分别列出表情的图片内容、添加记录和使用记录。腾讯的一份专利给出了可对照的界面示例。在聊天中选择一张已有的表情并添加，面板便多出一个与它对应的缩略图。以后选中那个格子，聊天窗口可以展示对应的动态表情。以这个模型解释按钮，添加建立了从个人面板到那份素材的关联。预览里的一帧并不足以还原动画。[微信隐私保护指引](https://weixin.qq.com/cgi-bin/readtemplate?lang=zh_CN&s=privacy&t=weixin_agreement) · [腾讯专利 CN111464430B，第 0130 段及图 5a](https://patents.google.com/patent/CN111464430B/zh)

素材也有不同形式。微信表情开放平台要求专辑作者提交聊天中展示的表情图，动图采用 GIF，整套专辑另有 PNG 格式的聊天面板图标。专辑图标代表一整套。私人聊天中点「添加」时是否复制原字节、重新编码或复用已有资源，投稿规范没有规定。另一份腾讯专利还举过跨端实例。终端将**用户生成的动态表情**关联微信号存到服务器，同一账号换设备后可以拉取。该实施例适用于用户生成的表情。[微信表情制作规范](https://sticker.weixin.qq.com/cgi-bin/mmemoticon-bin/readtemplate?t=guide/index.html#/makingSpecifications) · [腾讯专利 CN109120866B，第 0091 段](https://patents.google.com/patent/CN109120866B/zh)

**下次从哪里加载。** 微信 Android 6.0.2 的正式版本说明确认自定义表情能同步到新设备，微信 Windows 1.2 的说明也确认电脑可以发送手机上收藏的表情。微信团队后来还确认，在 Weixin 转 WeChat 的特定账号迁移中，收藏的表情可以随账号迁移。这些材料证实微信有自己的同步机制。当前 Android 客户端在同一部手机上重开面板时先查哪份缓存、何时向服务器取图，以及取到的是否与最初发送者的文件逐字节相同，仍无公开结论。[Android 版本说明](https://oper.my-qcloud.com/cgi-bin/readtemplate?lang=zh_CN&t=page/faq/android/android_602) · [Windows 版本说明](https://oper.my-qcloud.com/cgi-bin/readtemplate?lang=zh_CN&t=page/faq/win/win_12) · [微信团队关于账号迁移的说明](https://www.linkedin.com/posts/teamwechat_wechat-weixin-usersupport-activity-7214899430573920256-0K80)

腾讯在 WO2024087533A1 中给了一个更细的实现例子。同步账号收藏时，客户端可以取得缩略图、动画和原图三种资源。对于好友授权共享的表情，面板可以先加载缩略图，等用户选中发送时再取其余资源。这说明同一个面板条目可能对应多份素材。该专利描述的是一个设计方案，不能确定现行微信在长按添加时采用了其中哪条分支。[腾讯专利的表情同步与按需下载实施例](https://patents.google.com/patent/WO2024087533A1/en)

**知墨能收到什么。** 核对腾讯发布的 Android OpenSDK 6.8.40 公开 API，`WXEmojiObject` 接受调用方提供的素材字节或路径，`WXSceneFavorite` 是把调用方的消息发往微信「收藏」的目标场景。公开索引中未找到普通应用订阅个人「添加到表情」或读取个人表情列表及原件的接口。[腾讯发布的 SDK](https://central.sonatype.com/artifact/com.tencent.mm.opensdk/wechat-sdk-android/6.8.40) · [该版本完整 API 文档包](https://repo.maven.apache.org/maven2/com/tencent/mm/opensdk/wechat-sdk-android/6.8.40/wechat-sdk-android-6.8.40-javadoc.jar)

### 安卓用户和开发者实际记录的目录

| 版本或记录时间 | 教程中的位置 | 作者验证到了哪一步 |
| --- | --- | --- |
| 微信 5.0.1，2013 年 | `/sdcard/Tencent/MicroMsg/<账号目录>/emoji/` | 作者在 SD 卡的这个目录找到可用文件管理器查看的表情动画。没有记录聊天长按添加前后的文件差异。[原作者的备份记录](https://apk.tw/thread-362370-1-1.html) |
| 微信 6.3.5，2015 年 | `MicroMsg/<账号目录>/emoji/` | 作者识别出了目录中的无后缀图片，在微信内从相册手动添加数张收藏表情后又复制、比较了一次目录，没有发现新增图片。测试入口是相册，未测长按聊天里的动图。[cphilo 的前后对照](https://v2ex.com/t/230682) |
| 安卓清理工具，2020 年 | `/sdcard/Android/data/com.tencent.mm/MicroMsg/<账号目录>/emoji/` | 这个版本的源码在该树查找表情，并单独处理面板和封面文件。工具没有标出被测微信版本。[固定提交中的目录定义](https://github.com/balgron/android-module-wechat-clean/blob/887e241d6bb37ad4d4c08087d4065ae9e163bc7a/sdk/src/main/java/com/ms/module/impl/wechat/clear/WeChatClearCoreUtils.java#L226-L258) |
| 2025 年 4 月的安卓实机记录 | `/data/data/com.tencent.mm/MicroMsg/<账号目录>/emoji/` | arctan01 在视频简介中把它列为微信私有表情目录，并将所见文件标为已加密。公开简介未标注微信版本，也未核对添加动作和新增文件是否一一对应。[作者的存储位置记录](https://www.bilibili.com/video/BV1XERRYDEg4/) |

文件格式也影响“拿到原 GIF”的判断。安卓工具作者在版本说明中记录了微信的 `wxgf` 动画，需要解码后重新编码才能导出 GIF。这样的 GIF 可以播放，但无法据此保证字节与发件人的原文件一致。[作者的格式处理记录](https://github.com/zsyo/WXCacheViewer/releases/tag/v0.3.0)

## 手机 QQ

早期手机 QQ 的作者实操图解展示了完整的操作。用户从聊天中选定图片添加，再打开聊天表情面板的收藏分组，就能找到刚才的图并再次选用。腾讯的 QQ 会员页面还说明，这个列表有账号容量规则，会员到期后超出普通额度的条目会冻结，续费后可以恢复。由此可以区分「当前账号能选哪些表情」和「文件里有哪些帧」。该页面未公开添加时先上传还是先写本地，也未承诺不同设备拿到的文件逐字节一致。[手机 QQ 原创操作记录（旧版界面）](https://jingyan.baidu.com/article/a681b0de5244d43b184346fa.html) · [腾讯 QQ 会员「表情漫游」](https://vip.qq.com/freedom/freedom_face_move.html)

两款产品都可以用「为我的面板增加一项，从这一项能找到会动的素材」解释。资料核对至 2026-12-01。腾讯没有在上述资料中公布当前 Android 客户端的数据库结构、每次添加的具体传输顺序，或将该条目和动图原件同时交给第三方输入法的回调。本次依据公开资料研究，未在手机上测试该按钮。

## 相册的「分享为贴图」与聊天动图

核对腾讯官网分发的微信 Android 8.0.80（versionCode 3220）签名安装包，SHA-256 为 `9d9b6c516e8e07e437c81485fde21fe13ce4f61b37d19e793fff40c71be39c0e`。其公开 Android 清单为下列活动登记了单张图片分享 `ACTION_SEND`、默认类别和 `image/*`；简体中文名称来自同一安装包的资源表。[腾讯微信官网](https://weixin.qq.com/) · [本次核对的官方 APK](https://dldir1v6.qq.com/weixin/android/weixin8080android3220_0x28005032_arm64.apk)

| 微信显示的名称 | 系统可解析的接收活动 | 用途 |
| --- | --- | --- |
| 发送给朋友 | `com.tencent.mm.ui.tools.ShareImgUI` | 将图片交给微信的好友发送流程。 |
| 分享为贴图 | `com.tencent.mm.ui.tools.ShareToBizPhotoAccountUI` | 英文资源为 WeChat Photo Accounts，打开贴图号编辑器。 |
| 发送到微信状态 / 发送到朋友圈 | `ShareToStatusUI` / `ShareToTimeLineUI` | 各自有独立的分享入口。 |

相册传入普通图片就能打开贴图号编辑页，微信在这里处理后续编辑和发表。好友会话中是否出现可收藏的聊天表情，由接收方的客户端决定。微信 OpenSDK 另有 `WXEmojiObject`，它是可携带表情数据或交给微信读取的路径的消息对象。知墨当前采用免 AppID 的系统分享，不依赖 OpenSDK。[相册入口的操作实测](https://www.ithome.com/0/962/089.htm) · [微信 OpenSDK 的 WXEmojiObject](https://javadoc.io/static/com.tencent.mm.opensdk/wechat-sdk-android/6.8.30/com/tencent/mm/opensdk/modelmsg/WXEmojiObject.html)

## 好友分享多张原图

同一份 8.0.80 安装包为 `ShareImgUI` 单独登记了 `ACTION_SEND_MULTIPLE`、默认类别和 `image/*`。资源 `0x7f104e91` 的中文提示为「暂不支持分享超过九张图片给朋友」。知墨按勾选顺序将每一张原图的地址放入 Android 的 `EXTRA_STREAM` 列表和 `ClipData`，同格式使用具体图片类型，混合格式使用 `image/*`。每组最多九张，在微信内选择会话。[腾讯分发的安卓版](https://weixin.qq.com/) · [Android 多项分享](https://developer.android.com/training/sharing/send#send-multiple-content)

## 微信聊天输入框实测

2026-12-06，在小米手机、Android 17、微信 8.0.80（3220）的「文件传输助手」中测试输入框。样本是一张 160 × 160 的循环 GIF，红底白方块和蓝底白圆点各显示 520 毫秒，文件大小为 3,101 字节。用 Android 15 模拟器的测试编辑器读取同一份文件，无后缀地址、带后缀地址和系统相册地址交付的字节具有相同的 SHA-256。

| 输入到微信的内容 | 在这次测试中看到的结果 |
| --- | --- |
| 通过 `commitContent` 提交 `image/gif`，地址是 `content://…/sticker/<摘要>` | 微信弹出当前聊天的发送确认。发出后，气泡和放大预览都只显示红色首帧。从预览中点「保存图片」，得到 160 × 160 的单帧 JPEG，大小为 2,966 字节。 |
| 同一 GIF 的地址末尾加 `.gif`，或改用系统相册的 `content://media/…` 地址 | 两项都确认发送到当前会话，连续观察气泡均只见红色首帧。 |
| 通过 `commitText` 输入共享图片目录下实际存在的 `/storage/emulated/0/Pictures/…/test.gif` | 微信能识别路径并弹出发送确认。确认后气泡仍只显示红色首帧。 |
| 作为文字输入上述文件的 `file:///…`、系统相册地址或之前已授予微信读取权的内容地址 | 都出现了发送确认，本组在预览处取消。将同一个 `file://` 地址作为富内容提交时，Android 在构造 `InputContentInfo` 时抛出 `InvalidParameterException`。 |
| 作为文字输入一个**从未授权**的私有 `content://…/fresh-only.gif` 地址 | 地址留在输入框，可以逐字读回。对照输入普通文字也得到文字草稿。 |
| 静态 PNG 和两帧动画 WebP | 两种格式都出现了当前聊天发送确认。发送 WebP 后，在气泡中连续取样只见红色首帧。 |
| 同一 GIF 声明为通用文件 `application/octet-stream`，另测真正的 PDF 和 MP4 | 调用返回已接收。这台小米随后显示系统提示「确认发送剪贴板中文件？」。测试在系统提示处取消，未验证三者最终在聊天中是什么消息。 |

**微信转发对照。** 将同一张红蓝 GIF 通过 Android `ACTION_SEND` 以 `image/gif` 和系统相册内容地址交给微信「发送给朋友」。实际收到该消息的另一微信会话中，参与者观察到测试图会动。这次转发与输入框直发使用了不同会话。尚未验证转发所得的消息长按时是否提供「添加到表情」。知墨键盘里长按一张表情，点「微信发给朋友」，就会打开此微信入口。知墨使用自己提供的原文件内容地址。[知墨的微信分享实现](../../app/src/main/java/dev/zhimo/ime/WeChatShare.java)

实机的编辑器声明接收 `image/*`、`video/*` 和 `application/*`。知墨把真实 MIME、显示文件名和内容地址交给 `commitContent`，给接收方临时读取原文件的权限。Android 把渲染和发送留给接收应用。微信界面和导出文件可以验证本机文件传输助手中的结果。微信服务器存储或传输时使用的编码仍未知。[知墨的发送实现](../../app/src/main/java/dev/zhimo/ime/MediaSend.java) · [Android 图片键盘协议](https://developer.android.google.cn/develop/ui/views/touch-and-input/image-keyboard?hl=zh-cn) · [InputContentInfo 的公开字段](https://developer.android.com/reference/android/view/inputmethod/InputContentInfo)

### 能否让微信转发自动选中当前聊天

腾讯 OpenSDK 6.8.40 有两种相关调用。`SendMessageToWX.Req` 的指定联系人场景需要调用方提供接收者的 `userOpenId`。`GetMessageFromWX.Req` 可带当前聊天对象的 `username`，它由微信主动发给第三方应用，再由第三方回复。用户在输入法中点一张 GIF 时，键盘拿到的是 Android 的输入连接。核对的公开接口没有提供从这个连接取得微信好友或群聊标识的方式。Android 的直接分享也依赖接收应用发布的会话快捷方式并由用户点选。[腾讯 6.8.40 的完整 API 文档](https://repo.maven.apache.org/maven2/com/tencent/mm/opensdk/wechat-sdk-android/6.8.40/wechat-sdk-android-6.8.40-javadoc.jar) · [微信分享请求的字段](https://javadoc.io/static/com.tencent.mm.opensdk/wechat-sdk-android/6.8.30/com/tencent/mm/opensdk/modelmsg/SendMessageToWX.Req.html) · [Android 编辑器信息](https://developer.android.com/reference/android/view/inputmethod/EditorInfo) · [Android 直接分享](https://developer.android.com/develop/ui/compose/sharing/direct-share-targets)

从 alpha40 开始，轻点微信里的 GIF 会利用点按时正在使用的输入连接。对于实机上报的三类 MIME，知墨选择文件通道，提供扩展名为 `.gif` 的只读地址、原文件名、字节数和原始内容。若输入焦点在准备文件期间已经切换，本次操作作废。微信的最终消息样式和是否需要确认仍取决于客户端。[操作说明](../STICKERS.md#在微信里发动图)
