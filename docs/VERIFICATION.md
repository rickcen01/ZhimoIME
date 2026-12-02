# Android 0.16.0-alpha23 验证

## 所有文件访问与动图路径

安装包的清单正式声明 `android.permission.MANAGE_EXTERNAL_STORAGE`，查找页仅能从知墨应用内打开。Android 11 及以上点「所有文件访问权限 · 未开启/已开启」会进入系统授权设置，返回后刷新状态。点「搜索共享存储」进入同一授权流程时，用户同意后才接着执行搜索。原来的「选择要比较的目录」使用系统文件选择器。权限的范围是本机共享存储，聊天应用在 `Android/data` 下的专属目录继续受 Android 保护。[APK 权限审计](apk-audit.json) · [Android 官方权限说明](https://developer.android.com/training/data-storage/manage-all-files)

在 Android 15 模拟器测试系统设置页的拒绝、授予和撤销。对 Download 里由另一个进程写入的无扩展名两帧 GIF 实际搜索、显示路径、收录并导出，按 SHA-256 核对导出原件。检查共享的 Android/media 下改名的动态 WebP 和 APNG、静态 PNG、Android/data 与 Android/obb、搜索取消、隐身和权限撤销。收录前替换文件也必须重新搜索。[共享存储专项记录](sticker-shared-search-0.16.0-alpha23-emulator-5590.json) · [重跑工具](../tools/test_sticker_shared_search.py)

在系统中关闭所有文件访问后，另测单目录方式。选择目录、记录基线，再由外部进程放入两帧 GIF，可从比较结果找到完整路径。对命中的子目录授予长期访问后，后续新增的动图会在打开表情库时收录。两种方式导出的动图都与原件逐字节一致。[单目录实测](sticker-path-ui-0.16.0-alpha23-emulator-5590.json)

## 手动隐身开关

Android 8 模拟器使用实际键盘逐套测试知墨默认、讯飞、搜狗、微信、Gboard 和 SwiftKey。每套都在相同触点依次开启、关闭隐身，另检查工具面板与候选栏。上屏后由联想切回普通工具栏时，可以在原触点关掉隐身。全局偏好同步到已经显示的设置页。在密码框或由应用声明禁止学习的输入框里切换，只改变手动偏好，字段保护持续生效。

输入 `xigua` 期间点开再关隐身，点选「西瓜」完成上屏。重启进程检查加密词库，正常选词的「番茄」已学会，经过隐身的「西瓜」没有写入。专项覆盖 12 项真实键盘场景，另外验证了设置页的状态同步。[隐身专项记录](privacy-switch-alpha23-emulator-5592.json) · [重跑工具](../tools/test_privacy_switch.py)

主机核心通过 124 项断言，Android 8 引擎和加密记忆通过 192 项。另通过键盘窗口改宽、单手、组词、已打开的面板和符号翻页测试。[主机核心](core-tests-0.16.0-alpha23.txt) · [引擎与记忆](verification-0.16.0-alpha23-emulator-5592/engine-vault.txt) · [键盘窗口变化](verification-0.16.0-alpha23-emulator-5592/window-geometry.txt)

## 键帽尺寸和触点

在 Android 15 模拟器按参考截图的 1200 × 2670 像素复测讯飞布局。35 个键帽与参考值相比，左边缘最多差 1 像素，上边缘一致，宽度最多差 2 像素，高度最多差 1 像素。另测六套布局、窄屏、横屏和已打开键盘的窗口改宽。[本版键帽与触点实测](profile-geometry-alpha23.json)

## 安装包

正式签名的安装包支持 ARM64 与 x86_64。已核对随包模型、权限清单、签名证书和 16 KiB 对齐。[更新清单](../updates/android-single.json) · [上一版键帽尺寸与连续删除的实测](https://github.com/rickcen01/ZhimoIME/blob/65b376e981ecb7368e7b0663945e825601c3a6fe/docs/VERIFICATION.md)

在 Android 15 选 GitLab，在 Android 8 选 GitHub，分别从已发布的 alpha22 经「一键更新」覆盖到 alpha23。两边均验证了取消后重试、一次系统安装确认、安装后显示最新版本，并校验已装 APK 的 SHA-256。Android 15 更新完成后，所有文件访问仍为系统默认的未授权状态。[GitLab 更新实测](software-update-0.16.0-alpha23-emulator-5590-gitlab.json) · [GitHub 更新实测](software-update-0.16.0-alpha23-emulator-5592-github.json)
