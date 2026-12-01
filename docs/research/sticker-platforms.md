# 聊天应用能交给输入法的表情文件

## 长按聊天动图，点「添加到表情」

这个动作的可见结果是，用户以后打开另一段聊天，还能从自己的表情面板选中它。四款应用各自公开到了不同层次。微信披露了表情图片内容及添加、使用记录。QQ 说明了个人表情条目的容量和使用状态。抖音的账号文件明确列出表情面板信息。飞书公开了个人贴图的列表行为和机器人贴图资源的访问限制。逐平台笔记标出了产品行为、技术实施例，以及目前仍无法确认的环节。[微信与 QQ](sticker-internals-tencent.md) · [抖音与飞书](sticker-internals-douyin-feishu.md)

举个例子，朋友发来一张循环播放的动图。聊天已经在播放时，客户端可能早已拿到了可播放的媒体；点「添加」只需要让个人面板能再次找到它。面板也可以先显示缩略图，用到时再取完整资源。腾讯的公开实施例分别描述了聊天表情进入缩略图面板，以及表情与账号的关联。这说明为什么“面板里多了一张”与“点击的瞬间产生了一份新 GIF”可以发生在不同时间。四家现行客户端具体何时下载、是否转码、是否保留发送者的原始字节，均不能从按钮或缩略图判定。[腾讯对聊天表情面板的说明，第 0130 段](https://patents.google.com/patent/CN111464430B/zh) · [以微信号举例的技术说明，第 0091 段](https://patents.google.com/patent/CN109120866B/zh)

要让这一次点击同时更新知墨，知墨需要有权知道**用户刚添加了哪一项**，并能**读取这项对应的完整动态媒体**。可以由一个携带可读文件的事件同时满足，也可以由获授权的列表变更与资源下载接口分别满足。仅有按钮文案、缩略图或平台内部的资源编号，都缺少其中至少一环。截至 2026 年 12 月 1 日，公开资料中未找到四家对普通第三方 Android 输入法提供这条完整链路。默认输入法连接的是编辑框，聊天应用自己的表情面板不属于键盘。这一结论来自公开材料，本轮没有进行按钮真机测试。[Android 输入法的工作范围](https://developer.android.com/develop/ui/views/touch-and-input/creating-input-method) · [Android 跨应用文件授权](https://developer.android.com/training/secure-file-sharing)

以一张已经播放过的动图为例，用户先看图，隔几分钟才长按添加。即使知墨观察到了第一次播放时的媒体变化，也无法从那次写入判断用户后来选中了它。知墨的后台任务收到共享媒体变化通知后，只会检查已授权的共享目录。Android 允许宿主应用主动向当前输入法发命令，也允许它单独授权读取一个文件。要实现在原按钮上点一次就收录，需要微信或抖音在这个动作中主动交付可读素材，或向知墨开放上述个人表情接口。[知墨后台收录任务](../../app/src/main/java/dev/zhimo/ime/StickerAlbumJob.java) · [Android 宿主向输入法发送命令](https://developer.android.com/reference/android/view/inputmethod/InputMethodManager#sendAppPrivateCommand(android.view.View,%20java.lang.String,%20android.os.Bundle)) · [Android 单文件授权](https://developer.android.com/training/secure-file-sharing)

## 平台提供给获授权账号的消息接口

以下核对的是截至 2026-12-01 可查的官方文档。目标是在微信、QQ、飞书和抖音里遇到一张动图，带走可在别处发送的文件。四个平台的公开资料中均未找到可让普通 Android 输入法登录后批量下载个人收藏表情原件的接口。下面的账号能力只覆盖特定会话。平台接口部分为文档核对，未用真实企业账号或机器人验证。

| 平台或会话 | 对「把这张表情转给自己的助手」意味着什么 |
|---|---|
| 个人微信、微信客服 | 微信移动应用的分享协议处理第三方应用向微信发送内容。微信客服的入站协议列出图片、文件等消息，未给出自定义动态表情的媒体字段。不能据此保证发给客服的收藏动图可取回。[微信分享与收藏](https://developers.weixin.qq.com/doc/oplatform/Mobile_App/Share_and_Favorites/Android.html) · [微信客服接收消息和事件](https://developer.work.weixin.qq.com/document/path/94670) |
| 企业微信会话内容存档 | 企业在已开通存档且满足会话同意条件的范围内，可收到类型为 `emotion` 的消息。文档区分 GIF 和 PNG，给出媒体 ID、文件大小和摘要，并提供取媒体内容的 SDK。该能力涉及企业会话数据和服务端配置，适用范围超出个人离线表情库。[获取会话内容](https://developer.work.weixin.qq.com/document/path/91774) · [获取会话同意情况](https://developer.work.weixin.qq.com/document/path/91782) |
| QQ 机器人单聊 | 用户主动发给机器人的单聊消息可以包含图片附件，官方列有 `image/gif`、文件大小和附件 URL。若某张表情作为 GIF 附件送达，接收端就有下载依据。文档未承诺每种平台表情都生成此类附件。[腾讯 QQ 机器人入站事件及字段](https://github.com/tencent-connect/bot-docs/blob/main/docs/develop/api-v2/server-inter/message/send-receive/event.md) |
| 飞书机器人 | 收到表情消息后，机器人可以用 `file_key` 在飞书内再发。获取消息资源的接口明确排除了表情包。若用户以普通图片或文件附件发送，接收方可按对应资源类型和会话权限获取。[发送表情消息](https://open.feishu.cn/document/server-docs/im-v1/message-content-description/create_json.md) · [获取消息中的资源文件](https://open.feishu.cn/document/server-docs/im-v1/message/get-2.md) |
| 抖音私信开放能力 | 企业号文档在已授权的私信接收事件中列出 `emoji`、GIF 资源类型、尺寸和资源 URL。小程序关联抖音号的新版协议也列有这些字段，示例中 URL 为空。用户主动发给合资格账号时，接收服务要等事件实际给出可读文件才能收录。该路径依赖平台授权、网络和回调服务。[企业号私信接收事件](https://open.douyin.com/platform/resource/docs/openapi/enterprise-open-ability/message-management-enterprise/accept-message-event/) · [关联抖音号私信事件](https://developer.open-douyin.com/docs/resource/zh-CN/mini-app/develop/server/reach-marketing/instant-message/private-message/private-msg-webhook) |

## 个人手机上的选择

安卓把每个应用的私有文件放在各自的沙箱内。默认输入法在系统允许时可接收复制图片的内容 URI，系统分享可为指定接收方授予读权限，系统目录选择器可持续授权用户选中的目录。三种入口都能在来源给出动图文件时保留动画。到手的如果是缩略图、链接或平台内部编号，就不能从中恢复原始帧。知墨的本地收录使用上述文件通道。[Android 应用沙箱](https://source.android.com/docs/security/app-sandbox) · [剪贴板读取条件](https://developer.android.com/about/versions/10/privacy/changes#clipboard-data) · [安全分享文件](https://developer.android.com/training/secure-file-sharing) · [目录选择与授权](https://developer.android.com/training/data-storage/shared/documents-files#grant-access-directory) · [知墨收录步骤](../STICKERS.md)
