# 在不同聊天应用使用同一套表情包

在知墨主页打开「我的表情包 → 添加图片」，可以一次选多张。在其他应用中能看到图片的系统分享菜单时，也可以选择「知墨表情包 → 保存」。支持 GIF、WebP、PNG、JPEG。知墨保留原始图像字节，单张上限为 32 MiB、6400 万像素。键盘使用缩略图，发送时使用原图，重复导入同一文件只保留一份。

## 发送

1. 在对话输入框唤起知墨，打开「表情 → 表情包」。
2. 点选图片。当前编辑器声明接收相应 MIME 类型时，知墨用 Android 的 `InputConnection.commitContent` 提交一个只读内容 URI。由聊天应用决定是插入草稿、直接发送，还是处理成静态图片。
3. 当前编辑器未声明接收该格式，或明确拒绝提交时，知墨打开系统分享面板。长按一张表情也可直接选择分享目标。如果某个应用对系统报告已接收、实际没有显示，请用长按分享路径。[Android 图片键盘接口](https://developer.android.com/develop/ui/views/touch-and-input/image-keyboard) · [Android 系统分享](https://developer.android.com/training/sharing/send)

微信、QQ、抖音、飞书的账号收藏由各平台管理。能「保存图片」或「分享图片」的表情可以加入本机库，只有平台内部编号的表情需要来源提供原文件。飞书的开放平台消息接口另有图片标识、身份与授权要求。知墨使用 Android 文件与编辑器接口，可以离线管理表情，无需绑定聊天平台账号。各版本聊天应用的直接接收能力需在具体输入框确认。[飞书消息内容结构](https://open.feishu.cn/document/server-docs/im-v1/message-content-description/create_json?lang=zh-CN) · [Android 文件选择器](https://developer.android.com/training/data-storage/shared/documents-files)

## 迁移到另一台设备

在原设备点「我的表情包 → 导出 ZIP」，将文件传到新设备，再点「我的表情包 → 导入 ZIP」。普通解压工具也能打开这个 ZIP，在电脑上取出原图。ZIP 中只有表情图片，可按需通过自己的途径传送。知墨日常使用本机副本，新增图片后需再次导出和导入才能在另一台设备看到。

表情原图位于知墨免备份的应用私有目录，分享时只授予所选 URI 的临时读取权限。导出的 ZIP 是普通图片归档，保存在你选定的位置。[Android 内容 URI 授权](https://developer.android.com/training/secure-file-sharing)
