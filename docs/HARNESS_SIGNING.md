# 云电脑上的安卓正式签名

这份指南供使用维护者 GitHub 账号的构建 Harness 使用。当前仓库的签名脚本支持单个输入法 APK 和历史双包版本，沿用既有私有签名包里的证书。运行时需要 Python 3.11 或更新版本、JDK 17 和 Android SDK Build Tools 35.0.0。设置好 `JAVA_HOME` 和 `ANDROID_HOME` 后，签名可以离线完成。

## 取一次签名包

用有私有仓库读取权限的 GitHub 身份下载 `ZhimoIME-Harness-Signing-v1.zip`。解压到云电脑上仅构建账号可读、位于源码仓库之外的目录。包中包含 PKCS#12 密钥库、别名和密码配置、签名脚本。脚本自动读取配置。[私有签名包](https://github.com/rickcen01/ZhimoIME-harness-signing/releases/tag/android-signing-v1)

已登录 GitHub CLI 的 Harness 可以直接运行下面两行。例子假设当前工作目录是构建账号的私有目录。

```sh
gh release download android-signing-v1 --repo rickcen01/ZhimoIME-harness-signing --pattern ZhimoIME-Harness-Signing-v1.zip
python -m zipfile -e ZhimoIME-Harness-Signing-v1.zip zhimo-signing
```

## 给已有的 APK 签名

在当前源码仓库根目录运行，`--signing-dir` 指向解压的私有目录。使用源码仓库里的脚本。旧签名包内附的脚本只接受旧版双 APK。

```sh
python tools/sign_release.py path/to/keyboard.apk --signing-dir path/to/zhimo-signing --out-dir signed
```

脚本核对包名、版本和权限，完成 16 KB 对齐、签名和验签，并给出签后 APK 的 SHA-256。本版产物为 `signed/ZhimoIME-0.8.0-alpha11-signed.zip`。如需准备 alpha10 的最后一次双包迁移，可同时传入匹配的 `path/to/migration.apk`。

## 从源码直接签名

```sh
python tools/build.py --release-signing-dir path/to/zhimo-signing
```

两种方式都核对正式证书指纹 `7255659277844f8204003c4c479f2d4c1131c969f97191eff61d61445c43dc31`。将签好的主包放入 `dist`，运行发布审计并生成更新清单。alpha11 的迁移包使用 `tools/build.py --updater --release-signing-dir path/to/zhimo-signing` 构建。将同一签名 APK 发布到 GitHub Release，并用 `python tools/publish_gitlab_apk.py` 上传 GitLab 下载标签。确认两份文件可匿名下载，再把对应清单推到两个仓库的 `main`。[仓库发布说明](https://github.com/rickcen01/ZhimoIME#发布下一个可更新版本)
