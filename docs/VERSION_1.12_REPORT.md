# Omni 1.12 交付报告：顶部流畅化、底部工具箱、实时文件预览与内置浏览器

- 版本：`1.12`（`versionCode 36`）
- 包名 / 显示名：`com.douyin.extractor` / `Omni`（保持不变）
- 发布日期：2027-01-02
- 需求原文：`顶部切换不流畅，右下角工具整合到工具箱，实时预览文件，内置一个浏览器内核，1.12`

## 一、实现结果

### 1. 顶部三段切换流畅化

- **`TopSectionBar` 不再切换 Typeface**：选中加粗改用 `Paint.setFakeBoldText(selected)`，避免 `setTypeface` 触发整栏重新测量排版；指示条 `INDICATOR_DURATION_MS = 220ms`，选中缩放 `1.05f`、`TAB_SCALE_DURATION_MS = 150ms`。
- **减少布局打断**：新增 `lastTabsWidth`，只有栏宽真正变化（首帧 / 旋转 / 字号变化）才硬对齐，普通 `onLayout` 不再打断进行中的滑动；已有宽度时点击立即 `moveIndicator`，不再等待下一次 `post`。保留三段常量、抖音配色、20×3dp 粉色指示条、Ripple、无障碍描述与点击回调。
- **方向性转场**：`TopSectionNav` 以 170ms 的方向性转场替代 `overridePendingTransition(0, 0)` 硬切；提取器仍用 `CLEAR_TOP | SINGLE_TOP`，文档工具 / 大模型评论区仍用 `REORDER_TO_FRONT`，`res/anim/section_{enter,exit}_{forward,backward}.xml` 四个 alpha + translate 动画（170ms，decelerate）。
- **字体只加载一次**：新增 `OmniFonts` 全局缓存；`MainActivity` 启动即在后台解析唯一字体 `NotoSansSC-Regular.otf`，文档工具与评论区优先复用缓存，未命中时再加载，避免每次切页重复解析约 8 MB 字体。
- **文档工作台延迟构建编辑器**：`DocumentToolsActivity.buildUi()` 只构建首页；新建 / 打开 / 恢复草稿时才按需创建编辑器与预览 WebView；`applyTypeface` 跳过 `WebView` 内部子树。

### 2. 右下角工具整合为底部「工具箱」

- 底部导航坞由「提取 / 资源库 / 设置 + 右侧悬浮工具按钮」改为 4 个等宽主入口：**提取 / 资源库 / 设置 / 工具箱**。
- 移除 `tool_dock_button`、遮罩 `tool_scrim` 与底部弹层 `tool_sheet`；新增主界面内的 `panel_toolbox` + `toolbox_grid`，`ToolboxController` 直接切换面板，不再有遮罩和弹层动画；`ToolSheetController` 删除。
- `ToolCatalog` 扩为 11 个工具：图片转 PDF、合并 PDF、拆分 PDF、页面编辑、添加水印、PDF 转图片、压缩 PDF、文本编辑、**实时预览文件**（`TOOL_PREVIEW`）、**文档工具**（`TOOL_DOC`）、**内置浏览器**（`TOOL_BROWSER`）。
- 兼容说明：`res/values/ids.xml` 为已移除的 `tool_*` id 保留了编译占位，旧设备端测试源码仍可通过编译，但其中依赖旧浮钮 / 弹层的运行时用例未执行且预计失效。

### 3. 实时预览文件

- **独立预览页 `FilePreviewActivity`**：
  - PDF：`PdfRenderer` 逐页渲染为位图（目标宽度 720–1080px，最多 30 页，每页标签「第 N 页」）。
  - 图片：`BitmapFactory` 采样解码（最长边超过 1800px 降采样）。
  - TXT / MD / HTML / DOCX / XLSX / PPTX / CSV / TSV：后台解析为 HTML 后在禁用 JavaScript、禁用文件与 content 访问的 `WebView` 中显示（Markdown 走 `RichTextMarkup`，TXT 纯文本转义，CSV / TSV / XLSX 渲染为最多 500 行的表格并提示截断）。
  - 本地文件每秒轮询 `lastModified / length`，文件变化自动重新加载；顶部「实时刷新：开 / 关 / 仅本地文件」可切换；通过系统文件选择器选取的 `content://` 会先拷贝到 `cacheDir/preview` 并按 MIME 补扩展名，此类文件不轮询，状态显示「仅本地文件」。
  - 不支持类型 / 解析错误展示明确说明；`onDestroy` 释放 WebView 与位图。
- **文档工作台实时分屏预览**：编辑器内容区改为上下分屏（编辑区 + 预览区），编辑后 240ms 防抖刷新，预览内容缓存并在页面加载完成后恢复滚动位置；Ribbon 与顶栏新增「实时预览 / 关闭预览」「全屏预览 / 退出全屏」；预览 WebView 始终禁用 JS。最近文档列表新增「预览」按钮，直接进入 `FilePreviewActivity`。
- **文本编辑器实时预览**：`TextEditorActivity` 新增预览开关，正文或文件名改动后 240ms 防抖刷新（`.md` 富文本渲染，其余按纯文本预览）。

### 4. 内置浏览器

- **内核说明（如实）**：采用 **Android System WebView（Chromium）** 作为内核，在应用内实现完整浏览器外壳；**没有把 GeckoView 打包进 APK**。评估过 GeckoView 162.0.20261218144139：AAR 约 251 MB，`lib/xul/libxul.so` 每 ABI 约 156 MB、`libmozglue.so` 约 32 MB，压缩后仍会使 APK 增加约 110 MB 以上，与本项目离线构建及包体策略不符。
- **`BrowserEngine`**：`KERNEL_NAME = "Chromium WebView"`；开启 JS、DOM Storage、Database、缩放、宽视口、媒体需手势；禁用文件访问、content 访问、JS 自动开窗、多窗口；混合内容 `MIXED_CONTENT_NEVER_ALLOW`；API 26+ 开启 Safe Browsing；Cookie 接受与第三方 Cookie；仅在 debug 开启 WebContentsDebugging；`kernelLabel()` 读取 `WebView.getCurrentWebViewPackage()` 显示实际 Chromium WebView 版本，内核随系统 WebView 更新。
- **`BrowserUrl`**：`http/https` 原样保留；裸域名 / `localhost` 自动补 `https://`；含空格或普通词走百度搜索；空输入与 `omni://home` 显示离线起始页（GitHub / B 站 / 百度 / 知乎 / 抖音网页版 / Android 文档卡片）；拒绝 `javascript:`、`file:`、`data:`、`ftp://` 等。
- **`BrowserActivity`**：深色标题栏「内置浏览器」+ 内核版本、关闭、外部打开；地址栏 + 粉色「前往」、进度条、WebView；底部「后退 / 前进 / 刷新 / 主页 / 下载」。`WebViewClient` 将 http/https 留在内置浏览器、拦截其他协议与未知 scheme；主框架错误显示内置错误页，支持失败后刷新重试原地址；`WebChromeClient` 拒绝权限与地理位置请求；`DownloadListener` 仅接受 http/https，用系统 `DownloadManager` 下载到应用外部 Downloads 并提示「已加入下载」，「下载」按钮跳系统下载管理；返回键优先网页后退；`onPause/onResume/onDestroy` 规范释放并刷新 Cookie。
- **接入**：设置页仓库链接与更新弹窗链接改为在内置浏览器打开，不再调起外部浏览器；工具箱「内置浏览器」直接打开起始页。
- 未引入任何第三方浏览器库、未新增权限与原生库；APK 仅增加约 28 KB 代码。

## 二、修改文件清单

- 新增（`android/app/src/main/java/com/douyin/extractor/`）：
  - `OmniFonts.java`、`ToolboxController.java`
  - `FilePreviewRenderer.java`、`FilePreviewActivity.java`
  - `BrowserUrl.java`、`BrowserEngine.java`、`BrowserActivity.java`
- 新增资源：
  - `res/anim/section_enter_forward.xml`、`section_exit_forward.xml`、`section_enter_backward.xml`、`section_exit_backward.xml`
  - `res/values/ids.xml`（旧 `tool_*` id 编译占位）
- 新增测试：`V112ReleaseTest.java`（11 项）、`BrowserUrlTest.java`（5 项）、`FilePreviewRendererTest.java`（5 项）
- 修改：`TopSectionBar.java`、`TopSectionNav.java`、`MainActivity.java`、`DocumentToolsActivity.java`、`CommentAnalysisActivity.java`、`TextEditorActivity.java`、`ToolCatalog.java`、`UpdateController.java`、`activity_main.xml`、`activity_text_editor.xml`、`strings.xml`、`AndroidManifest.xml`（注册 `FilePreviewActivity`、`BrowserActivity`）、`ToolCatalogTest.java`、`app/build.gradle`（`versionCode 35 → 36`、`versionName 1.11 → 1.12`）
- 删除：`ToolSheetController.java`、`V111ReleaseTest.java`（版本断言由 `V112ReleaseTest` 替换；`V110LocalModelTest` 11 项保留）
- 文档：`README.md`、`CHANGELOG.md`、`android/README.md`、本报告

## 三、验证结果（本地 clean 构建）

- **JVM 单测**：**256/256** 通过（0 failures / 0 errors / 0 skipped）。
  - `V112ReleaseTest` 11 项：版本 `1.12 / 36`；顶部流畅化（`setFakeBoldText`、无 `tab.setTypeface(`、220ms、1.05 缩放、150ms、宽度守卫、立即滑动、保留配色 / Ripple / 三段）；四个方向转场动画与保留的导航 flags、无 0 动画；字体预加载与编辑器懒构建；底部四页签与工具箱替换旧浮钮弹层、`TAB_TOOLBOX`、`ToolboxController`、旧类与旧布局元素移除、预览 / 浏览器接线；文档实时分屏 / 全屏 / 防抖 / 滚动恢复 / 预览按钮；`FilePreviewActivity` 的 `PdfRenderer` / 30 页 / 图片 / Office / URI / 1 秒轮询 / 禁用 JS；浏览器内核配置 / Activity / manifest / 下载 / 权限 / 主界面与更新接线 / 无 SSL 忽略 / 禁多窗口；文本编辑器预览；既有 WPS / OCR / 本地模型 / 1.051 返回按钮 / 单字体 / tessdata / `libomni_llm.so` / Qwen3 模型回归；无硬编码 API Key。
  - `BrowserUrlTest` 5 项：URL 规范化与安全判断、裸域名补 https、搜索编码、危险 scheme 拒绝与起始页、起始页无 script。
  - `FilePreviewRendererTest` 5 项：扩展名识别、TXT 转义无 script、Markdown 走 `RichTextMarkup`、CSV / TSV / XLSX 表格与 500 行截断提示、HTML 原样。
  - `ToolCatalogTest` 更新为 11 项唯一工具并校验索引 8 的 `TOOL_PREVIEW` 与 `TOOL_LIBRARY` 别名。
- **Lint**：**0 error / 85 warning**（1.11 为 0 error / 66 warning；新增主要是新 Java 文案的 `SetTextI18n` 与移除旧工具面板后的 `UnusedResources`）。
- **编译**：clean `:app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:compileDebugAndroidTestJavaWithJavac` 通过（54 tasks，1m 2s）。
- **本地 debug APK**：
  - 大小：**56,664,377 字节**（约 54.04 MiB / 56.66 MB；较 1.11 的 56,636,205 B 增加 28,172 B，约 +0.05%，无新增依赖 / 字体 / 原生库）。
  - SHA-256：`d70c9964ce66245326e5697164e04f7563cd5522b933c9c6b4545237b216e616`
  - debug 证书 SHA-256：`6db5d44d0c4ba6bc92be4e8ace4b434b51f7e8623d13c54e9a48c6a817dc8750`
  - `aapt2 dump badging`：`versionCode='36'`、`versionName='1.12'`、`application-label:'Omni'`、`minSdk 24`、`targetSdk 34`。
  - APK 内关键资产未变：`NotoSansSC-Regular.otf` 8,331,336 B、`chi_sim.traineddata` 13,077,423 B、`eng.traineddata` 15,400,601 B、`lib/arm64-v8a/libomni_llm.so` 7,406,296 B。
- **GitHub Actions 发布**：`Android APK` run #66（2m 4s）成功，发布 `v1.12` 并刷新 `android-debug`；CI APK 56,664,377 字节（与本地 clean 构建大小一致，证书/时间戳不同故哈希不同）、SHA-256 `592748849ab0018241be987bee895e650bd880c43771eb3849931f05b640e973`、debug 证书 SHA-256 `a3bb3b2741f8b36193fd95176d814491cdecc3b6968db3fa4674c9bdd33066c8`；`aapt2` 确认 `versionCode='36'`、`versionName='1.12'`、`application-label:'Omni'`；发行资产 `https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.12/douyin-image-extractor-1.12.apk`。

## 四、验证边界

- 当前环境无 Android 模拟器 / 真机，**未执行设备端仪器测试、真机截图与触控验收**；顶部切换流畅度、底部工具箱、实时预览分屏、内置浏览器实际网页渲染 / 下载与文件预览轮询均基于源码实现、JVM 单测、静态校验与 clean 构建，**不声称已完成真机验证**。
- 旧 `androidTest` 中依赖旧右下角浮钮 / `tool_sheet` 弹层的运行时用例未运行，且预计会失败（仅验证了 `compileDebugAndroidTestJavaWithJavac` 编译通过）；当前 CI 仅运行 `testDebugUnitTest`、`lintDebug`、`assembleDebug`，不运行 `androidTest`。
- 内置浏览器的内核为系统 Android System WebView；设备 WebView 过旧或缺失时浏览器页面不可用（设置页链接仍走内置浏览器，无系统 WebView 时可改用其他浏览器打开仓库地址）。浏览器未实现多标签页、书签历史、无痕模式与自定义 UA。
- 文件预览的 `content://` 文件为选中时的一次性快照，不随源文件实时变化；PDF 预览最多 30 页；表格预览最多 500 行；Office 预览基于现有 `OfficeDocumentToolkit` 文本抽取，不保留复杂版式。
- CI 每次使用新的 Android debug 密钥签名，APK 证书每次不同；从 1.11 或更旧版本升级前需先卸载旧版。
