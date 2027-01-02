# Omni 1.13 交付报告：顶部三页单 Activity 内嵌切换、零窗口转场

- 版本：`1.13`（`versionCode 37`）
- 包名 / 显示名：`com.douyin.extractor` / `Omni`（保持不变）
- 发布日期：2027-01-02
- 需求原文：`顶部还是卡顿，继续提升速度，1.13`

## 一、根因与方案

### 1. 1.12 仍然卡顿的原因

- 1.12 虽然把跨页转场从 0ms 改为 170ms 方向动画，也缓存了字体，但顶部三段切换本质上仍是 **三个独立 Activity**：`TopSectionNav.open()` 调用 `startActivity()` + `overridePendingTransition()`。
- 指示条动画在源 Activity 上播放，系统窗口切换一开始就被打断；目标 Activity 首次进入时还要在主线程执行 `onCreate()`、`setContentView()`、`buildUi()`、查找全部控件与建立控制器，首帧必然掉帧。继续微调 `TopSectionBar` 的时长无法消除 Activity 启动这一最大成本。

### 2. 1.13 方案：单 Activity 宿主 + 三个内嵌 Section

- **`MainActivity` 成为唯一宿主**：共享一个 `TopSectionBar`，在同一窗口的 `section_host` 内切换「提取器 / 文档工具 / 大模型评论区」三个视图。
- **零 Activity 启动、零窗口转场**：顶部切换不再调用 `startActivity()`、不再使用 `overridePendingTransition()`、不再注册或跳转 `DocumentToolsActivity` / `CommentAnalysisActivity`；删除 `TopSectionNav` 与 4 个 `section_*` 转场动画。
- **三个页面状态常驻内存**：提取器保留原有底部四栏与子页状态；文档编辑器草稿、打开的文件、评论区输入与报告都留在内存中，切走再切回不重建、不丢状态。
- **首帧后分段预热**：`sectionHost.postDelayed(this::prewarmSections, 220L)` 在启动首帧之后才构建文档首页；评论区再延后 140ms 构建。若用户点击早于预热，`switchTopSection()` 同步 `ensure*Section()` 立即创建，保证首次切换也能完成。
- **轻量内容过渡**：目标 Section 以 `alpha 0.35→1` + 10dp 方向位移、`SECTION_FADE_MS = 110L`、`DecelerateInterpolator(1.8f)` 入场；隐藏页直接 `GONE`，无布局重建。
- **底部导航坞只在提取器页显示**：进入文档工具或大模型评论区时 `bottomDock` 设为 `GONE`，回提取器恢复，避免覆盖内嵌页内容。

### 3. 顶部栏进一步提速

- 指示条滑动 `220ms → 160ms`，选中缩放 `150ms → 110ms`、`1.05x → 1.04x`，使用减速插值。
- 修复同一次点击被处理两次的问题：1.12 中 `TopSectionBar` 点击先自行 `setActiveSection(section, true)`，宿主切页时再设一次，第二次会硬对齐并打断动画。1.13 改为 **页签点击只上报宿主**，由 `switchTopSection()` 统一调用一次 `setActiveSection(section, animate)`；`setActiveSection()` 对同一选中项直接返回，不再重复触发动画或硬对齐。
- 保留 `setFakeBoldText` 轻量加粗（不重建 Typeface）、`lastTabsWidth` 宽度守卫、已有宽度时立即滑动、抖音配色、20×3dp 粉色短指示条、Ripple 水波纹与无障碍描述。

### 4. 两个旧页面改为 ContextWrapper Section

- **`DocumentToolsSection extends ContextWrapper`**：
  - `DocumentToolsActivity` 改名并改造，去掉 `onCreate/onResume/onPause/onBackPressed` 等 Activity 生命周期与 `setContentView()`、`TopSectionBar`；
  - 新增 `View createView()`、`boolean handleBack()`、`void handleTopReselect()`、`void onHostPause()`、`void onHostDestroy()`、`boolean onActivityResult(...)`、`void goBack()`；
  - 通过 `host` 转发 `runOnUiThread`、`isFinishing/isDestroyed`、`startActivityForResult`；预览文件改用 `FilePreviewActivity.openLocal(host, file)`；保留编辑器懒构建、240ms 分屏实时预览、全屏预览、OCR、导出与 4101/4102/4103 请求码。
- **`CommentAnalysisSection extends ContextWrapper`**：
  - `CommentAnalysisActivity` 改名并改造，去掉 Activity 生命周期、`setContentView()`、`TopSectionBar`；新增 `createView()`、`onHostResume()` 刷新本地模型/引擎信息、`onHostPause()`、`onHostDestroy()`、`handleBack()`；
  - 保留 1.051 的 88×44dp 固定返回按钮、显式输入/报告文字颜色、`LocalTextAnalysisBackend.install`、评论抓取与导出。
- **主 Activity 路由**：
  - 顶部点击：同页时提取器回到 `TAB_EXTRACT`，文档工具若在编辑器则回文档首页；不同页调用 `switchTopSection(section, true)`。
  - `onBackPressed()`：文档编辑器优先 `documentsSection.handleBack()` 回首页，否则任何二级 Section 回到提取器，再走原有图库/文件/设置逻辑。
  - `onNewIntent()`：任何新意图先切回提取器；分享意图继续走原 `handleIncomingIntent()` 填链接。
  - `onPause()`：当前为文档 Section 时调用 `documentsSection.onHostPause()` 保存草稿；`onDestroy()` 释放文档 WebView 与回调；`onResume()` 在评论区页刷新模型/引擎信息。
  - `onActivityResult()`：先交给 `documentsSection.onActivityResult(...)`，命中 4101/4102/4103 直接返回，再走主界面 1001–1004 原有逻辑。
  - `AndroidManifest.xml`：移除 `DocumentToolsActivity` / `CommentAnalysisActivity` 声明；`MainActivity` 增加 `windowSoftInputMode="adjustResize"` 承接两个内嵌页的输入法缩放。

## 二、修改文件清单

- 新增（`android/app/src/main/java/com/douyin/extractor/`）：
  - `DocumentToolsSection.java`（由 `DocumentToolsActivity.java` 改造）
  - `CommentAnalysisSection.java`（由 `CommentAnalysisActivity.java` 改造）
- 删除：
  - `TopSectionNav.java`
  - `res/anim/section_enter_forward.xml`、`section_exit_forward.xml`、`section_enter_backward.xml`、`section_exit_backward.xml`
  - `DocumentToolsActivity.java`、`CommentAnalysisActivity.java`（改名迁移）
- 修改：
  - `MainActivity.java`（单 Activity 内嵌切换、预热、生命周期/返回/结果路由）
  - `TopSectionBar.java`（160ms / 110ms / 1.04x、点击只上报宿主、同项直接返回）
  - `res/layout/activity_main.xml`（新增 `section_host` 包裹 `content_root`，追加 `section_documents` / `section_comments`）
  - `AndroidManifest.xml`、`app/build.gradle`（`versionCode 36 → 37`、`versionName 1.12 → 1.13`）
  - 测试：`V112ReleaseTest.java → V113ReleaseTest.java`（版本与架构断言更新，保留 1.12 能力回归）；`V1063CommentAnalysisTest.java` 源码路径改为 `CommentAnalysisSection.java`
- 文档：`README.md`、`CHANGELOG.md`、`android/README.md`、本报告
- 无新增依赖、字体、原生库或权限；保持单字体 `NotoSansSC-Regular.otf` 与原有包体策略。

## 三、验证结果（本地 clean 构建）

- **JVM 单测**：**256/256** 通过（0 failures / 0 errors / 0 skipped）。
  - `V113ReleaseTest` 11 项：版本 `1.13 / 37`；顶部栏 160ms/110ms/1.04x、点击只上报宿主、同项不重复动画；单 Activity 架构（旧 Activity/TopSectionNav/转场动画全部移除、Manifest 清理、`section_host` 层级、主界面无 `overridePendingTransition`、`switchTopSection` 路径无 `startActivity/Intent`、220ms/140ms 预热、生命周期与结果路由、两个 Section 继承 `ContextWrapper` 且不再建顶栏/`setContentView`）；字体缓存与编辑器懒构建；底部四栏工具箱与 11 项工具回归；文档实时分屏/全屏/预览按钮；文件预览；内置 Chromium WebView 浏览器；文本编辑器预览；既有 WPS/OCR/本地模型/1.051 返回按钮/单字体/tessdata/`libomni_llm.so`/Qwen3 资产回归；无硬编码 API Key。
  - 其余既有测试（`BrowserUrlTest`、`FilePreviewRendererTest`、`ToolCatalogTest`、`V110LocalModelTest`、`V1063CommentAnalysisTest` 等）全部保持通过。
- **Lint**：**0 error / 88 warning**（1.12 为 0 error / 85 warning；新增 warning 属于 `UnusedResources` / `SetTextI18n` / `StaticFieldLeak` 等同类静态提示，无 error）。
- **编译**：clean `:app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:compileDebugAndroidTestJavaWithJavac` 通过（54 tasks，54s）。
- **本地 debug APK**：
  - 大小：**56,662,321 字节**（约 54.04 MiB / 56.66 MB；较 1.12 的 56,664,377 B 减少 2,056 B，约 -0.004%，无新增依赖/字体/原生库）。
  - SHA-256：`382f86273e2f19aaf3f130694afe136c80bd197c683c9392eca338883b8702aa`
  - debug 证书 SHA-256：`6db5d44d0c4ba6bc92be4e8ace4b434b51f7e8623d13c54e9a48c6a817dc8750`
  - `aapt2 dump badging`：`versionCode='37'`、`versionName='1.13'`、`application-label:'Omni'`、`minSdk 24`、`targetSdk 34`。
  - APK 内关键资产未变：`NotoSansSC-Regular.otf` 8,331,336 B、`chi_sim.traineddata` 13,077,423 B、`eng.traineddata` 15,400,601 B、`lib/arm64-v8a/libomni_llm.so` 7,406,296 B。

## 四、GitHub Actions 发布

- **GitHub Actions 发布**：`Android APK` run #67（2m 28s）成功，发布 `v1.13` 并刷新 `android-debug`；CI APK 56,662,321 字节（与本地 clean 构建大小一致，证书/时间戳不同故哈希不同）、SHA-256 `2817be13c4201c209980ff485a68be29cae5e43f6d00291cfbff615ab31e5939`、debug 证书 SHA-256 `fb2fe9e6ea826082d07fd70b8bca8eb9d7d768ae98345bb84039661ca210e633`；`aapt2` 确认 `versionCode='37'`、`versionName='1.13'`、`application-label:'Omni'`；发行资产 `https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.13/douyin-image-extractor-1.13.apk`。
- 发布提交：bootstrap workflow 推送 main 得到 `dee4f54`（树与本地 1.13 一致），随后 `5e980a41d4c9249ab4a09451e253721195f84585` 触发 CI run #67。

## 五、验证边界

- 当前环境无 Android 模拟器 / 真机，**未执行设备端仪器测试、真机截图与触控验收**；顶部切换速度、共享顶栏下的文档/评论区排版、输入法 `adjustResize`、返回键与草稿保存均基于源码实现、JVM 单测、静态校验与 clean 构建，**不声称已完成真机验证**。
- 顶部切换现在不再启动 Activity，首次切换的实际收益需在真机/模拟器上体感与帧率工具确认；预热构建的两个页面会常驻内存，低内存设备在系统回收时仍可能重新创建 Activity 并回到提取器页。
- 旧 `androidTest` 依赖旧 Activity / 旧顶部导航的用例未运行，仅确认 `compileDebugAndroidTestJavaWithJavac` 编译通过；当前 CI 仅运行 `testDebugUnitTest`、`lintDebug`、`assembleDebug`，不运行 `androidTest`。
- CI 每次使用新的 Android debug 密钥签名，APK 证书每次不同；从 1.12 或更旧版本升级前需先卸载旧版。
