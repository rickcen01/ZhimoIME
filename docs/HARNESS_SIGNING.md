# 云电脑上的安卓正式签名

这份指南供使用维护者 GitHub 账号的构建 Harness 使用。签名包适用于已构建好的输入法和更新器，也适用于以后从源码构建的版本。运行时需要 Python 3.11 或更新版本、JDK 17 和 Android SDK Build Tools 35.0.0。设置好 `JAVA_HOME` 和 `ANDROID_HOME` 后，签名可以离线完成。

## 取一次签名包

用有私有仓库读取权限的 GitHub 身份下载 `ZhimoIME-Harness-Signing-v1.zip`。解压到云电脑上仅构建账号可读、位于源码仓库之外的目录。包中包含 PKCS#12 密钥库、别名和密码配置、签名脚本。脚本自动读取配置。[私有签名包](https://github.com/rickcen01/ZhimoIME-harness-signing/releases/tag/android-signing-v1)

已登录 GitHub CLI 的 Harness 可以直接运行下面两行。例子假设当前工作目录是构建账号的私有目录。

```sh
gh release download android-signing-v1 --repo rickcen01/ZhimoIME-harness-signing --pattern ZhimoIME-Harness-Signing-v1.zip
python -m zipfile -e ZhimoIME-Harness-Signing-v1.zip zhimo-signing
```

## 签已有的两个 APK

把下面的两个输入路径换成云电脑实际构建的文件。两个文件的顺序任意。脚本从 APK 清单读取包名、版本号和版本代码，完成 16 KB 对齐、签名和验签，并打印两份签后 APK 的 SHA-256。

```sh
python zhimo-signing/sign_release.py path/to/keyboard.apk path/to/updater.apk --out-dir signed
```

例如 `0.4.0-alpha06` 的输出是 `signed/ZhimoIME-0.4.0-alpha06-signed.zip`。解压后即可取得 `ZhimoIME-0.4.0-alpha06.apk` 和 `ZhimoHotwords-0.4.0-alpha06.apk`。只有这两个 APK 用于公开 Release。私有签名包本身具有正式签名权限。

## 从源码直接签名

仓库中的构建脚本也接受签名目录。在项目根目录运行下面两行，把 `path/to/zhimo-signing` 换成上一步解压目录的绝对路径。

```sh
python tools/build.py --release-signing-dir path/to/zhimo-signing
python tools/build.py --updater --release-signing-dir path/to/zhimo-signing
```

两种方式都会逐包核对 `alpha05` 正式签名证书的 SHA-256 指纹 `7255659277844f8204003c4c479f2d4c1131c969f97191eff61d61445c43dc31`。将签好的两个 APK 放入项目的 `dist`，按当前版本运行发布审计并生成更新清单。先发布两个已验签的 APK，确认均可下载，再把对应更新清单推到 `main`。[仓库发布说明](https://github.com/rickcen01/ZhimoIME#发布下一个可更新版本)
