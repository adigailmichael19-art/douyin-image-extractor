# Omni 1.11 交付报告：顶部三段切换（参考抖音顶部页签）

- 版本：`1.11`（`versionCode 35`）
- 包名 / 显示名：`com.douyin.extractor` / `Omni`（保持不变）
- 发布日期：2027-01-02
- 需求原文：`提取器和文档工具，大模型分析评论区切换置于软件上方，参考抖音的设计，1.11`

## 一、实现结果

把原来分散在提取页链接卡片内的两个入口按钮（`WPS 文档工具箱`、`评论区分析`）移除，改为**三个主页面共用一条顶部三段切换栏**，所有页面顶部都可以直接横向切换：

| 顶部页签 | 对应页面 | 说明 |
| --- | --- | --- |
| 提取器 | `MainActivity` | 原有提取 / 资源库 / 设置都在这个主入口下；在资源库或设置页点顶部「提取器」也会回到提取底页 |
| 文档工具 | `DocumentToolsActivity` | WPS 风格文档工作台（Ribbon、OCR、DOCX/XLSX/PDF/HTML/TXT/CSV 导出等能力不变） |
| 大模型评论区 | `CommentAnalysisActivity` | 评论区抓取分析 + 1.10 本地文字分析大模型 / 本地模型管理（能力不变） |

### 1. 抖音风格视觉（`TopSectionBar`）

- **深色通栏顶栏**：52dp 高，两端取 `@color/world`（浅色 `#0F2322` / 夜间 `#081211`）与状态栏无缝衔接，中部向 `@color/world_2` 按 32% 混合轻微提亮，形成左右对称的深墨绿渐变，底部 2dp 投影；App 原本的 `windowLightStatusBar=false` 下保持白字状态栏。
- **三个等宽居中页签**：提取器 / 文档工具 / 大模型评论区（15sp，单行，`includeFontPadding=false`），任何宽度下都不会挤成两行。
- **选中态**：白色（`#FFFFFFFF`）加粗并放大到 1.06 倍；未选中弱化为灰绿（`#94A7A3`）常规字重，贴近抖音顶部「关注 / 推荐」的强弱对比。
- **短指示条**：20dp × 3dp 圆角粉色条（`#FE2C55`），底部居中于当前页签下方 6dp，切换时 240ms 减速滑动到目标页签（`translationX` 动画）；首次布局与字体异步加载重排时自动重新对齐。
- **点按水波纹**：每个页签使用 `RippleDrawable`（白色 20% alpha），点按有即时反馈。
- **无障碍**：每个页签 `selected` 状态与 `contentDescription`（如「大模型评论区，已选中」）同步；容器不再设置整体 contentDescription，避免 TalkBack 把三个页签合并成一个节点。

### 2. 页面接入与导航（`TopSectionNav`）

- **新增文件**
  - `android/app/src/main/java/com/douyin/extractor/TopSectionBar.java`：共享顶部栏控件（纯代码构建，无新增依赖、无新增字体、无 XML drawable）。
  - `android/app/src/main/java/com/douyin/extractor/TopSectionNav.java`：页签 → Activity 映射、Intent flags、零动画转场与 `attach()` 辅助方法。
- **主界面（`activity_main.xml` + `MainActivity`）**
  - 外层仍为 `FrameLayout`（底部玻璃导航坞 `bottom_dock`、`tool_scrim`、`tool_sheet` 保持根级覆盖层级不变）；内部新增竖向 `main_shell`：顶部 `TopSectionBar`（`top_section_bar`，52dp）+ `content_root`（`layout_height=0dp`、`layout_weight=1` 占满剩余高度）。
  - 在提取页点击「提取器」但当前停在资源库 / 设置时，回到提取底页；点击「文档工具」「大模型评论区」通过 `TopSectionNav.open()` 打开对应页面。
  - `onNewIntent()`：从二级页通过顶部「提取器」返回（`CLEAR_TOP | SINGLE_TOP` 复用主实例）时，自动 `showTab(TAB_EXTRACT)` 回到提取首页；分享 `ACTION_SEND` 仍按原逻辑粘贴链接。
  - **工具面板修复**：`content_root` 被包进 `main_shell` 后，原来 `new ToolSheetController(this, (View) contentRoot.getParent())` 的父容器不再包含根级的 `tool_scrim` / `tool_sheet`，改为从 `findViewById(android.R.id.content)` 查找，保证 9 项工具面板、遮罩、模糊背景仍正常工作。
  - 原提取卡片中的 `open_document_tools` / `open_comment_analysis` 按钮与对应点击绑定一并移除，不留重复入口。
- **文档工具（`DocumentToolsActivity`）**
  - `buildUi()` 由原来 `FrameLayout host` 改为竖向 `shell`：顶部 `TopSectionBar`（高亮 `SECTION_DOCUMENTS`）+ 原有 `contentHost`（首页 / 编辑器）作为 `weight=1` 容器；`applyTypeface(rootView, ...)` 仍能遍历整个新根；`rootView = shell`。
  - 返回键：编辑器可见且未忙碌时仍先回文档首页（原行为）；在文档首页按返回键通过 `TopSectionNav.open(SECTION_EXTRACT)` 回到提取器，而不是退出到已不在栈顶的旧页面。
- **大模型评论区（`CommentAnalysisActivity`）**
  - `buildUi()` 的竖向 `root` 最顶部插入 `TopSectionBar`（高亮 `SECTION_COMMENTS`），下方保留原深色 header（含 1.051 修复过的固定 88×44dp `backButton()`）以及滚动报告区。
  - 返回键统一回到顶部「提取器」；`LocalTextAnalysisBackend.install(...)`、`本地模型管理` 入口、模型状态提示与报告渲染均保持不变。
- **返回栈与状态保持**
  - 切回提取器：`Intent.FLAG_ACTIVITY_CLEAR_TOP | FLAG_ACTIVITY_SINGLE_TOP`，回到已存在的 `MainActivity` 并清掉其上方的二级页。
  - 切到文档工具 / 大模型评论区：`Intent.FLAG_ACTIVITY_REORDER_TO_FRONT`，若页面已存在则复用实例，保留编辑器草稿、评论链接、Cookie 与报告内容。
  - `overridePendingTransition(0, 0)` 去掉系统左右滑入动画，配合顶栏指示条形成抖音式「原地横切」观感。

## 二、修改文件清单

- 新增：
  - `android/app/src/main/java/com/douyin/extractor/TopSectionBar.java`
  - `android/app/src/main/java/com/douyin/extractor/TopSectionNav.java`
  - `android/app/src/test/java/com/douyin/extractor/V111ReleaseTest.java`
  - `docs/VERSION_1.11_REPORT.md`
- 修改：
  - `android/app/src/main/java/com/douyin/extractor/MainActivity.java`
  - `android/app/src/main/java/com/douyin/extractor/DocumentToolsActivity.java`
  - `android/app/src/main/java/com/douyin/extractor/CommentAnalysisActivity.java`
  - `android/app/src/main/res/layout/activity_main.xml`
  - `android/app/src/main/res/values/strings.xml`（新增 `top_tab_extract` / `top_tab_documents` / `top_tab_comments`）
  - `android/app/build.gradle`（`versionCode 34 → 35`、`versionName 1.10 → 1.11`）
  - `README.md`、`CHANGELOG.md`、`android/README.md`
- 删除：
  - `android/app/src/test/java/com/douyin/extractor/V110ReleaseTest.java`（版本断言由 `V111ReleaseTest` 替换；1.10 的 `V110LocalModelTest` 11 项完整保留）

## 三、验证结果（本地 clean 构建）

- **JVM 单测**：**245/245** 通过。`V111ReleaseTest` 10 项覆盖：
  1. 版本 `1.11 / 35`；
  2. 顶栏三段常量、标题字符串、抖音风格配色/选中加粗/粉色短条/滑动/水波纹/无障碍/深色顶栏源码断言；
  3. 页签 → Activity 映射与 `CLEAR_TOP|SINGLE_TOP` / `REORDER_TO_FRONT` flags、零动画转场；
  4. `activity_main.xml` 中 `main_shell → top_section_bar → content_root(weight=1) → bottom_dock → tool_sheet` 的层级与 52dp 高度；
  5. 提取卡片旧 `open_document_tools` / `open_comment_analysis` 与旧 `new Intent(...)` 跳转无残留；
  6. `MainActivity` 顶栏接线、`onNewIntent` 回到提取页、`ToolSheetController` 改用 `android.R.id.content`；
  7. `DocumentToolsActivity` 顶栏高亮与返回键 + WPS 文档工作台核心能力回归（Ribbon 五标签、OCR、实时预览、六种导出等）；
  8. `CommentAnalysisActivity` 顶栏高亮与本地模型接线、1.051 返回按钮修复不回退；
  9. 单字体 `NotoSansSC-Regular.otf`（8,331,336 B）、`tessdata_best` 中英文模型、arm64-v8a `libomni_llm.so`（7,406,296 B）与 Qwen3 模型目录回归；
  10. 无硬编码 Google API Key。
- **Lint**：**0 error / 66 warning**（1.10 为 0 error / 68 warning；未新增任何 warning）。
- **编译**：clean `:app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:compileDebugAndroidTestJavaWithJavac` 全部通过（54 tasks，41s）。
- **本地 debug APK**：
  - 大小：**56,636,205 字节**（约 54.01 MiB / 56.64 MB；较 1.10 的 56,636,053 B 仅 +152 B，本次无新依赖/字体/原生库）。
  - SHA-256：`fce69d11e1060910d63db606585156479df55a0de74ab6cb1cbe4502c882cfe6`
  - debug 证书 SHA-256：`6db5d44d0c4ba6bc92be4e8ace4b434b51f7e8623d13c54e9a48c6a817dc8750`
  - `aapt2 dump badging`：`versionCode='35'`、`versionName='1.11'`、`application-label:'Omni'`、`minSdk 24`、`targetSdk 34`。
  - APK 内关键资产未变：`assets/fonts/NotoSansSC-Regular.otf` 8,331,336 B、`tessdata/chi_sim.traineddata` 13,077,423 B、`tessdata/eng.traineddata` 15,400,601 B、`lib/arm64-v8a/libomni_llm.so` 7,406,296 B。
- **GitHub Actions 发布**：`Android APK` run #65（2m 58s）成功，发布 `v1.11` 并刷新 `android-debug`；CI APK 56,636,205 字节（与本地 clean 构建一致）、SHA-256 `b1f2fdbc20f292f98dbcd24869fb788a7eb93f08450a6a296e146aa0f9a8e985`、debug 证书 SHA-256 `205c45e90a35b3560a859c694b5830c73bd971526c4a5a608b285944f223f011`；`aapt2` 确认 `versionCode='35'`、`versionName='1.11'`、`application-label:'Omni'`；发行资产 `https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.11/douyin-image-extractor-1.11.apk`。

## 四、验证边界

- 当前环境无 Android 模拟器 / 真机，未执行设备端仪器测试与真机截图验收；本轮对顶栏视觉、点击切换、返回栈与工具面板的确认基于源码实现、JVM 单测、`aapt2` / `apksigner` 静态校验与 clean 构建，**不声称已完成真机触控与视觉验证**。
- 顶部栏在 320dp 窄屏下按 15sp 单行估算可容纳（6 个汉字「大模型评论区」约 90dp，每页签约 106dp）；如真机厂商字体放大（系统字体缩放很大）可能出现截断，建议后续真机验收时重点看 320dp + 大字体模式。
- 文档工具与评论区内部的全部 1.062 / 1.063 / 1.10 能力未改动；1.11 仅调整入口位置、导航关系与页面外壳，模型推理、OCR、WPS 文档导出逻辑零改动。
- CI 每次使用新的 Android debug 密钥签名，APK 证书每次不同；从 1.10 或更旧版本升级前需先卸载旧版。
