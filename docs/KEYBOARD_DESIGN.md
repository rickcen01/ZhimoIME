# 安卓键盘交互研究与改进

## 落指反馈和相邻键

键帽的白色外观与接收触摸的整格分开。两键之间的细缝沿格子中线划分。默认的「略宽键帽」将每侧的水平缩进减少约 0.65 dp，保留至少一像素的键帽边距；键盘外沿也各利用最多约 0.65 dp。关闭这个选项可恢复下文的截图标定尺寸。AOSP LatinIME 同样独立处理触摸边界和键帽视觉内缩，并用移动距离区分轻微抖动和滑到邻键。[LatinIME 键帽与触区](https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/HEAD/java/src/com/android/inputmethod/keyboard/Key.java) · [触点判定](https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/HEAD/java/src/com/android/inputmethod/keyboard/KeyDetector.java)

知墨在手指落下时给出字键反馈，抬起时确定字符。双指交错时，第二指先收到反馈，再按照该次触摸事件中第一指的最新坐标确定前一个字。滑动改键、上滑符号、长按逗号和取消触摸有各自的提交条件。在小米 15 上分别用讯飞小米版和知墨输入相同的字母、选词和退格，系统振动记录见下表。

| 同一部手机上的操作 | 讯飞小米版 8.1.8526 | 知墨 alpha32「标准」 |
|---|---|---|
| Q、轻点退格各三次 | 六次都是设备预设 7 | 六次都是 THUD |
| 输入 hao 后点选「好」 | 设备预设 7 | CLICK |
| 系统数字音频输出 | 48 kHz PCM 峰值 0 | 48 kHz PCM 峰值 0 |

这部手机的按键音和系统触摸音已关闭，单独开启知墨按键音试听的参照也录到 0。数字输出无法判断扬声器实际响度或马达的机械声。讯飞记录中的 7 是这台设备报告的效果编号。系统日志里的执行时间包含启动、制动等环节，无法据此推算手指感到的振幅或复制波形。

知墨「轻巧点按」优先使用硬件支持的 TICK 基元，传入强度比例 0.40。只有预设轻点的机型使用 EFFECT_TICK。这台小米 15 对基元的支持列表为空，对公开的 EFFECT_TICK 报告支持，用系统命令试振也确实执行了 TICK。缺少上述效果时，能控制振幅的马达使用 8 毫秒、64/255 的短脉冲，其余设备交给系统轻触反馈。普通字键落指时生效，选词成功时反馈一次，自动连删的轻点至少相隔 110 毫秒。开关来自知墨和安卓键盘触感设置。长振动和单独开启的按键音继续可选。[Android 触感设计](https://developer.android.com/develop/ui/views/haptics/haptics-principles) · [Android 硬件效果与基元](https://source.android.com/docs/core/interaction/haptics/haptics-constants-primitives) · [小米 MiHaptic 触感说明](https://dev.mi.com/xiaomihyperos/documentation/detail?pId=1526)

## 按安卓原版键面校准竖屏全键盘

讯飞习惯使用用户提供的同机截图作标尺。第二张是讯飞，第一张是旧版知墨。两张均为 1200 × 2670，笔记编辑器上方的圆形工具条属于宿主应用；只从输入法自己的工具栏开始计量。模拟器对照时应同时检查 Q、A、Z 和空格的可见键帽、各排落点，以及底部系统手势区域。个人笔记截图只用于测量。

搜狗、微信、Gboard、SwiftKey 按产品方公开参考图中的键盘宽度换算竖屏默认尺寸。下表列出原图中的像素。上边界从键盘面板开始，底部距离从第四排可见键帽底边开始。搜狗采用安卓皮肤模板；微信采用腾讯发布的拼写检查和组词键面；两款英文键盘采用厂商的安卓参考图。

| 预设与参考状态 | 面板宽度 | 水平键距 / 垂直行距 | Q 键帽宽 × 高 | 面板顶到 Q 键帽 | 底部测量 |
| --- | ---: | ---: | ---: | ---: | --- |
| 搜狗，安卓 26 键模板 | 2160 | 214 / 316 | 198 × 278 | 284 | 至模板底边 26。模板高 1692，其中顶部 156 属于 VPA 扩展区，普通键盘高 1536。底行七键，逗号和句号分列空格两侧。[官方安卓设计规范](https://open.shouji.sogou.com/instructions/) · [标注图](https://img.shouji.sogou.com/wapdl/hole/202104/14/2021041418313586224085.png) |
| 微信，安卓拼写检查 | 890 | 85.7 / 128 | 70 × 97 | 163 | 至面板底边 58。同系列的拼音组词画面有相同的四排行距和面板边界。[腾讯原图](https://play-lh.googleusercontent.com/n2sbxn3Av020YFpNV2EDQvq-w9s8o34SAK4VSmrkXNjXoAe1VAbZyXzt-lnmOFO2vyVkRWuo4mwcs9e_SSSHvg=w1280) |
| Gboard，安卓深色拉丁键盘 | 457 | 44.6 / 66 | 37 × 52 | 57 | Google 的完整安卓设备图可见屏幕宽 1230，空格键底到屏幕底约 212，包含手势导航区。仅底部留白使用这张完整图。[键面原图](https://play-lh.googleusercontent.com/QGOmlXM2StkqaPnemI6Lc2XTro1pXXaOhs1_AJW_bqoH_msht7vRc89089Vj2q_PX4zLbT-WvKhCWSPSbOE2GQ=w1280) · [完整设备图](https://www.gstatic.com/marketing-cms/assets/images/2a/99/f4e6f0bf4c90973f45676397f83f/carousel-2-googletranslate.webp) |
| SwiftKey，安卓深色拉丁键盘 | 220 | 22 / 35.3 | 18 × 31 | 30 | 以单层候选栏为起点。展开额外工具栏时为 59。底行到键盘示例图底边可见 4，图中没有系统导航。[微软尺寸示例](https://support.microsoft.com/en-gb/swiftkey-keyboard/how-to-resize-microsoft-swiftkey-keyboard) · [工具栏显示与收起](https://support.microsoft.com/en-us/swiftkey-keyboard/how-do-i-access-toolbar-in-microsoft-swiftkey-keyboard) |

顶栏、行高、键帽间隙和底部留白采用同一竖屏测量尺度。窄窗和大屏限制缩放范围，横屏单独限高。改变个别预设的键高或全局底部留白时，在参考值上叠加用户调节量。系统导航在键盘窗口内和窗外的分配随设备而变，知墨测量窗外已占用的区域，将剩余空间留给系统。系统大字号优先容纳拼音和候选的两行文字。两款英文键面的参考保留各自的字母与操作键落点，中文候选由知墨自己的离线引擎提供。

## 0.9 的候选、英文大写和数字面板

六套中文全键盘都把首候选放在 Q 上方。自 alpha24 起，拼音、九键和联想候选行只显示当前选词操作。菜单和隐身按钮在空闲工具栏内。上屏后点联想栏的 × 只收起联想；想重新选词，可点「撤销选词」。英文 Shift 单击保持大写，再点切回小写。

从字母键盘点 123，数字按 1–3、4–6、7–9 排成三列，0 位于 2、5、8 正下方。两侧放运算符和退格等操作键。数值、电话和日期输入框仍根据 Android 声明的字段类型显示相应符号。SwiftKey 也将数字行和独立数字面板作为不同的使用方式。[SwiftKey 键盘与数字面板设置](https://support.microsoft.com/en-gb/swiftkey-keyboard/how-do-i-turn-the-number-row-on-off-in-microsoft-swiftkey-keyboard) · [Android 字段类型](https://developer.android.com/reference/android/text/InputType)

![Android 15 编辑器中的知墨数字面板](screenshots/number-pad-alpha12.png)

## 0.8 的按键和选词

普通键在落指时反馈。选词在编辑器成功接收后给一次确认触感，「轻巧点按」的长按菜单也使用同一轻点。可选轻柔、仅选词确认或长振动等方式，按键音可以单独关闭或调节音量。静音、振动模式和系统音效开关优先。实际马达和扬声器的表现依机型而定。[Android 触感指南](https://developer.android.com/develop/ui/views/haptics/haptic-feedback) · [系统触感常量](https://developer.android.com/reference/android/view/HapticFeedbackConstants)

六套预设在原键位上更新候选的按下颜色，搜狗的候选更紧凑，微信的首词底色更淡，Gboard 使用圆角胶囊，SwiftKey 使用细分隔线。选词到下一组联想、部分选词到剩余拼音均复用原有候选行。旧词在替换前失去点击资格。换输入框、清空编码和开启隐身会清理旧词。[六套习惯的实际组词界面](screenshots/composing-profiles-alpha11.png) · [点选前后的录屏对照](screenshots/pick-transition-alpha11.png)

## 0.7.1 的候选栏、回车和符号

![Android 15 上的讯飞习惯组词与离线符号面板](screenshots/keyboard-composition-symbols.png)

讯飞的安卓开发者页面列出 16.0.4，2026-11-20 更新。已下载并对照该版五张公开展示图，其中 26 键展示了独立工具栏、数字提示和上下错位的字母行。展示图主要演示语音和技能坞。组词时 Q 上方放首候选。旧版可指定候选栏左端的工具位置，alpha24 将这部分空间交给候选词。单手键盘和窄屏都以键盘可用宽度计算工具格。[讯飞开发者上架与展示图](https://sj.qq.com/appdetail/com.iflytek.inputmethod) · [讯飞小米商店页](https://m.app.mi.com/details?id=com.iflytek.inputmethod)

百度与 QQ 拼音的官方帮助都说明了中文状态下回车直接输入英文的习惯。Fcitx5 的拼音模块把普通回车和数字小键盘回车都列入提交原文的默认按键。在知墨，`nihao` 加空格得到「你好」，加回车得到 `nihao`。按下回车直接提交原编码，保留 `GitHub` 这类大小写拼写和显式分隔符，略过候选学习。九键对应提交原始数字。组合结束后，动作键恢复当前编辑器提供的搜索、发送、下一项或换行。搜索框中需要再次按回车才会发起搜索。[百度拼音帮助](https://www.baidu.com/search/shurufa_help.html) · [QQ 拼音帮助](https://skin.qq.pinyin.cn/help/pinyin05.html) · [Fcitx5 拼音回车绑定](https://github.com/fcitx/fcitx5-chinese-addons/blob/4836e698890ec093dc8fe94506f1e2311ede171b/im/pinyin/pinyin.h#L275) · [Android InputConnection](https://developer.android.com/reference/android/view/inputmethod/InputConnection)

Fcitx5 Android 的横排候选适配器复用条目控件并提供稳定 ID。知墨保留当前组词已经绘制的词，在后台解出新的一批后更新同一批文本控件。每次输入同步推进结果版本。点击、长按和选词操作均核对版本，切换编辑器或隐身立即清除旧词。正在替换的候选在视觉上连续，在操作上要等新结果生效。[Fcitx5 候选适配器](https://github.com/fcitx5-android/fcitx5-android/blob/0f4ef1d597e399f72e6e1e7a684e990259eded60/app/src/main/java/org/fcitx/fcitx5/android/input/candidates/horizontal/HorizontalCandidateViewAdapter.kt)

符号面板参阅 Fcitx5 的分类、最近使用和分页实现，并按 Unicode 区段自行编排。常用、中文、英文、数学、单位、编程、括号、序号、箭头、货币、图形、标注、拼音、注音、音标、希腊、假名与全角共 18 类。分类间允许重复，按最终上屏字符串去重共 1,265 种。例如「……」、`!=` 和 `km/h` 各算一个可点选项目。最多 24 个最近符号只存在当前输入会话的内存里。隐身和敏感字段隐藏最近记录。密码框提供 ASCII 分类。[Fcitx5 符号分类](https://github.com/fcitx5-android/fcitx5-android/blob/0f4ef1d597e399f72e6e1e7a684e990259eded60/app/src/main/java/org/fcitx/fcitx5/android/input/picker/PickerData.kt) · [Unicode 字符区段](https://www.unicode.org/charts/)

在 Android 15 上从知墨主页打开「输入习惯」，依次选择工具在左和首候选在左，每次都在另一个应用的输入框键入同样的 `nihao`。两张图的 Q 键保持在同一位置。[候选栏两种排法的实际截图](screenshots/keyboard-candidate-order.png)

## 0.7.0 的尺寸与触摸研究

0.7.0-alpha09 基于 0.6.0-alpha08。2026-11-30 对照安卓产品展示图、皮肤切图规范、官方操作说明，并下载安装 HeliBoard 与 Fcitx5 Android，对照触摸源码与实际键面。

![知墨默认全键盘在同一 Android 15 编辑器里的前后对照，左为 alpha08，右为 alpha09](screenshots/keyboard-before-after.png)

## 手感与键位

| 观察依据 | 知墨的设计取舍 |
|---|---|
| 搜狗皮肤规范第 2 页把九键两侧各画成略窄于中间字母格的连续区域，全键盘第二排两端各留约半键。第 3 页的 1080 × 846 是皮肤画布像素。 | 九键按可用宽度分配左右栏，每侧在讯飞、搜狗和微信习惯中分别为 15.5%、16.5% 和 14%。全键盘第二排维持半键错列，A、L 的触摸区域延伸至整排边缘。比例为知墨选定的参数。[搜狗官方皮肤规范](https://img.shouji.sogou.com/wapdl/hole/202104/14/%E6%90%9C%E7%8B%97%E7%9A%AE%E8%82%A4%E6%89%8B%E6%9C%BA%E8%BE%93%E5%85%A5%E6%B3%95%E8%AE%BE%E8%AE%A1%E8%A7%84%E8%8C%832.0.pdf) |
| 讯飞的安卓展示图有一排独立工具图标，微信的展示图使用大写键面、浅灰功能键和简洁空格。 | 收紧工具栏，保留中文无障碍名称。退格、Shift、空格及编辑器动作使用矢量图标。六套预设共用触摸行为，各自使用键帽留白、空格宽度、底行键序与配色。[讯飞开发者展示图](https://m.app.mi.com/details?id=com.iflytek.inputmethod) · [微信开发者展示图](https://play.google.com/store/apps/details?id=com.tencent.wetype) |
| HeliBoard 的 KeyDetector 为边缘键保留额外热区，PointerTracker 在手指跨过边界一定距离后才改键，也处理多指按下和抬起的先后。握持姿势会影响落点，已有手机输入实验分别研究了双拇指、单拇指和食指。 | 使用 Android 设备提供的触摸容差。落在边界附近的小幅抖动保留原键，明确移到邻键则在松手时改选。第二根手指落下时先结束前一个字母，避免后来按下却先抬起的键抢先上屏。无须记录触摸轨迹。[KeyDetector](https://github.com/HeliBorg/HeliBoard/blob/106386356f0ff5b13ab6617bca4d1cea4d9513e6/app/src/main/java/helium314/keyboard/keyboard/KeyDetector.java) · [PointerTracker](https://github.com/HeliBorg/HeliBoard/blob/106386356f0ff5b13ab6617bca4d1cea4d9513e6/app/src/main/java/helium314/keyboard/keyboard/PointerTracker.java) · [Azenkot 与 Zhai 的触摸研究](https://research.google/pubs/touch-behavior-with-different-postures-on-soft-smartphone-keyboards/) |
| Fcitx5 Android 为点击、长按、滑动设独立判定，空格和回车可使用不同音效。SwiftKey 提供可见的长按副符号，Gboard 用横滑空格移动光标。 | 向上滑动或长按输入角标。普通触摸在落指时给系统触感，设置里可关闭预览、关闭上滑、调整副字符长按时长或启用系统按键音。九键的角标直接上屏为数字。横滑空格按跨过的距离移动光标。[Fcitx5 手势实现](https://github.com/fcitx5-android/fcitx5-android/blob/0f4ef1d597e399f72e6e1e7a684e990259eded60/app/src/main/java/org/fcitx/fcitx5/android/input/keyboard/CustomGestureView.kt) · [功能键定义](https://github.com/fcitx5-android/fcitx5-android/blob/0f4ef1d597e399f72e6e1e7a684e990259eded60/app/src/main/java/org/fcitx/fcitx5/android/input/keyboard/KeyDefPreset.kt) · [SwiftKey 副符号](https://support.microsoft.com/en-us/swiftkey-keyboard/how-do-i-turn-on-off-symbols-on-my-keyboard-1) · [Gboard 手势](https://support.google.com/gboard/answer/2842292) |

工具栏和候选栏占用同一块顶部区域，高度随所选布局和字号确定。输入拼音后，上方显示原编码，下方显示候选，首选加粗，展开后以较小字号显示读音。输入首键时，屏幕上的字母仍在原位置。系统大字号可增加顶栏高度。

### 同一屏幕上的键位测量

在飞行模式的 Android 15 模拟器上安装两个项目的发行 APK，在同一普通输入框调出初装的英文全键盘。屏幕为 1080 × 2160 px、420 dpi。取截图中小写字形可见墨迹的左右边界中点，测量 Q 到 W 的水平距离，以及下一行 A 相对 Q 的水平偏移。字形中心会受字体影响，触摸热区另用点击事件验证。[HeliBoard 4.2](https://github.com/HeliBorg/HeliBoard/releases/tag/v4.2) · [Fcitx5 Android 0.1.3](https://github.com/fcitx5-android/fcitx5-android/releases/tag/0.1.3)

| 实际键面 | Q 到 W | A 相对 Q 向右偏移 | 可见副字符 |
|---|---:|---:|---|
| HeliBoard 4.2 默认英文 | 108.5 px | 55 px | 数字与符号在字母右上方 |
| Fcitx5 Android 0.1.3 默认英文 | 108.5 px | 54 px | 数字与符号在字母下方 |
| 知墨默认中文全键盘 | 106.5 px | 54 px | 右上角标支持上滑与长按 |

符号面板按常用、中文、英文、数学、单位、编程分组。键盘读取编辑器公开的字段类型，为邮箱提供 @ 和句点，为网址提供斜线，为电话号码提供 +、*、#，并根据数值字段的声明显示负号与小数点。密码、隐身等敏感输入状态会隐藏按键预览。

## 参考与落地

| 参考 | 可以借鉴的交互 | 知墨的实现 |
|---|---|---|
| 讯飞输入法 Android 商店页与开发者展示图 | 查阅时版本为 16.0.4，更新于 2026-11-20。展示图中可见大写拉丁字母、数字提示与底行的独立功能键 | 讯飞习惯使用中文大写键面、左侧独立符号键，空格右侧保留中英切换。九宫格侧边可分词。[开发者上架信息与截图](https://app.mi.com/details?id=com.iflytek.inputmethod) |
| 腾讯微信输入法 Android 商店展示图 | 简洁的浅灰键面，底行留出宽空格，中英切换靠近右侧动作键 | 微信习惯采用五键底行，逗号紧邻空格左侧。长按 123 直达符号，也能在数字页点「符」。[WeType 开发者商店页](https://play.google.com/store/apps/details?id=com.tencent.wetype) |
| 搜狗手机输入法的键盘设置帮助 | 拼音九键与全键盘可从工具栏切换，布局和按键展示可调整 | 沿用已有九宫格、错列全键盘和单手布局，增加独立数字行与键盘内尺寸调整。[官方帮助](https://shouji.sogou.com/wap/feedback/faqdetail?click_fr=3&id=2004049&platform=Android) |
| 搜狗手机皮肤规范 | 九宫格包含中央字母区、侧边音节或符号区、右侧功能区，字母与数字提示有层次 | 保留三列对齐的字母键和固定退格位置，增加数字角标，扩大底部空格。[官方设计规范](https://img.shouji.sogou.com/wapdl/hole/202104/14/%E6%90%9C%E7%8B%97%E7%9A%AE%E8%82%A4%E6%89%8B%E6%9C%BA%E8%BE%93%E5%85%A5%E6%B3%95%E8%AE%BE%E8%AE%A1%E8%A7%84%E8%8C%832.0.pdf) |
| Gboard 的按键操作与反馈设置 | 空格上滑动移动光标，触感和外观可调 | 保留空格光标手势，修复组词时滑动空格导致选词被吞掉的问题，提供底部留白与按键高度设置。[键盘操作](https://support.google.com/gboard/answer/2842292?hl=en-DE) · [外观与触感](https://support.google.com/gboard/answer/6102154?hl=en) |
| Microsoft SwiftKey 的工具栏与尺寸调整 | 常用操作集中在键盘工具栏，键盘尺寸可以直接调整 | 工具、编辑、表情入口直接位于键盘内。文本编辑提供全选、复制、剪切、粘贴、四向移动和行首行尾。[工具栏](https://support.microsoft.com/en-us/swiftkey-keyboard/how-do-i-access-toolbar-in-microsoft-swiftkey-keyboard) · [尺寸调整](https://support.microsoft.com/en-gb/swiftkey-keyboard/how-to-resize-microsoft-swiftkey-keyboard) |
| Fcitx5 Android | 将输入引擎、键盘交互和主题设置分别组织 | 复用知墨现有解码引擎，在原生安卓视图层改善触摸、工具与布局，保持模型与记忆接口。[项目仓库](https://github.com/fcitx5-android/fcitx5-android) |

## 选择与迁移

![Android 15 上六套知墨全键盘的实际截图](screenshots/keyboard-profiles.png)

点击键盘「工具 → 输入习惯」立即切换。以下是知墨实现的中文全键盘底行，从左至右列出。界面参考公开截图和操作说明，键帽由 Android 原生控件绘制，字体来自本机。厂商名称用于标明熟悉的操作习惯。所有方案共用知墨的离线解码、纠错和加密记忆。

| 预设 | 底行 | 操作特点 |
|---|---|---|
| [知墨默认](screenshots/keyboard-profile-zhimo.png) | 123、符、中英、空格、逗号、确认 | 九键侧栏直接输入逗号和句号 |
| [讯飞习惯](screenshots/keyboard-profile-iflytek.png) | 符、123、逗号、空格、句号、中英、确认 | 九键右栏为删除、分词、句号 |
| [搜狗习惯](screenshots/keyboard-profile-sogou.png) | 符、123、逗号、空格、句号、中英、确认 | 九键右栏一键重输，副符号居中 |
| [微信习惯](screenshots/keyboard-profile-wetype.png) | 123、逗号、空格、中英、确认 | 五键底行，中文大写键面与绿色确认键 |
| [Gboard 习惯](screenshots/keyboard-profile-gboard.png) | ?123、逗号、中英、空格、句号、确认 | 双侧标点与胶囊动作键 |
| [SwiftKey 习惯](screenshots/keyboard-profile-swiftkey.png) | 123⁺、中英、逗号、空格、句号、确认 | 工具旁直接打开编辑面板 |

从主页进入「输入习惯」可试打、调节按键字号（18–26 sp）、候选字号（16–24 sp）与三档系统字重。键高与字体按预设保存。切换保留个人词库、手型、数字行、九宫格与底部留白。九键的「分词」锁定音节栏第一项，也可在音节栏点选或撤销。

跨设备迁移使用系统文件选择器。导出的 JSON 包含当前预设与布局参数，导入前显示预设及字号供确认。文件格式由知墨定义，导入器只接受已知字段和取值。各家专有皮肤、字体与个人词库均独立于这份文件。

## 具体决定

- 每个按键的视觉背景保留间距，完整格子参与触摸。这样边缘落点也能输入，且不必缩小字母间距。
- 全键盘使用错列 QWERTY，底部优先给空格留足宽度。确认键按预设选用功能色或强调色，随输入框展示搜索、发送、完成或换行。
- 工具面板占用原键盘区域。编辑、表情和调整尺寸时，输入框保持在同一位置。组词栏高度固定，输入首个字母及选完候选时不移动按键。
- 英文 Shift 单击锁定大写，再次单击恢复小写。按键字母与锁定标记同步变化。
- 选择和移动光标由当前输入框处理。自 alpha08 起，「私密复制」「私密剪切」使用独立加密剪贴板，输入到目标编辑器时直接提交文字。[私密剪贴操作](PRIVATE_CLIPBOARD.md)
- 表情面板提供笑脸、手势和生活三类共 72 个 Unicode 表情，使用系统字体显示。「表情包」分页展示用户添加的本机图片，点选向编辑器提交原图，长按打开系统分享。[添加与迁移](STICKERS.md)
- 退格沿用按字素边界删除的实现。按住删除时，alpha25 让每个重复回调单独播放一段本地 32 ms 短音，由 Android 的界面音效通道混音。手指松开、滑出或触摸取消后移除重复回调。单点保留系统删除音，预载尚未完成时也可使用系统音效。[Android SoundPool](https://developer.android.com/reference/android/media/SoundPool)
- 主页优先展示启用状态、试用输入框和常用入口。布局、尺寸、触感、纠错与记忆偏好放到独立设置页，跟随系统浅色或深色外观。

## 验证方式

在 Android 8 与 Android 15 的独立模拟器上通过真实输入框和触摸事件验证。新增的 15 个场景包含两指逆序抬起、空格与字母重叠、边缘抖动、明确滑向邻键、九键副数字及输入框专用布局。截屏检查工具栏、空格、退格和动作键的图形，另在窄屏与横屏检查底行能避开系统导航区。[深色窄屏九键](screenshots/keyboard-dark-narrow.png) · [深色横屏九键](screenshots/keyboard-dark-landscape.png) · [分类符号面板](screenshots/keyboard-symbols.png)

布局默认值是本轮的工程选择。舒适度还需实际手机打字反馈，设置提供按键高度、底部留白和单手布局供调整。发布版本的结果和截图见 [验证记录](VERIFICATION.md)。
