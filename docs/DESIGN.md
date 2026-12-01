# 知墨为什么这样设计

知墨最初想解决一个日常问题。一个人反复选同一个名字、反复把相邻的两个字母打反，键盘理应越来越懂他的习惯。这种便利要是以把按键发给服务器为条件，他就很难判断哪些文字已经离开手机。知墨希望把这两件事同时做好，让拼音好打，让用户能看见、撤销和删除键盘学到的东西。

普通输入依靠随包分发的词库和模型。0.8 起热词与软件更新共用主包的联网权限，网络请求只用于下载公开资料。开源仓库同时提供了实现、编译后的权限审计和实机验证记录。这个选择也有公开的研究背景。Citizen Lab 在 2024 年记录过部分云拼音键盘传输按键时的隐私风险。[键盘权限清单](../app/src/main/AndroidManifest.xml) · [发布包审计](apk-audit.json) · [Citizen Lab 原始研究](https://citizenlab.ca/research/vulnerabilities-across-keyboard-apps-reveal-keystrokes-to-network-eavesdroppers/)

## 为什么从 Sime 开始

最初的四端调研把 Rime 列为共享引擎基线，也把 Sime 列为小模型重排的对照。先做安卓端时，Sime 已经把拼音词典、统计语言模型和可在手机 CPU 上运行的 GRU 重排模型一起发布。选用这套固定版本，第一台手机就能在飞行模式下测完整输入链路。知墨用 ncnn 运行 GRU，在安卓侧自己实现键盘、九宫格交互和记忆管理。读音表则在构建前由 pypinyin 生成，用于给新导入的热词注音。[前期技术选型](research/selection.md) · [上游组件与固定版本](../third_party/README.md) · [模型内容与摘要](../third_party/sime/save/)

## 从一次误触看代码

下面是安卓端生成候选时的数据流。热词更新器只在同步公开榜单时出现，已下载的热词和个人词条都在手机上参与匹配。

```mermaid
flowchart TD
    feed["公开热榜"]
    subgraph keyboard["知墨输入法"]
        updater["内置下载器"]
        keys["全拼或九宫格按键"] --> engine["词典解码、重排与纠错"]
        engine --> choices["候选栏"]
        personal["本地个人词条"] --> choices
        hot["本地热词表"] --> choices
    end
    feed --> updater
    updater -->|公开词包| hot
    choices -->|选词上屏| editor["当前应用的输入框"]
```

假设要输入「你好」，手快打成了 `nihoa`。从这个例子可以追踪三个决定。

1. **怎样找回正确的词？** 输入法保留原始的五次按键。基础引擎给出候选，纠错搜索再在拼音词典上尝试相邻换位、替换、漏键和多键，把按键偏差的代价与语言模型分数合起来比较。`nihoa` 因而可以出现带 `ˇ` 标记的「你好」。用户也能选「原样」提交字母。[纠错搜索](../app/src/main/cpp/correction.cpp) · [候选合并](../app/src/main/java/dev/zhimo/ime/NativeEngine.java)
2. **什么时候值得记住？** 点选「你好」后，输入法先向当前编辑框提交。提交成功且当前输入框允许学习时，才把短词、编码和选词次数写入本机记忆。下次在同一个应用输入时，主动点选、使用频次和最近使用时间会影响排序。刚才选错了，还能撤销选词，恢复 `nihoa` 并回退这次学习。[提交和撤销](../app/src/main/java/dev/zhimo/ime/ZhimoService.java) · [个人候选排序](../app/src/main/java/dev/zhimo/ime/core/Personalizer.java) · [对应交互测试](../app/src/androidTest/java/dev/zhimo/ime/UiSmokeInstrumentation.java)
3. **换成九宫格怎么办？** 数字 `9426` 可以对应不止一种拼音切分。用户从音节栏选定 `xi` 后，输入法保留原数字，同时把已确认的音节边界交给解码和个人词过滤。后续按键仍可纠错，先前确认的 `xi` 会被保留。[九宫格组合状态](../app/src/main/java/dev/zhimo/ime/core/T9Composer.java) · [Java 与引擎之间的接口](../app/src/main/cpp/zhimo_jni.cpp)

自动学习的词按来源应用隔离，手工添加的常用语可在普通输入框跨应用使用。隐身、密码框以及宿主声明禁止个性化学习的输入框会关闭个人记忆读写。记忆库提供查看、置顶、删除和清空，密钥由 Android Keystore 管理。输入时用于联想的是本次会话刚上屏的词，用户无需交出聊天记录。[隐私策略](../app/src/main/java/dev/zhimo/ime/core/PrivacyPolicy.java) · [加密存储](../app/src/main/java/dev/zhimo/ime/MemoryVault.java) · [Android Keystore](https://developer.android.com/privacy-and-security/keystore)

## 热词和软件更新为什么放在另一个应用

输入「某个梗」不必告诉服务器“我正在打什么”。开启热词更新时下载整份公开榜单，键盘在手机上给词条注音、匹配拼音和九宫格。软件更新沿用了作者在 GMagent 项目中的交互经验，先展示版本与更新说明，再由用户一键下载。安卓更新器校验安装包并交给系统确认。下载代码仅向固定地址请求公开榜单、版本清单和安装包。[榜单下载](../app/src/main/java/dev/zhimo/hotwords/PublicFeed.java) · [离线热词匹配](../app/src/main/java/dev/zhimo/ime/HotWords.java) · [软件更新页面](../app/src/main/java/dev/zhimo/hotwords/SoftwareUpdateActivity.java) · [安装包校验](../app/src/main/java/dev/zhimo/hotwords/SoftwareInstaller.java)

## 怎样判断改动是否有用

纠错需要同时看两组结果。打开纠错后，10 条换位与重复按键样例里，目标词出现在前五的次数从 0 增至 10。对同轮 30 条正常全拼样例，首选命中仍是 29 条。这里的分母是仓库的固定开发样例。真机布局、模拟器的编辑交互、升级能否保留记忆，各自有单独的记录。日常人群准确率和长期续航仍需独立测试。[逐类结果与测试条件](VERIFICATION.md) · [98 条样例的逐条结果](evaluation-0.4.0-alpha05-emulator-5580.json) · [版本演进](../CHANGELOG.md)
