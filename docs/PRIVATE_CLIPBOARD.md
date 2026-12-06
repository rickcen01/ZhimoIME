# 私人剪贴板

页面文字无法选择时，可以框选可见画面，在本机识别并校对后再加密保存。[屏幕收录](SCREEN_COLLECTION.md)

知墨作为默认输入法、服务运行且设备解锁时，会接收 Android 发来的新复制事件，键盘收起也能收存。新安装默认开启「自动收存系统复制」「收存敏感复制内容」「收存后清除系统副本」。每项均可在「键盘设置 → 私人剪贴板」单独调整。先前主动关闭的选项在覆盖升级后继续生效。切换输入法、锁屏、隐身或系统停用服务期间的复制可能无法收到。

## 选中文字直接加密保存

1. 在来源应用长按并选中要保存的文字。打开选区工具栏或「更多」，点「存入知墨」。如果只有「分享」，可打开系统文字分享面板，选择「存入知墨」。
2. 点「保存选中文字」。知墨在设备解锁且隐身关闭时接受保存，直接将文字写入本机加密库。来源中的原文和系统剪贴板都保持原样。
3. 需要取用时，在目标输入框打开知墨的「工具 → 私人剪贴板」，点击条目即可粘贴。通过选区或文字分享收存的条目默认隐藏正文预览。

Android 可以在你点选时启动这两个入口，键盘收起、其他输入法正在使用或知墨关闭自动收存时也可操作。各应用自行决定是否显示系统选区或系统分享菜单。在支持选中文字的编辑框里，还可从知墨键盘点「编辑 → 私密复制」。来源应用持有原文，粘贴目标会收到你主动插入的文字。[Android 文字选区接口](https://developer.android.com/reference/android/content/Intent#ACTION_PROCESS_TEXT) · [Android 跨应用分享](https://developer.android.com/training/sharing/receive)

Android 8.0 和 8.1 的部分文本控件会漏掉第三方选区操作。如果长按后只看到「剪切、复制、粘贴、分享」，点「分享 → 存入知墨 → 保存选中文字」即可。[AndroidX 对 Oreo 选区菜单的兼容处理](https://android.googlesource.com/platform/frameworks/support/+/refs/heads/androidx-main/core/core/src/main/java/androidx/core/widget/TextViewCompat.java)

## 普通复制、取用和删除

- 正常复制会立即触发收存。通知到了而内容暂时读不到时，知墨从 45 毫秒开始短暂重试。安卓也可能根本没有送达通知，所以知墨在服务运行、作为默认输入法、手机解锁且允许自动收存时，约每 1.25 秒核对一次系统副本的时间戳。键盘可以收起，复制后留在原应用即可。已处理且选择保留的同一份副本只需核对时间戳。重新复制相同文字会将已有条目移到最近位置。
- 补查只针对 Android 当前还保留的那一份。若通知未送达，而这份内容已经被下一次复制覆盖或被来源应用清除，系统不会提供此前的正文。重新启用收存、退出隐身或解锁时，知墨会从新的收存时段开始。
- 在其他应用使用复制后，打开键盘「工具 → 私人剪贴板」，点击条目粘贴。「编辑 → 粘贴最近」直接取最近保存的一条。历史按页显示，支持置顶、删除和清空。
- 普通文字、换行、链接、表情、标为敏感的已复制密码、多项目剪贴，以及来源通过 Android 剪贴项或其 Intent 的 data 提供的可读文件均可保存。知墨在本机把图片 data URI、完整图片 Base64 和富文本中内嵌的图片解码成文件字节，同时保留可粘贴的原文字。纯文字网址只按文字保存。其他 Intent 按静态文字处理。
- 本机加密文件和数据库事务都写入成功后，收存线程立即复核并清除系统副本。若系统暂时拒绝清除，之后发现同一份副本仍在时会继续清理，已存的文字无需再次入库。如果某个文件暂时打不开，配文和能读取的附件可以先入库，系统副本会保留。存储失败也会保留系统副本。表情自动收录只使用符合条件的非敏感附件。
- 条目无到期时间、条数和总字节配额，容量取决于手机可用空间。重复内容移到最近位置并保留置顶和敏感标记。敏感条目的列表预览遮住正文。实际保存的是你明确复制或分享的内容，密码框键入的内容不参与复制收存或记忆学习。
- 文字直接交给当前输入框，附件按输入框声明的格式发送或打开系统分享。只有你选中的接收方会获得该条附件的临时读取授权。接收方可以保留收到的内容。卸载或清除知墨应用数据会移除本机历史。

## 系统副本的可见范围

事务和加密文件写入成功后，知墨复核原始剪贴板时间戳、敏感标记及每一项的内容，再调用 Android 清除接口。Android 8 用空文字替换。Android 没有把“比较并清除”合为一个原子操作的接口。其他应用可能在清除之前读到普通复制的内容，知墨无法撤回已有读取。系统副本清除后，可直接从知墨键盘粘贴。[Android 剪贴板访问规则](https://developer.android.com/about/versions/10/privacy/changes#clipboard-data) · [Android 剪贴板安全指南](https://developer.android.com/privacy-and-security/risks/secure-clipboard-handling)

Android 10 起，普通应用通常需要获得焦点或成为默认输入法才能读取系统剪贴板。处理密码等私密文字时，直接选「存入知墨」即可避免创建这份系统副本。[Android 10 剪贴板访问限制](https://developer.android.com/about/versions/10/privacy/changes#clipboard-data)

Android 系统服务会在写入剪贴项时标记时间，并按当时的访问资格投递通知。若设备返回的剪贴项缺少时间戳，知墨只在收到该次通知时收存，保留无法可靠识别的系统副本。[Android 剪贴板服务实现](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/services/core/java/com/android/server/clipboard/ClipboardService.java) · [ClipboardManager 接口](https://developer.android.com/reference/android/content/ClipboardManager)

## 本机存储与升级

每条正文或附件分别分块加密。Android Keystore 的不可导出密钥保护本机 AES 和 HMAC 密钥。每个正文文件使用独立派生的 AES-GCM 密钥，块序号和结尾校验可检测篡改与截断。SQLite 保存有序索引、置顶和敏感标记、加密预览及用于查重的带密钥摘要。数据库与文件放在免备份的应用私有目录，列表不会向无障碍节点暴露正文。输入和剪贴数据不进入热词与软件更新请求。[Android Keystore](https://developer.android.com/privacy-and-security/keystore) · [应用专属存储](https://developer.android.com/training/data-storage/app-specific)

首次读取时会在事务内迁移 alpha11 加密库，保留顺序、置顶和条目标识。成功提交后才删除旧文件和旧密钥，失败可重试。清空会删除数据库、正文密文和专用密钥。表情包 ZIP 只包含用户加入表情库的图像。
