# 抖音和飞书点「添加到表情」后发生了什么

核对日期为 2026 年 12 月 1 日。以下依据官方文档及注明设备与版本的公开操作记录，没有在手机上测试该按钮或登录聊天账号。

## 抖音

一份荣耀 60 Pro、抖音 20.2.0 的操作记录显示，在好友对话中长按一张表情，可以从弹窗点「添加」。另一份使用 iPhone 6、抖音 9.2.1 的记录展示了添加后的去向。打开聊天输入框旁的表情面板，点心形页即可再次选到它。这些是对应版本的界面证据。[聊天长按添加](https://jingyan.baidu.com/article/642c9d341724cf254b46f775.html) · [添加后的心形页](https://jingyan.baidu.com/article/fdbd4277343b9bf99e3f48f7.html)

抖音《账号转移承诺函》附件 1.1.2 把自定义表情、自拍表情及表情商店的下载记录列为表情面板信息。文档写明，将账号转为企业机构账号后，这些信息保留在账号内，原权利人可以在转移前删除或重置。这为表情列表与账号的关联提供了直接依据。文档没有说明普通换机登录时何时同步列表或下载动图。[抖音《账号转移承诺函》附件](https://lf3-cdn-tos.draftstatic.com/obj/ies-hotsoon-draft/douyin_agreement/ae630be1-8ce0-4136-ba22-54477e888d36.html)

抖音开放平台的私信消息示例用类型、宽高和资源地址描述已发送的表情，其中 GIF 示例的地址为空。目前没有公开依据能把这些字段对应到「添加」按钮的请求，也无法确定添加时是否复用既有素材标识、重新上传或落盘一份动图。[抖音私信事件的表情示例](https://developer.open-douyin.com/docs/resource/zh-CN/mini-app/develop/server/reach-marketing/instant-message/private-message/private-msg-webhook)

**下次从哪里加载。** 在抖音网页版，StickerVault 作者观察到，登录后打开私信的收藏表情面板，继续向下滚动会加载更多条目。作者还记录了静态预览和动画资源可以分别取得。网页观察能解释看到某张预览时为何未必已拿到完整动画。原生 Android 客户端的缓存位置、重开面板时的读取顺序、是否保留最初发送者的原始字节，公开材料均未证实。[作者对网页私信面板的观察](https://blog.danzaii.cn/p/sticker-vault/)

**知墨能收到什么。** 抖音面向移动和网站应用的事件表列出 `im_receive_msg`、`im_send_msg` 和 `im_enter_direct_msg`，分别由收到消息、发送消息和进入会话触发，且该表注明 IM 事件要求授权账号是企业号。只在自己面板添加一张已有表情可以不发出新消息。事件表未列出个人收藏表情的变更通知，移动应用登录授权说明中也未找到可同时读取个人表情列表与动图原件的权限。[抖音开放平台事件表](https://partner.open-douyin.com/docs/resource/zh-CN/dop/develop/webhooks/event-list) · [移动应用授权说明](https://developer.open-douyin.com/docs/resource/zh-CN/dop/develop/sdk/mobile-app/permission/overall-permission)

## 飞书

飞书帮助中心说明，聊天中添加的表情会出现在「添加的单个表情」列表前面。Lark 中文帮助写明，用户可以对聊天里收到的图片或贴图点「添加表情」。打开任意会话都可以从该列表选用，桌面端还可调整顺序和删除。由此可知，这份个人列表可在原会话之外使用。文档没有交代手机和电脑何时同步。[飞书版本说明](https://www.feishu.cn/hc/zh-CN/articles/847515615024-v3.47-妙记录音实时生成文字记录，使用场景更丰富) · [Lark 中文帮助](https://www.larksuite.com/hc/zh-CN/articles/360046528014-添加自定义表情)

飞书机器人能用收到的 `file_key` 再发一张贴图，消息资源下载接口则明确排除表情包。公开资料没有说明个人列表是否也用这个键，或添加时会不会将图片转码。这两款应用均未查到把「添加」事件连同原文件交给 Android 输入法的公开协议。[飞书贴图消息格式](https://open.feishu.cn/document/server-docs/im-v1/message-content-description/create_json.md) · [资源下载限制](https://open.feishu.cn/document/server-docs/im-v1/message/get-2.md)
