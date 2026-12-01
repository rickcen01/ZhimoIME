# 私人剪贴板

在可编辑的输入框中选中文字，打开知墨键盘「编辑 → 私密复制」或「私密剪切」。换到目标输入框后，「粘贴最近」可直接插入上次保存的文字。「工具 → 私人剪贴板」可以选择更早的内容，也可以置顶、逐条删除或清空。所有手动保存的条目都长期保留，置顶只影响列表位置。[编辑面板](screenshots/keyboard-editor.png) · [工具面板](screenshots/keyboard-tools.png)

| 要做的事 | 文字经过哪里 |
|---|---|
| 私密复制或剪切当前选区 | 知墨读取当前选区，将纯文字加密写入应用私有目录。剪切先核对落盘结果，再检查输入连接和选区。 |
| 粘贴私人条目 | 知墨直接向当前输入框提交该条文字。接收粘贴的应用可以读取交给它的内容。 |
| 收存其他应用已经复制的文字 | 在私人剪贴板点「从系统收存」后，知墨读取一次系统剪贴板。来源标记为敏感、含 URI 或 Intent 的内容会被拒绝。系统中的原件继续遵循 Android 的访问和清理规则。 |
| 临时粘贴系统内容 | 「编辑 → 系统粘贴」调用当前编辑器的系统粘贴操作。收存到私人历史需要单独操作。 |

## Android 与成熟输入法的做法

Android 10 以前的后台应用可能读到系统剪贴板。Android 10 起，常规读取限于默认输入法或当前拥有焦点的应用。Android 13 起系统会定时清理系统剪贴板。敏感标记可隐藏系统复制预览，它的用途是显示保护。要让普通第三方应用无法从系统剪贴板取到知墨的私密复制内容，知墨直接在本机保存选区，内部复制、剪切和粘贴均绕过系统剪贴板。[Android 10 访问规则](https://developer.android.com/about/versions/10/privacy/changes#clipboard-data) · [Android 剪贴板安全指南](https://developer.android.com/privacy-and-security/risks/secure-clipboard-handling)

Gboard 把手动置顶的文字保留在剪贴板中。SwiftKey 提供键盘内访问、点选粘贴和置顶，其说明指出置顶能避免一小时后过期。知墨采用点选和置顶交互，并把长期保存的决定放在「私密复制」「私密剪切」或「从系统收存」的主动操作上。[Gboard 帮助](https://support.google.com/gboard/answer/10742542) · [SwiftKey 官方帮助](https://support.microsoft.com/en-us/swiftkey-keyboard/how-does-the-clipboard-work-with-microsoft-swiftkey-keyboard)

## 保存与隐私边界

- 私人剪贴板和选词记忆各有一把 Android Keystore 中的不可导出密钥。剪贴板每次写入都生成新的 AES-256 数据密钥，用 AES-GCM 加密内容，再用 Keystore 主密钥封装数据密钥。两层各用独立的随机 nonce 和认证标签。密文放在知墨应用沙箱的免备份目录，键盘零请求权限，更新器使用独立 UID。[Android Keystore](https://developer.android.com/privacy-and-security/keystore) · [应用专属存储](https://developer.android.com/training/data-storage/app-specific)
- 列表打开后才解密预览。隐身、锁屏、密码和禁止学习等敏感输入框会暂停私人剪贴板访问。预览窗口启用 Android 的安全显示标志，无障碍操作以条目序号和置顶状态标识。目标应用自行管理其编辑区的显示和无障碍信息。[安全窗口](https://developer.android.com/security/fraud-prevention/activities#flag_secure)
- 保存范围为纯文字，包括空格、换行和表情。最多 200 条，单条至多 32,768 个 UTF-16 单元，序列化总量上限 2 MiB。重复保存移到最近位置并保留置顶状态。满额时提示用户先删除，既有条目继续保留。
- 手动清空会同时移除剪贴密文及其专用密钥。卸载或清除应用数据会删除私人剪贴板，原签名覆盖升级可继续使用。解密失败时保留原文件，待重试或手动清空。
