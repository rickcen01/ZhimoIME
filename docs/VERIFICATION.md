# 知墨安卓 0.9.1-alpha13 更新验证

本版增加 GitLab 更新来源。Android 8.0（API 26）和 Android 15（API 35）模拟器使用相同的正式签名 APK。包名为 `dev.zhimo.ime`，版本号为 13，大小为 37,404,030 字节，SHA-256 为 `65df25d324a43f477321beb165ded43f9d7de7c68b5488ee9fe5629a0239e585`。[安装包审计](apk-audit.json) · [单包版本清单](../updates/android-single.json)

## 更新来源与故障恢复

用低一个版本号的隔离测试客户端打开真实的「软件更新」页面。在本地服务器分别模拟两个平台的清单和 APK 路径，记录实际请求。供下载和安装的是正式发行包。测试包含开启与关闭每日检查、主页新版标记、拒绝损坏的 APK、取消系统安装后再次更新，并从已安装应用中取回 APK，核对 SHA-256。每条路径都只需一次系统安装确认。首次授予安装来源权限由 Android 单独提示。[复现脚本](../tools/test_software_update.py)

| 系统与选择 | 观察到的请求及结果 |
|---|---|
| Android 15，固定 GitLab | 选择生效后只访问 GitLab 的清单和 APK。损坏文件被拒绝，重试后成功覆盖。[请求记录](software-update-0.9.1-alpha13-emulator-5580-loopback-gitlab-none.json) |
| Android 8，固定 GitHub | 选择生效后只访问 GitHub 的清单和 APK。取消安装再试可完成覆盖。[请求记录](software-update-0.9.1-alpha13-emulator-5582-loopback-github-none.json) |
| Android 15，自动模式，GitLab 清单不可用 | GitLab 清单返回 503 后，从 GitHub 获取清单并完成升级。[请求记录](software-update-0.9.1-alpha13-emulator-5580-loopback-auto-index.json) |
| Android 8，自动模式，GitLab 的 APK 不可用 | 版本信息来自 GitLab，APK 请求返回 503 后改从 GitHub 下载，仍按原清单校验。[请求记录](software-update-0.9.1-alpha13-emulator-5582-loopback-auto-apk.json) |

## 权限与已有功能

软件更新使用匿名 HTTPS 请求。固定 GitLab 时，版本清单和 APK 均来自 `gitlab.com`。固定 GitHub 时，清单来自该项目的公开分支，APK 来自 GitHub Release。在两台模拟器直接测试了发行包中的地址检查，包括拒绝跨平台重定向、明文 HTTP、额外端口、带用户信息的 URL 和近似域名。[地址检查用例](../app/src/androidTest/java/dev/zhimo/hotwords/UpdateSourceChecks.java)安装前还会核对下载大小、包名、版本及已安装应用的签名。输入、记忆与剪贴内容不进入版本请求。核心 Java 测试通过 89 项断言。[核心结果](core-tests-0.9.1-alpha13.txt) · [下载实现](../app/src/main/java/dev/zhimo/hotwords/SoftwareRelease.java) · [系统安装校验](../app/src/main/java/dev/zhimo/hotwords/SoftwareInstaller.java)

表情包跨设备迁移、私人剪贴板容量和旧库迁移、六种键盘习惯以及候选关闭等前一版的独立测试，可在该版本的验证记录中查阅。[alpha12 的验证记录](https://gitlab.com/rickcen01/ZhimoIME/-/blob/v0.9.0-alpha12/docs/VERIFICATION.md)

## 两个公开站点的实际覆盖安装

发布后，从 GitLab 和 GitHub 匿名下载 APK，大小、SHA-256 与上方的审计记录完全一致。GitLab 的项目、源码和版本清单也可匿名读取。对公开文件的测试覆盖当时使用的网络，国内不同手机线路的直连表现需在对应网络判断。[GitLab 安装包](https://gitlab.com/api/v4/projects/rickcen01%2FZhimoIME/repository/files/ZhimoIME-0.9.1-alpha13.apk/raw?ref=android-v0.9.1-alpha13) · [GitHub 安装包](https://github.com/rickcen01/ZhimoIME/releases/download/v0.9.1-alpha13/ZhimoIME-0.9.1-alpha13.apk)

| 实际起点与公开来源 | Android 8 | Android 15 |
|---|---|---|
| 带来源选择器、版本号低一版的签名测试客户端，固定选 GitLab，经公开 GitLab HTTPS 下载并安装正式包 | [安装记录](software-update-0.9.1-alpha13-emulator-5582-gitlab.json) | [安装记录](software-update-0.9.1-alpha13-emulator-5580-gitlab.json) |
| 已经发布的原版 alpha12，通过它原有的 GitHub 更新器升级到 alpha13 | [安装记录](software-update-0.9.1-alpha13-emulator-5582-github.json) | [安装记录](software-update-0.9.1-alpha13-emulator-5580-github.json) |

四条路径均验证了取消后重试、一次系统安装确认和重新打开后的「已是最新版本」。从各自的模拟器取回实际安装的 APK 后，摘要与两个站点提供的文件一致。
