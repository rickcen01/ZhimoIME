# 从源码构建知墨安卓版

以下是生成 `0.29.0-alpha43` 发布包所用的 Windows 构建路径。仓库包含词典、离线英文前缀树、GRU 权重、热词读音表、可选大词库的版本清单、Tesseract4Android 本地 AAR 和简体中文、英文 OCR 模型。准备好开发工具后，编译时可以断网。[构建脚本](../tools/build.py) · [固定依赖](../third_party/README.md) · [OCR 依赖和摘要](../third_party/ocr/README.md)

## 取得对应版本

在 PowerShell 中进入准备存放源码的位置。下面的标签对应这份指南验证的版本。若要参与最新开发，克隆后留在 `main` 即可。[版本记录](../CHANGELOG.md) · [公开发行包](https://github.com/rickcen01/ZhimoIME/releases)

```powershell
git clone https://gitlab.com/rickcen01/ZhimoIME.git
cd ZhimoIME
git switch --detach v0.29.0-alpha43
```

## 准备工具

| 工具 | 本版用法 |
|---|---|
| Python 3.11 或更高版本、JDK 17 | Python 驱动构建，JDK 编译 Java 并生成本地开发签名。把 `JAVA_HOME` 设为 JDK 17 的安装根目录。 |
| Android SDK Platform 35、Build Tools 35.0.0 | 在 Android Studio 的 SDK Manager 安装，或用 `sdkmanager "platforms;android-35" "build-tools;35.0.0"`。把 `ANDROID_HOME` 设为 SDK 根目录。[SDK Manager](https://developer.android.com/tools/sdkmanager) |
| Android NDK r30（30.0.16248370） | 编译 ARM64 和 x86_64 原生引擎。下方脚本可下载并校验 Windows 版 NDK，已有此版本时也可用 `ANDROID_NDK_HOME` 指向它。[下载脚本](../tools/bootstrap_native.py) · [官方 NDK](https://developer.android.com/ndk/downloads) |
| CMake 4.4.5、Ninja 1.13.2 | 由下方命令安装到工具目录。也可通过 `CMAKE` 和 `NINJA` 指定这两个可执行文件的完整路径。[版本清单](../tools/requirements-build.txt) |

以下示例把工具和构建中间文件放在源码目录之外。Windows 下可选用只含英文字母、数字与常规分隔符的路径，便于 Android 工具处理。已设置 `ANDROID_HOME` 时沿用现有位置。

```powershell
if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$workDir = Join-Path $env:LOCALAPPDATA 'BuildTestArchive\Work'
$env:ZHIMO_WORK = Join-Path $workDir 'zhimo-local-build'
$env:ZHIMO_TOOLCHAIN = Join-Path $workDir 'zhimo-toolchain'

& "$env:JAVA_HOME\bin\java.exe" -version
python -m pip install --target "$env:ZHIMO_TOOLCHAIN\python" -r tools/requirements-build.txt
python tools/bootstrap_native.py
```

## 编译知墨

在仓库根目录依次执行。第一次构建主包时会从 C++ 源码编译两种 ABI。后续只改 Java 且已保留同一版原生库时，可以对主包使用 `--skip-native`。

```powershell
python tools/test_core.py
python tools/build.py
python tools/audit_apk.py
```

| 产物 | 如何确认 |
|---|---|
| `dist/ZhimoIME-0.29.0-alpha43.apk` | 输入法主包，包含 ARM64、x86_64 的输入引擎及 OCR 原生库，内置词典、输入模型与两个 OCR 语言模型。审计核对主包声明的十二项权限及旧版存储权限的最高适用版本。 |
| `dist/*.apk.sha256`、`docs/apk-audit.json` | 记录这次构建的摘要与权限。`tools/test_core.py` 另会写入该版本的核心测试记录。 |

本版复用先前从源码编译的 ARM64 和 x86_64 输入引擎，从仓库内的固定 AAR 加入 OCR 库，并核对两份 OCR 语言模型的 SHA-256。[本版验证记录](VERIFICATION.md)

第一次在新的 `ZHIMO_WORK` 目录运行时，脚本会生成自己的开发签名，两个模块共用它。公开发行包使用维护者的密钥，Android 要求覆盖升级的签名匹配。验证自编译包可使用一台空白模拟器，以保留手机上公开版的本地词库。[公开版审计](apk-audit.json) · [Android 应用签名](https://developer.android.com/studio/publish/app-signing)

## 阅读构建链路

1. 原生部分通过 CMake 把 Sime、ncnn 的 CPU 算子和知墨的 JNI 接口编入 `libzhimo.so`。[CMake 配置](../app/src/main/cpp/CMakeLists.txt)
2. Python 脚本依次调用 Android 的资源、Java 和 DEX 工具，装入模型，对齐 APK 并签名。当前只发行输入法主包，内置热词和软件更新。[打包入口](../tools/build.py) · [键盘清单](../app/src/main/AndroidManifest.xml)
3. 想跟踪输入交互或覆盖升级，可从测试记录里的具体场景进入。仓库中的模拟器脚本使用维护环境的 ADB、AVD 和既有版本 APK，执行时会重置专用模拟器上的测试数据。[验证记录](VERIFICATION.md) · [界面测试](../tools/ui_smoke.py) · [软件更新测试](../tools/test_software_update.py)

工程也保留 Gradle 8.9 和 Android Studio 配置，方便导入源码、跳转符号和调试。Gradle 路径的 CMake 版本在模块配置中单独固定为 3.31.6，其调试构建入口为 `.\gradlew.bat :app:assembleDebug`。维护已归档的 alpha11 旧客户端迁移工程时可使用 `.\gradlew.bat -PincludeLegacyUpdater=true :updater:assembleDebug`。上面的 Python 路径用于本版发行构建。[Gradle Wrapper 配置](../gradle/wrapper/gradle-wrapper.properties) · [输入法模块](../app/build.gradle.kts) · [更新器模块](../updater/build.gradle.kts)

在两台专用模拟器完成启动后可运行以下命令，验证跨设备表情包迁移、输入和剪贴默认行为。

```powershell
python tools/build.py --skip-native --test-apk
python tools/ui_smoke.py --serial emulator-5580
python tools/ui_smoke.py --serial emulator-5582
python tools/test_sticker_transfer.py
python tools/test_upgrade.py
```

验证普通复制时，在已启动的专用模拟器上运行 `python tools/test_clipboard_delivery.py --serial emulator-5590`（Android 15）或换成 `emulator-5592`（Android 8）。测试会收起键盘，分别模拟漏发通知、暂时拒绝清除和连续复制，最后重开私人库核对每份测试文字。加 `--baseline` 可以在装新版前与 `dist` 中的 alpha38 对照。

以往版本还提供以下两项界面检测。候选录屏比较使用 Python 的 OpenCV 和 NumPy，测试两份发行包时选同一台已启动的专用 API 35 模拟器。符号视口测试会记录并恢复该模拟器的显示尺寸、旋转与深色模式。

```powershell
python tools/test_candidate_frames.py --after-pick --apk dist/ZhimoIME-0.7.1-alpha10.apk --output docs/pick-frames-0.7.1-alpha10.json
python tools/test_candidate_frames.py --after-pick --apk dist/ZhimoIME-0.8.0-alpha11.apk --output docs/pick-frames-0.8.0-alpha11.json
python tools/test_symbol_viewports.py
```

连删音有两项专项测试。Android 8 用一次真实的按住手势对照实际删除数、系统音效请求和本地音轨启动。Android 15 使用模拟器的音频输出接口采集 48 kHz 单声道 PCM，计算声音脉冲并与 APK 里的连删短音逐次匹配。波形测试需要启用模拟器音频输出和本机 gRPC，参数以及 Python 依赖见脚本开头。[Android 8 手势与静音测试](../tools/test_delete_feedback.py) · [Android 15 波形对照](../tools/test_delete_render.py)

构建 APK 无需下载两百万词条的数据库。复现已发布的扩展库数据时运行 `python tools/make_extended_lexicon.py --materialize`，核验并生成固定版本的 8 MiB 分片。Python、SQLite、zlib 的字节复现要求及发布流程见词包说明。[万象词包与构建说明](../third_party/wanxiang/README.md)
