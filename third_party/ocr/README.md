# 离线文字识别依赖

截图裁剪后的简体中文和英文在设备本地识别。仓库包含标准单线程 Android 库及两个 fast LSTM 模型，运行与常规构建均使用仓库内的文件。Gradle 从本地 AAR 取库，自带构建脚本取同一 AAR 的 `classes.jar` 和 ARM64、x86_64 的 JNI 库。两个模型在首次识别时写入应用私有免备份目录并验证 SHA-256。

| 输入 | 来源 | SHA-256 |
|---|---|---|
| `tesseract4android-4.9.0.aar` | [发布二进制](https://jitpack.io/cz/adaptech/tesseract4android/tesseract4android/4.9.0/tesseract4android-4.9.0.aar) · [4.9.0 源码与构建步骤](https://github.com/adaptech-cz/Tesseract4Android/tree/15c534717b1cb58261b58d4e4c1200c7f81f668c) | `bce5d6413a1a5ae3d7240033fbbc851ba3217d0a08d9769400e17a077f42cb2a` |
| `chi_sim.traineddata` | [简体中文权重](https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/87416418657359cb625c412a48b6e1d6d41c29bd/chi_sim.traineddata) | `a5fcb6f0db1e1d6d8522f39db4e848f05984669172e584e8d76b6b3141e1f730` |
| `eng.traineddata` | [英文权重](https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/87416418657359cb625c412a48b6e1d6d41c29bd/eng.traineddata) | `7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2` |

权重放在 `app/src/main/assets/ocr/`。AAR 包含 Tesseract 5.5.1、Leptonica 1.85.0、IJG libjpeg 9f、libpng 1.6.48。Tesseract4Android 的 Android 包装层延续 tess-two、Tesseract Tools for Android 的工作。该软件的一部分基于 Independent JPEG Group 的工作。库、模型与各组件的许可证和版权声明随 APK 一并分发。[随包许可](../../app/src/main/assets/ocr/licenses) · [权重说明](https://github.com/tesseract-ocr/tessdata_fast/tree/87416418657359cb625c412a48b6e1d6d41c29bd)
