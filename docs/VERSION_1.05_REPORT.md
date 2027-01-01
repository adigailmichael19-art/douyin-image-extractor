# Omni 1.05 交付报告（单字体 · OCR 代码集成 · 体积策略调整）

- 应用显示名：**Omni**；版本：`1.05`（`versionCode 27`）
- 包名 / `applicationId`：`com.douyin.extractor`（未改）
- 最低 / 目标 SDK：24 / 34；Gradle 8.7；JDK 17
- 仓库：`adigailmichael19-art/douyin-image-extractor`（改名由其他维护者处理）
- Release 资产名：`douyin-image-extractor-1.05.apk`

## 1. 本版改动

### 1.1 字体只保留一套

- 删除 `NotoSerifSC-Regular.otf`（11.6 MB）、`MaShanZheng-Regular.ttf`（5.9 MB）及各自 OFL 文件，只保留 `NotoSansSC-Regular.otf`（8.3 MB）与 `OFL.txt`。
- `DocumentToolsActivity` 移除 1.04 的「黑体 / 宋体 / 手写」预览字体切换按钮与三套字体缓存，恢复单字体异步加载；保留 1.04 的文档异步打开、按钮禁用、查找替换确认、毫秒文件名等控件修复。

### 1.2 APK 体积增长改为代码 / OCR 能力

- 新增依赖 `cz.adaptech.tesseract4android:tesseract4android:4.9.0`（JitPack，Apache-2.0）：内含 Tesseract OCR 5.5.1、Leptonica 1.85.0（BSD-2-Clause）、libjpeg v9f、libpng 1.6.48 原生库；`abiFilters` 仅保留 `arm64-v8a` 与 `armeabi-v7a`（8 个 `.so`，约 13.0 MB，未压缩存储）。
- 新增 `tessdata_fast` 中文 `chi_sim.traineddata`（2,469,156 字节）与英文 `eng.traineddata`（4,113,088 字节）及 `LICENSE-tessdata.txt`（均 Apache-2.0）。
- 在 `android/gradle.properties` 启用 `android.useAndroidX=true`（Tesseract4Android 传递依赖 `androidx.annotation:1.3.0`）。
- 字体占用从 1.04 的约 21.2 MB（压缩后）降至约 7.2 MB；APK 反而由 24,960,231 字节增至 **27,885,679 字节（约 27.89 MB / 26.59 MiB）**，增量全部来自 OCR 原生代码与中英文语言数据，不使用字体填充。

### 1.3 离线图片 OCR

- 新增 `OcrEngine`：
  - `isImageExtension` 支持 `jpg/jpeg/png/webp/bmp/tif/tiff`；
  - `recognize(context, imageFile)` 先通过 `BitmapFactory` 边界解码校验图片，再把 `assets/tessdata` 的 `chi_sim+eng` 模型解压到 `filesDir/tesseract/tessdata`（已完整存在则复用），用 `TessBaseAPI` 在后台线程识别，结果用 `DocumentFormatter.cleanText` 清洗；
  - `TessBaseAPI` 每次识别独立创建并在 `finally` 中 `recycle()`，不阻塞主线程，不上传图片。
- `DocumentToolsActivity` 打开文件的 MIME 类型新增 `image/jpeg`、`image/png`、`image/webp`、`image/bmp`，识别图片时走 `OcrEngine`，文本进入现有编辑、查找替换、导出 DOCX/XLSX/排版 TXT 流程；状态栏显示「OCR 已识别 …」。

## 2. 验证结果

### 2.1 本地 VM 构建（2027-01-01）

- JVM 单测：**177/177** 通过（新增 `V105ReleaseTest` 4 项，覆盖轮盘图标/主题色、单一字体与 OCR 数据、OCR 图片扩展名、版本号 `1.05 / versionCode 27`）
- Lint：**0 error / 75 warning**
- `assembleDebug`：通过
- 本地 APK：`android/app/build/outputs/apk/debug/app-debug.apk`
  - 大小：**27,885,679 字节（约 27.89 MB / 26.59 MiB）**
  - SHA-256：`422a9142a65ea4b294283e8ad9c264af70c89db283cf118668b8c9a25492c7c9`
  - `aapt2`：`application-label:'Omni'`，`versionCode='27'`，`versionName='1.05'`
  - 内容校验：仅含 `NotoSansSC-Regular.otf` 一套字体；含 `lib/arm64-v8a` 与 `lib/armeabi-v7a` 共 8 个 Tesseract/Leptonica `.so` 及 `assets/tessdata` 中英文模型。
- 设备端仪器测试：当前环境无可用 Android 模拟器，OCR 原生识别与图片选择流程未在真机运行验证；已通过单测、Lint、构建与 `aapt2` 静态校验。

### 2.2 GitHub Actions 发布验证（2027-01-01）

- 触发提交：`e0e96395a5bc2705f318e1ba55060451feefa5f8`（`ci(1.05): trigger Android build and release`，其前为 GitHub Actions bootstrap 提交的 1.05 内容提交）
- 工作流：`Android APK`，run id `53121266975`（run #57），耗时 `2m 29s`，结论成功
- Release：`v1.05`（标题「Omni 提取器 1.05」）与 `android-debug` 预发布（标题「Omni 调试版 APK」）均已刷新
- 下载地址：`https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.05/douyin-image-extractor-1.05.apk`
- CI APK：**27,885,679 字节（约 27.89 MB / 26.59 MiB）**
  - SHA-256：`32996808f97291b77db4fd8d2a6f342b53f6dca74846d0ecc3cc2df4b18a9034`
  - 签名证书 SHA-256：`924e3d267b95d514f2fbfabd50a6e89bc617fdd7c9e0f3dd5a2ca0b84b6211c9`（Android Debug，每次 CI 证书不同，升级前需先卸载旧版）
- 应用标签校验：`aapt2 dump badging` 确认 `application-label:'Omni'`、`versionCode='27'`、`versionName='1.05'`
- APK 组成校验：仅含 `assets/fonts/NotoSansSC-Regular.otf` 一套字体；含 `lib/arm64-v8a` 与 `lib/armeabi-v7a` 共 8 个 `.so` 及 `assets/tessdata` 中英文模型与许可证。
- 本地验收 APK 与 CI APK 字节数一致（27,885,679 字节），因签名/构建时间戳不同 SHA-256 不同（本地 `422a9142…`），应用内容一致。

## 3. 已知限制与后续建议

- OCR 原生库仅包含 `arm64-v8a` / `armeabi-v7a`；x86 / x86_64 设备或模拟器可安装并使用其余纯 Java 功能，但 OCR 不可用。
- 首次 OCR 会把约 6.6 MB 语言模型解压到应用私有目录；识别大图耗时取决于图片尺寸与 CPU，建议后续在界面增加进度提示与取消能力。
- Tesseract 对复杂版式、手写体、低分辨率图片识别率有限；后续可增加图片二值化/旋转矫正预处理与结果置信度显示。
- 微信接入可行性研究、网页版本与 Android 客户端不在本版范围内；本版继续只保留 Android 端。
