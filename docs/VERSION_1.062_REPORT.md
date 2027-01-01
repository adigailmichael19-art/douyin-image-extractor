# Omni 1.062 交付报告：WPS 级文档工作台与离线 OCR 升级

- 版本：`1.062`（`versionCode 32`），显示名 `Omni`，包名保持 `com.douyin.extractor`
- 日期：2027-01-02
- 范围：升级 OCR 识别能力、内置文档处理能力与文档工具界面（独立于提取工具），APK 控制在约 50 MB 以内
- 未新增 Maven / 原生依赖，未新增字体（仍只保留 `NotoSansSC-Regular.otf` 一套）

## 1. APK 体积实测（本地 debug 构建 vs 1.061）

| 项目 | 1.061 | 1.062 | 变化 |
| --- | ---: | ---: | ---: |
| debug APK 总大小（字节） | 27,910,255 | **49,160,671** | **+21,250,416（+76.1%）** |
| APK 总大小（十进制 MB / MiB） | 27.91 MB / 26.62 MiB | **49.16 MB / 46.88 MiB** | +21.25 MB |
| tessdata 压缩后 | 3,833,923 B | **25,022,890 B** | +21,188,967 B |
| ├ chi_sim.traineddata 压缩后 | 1,770,007 B | 12,070,182 B | +10,300,175 B |
| └ eng.traineddata 压缩后 | 2,059,486 B | 12,948,278 B | +10,888,792 B |
| 唯一字体 Noto Sans SC 压缩后 | 7,233,471 B | 7,233,471 B | **0（未变）** |
| dex 压缩后合计 | 1,815,805 B | 1,876,175 B | +60,370 B |
| 原生库（Tesseract4Android） | 13,029,256 B | 13,029,256 B | 0 |
| 其他 assets / res / other | 1,939,891 B | 1,939,888 B | -3 B |

- 体积增量 **99.7% 来自 OCR 模型从 `tessdata_fast` 升级为官方 `tessdata_best`**（原始模型：`chi_sim` 2,469,156 → 13,077,423 B；`eng` 4,113,088 → 15,400,601 B），并非字体填充或无用资源；代码增量约 60 KB。
- 本地 APK `49,160,671` 字节，低于 50,000,000 字节预算约 0.84 MB；`aapt2 dump badging`：`package name='com.douyin.extractor' versionCode='32' versionName='1.062'`、`application-label:'Omni'`、`minSdk 24`、`targetSdk 34`。
- 本地 APK SHA-256：`968081ee20371d39eb6d812889d152f611b2fce53f1d8eebec3309e5dfcacf2c`；本地 debug 证书 SHA-256：`6db5d44d0c4ba6bc92be4e8ace4b434b51f7e8623d13c54e9a48c6a817dc8750`。

## 2. OCR 能力升级

### 2.1 语言模型与数据管理
- 中英文模型替换为 Tesseract 官方 `tessdata_best`（Apache-2.0，随包保留 `assets/tessdata/LICENSE-tessdata.txt`）：`chi_sim.traineddata` 13,077,423 B、`eng.traineddata` 15,400,601 B。
- `OcrEngine.DATA_REVISION = "tessdata_best_2027_01_v1"`；首次识别或旧版解压的 `tessdata_fast` 文件仍存在时，按版本标记 + 最小字节数校验（中文 ≥10 MB、英文 ≥12 MB）自动重新解压到应用私有目录，避免继续使用旧模型。
- 仍使用 Tesseract4Android 4.9.0，语言 `chi_sim+eng`，不新增原生库或 Maven 依赖。

### 2.2 识别管线
- 新增 `OcrPreprocessor`（纯 Java）：亮度计算、直方图统计、Otsu 阈值与类间可分性；低对比（contrast < 72）、过亮/过暗、暗底自动判定需要增强；`enhance()` 执行暗底反相、1%–99% 对比度拉伸、可分性 ≥ 0.72 时二值化（否则保留灰度抗锯齿）。
- 重写 `OcrEngine`：EXIF 方向校正与最长边 2600px 缩放；原始图与增强图双版本按需识别并择优（首次置信度 <68 或非空白字符 <8 时补跑另一版本，评分 = 非空白字符数 ×（0.45 + 置信度/100））；返回文本、平均置信度、是否增强、pass 数、尺寸、耗时（`OcrResult`）。
- 文本后处理 `normalizeOcrText()`：去除中文字符间与中文标点前后多余空格，合并英文行末连字符断词、中文折行段落，保留空行分段、列表/编号/标题/表格竖线结构。
- 新增扫描件 PDF 逐页 OCR `recognizePdf()`：`PdfRenderer` 渲染每页（最长边约 2200px），复用单个 `TessBaseAPI`，支持进度回调、最多 30 页（超出提示拆分）；每页附 `--- 第 N 页 ---`。
- 文档工具箱新增「图片 OCR」多选批量识别（逐张进度、分节结果、平均置信度/增强数量统计）与「扫描件 PDF OCR」独立入口；普通打开 PDF 且文本过少时也自动转扫描件 OCR。

### 2.3 OCR 实测对比（Linux Tesseract CLI 4.1.1 + 同一模型/预处理代码）

测试环境：Linux x86_64，Tesseract CLI 4.1.1（`--oem 1 --psm 3 -l chi_sim+eng`），用 1.062 的 `OcrPreprocessor.java` 处理退化图、用 `normalizeOcrText` 后处理；**不是 Android 真机运行数据**。测试图由 NotoSansSC 字体渲染 285 字中文 + 英文 + 表格文本（1240×1400），退化图施加 0.6° 旋转、低对比映射 `130 + 0.25*v`、0.6 高斯模糊与 ±6 噪声（均值 191.88、对比度 7.52、Otsu 172、可分性 0.6766 → 触发增强）。共 14 个关键短语。

| 场景 | 模型 | 字符准确率 | CER | 编辑距离 | 关键短语命中 |
| --- | --- | ---: | ---: | ---: | ---: |
| 清晰渲染图 | tessdata_fast（1.061） | 96.72% | 3.28% | 8 | 14/14 |
| 清晰渲染图 | **tessdata_best（1.062）** | **99.18%** | **0.82%** | **2** | 14/14 |
| 退化图原始输入 | tessdata_fast | 98.77% | 1.23% | 3 | 14/14 |
| 退化图原始输入 | tessdata_best | 99.18% | 0.82% | 2 | 14/14 |
| 退化图 + OcrPreprocessor 增强 | tessdata_fast | 94.67% | 5.33% | 13 | 11/14（表格行丢失） |
| 退化图 + OcrPreprocessor 增强 | **tessdata_best** | **99.18%** | **0.82%** | **2** | **14/14** |

- 清晰图：字符准确率 96.72% → 99.18%，CER 3.28% → 0.82%，编辑距离 8 → 2；fast 模型在清晰图上多插入了一行「网 / 7F」噪声，best 模型无此问题。
- 退化图经增强后：fast 模型准确率下降至 94.67%（14 个关键短语丢 3 个，表格行缺失），best 模型维持 99.18% 与 14/14 命中。
- 样本为单个合成回归夹具，仅代表该场景的对比指标，不等同于所有真实拍照/扫描件的保证；机器可读数据见 `docs/OCR_BENCH_1.062.json`。Android 端 Tesseract4Android 5.5.1 的图片/PDF OCR、PDF 排版与 WebView 预览因当前环境无模拟器/真机，未做设备端实测。

## 3. 内置文档处理能力升级（WPS 级离线内核）

### 3.1 富文本标记与排版
- 新增 `RichTextMarkup`（纯 Java，可单测）：解析标题（`#`–`######`）、段落、**加粗**、*斜体*、`行内代码`、`[文字](链接)`、无序/有序列表、引用、围栏代码块、表格、分割线；支持转 HTML 片段、独立 HTML 文档（内嵌响应式排版 CSS）与纯文本；标题/正文拆分、A4 页数粗估。
- 新增 `DocumentPdfWriter`（Android `PdfDocument` + `StaticLayout`，使用唯一 Noto Sans SC）：A4（595×842 pt）多页排版，页眉（文档标题 + Omni 文档）、页脚页码、标题层级、加粗/斜体/行内代码、列表悬挂缩进、引用块、代码块、带表头底色/自适应列宽/跨页分页的表格、分割线；长段落自动分页续排。

### 3.2 Office 内核 `OfficeDocumentToolkit`
- **DOCX 导出**：由纯段落升级为真 Word 样式结构——`styles.xml`（Normal / Title / Heading1-3 / Quote / Code / ListParagraph / TableGrid）、`settings.xml`（打开时更新域）、`footer1.xml`（`PAGE` 域页码）、真实标题样式、加粗/斜体/行内代码底纹、列表缩进、引用样式、代码块逐行段落、带边框与表头底色的表格、分割线（段落下边框）、A4 页面与页边距；旧签名 `writeDocx(File, String, String)` 与文本提取保持兼容。
- **XLSX 导出**：新增 `styles.xml`（表头加粗 + `DDEBE8` 填充 + 细边框、数字单元格样式、Noto Sans SC 字体）；冻结首行、自动筛选、按显示宽度（中文 2 列宽）自适应列宽；数字写为数值单元格；`=公式` 写为 `<f>` 真公式并由公式引擎写入正确缓存 `<v>`；支持制表符、带引号 CSV 与 Markdown 表格输入。
- **XLSX 导入**：遇到公式单元格时先解析 `rawCells` 并递归求值（带循环引用保护），再回退缓存值；可读取本应用导出的 `SUM/IF` 等公式结果。
- **CSV**：新增 `extractCsv`、`writeCsv`、`splitTableRows`（TSV / RFC 4180 引号转义 / Markdown 表格），CSV 导出可被表格软件直接打开。
- **旧版格式提示**：`.doc/.xls/.ppt` 明确提示另存为 `x` 格式；`.html/.htm/.md` 文本提取走 `DocumentFormatter`。

### 3.3 轻量电子表格公式引擎 `SpreadsheetEngine`
- 纯 Java，无第三方依赖：单元格引用（`A1`、`$A$1`、`Sheet1!A1`）、区域（`A1:B2`）、算术 `+ - * / ^`、一元正负、比较 `= <> > < >= <=`、字符串字面量、括号嵌套；
- 函数：`SUM`、`AVERAGE`/`AVG`、`MIN`、`MAX`、`COUNT`、`COUNTA`、`ROUND`、`ABS`、`INT`、`SQRT`、`POWER`、`IF`、`AND`、`OR`、`CONCAT`/`CONCATENATE`、`LEN`；
- 错误码：`#VALUE!`、`#DIV/0!`、`#REF!`、`#NAME?`、`#NUM!`；数字格式化（整数去 `.0`、最多 6 位小数、极小值归零）。

## 4. 文档工具界面（WPS 风格）

`DocumentToolsActivity` 重构为「首页 + 编辑器」双屏（独立于提取页，入口仍为工具面板第 10 项「文档工作台」）：

- **首页**：蓝绿渐变 Hero、四张快捷卡（打开文档 / 图片 OCR / 扫描件 PDF OCR / 新建文档）、自动保存草稿卡片（继续编辑草稿）、最近文档（扫描 `wps_lab` 与 `douyin_docs`，显示格式角标/大小/时间、点击打开）、空状态与离线说明。
- **编辑器顶栏**：← 首页、文档名、预览/编辑切换；状态条显示当前任务进度与总结。
- **五标签 Ribbon**：
  - 开始：撤销、重做、加粗、斜体、行内代码、标题 1/2/3、查找替换、字数统计；
  - 插入：无序列表、有序列表、引用、分割线、代码块、表格模板、链接；
  - 排版：一键排版（清理行尾空白、合并多余空行、规范标题/表格/列表间距）、清除空行、转纯文本、移除标记、首行缩进；
  - 视图：实时预览、字号 −/＋、重置字号、刷新预览；
  - 导出：DOCX、XLSX、PDF、HTML、排版 TXT、CSV。
- **编辑区**：离线 Noto Sans SC 字体异步加载、撤销/重做栈（最多 40 步）、自动保存草稿（1.4 秒防抖 + `onPause`）、底部实时统计（字数/词数/段落/行数/预计 PDF 页数）；预览使用 WebView 加载安全 HTML（禁用 JavaScript），与导出 HTML/PDF 共享同一套 `RichTextMarkup` 排版。
- 保留原有 `openFromUri`、保留格式替换 `replaceInArchive`（DOCX/XLSX/PPTX）、`setBusy` 并发保护和生命周期回调检查；替换/打开/导出都在后台线程执行。

## 5. 测试与构建验证

- **JVM 单测：218/218 通过**（1.061 基线 201 项；1.062 新增 `V1062ReleaseTest` 8 项 + `V1062FeaturesTest` 15 项，移除旧 `V1061ReleaseTest` 6 项并重写为 `V1062ReleaseTest` 版本断言，净增 17 项）。
  - `V1062ReleaseTest`：版本 `1.062 / 32`、唯一字体与 tessdata_best 模型大小/版本标记、OCR 图片扩展名、轮盘主题色与图标、评论区返回按钮回归、YouTube 路由回归、WPS 文档工作台源码结构断言、无硬编码 `AIzaSy` 密钥。
  - `V1062FeaturesTest`：OCR 低对比/暗底判定与增强对比度、OCR 文本规范化（中文空格/标点/英文连字符/中文折行）、公式引擎常用函数与错误码、单元格引用/列名、富文本块与行内样式解析、HTML/纯文本渲染、标题拆分与页数估算、样式化 DOCX（styles/footer/表格/加粗/斜体）、样式化 XLSX（冻结首行/公式缓存/`IF`/`SUM`/`AVERAGE`/自动筛选/表头填充）、Markdown 表格与公式引用、CSV 引号往返、旧 DOCX/TXT 兼容。
- **Lint：0 error / 62 warning**（1.061 为 0 error / 75 warning）。
- **构建命令**：`cd android && gradle clean :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --no-daemon` 通过。
- **本地产物**：`android/app/build/outputs/apk/debug/app-debug.apk`，**49,160,671 字节**，SHA-256 `968081ee20371d39eb6d812889d152f611b2fce53f1d8eebec3309e5dfcacf2c`。
- **GitHub Actions 发布**：`Android APK` run #62 成功（2m 19s，run id `53181887486`），发布 `v1.062` 并刷新 `android-debug`；CI APK **49,160,671 字节**（与本地 clean build 一致），SHA-256 `ffa006f037eb3d82d52e65e29e977b8ec1eb0f4e8b98c5d44dc2336999d4787f`，证书 SHA-256 `bc6f2bfd32d4de81c77429804b8e6b178231fed31bd7a471fcd9a3b0d3a043b0`；`aapt2` 确认 `versionCode='32'`、`versionName='1.062'`、`application-label:'Omni'`；资产 `https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.062/douyin-image-extractor-1.062.apk`。发布说明：首次引导推 main 因本地基线缺少远端 1.061 的 `gradle.properties` 注释行而在 `git apply` 冲突，基于远端 main `89825fd` rebase 后第二次成功，并在触发提交中补回 `org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8`。
- **验证边界**：当前环境无 Android 模拟器/真机，未运行设备端仪器测试；PDF 导出/预览依赖 Android `PdfDocument`、`StaticLayout`、`WebView`，仅通过编译、源码断言与 JVM 纯 Java 单测验证，未做真机渲染核对；OCR 对比为 Linux Tesseract CLI 实验（见 2.3 节）。

## 6. 已知限制

- `tessdata_best` 模型更大，首次识别解压耗时与内存占用高于 `tessdata_fast`（本环境无真机，未测具体毫秒/内存）；旧版已解压的 `tessdata_fast` 会在版本检查后自动替换。
- WPS 文档工作台为离线轻量实现：富文本采用 Markdown 子集标记 + HTML/PDF/DOCX 排版，不是所见即所得的完整 Word 引擎；XLSX 公式引擎覆盖常用函数，不含数组公式、跨表区域、图表与宏；旧版二进制 `.doc/.xls/.ppt` 不支持；加密/签名 PDF 不解密（PdfBox-Android 排除了 BouncyCastle）。
- 无设备端实测：PDF 排版、扫描件 PDF OCR、多图 OCR 选择器、WebView 预览与草稿恢复未在真机/模拟器上逐项验收；单元测试中 Android 类返回默认空实现，仅纯 Java 逻辑可测。
- YouTube 真网在本环境仍为 HTTP 503 的既有网络限制未变化；本版改动不涉及平台访问控制与合规边界。
