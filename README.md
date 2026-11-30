# 知墨输入法 · Android

一个以离线中文输入、本地智能和可控记忆为核心的开源输入法。当前为 **0.4.0-alpha05**，暂名「知墨」，最低 Android 8.0，提供 ARM64 与 x86_64 构建。

本版支持可选的抖音热词更新，以及全拼和九宫格的离线容错。原始研究资料位于工作区其他目录；本项目独立保存实际使用的引擎源码、模型、许可证和固定提交记录，没有修改研究快照。

## 安装试用

从 [GitHub 发布页](https://github.com/rickcen01/ZhimoIME/releases) 下载签名 APK，或按下方说明自行构建。安装输入法主包 `dist/ZhimoIME-0.4.0-alpha05.apk`，打开「知墨输入法」，依次点击「在系统中启用知墨」和「切换到知墨输入法」。随后可在应用内的试用框或其他应用中输入。已安装旧版的设备可直接覆盖安装，保留加密记忆和偏好。卸载会清除应用数据。

APK 使用本地开发证书签名，属于预览版本。词库、统计语言模型和 GRU 权重已经随包提供，首次使用会在后台校验并部署到应用私有目录，无需联网。最终 APK 摘要见同目录 `.apk.sha256` 文件。不要把 `zhimo-instrumentation.apk` 当作日常安装包，它仅供隔离模拟器验证。

### 一键更新

安装同版的独立更新器后，在知墨主页打开「软件更新」。有新版时可看到版本、更新说明和下载大小。点「一键更新」，按 Android 提示确认安装。首次使用时需为知墨更新器开启「允许来自此来源的应用」。两个组件都有新版时，系统会分别确认，已经更新的组件会自动跳过。

「每天自动检查新版本」默认关闭。开启后由 Android 在有网络时定期检查，发现新版会在知墨主页提示。输入法主包保留零请求权限，检查与下载由独立更新器完成。发行包会核对 SHA-256、包名、版本号和已安装应用的签名。

### 联网热词

安装同一版本的 `ZhimoHotwords-0.4.0-alpha05.apk`。打开知墨主页的「热词词库与更新」，点「联网更新抖音热词」和「立即下载并应用」。可选的自动更新约每六小时执行一次，实际时间由 Android 调度。键盘与更新器使用不同的应用标识、UID 和私有目录。

更新器只向固定 HTTPS 地址下载公开榜单，来源可见下载 IP、时间和统一的客户端名称。键盘打开更新页时只指定组件名。热词在本地生成拼音，长标题也支持按前两个完整音节查找。带「·热」的候选可直接上屏。两天后降低排序，七天后停止推荐。榜单时间取自来源标注的抖音采集时间。[公开数据源说明](https://github.com/solarhell/hot-search-crawler)

「从文件导入」支持同一公开快照、抖音开放平台的成功响应和自定义 JSON。自定义格式指定 `zhimoHotwords` 整数 1、`published` 的 UTC 毫秒时间戳和 `words` 数组，每项是文字与分音节拼音，例如 `["知墨输入法","zhi'mo'shu'ru'fa"]`。最多 256 条、192 KiB。导入失败会保留当前词包。[抖音开放平台文档](https://open.douyin.com/platform/resource/docs/openapi/data-open-service/hot-video-data/get-current-hot-words/)

## 已实现

- 26 键全拼、简拼、拼音音节分隔、整句候选与部分候选选词；空格选首候选。
- 中文九宫格与逐音节确认/撤销。例如输入 `9426` 后选「xi」，候选按 `xi'an` 等分词解码；个人词也遵守已选音节边界。
- 直接英文、数字、两页常用符号及两个常用表情入口；密码框使用 ASCII 符号。
- Sime 的词典与统计解码、真实 ncnn GRU 候选重排；所有计算在本机完成。
- 结合词典、按键错误代价和本地上下文，为错键、漏键、多键、换位提供带 `ˇ` 的候选。可点「原样」提交原编码，长按纠错词可在当前应用隐藏这组纠错，记忆库可恢复。
- 会话内的上下文排序与联想续词：仅使用本输入法刚上屏的词，换输入框、隐身、直接标点等会清空上下文，不读取聊天历史。
- 原生 Android 键盘、候选横向滚动与三列展开；删除长按连发；按字素边界删除表情；搜索、发送、下一项等编辑器动作。
- 撤销最近一次选词，恢复原拼音/九宫格音节，同时回退对应学习；开始新的组合输入或移动光标后不再提供旧撤销。
- 无待选拼音时横滑空格移动光标；长按顶排字母输入数字；可调整键盘高度，记住中英文偏好。
- 基础外接键盘字母、九宫格数字、空格、标点、退格与取消输入。
- 自动选词偏好：仅在上屏成功后学习 1–16 个汉字的短词句，按来源应用隔离。主动点选比单次空格接受权重高；全拼、九宫格和已用简拼合并为同一词条，完整分音节的记忆可用首字母召回。部分选词组成的短句也可记忆。
- 个人候选以小圆点标注，长按可删除；旧编码保留为别名。加密写入独立排队，候选查询读取已发布快照，记忆管理页分批显示。
- 显式常用语：手动设置拼音/缩写与文字，普通输入框可检索，支持查看、搜索、置顶、单条删除和全量清空。
- 全局隐身开关；密码、数字、电话、日期、邮箱、网址和声明 `IME_FLAG_NO_PERSONALIZED_LEARNING` 的输入框自动禁用个人记忆读写。
- AES-256-GCM 加密记忆、Android Keystore 管理密钥、禁用系统备份；清空记忆时移除密文并轮换密钥。
- 键盘主包零请求权限，无广告、遥测、联系人读取、剪贴板监听或逐键日志。可选更新器的网络用途和权限由独立清单声明。

关闭「本地选词学习」会暂停自动学习及键盘中的个人候选使用，已有记忆仍可在管理页查看和删除。隐身不会影响公共词库的中文转换。

## 当前边界

本版没有实现语音、手写、双拼、滑行输入、完整表情库、繁简转换、大模型自由生成、语义事实记忆、记忆导入导出或跨设备同步。纠错处理 4–48 个连续字母或数字，较长序列允许跨词累计两处误触。显式全拼分隔符使用原有精确解码。个人偏好是可解释的本地排序，不是持续训练大模型。九宫格只确认已完整输入的音节；输入有歧义时仍需要选音节或选词。

普通输入框内未被宿主标记的敏感文字无法可靠自动识别；需要时开启隐身。输入法也无法阻止接收上屏文字的应用处理这些文字。记忆的删除保证针对应用可访问的数据与排序影响，不承诺闪存取证层面的物理擦除。

已在小米 15 上确认主页、热词设置页和更新器的竖屏布局。主流聊天与办公应用、横屏、无障碍、独立语料准确率及长期耗电仍待验证。[验证记录](docs/VERIFICATION.md)

## 构建

已验证的本机构建路径是 `tools/build.py`：使用官方 SDK/JDK/NDK 工具，直接完成 CMake、Java 编译、DEX、资源编译、16 KB 对齐和 APK 签名。此路径不需要下载 Maven 运行时依赖；源工程只有 Android 平台 API 和随项目保存的原生依赖。

准备 JDK 17、Android SDK Platform 35、Build Tools 35.0.0、NDK r30（30.0.16248370）、CMake 4.4.5、Ninja 1.13.2。可通过 `--jdk`、`--sdk`、`--ndk` 参数及 `CMAKE`、`NINJA` 环境变量指定工具。`tools/bootstrap_native.py` 从 Google 官方地址取得固定 NDK 并校验官方摘要；Python 工具版本见 `tools/requirements-build.txt`。

本机遵守约定的临时目录，所有开发命令通过以下包装脚本运行：

```powershell
cd G:\输入法\09_开发\ZhimoIME
python "C:\Users\11\AppData\Local\BuildTestArchive\build_test_paths.py" run -- python tools/test_core.py
python "C:\Users\11\AppData\Local\BuildTestArchive\build_test_paths.py" run -- python tools/build.py
python "C:\Users\11\AppData\Local\BuildTestArchive\build_test_paths.py" run -- python tools/build.py --updater
```

默认构建中间目录为 `C:\Users\11\AppData\Local\BuildTestArchive\Work\zhimo-build`，工具下载目录为同级 `zhimo-toolchain`。签名私钥只存在构建目录，不进入源码或交付文件。此开发证书不应作为正式发布证书。

也提供标准 Gradle/Android Studio 工程、Gradle 8.9 wrapper 和 AGP 8.7.3 配置；**本次 APK 由上面的 Python 构建流程生成**。使用 Android Studio 时建议把开发副本放在不含中文的路径，配置本机 SDK、NDK 与 CMake，执行 `gradlew.bat :app:assembleDebug :updater:assembleDebug`。本机 Python 流程已经处理 Windows aapt2 对中文资源路径的限制。

### 发布下一个可更新版本

递增 `version.properties` 中的版本号和 `versionCode`，并在 `CHANGELOG.md` 顶部记录更新说明。用与旧版相同的证书构建两个 APK，运行 `python tools/audit_apk.py` 和 `python tools/make_update_manifest.py`。将代码和生成的 `updates/android.json` 提交，并先推送版本标签。按标签 `v<versionName>` 创建 GitHub Release，上传原名的 `ZhimoIME-<versionName>.apk` 和 `ZhimoHotwords-<versionName>.apk`。确认两个附件公开可下载后再推送 `main`，手机就能发现新版本。

## 测试

```powershell
# 构建测试 APK（先完成主 APK 构建）
python "C:\Users\11\AppData\Local\BuildTestArchive\build_test_paths.py" run -- python tools/build.py --skip-native --test-apk
# 启动独立 QA 模拟器，复用本机已存在的 SDK 系统镜像
python "C:\Users\11\AppData\Local\BuildTestArchive\build_test_paths.py" run -- python tools/start_emulator.py
# 启动完成后执行引擎、加密存储、真实键盘交互与敏感场景落盘检查
python "C:\Users\11\AppData\Local\BuildTestArchive\build_test_paths.py" run -- python tools/ui_smoke.py
# Android 8 同样回归；固定样例对比与实际覆盖升级检查
python "C:\Users\11\AppData\Local\BuildTestArchive\build_test_paths.py" run -- python tools/ui_smoke.py --serial emulator-5582
python "C:\Users\11\AppData\Local\BuildTestArchive\build_test_paths.py" run -- python tools/evaluate.py
python "C:\Users\11\AppData\Local\BuildTestArchive\build_test_paths.py" run -- python tools/test_live_hotwords.py
python "C:\Users\11\AppData\Local\BuildTestArchive\build_test_paths.py" run -- python tools/test_upgrade.py
```

测试只接受 `emulator-*` 设备，使用虚构文本，会清空测试应用中的记忆。工具不会向连接的真实手机安装、切换输入法或读取资料。测试代码与测试 Activity 不进入主 APK。

## 工程与后续方向

`app/src/main/java/dev/zhimo/ime` 是 Android 宿主、键盘、设置和加密存储；`core` 是不依赖 Android 的候选、隐私策略、记忆格式和排序；`app/src/main/cpp` 是实例化 JNI 桥接。共享的 C++ 引擎位于 `third_party/sime`，可用于后续电脑端。详细取舍见 [架构说明](docs/ARCHITECTURE.md)。

后续重点是真机连续使用、主流应用兼容性、更多独立评测样例、双拼、词库覆盖和功耗。语音、主动生成与语义记忆应在基础输入可靠后独立加入，并保持可关闭和可审计。

## 开源与来源

本项目原创代码采用 Apache-2.0，见 [LICENSE](LICENSE)。Sime 源码及本次采用的运行时模型按上游 Apache-2.0 声明分发；ncnn 使用 BSD-3-Clause。具体固定提交、模型摘要和边界见 [第三方说明](third_party/README.md)、[来源锁定文件](third_party/sources.lock.json)。APK 内也提供可查看的完整许可证文本。
