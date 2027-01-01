# Omni 1.051 交付报告（评论区分析返回控件修复）

- 应用显示名：**Omni**；版本：`1.051`（`versionCode 28`）
- 包名 / `applicationId`：`com.douyin.extractor`（未改）；构建配置与依赖同 1.05
- Release 资产名：`douyin-image-extractor-1.051.apk`

## 1. 修复内容

### 1.1 评论区分析顶栏返回控件

**问题原因**：`CommentAnalysisActivity` 的顶栏「← 返回」复用通用 `button()`，而顶栏给它的布局固定为 `76dp × 40dp`。Android 默认 `Button` 自带约 16dp 左右内边距与最小尺寸约束，加载较宽的 NotoSansSC 字体后，「← 返回」可用宽度不足，出现文字裁切/换行/上下不居中，点击热区高度也小于推荐的 44dp；1.04 给 WPS 文档工具箱的 `actionButton` 加过 padding/minHeight，但评论区分析页没有同步。

**修复方案**（`CommentAnalysisActivity.java`）：

- 新增专用 `backButton()`：左右内边距 10dp、`minWidth/minimumWidth = 0`、`minHeight/minimumHeight = 44dp`、`Gravity.CENTER`、单行显示、关闭 `includeFontPadding`、设置无障碍描述「返回上一页」；
- 顶栏返回按钮布局由 `76dp × 40dp` 调整为 `88dp × 44dp`，保留白色圆角底与深色文字；
- 点击逻辑保持 `finish()` 不变；页面既有 `postUi` / 字体异步加载的 `isFinishing() || isDestroyed()` 保护继续有效。

### 1.2 版本与测试

- `versionName` `1.05` → `1.051`，`versionCode` `27` → `28`。
- 测试类 `V105ReleaseTest` 更新为 `V1051ReleaseTest`（5 项）：轮盘图标/主题色、单一字体与 OCR 数据、OCR 图片扩展名、评论区返回按钮源码回归断言、版本号 `1.051 / versionCode 28`。

## 2. 验证结果

### 2.1 本地 VM 构建（2027-01-01）

- JVM 单测：**178/178** 通过
- Lint：**0 error / 75 warning**
- `assembleDebug`：通过
- 本地 APK：`android/app/build/outputs/apk/debug/app-debug.apk`
  - 大小：**27,885,679 字节（约 27.89 MB / 26.59 MiB）**，与 1.05 一致（仅 Java 代码与版本元数据变化）
  - SHA-256：`9077a755a16ff8ed2f2c61ff90030271ccd5f24c08de153f74f03bd2abd1ebb6`
  - `aapt2`：`application-label:'Omni'`，`versionCode='28'`，`versionName='1.051'`
- 设备端仪器测试：当前环境无可用 Android 模拟器，返回按钮显示效果未在真机截图验证；已通过源码回归断言、单测、Lint、构建与 `aapt2` 静态校验。

### 2.2 GitHub Actions 发布验证（2027-01-01）

- 触发提交：`c90fc219292eb774e6e6dfb2bdaeea511eac65fd`（`ci(1.051): trigger Android build and release`，其前为 GitHub Actions bootstrap 提交的 1.051 修复提交）
- 工作流：`Android APK`，run id `53123730941`（run #58），耗时 `2m 8s`，结论成功
- Release：`v1.051`（标题「Omni 提取器 1.051」）与 `android-debug` 预发布（标题「Omni 调试版 APK」）均已刷新
- 下载地址：`https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.051/douyin-image-extractor-1.051.apk`
- CI APK：**27,885,679 字节（约 27.89 MB / 26.59 MiB）**
  - SHA-256：`ffe0145185838430bf16df3326de3776a802bf189aba259d38ec280ffd724505`
  - 签名证书 SHA-256：`7c1cfc5aaf5b36ac9e078c8dbe9c90f4b69043883c9f9a665becd20e795e6d58`（Android Debug，每次 CI 证书不同，升级前需先卸载旧版）
- 应用标签校验：`aapt2 dump badging` 确认 `application-label:'Omni'`、`versionCode='28'`、`versionName='1.051'`
- 本地验收 APK 与 CI APK 字节数一致（27,885,679 字节），因签名/构建时间戳不同 SHA-256 不同（本地 `9077a755…`），应用内容一致。

## 3. 已知限制

- 本版未改动 1.05 的单字体、OCR 原生库 arm64-v8a/armeabi-v7a 限制、无 BouncyCastle 明文 PDF 限制等；其余说明见 `docs/VERSION_1.05_REPORT.md`。
