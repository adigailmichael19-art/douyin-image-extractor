# Omni 1.04 交付报告（应用改名 · 控件修复 · 图标轮盘 · 25MB 资源）

- 应用显示名：**Omni**（`app_name`，桌面启动器与最近任务显示）
- 版本：`1.04`（`versionCode 26`；由 1.02 直接升级，跳过 1.03）
- 包名 / `applicationId`：`com.douyin.extractor`（未改，保留既有升级链）
- 最低 / 目标 SDK：24 / 34；Gradle 8.7；JDK 17
- 仓库：`adigailmichael19-art/douyin-image-extractor`（仓库改名由其他维护者处理，本报告下载地址使用当前有效仓库路径）
- Release 资产名：`douyin-image-extractor-1.04.apk`（沿用既有命名规则，避免破坏下载与升级脚本）

## 1. 本版改动

### 1.1 应用名为 Omni

- `android/app/src/main/res/values/strings.xml`：`app_name` = `Omni`。
- `README.md` 标题改为 `# Omni`；GitHub Actions 发布标题同步为「Omni 调试版 APK」「Omni 提取器 1.04」。
- `applicationId`、签名配置、包结构与资产文件名保持兼容。

### 1.2 轮盘主题色、应用图标与选中放大

- 新增 `PlatformIcons`：把 14 个轮盘平台与 3 个非轮盘平台映射到 Android Vector Drawable；图标来自 Simple Icons 16.42.0（CC0-1.0）以及 Material Icons（Apache-2.0）补充的抖音音乐符号、今日头条资讯符号、通用地球符号（详见 `THIRD_PARTY_NOTICES.md` 与 `docs/RESEARCH.md` 1.04）。
- `PlatformWheelView` 重绘：
  - 未选中扇区：对应平台主题色浅色底（80% 白混合）+ 白色圆形图标徽章 + 主题色 tint 图标；
  - 选中扇区：主题色实心扇区、外扩 6dp、白色描边与主题色光晕，最后绘制压在最上层；图标徽章半径 13.5dp、白色圆底 + 主题色 tint 图标，长平台名的标签按扇区可用弧宽自适应字号；
  - 切换选中平台时叠加 340ms 一次性弹性放大回弹（峰值外扩 13dp、徽章半径 17.5dp、图标随动放大），由独立 `ValueAnimator` 驱动并随 View 销毁取消；
  - 中央枢纽：主题色描边环 + 大号主题色图标 + 完整平台名称；
  - 仍保持单 View Canvas 自绘，不为每个扇区创建子 View，避免过度布局与重绘；保留 1.02 的轮盘索引修复、`ScrollView` 手势协商与生命周期保护。

### 1.3 APK 提升至约 25 MB

- 新增实际离线资源（非空文件填充）：
  - `NotoSerifSC-Regular.otf`（11,625,800 字节，SIL OFL 1.1，随包 `OFL-NotoSerifSC.txt`）
  - `MaShanZheng-Regular.ttf`（5,857,936 字节，SIL OFL 1.1，随包 `OFL-MaShanZheng.txt`）
  - 保留 `NotoSansSC-Regular.otf`（8,331,336 字节）与现有 PDFBox-Android、jsoup、commonmark-java、commons-text。
- `DocumentToolsActivity` 新增「预览字体：黑体 / 宋体 / 手写（点击切换）」控件：
  - 黑体使用 Noto Sans SC，宋体使用 Noto Serif SC，手写使用 Ma Shan Zheng；
  - 字体通过后台线程从 assets 加载并静态缓存，切换时异步加载、禁用来防重复点击，主线程不解析大字体；
  - 字体仅影响文档编辑区预览；导出 DOCX/XLSX 仍为轻量 OOXML，不嵌入字体，TXT 为纯文本。
- 体积构成：字体资源压缩后约 21.2 MB，其余为 PDFBox-Android、文档解析库与现有代码资源，总 APK 约 25 MB。

### 1.4 内部控件 bug 修复

| 控件 | 修复内容 |
| --- | --- |
| 轮盘 `WheelMath` | 修复 `indexAt` / `indexForTouch` 多算半个扇区导致点按、拖拽吸附、指针读数错位到相邻平台的问题；新增 1–24 扇区全量回归测试。 |
| 轮盘手势 | 位于 `ScrollView` 内时按下期间禁止父视图拦截；点击中央枢纽不再误选扇区；`ACTION_CANCEL` 取消拖动时回弹当前平台且不回调切换；外置选择与吸附后同步无障碍描述；半径预留指针与放大空间，避免顶部裁剪。 |
| 分享口令识别 | `PlatformApp.detect` 改为提取第一条完整 URL 再匹配平台域名，带前缀文字或多行链接时可正确联动轮盘。 |
| WPS 文档工具箱 | 打开文档改为后台复制 + 解析；打开/替换/导出期间禁用按钮与编辑区，防止重复点击写同一文件；旧回调增加页面生命周期校验；保留格式替换对「编辑区有未保存手工修改」弹窗确认并固定源文件快照；导出与报告文件名精确到毫秒。 |
| 评论区分析 | 抓取期间禁用抓取/保存按钮与输入框并显示「抓取中…」；保存按钮随报告内容自动启停；后台回调与字体加载校验 Activity 状态。 |

控件修复详细记录见 `docs/CONTROLS_FIX_1.02.md`。

## 2. 架构与兼容性

- 平台目录继续统一在 `PlatformApp`，页面与轮盘只消费统一模型；图标映射集中在 `PlatformIcons`，不把资源判断散落在页面中。
- 轮盘仍为单 `View` Canvas 自绘：扇区、徽章、文字共用 `Paint`，选中与旋转各一个短时 `ValueAnimator`（260ms 旋转 / 220ms 吸附 / 340ms 回弹），避免动画对象堆积与长任务阻塞主线程。
- `DocumentToolsActivity` 通过 `loadFontFromAssets` + 静态 `FONT_CACHE` 异步加载字体；操作状态统一由 `setBusy` 管理。

## 3. 验证结果

### 3.1 本地 VM 构建（2027-01-01）

- JVM 单测：**176/176** 通过（原 173 + `V104ReleaseTest` 3 项：轮盘图标/主题色、离线字体与许可证、版本号 `1.04 / versionCode 26`）
- Lint：**0 error / 76 warning**
- `assembleDebug`：通过
- 本地 APK：`android/app/build/outputs/apk/debug/app-debug.apk`
  - 大小：**24,960,207 字节（约 24.96 MB / 23.80 MiB）**
  - SHA-256：`67a6c7ec5a17eb5bf7440c0562cfedc6d3c76fba0fe7b6434aea1a09666ded29`
  - `aapt2`：`application-label:'Omni'`，`versionCode='26'`，`versionName='1.04'`
- 设备端仪器测试：当前环境无可用 Android 模拟器，未执行真机测试；已通过单测、Lint、构建与 `aapt2` 静态校验。

### 3.2 GitHub Actions 发布验证（2027-01-01）

- 触发提交：`dfaad73e16898d04e7645253a1cc630f89cd7ff1`（`ci(1.04): Omni release titles and workflow note`，其前为 1.04 内容提交 `feat(1.04): Omni label, wheel icons/theme colors/pop animation, 25MB fonts, control fixes`）
- 工作流：`Android APK`，run id `53119564401`（run #56），耗时 `2m 17s`，结论成功
- Release：`v1.04`（标题「Omni 提取器 1.04」）与 `android-debug` 预发布（标题「Omni 调试版 APK」）均已刷新
- 下载地址：`https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.04/douyin-image-extractor-1.04.apk`
- CI APK：**24,960,231 字节（约 24.96 MB / 23.80 MiB）**
  - SHA-256：`f0566c3f147abbd64a5e3feb9738014a2340ab28afb5cf1b49e3c1bfb607a798`
  - 签名证书 SHA-256：`bde8a730a392e7c7c19b0395c63d1d362f5144ca8e5fe00736fac77c80d61ed8`（Android Debug，每次 CI 证书不同，升级前需先卸载旧版）
- 应用标签校验：`aapt2 dump badging` 确认 `application-label:'Omni'`、`versionCode='26'`、`versionName='1.04'`
- 本地验收 APK 与 CI APK 因签名/构建时间戳差异字节数略有不同（本地 24,960,207 字节 / SHA-256 `67a6c7ec…`），应用内容一致。

## 4. 已知限制与后续建议

- 本版未做真机帧率采样；轮盘为单 View 自绘，建议后续在低端真机上用 GPU 渲染分析工具确认选中回弹与旋转同时进行时的帧率。
- 字体预览仅影响编辑区显示，导出的 DOCX/XLSX 不嵌入中文字体；如需完全还原版式，可后续接入字体嵌入或 PDF 导出。
- 平台图标用于标明对应平台入口，商标归各自权利人；如用于商业分发需自行确认各平台品牌规范。
- 微信接入可行性研究、网页版本与 Android 客户端不在本版范围内；本版继续只保留 Android 端。
