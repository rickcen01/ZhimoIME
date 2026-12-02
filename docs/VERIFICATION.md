# Android 0.17.0-alpha26 验证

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
