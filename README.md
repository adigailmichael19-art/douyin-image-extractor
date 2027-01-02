# Omni

一个本地优先的 Android 内容提取与批量下载工具：抖音图文 / 视频 / 音乐原声、哔哩哔哩视频、YouTube 公开视频，以及任意公开分享链接 / 直链媒体；提取内容自动排版为 TXT 文档。

## 安装与运行

- Android 7.0+：[v1.15 APK](https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.15/douyin-image-extractor-1.15.apk)（versionCode 39，约 54.04 MiB / 56.67 MB；1.15 在本地大模型目录新增 **7 个非千问模型**：Gemma 3 1B / 4B、Llama 3.2 1B / 3B、SmolLM2 1.7B、Phi-3.5-mini 3.8B、Mistral 7B Instruct v0.3，并适配 Gemma / Llama 3 / Phi-3.5 / Mistral 对话模板，目录共 **15 个可下载 GGUF 模型**（约 378 MB–4.07 GB），仍为三路下载源、断点续传与固定 SHA-256 校验，APK 不内置模型；1.14 的千问全系列、1.13 单 Activity 顶部内嵌切换、1.12 工具箱与内置浏览器保持可用；不内置任何 API Key）· [android-debug 预发布](https://github.com/adigailmichael19-art/douyin-image-extractor/releases/tag/android-debug)

Android 自行构建（JDK 17、Android SDK 34、Gradle 8.7）：

```bash
cd android
gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --no-daemon
# 首次构建会从 Maven Central 下载 jsoup、commonmark-java、commons-text、pdfbox-android 等宽松许可依赖
# 建议用 gradle clean :app:assembleDebug 做干净构建，确保 APK 不含增量打包空洞
# 产物：android/app/build/outputs/apk/debug/app-debug.apk
```

## 用法

- **顶部三段切换（1.13 单 Activity 内嵌，参考抖音顶部页签）**：提取器 / 文档工具 / 大模型评论区三个核心入口固定在软件上方。1.13 不再为切换启动两个独立 Activity：`MainActivity` 成为唯一宿主，在同一个顶部栏下的 `section_host` 中切换三个 Section，零 Activity 启动、零窗口转场；选中页签以伪加粗 + 1.04 倍缩放呈现，20×3dp 粉色短条 160ms 滑动（缩放 110ms），新页内容 110ms 短淡入；文档首页与评论区在启动首帧后分段预热（220ms / 再延后 140ms），切走再切回不重建、不丢输入与编辑状态；按返回先由文档编辑器回首页，再回提取器。
- **底部工具箱与实时预览（1.12）**：右下角悬浮工具按钮移除，底部导航改为「提取 / 资源库 / 设置 / 工具箱」；工具箱包含图片转 PDF、合并 / 拆分 PDF、页面编辑、水印、PDF 转图片、压缩、文本编辑、**实时预览文件**、**文档工具**、**内置浏览器**。实时预览支持 PDF 逐页位图（最多 30 页）、图片、TXT / MD / HTML / DOCX / XLSX / PPTX / CSV（表格最多 500 行）；本地文件每秒检测变化自动重载，`content://` 文件为选中时的快照；文档工作台与文本编辑器提供编辑区分屏实时预览（240ms 防抖、可全屏、预览禁用 JS），最近文档可一键预览。
- **内置浏览器（1.12）**：工具箱「内置浏览器」、设置页仓库链接与更新弹窗均在内置浏览器打开；地址栏支持 `http/https`、裸域名补 `https://`、其它输入走百度搜索，提供后退 / 前进 / 刷新 / 主页 / 下载，下载交给系统 `DownloadManager`，其余协议拦截或交外部处理，禁止权限与地理位置请求。**内核为系统 Android System WebView（Chromium），未随 APK 重复打包**，标题栏显示实际内核版本。
- 轮盘包含 14 个平台入口：抖音、B站、XGIF、小红书、微博、快手、公众号、知乎、头条、YouTube、TikTok、Instagram、Reddit、通用；每个扇区使用平台主题色与应用图标，选中扇区常驻放大并在切换时回弹放大，输入链接自动旋转到对应平台。
- YouTube：输入 `watch?v=` / `youtu.be` / `shorts` / `live` / `embed` 链接即可解析公开视频的标题、作者、频道、时长、封面、发布日期、观看次数与简介，优选带音轨渐进 MP4（常见 360p / 720p）保存为 `video.mp4` 并自动排版 TXT；仅支持公开可播放且返回带音轨 MP4 的视频，登录/年龄/会员/地区限制、DRM、`signatureCipher`/PO Token 签名流与正在进行的直播会明确报错，不绕过限制；不合并分离音视频流，也不内置任何 API Key（默认解析公开 watch 页面内嵌数据，InnerTube 公开客户端 key 仅作为本地 `Config` 可选配置，不提交仓库）。
- 账号分页批量仅抖音 / B 站账号主页支持；YouTube 走专用公开视频适配器，其余平台仅按单条公开链接解析，且依赖公开页面结构，平台改版或登录墙可能导致失败。XGIF 仅支持公开可访问的 X/Twitter 帖子；受保护账号（401/403）、限流（429）直接报错；GIF 转换依赖设备 `MediaMetadataRetriever`，JVM 单测只验证 GIF 编码器与接口逻辑。
- 评论区分析支持 B 站公开评论接口（含 `b23.tv`/`bili2233.cn` 短链、置顶与楼中楼展开，可填 Cookie 提高额度，触发风控/限流会如实提示）、Reddit 公开帖子评论（`/comments/<id>.json` 嵌套评论）与静态公开网页评论区（JSON-LD + 可见 DOM 抽取）；页面报告区显示完整评论摘录（按热度最多 100 条）。抖音评论需要平台签名、X 评论不在公开 syndication 接口中，均不绕过。评论抓取频率受平台限制，请勿批量滥用。
- 顶部「大模型评论区」页签进入评论区分析页面，页面提供「本地模型管理」：下载或导入 GGUF 后，抓取并分析会调用本地文字分析大模型（llama.cpp + GBNF 语法约束 + 后处理校验），输出摘要、整体情感与正/中/负比例、讨论主题（含评论依据摘录）、代表性观点、高频提问、建议与风险提示。**1.14 提供 8 个千问可下载模型**：Qwen3 0.6B Q4_K_M（378 MB，极速）、Qwen3 1.7B Q3_K_M（896 MB，推荐）、Qwen3 4B Q3_K_M（1.93 GB）、Qwen3 4B Q4_K_M（2.33 GB）、Qwen3 8B Q3_K_M（3.84 GB，旗舰）、Qwen2.5 3B Q4_K_M（1.96 GB）、Qwen2.5 1.5B Q4_K_M（1.04 GB）、Qwen2.5 0.5B Q4_K_M（469 MB）；**1.15 新增 7 个非千问模型**：Gemma 3 1B Q4_K_M（769 MB）、Gemma 3 4B Q4_K_M（2.32 GB）、Llama 3.2 1B Q4_K_M（770 MB）、Llama 3.2 3B Q4_K_M（1.88 GB）、SmolLM2 1.7B Q4_K_M（0.98 GB）、Phi-3.5-mini 3.8B Q4_K_M（2.23 GB）、Mistral 7B Instruct v0.3 Q4_K_M（4.07 GB）；应用会按模型文件名自动选择 ChatML（Qwen / SmolLM2）、Gemma 3、Llama 3.2、Phi-3.5 或 Mistral 对话模板。每个模型都有 ModelScope → hf-mirror → HuggingFace 三路下载源自动回退、断点续传与 SHA-256 校验，4B / 7B / 8B 建议 8GB / 12GB+ 内存并预留 1GB 以上可用空间。未下载模型、非 arm64-v8a 设备或推理失败时自动回退内置离线规则引擎并在报告里说明原因；模型与评论都不上传云端。页面仍保留「导出 AI 数据」（`TextAnalysisContract v1.0`）。
- 顶部「文档工具」页签进入独立于提取页的 WPS 风格文档工作台（工具箱中保留文档工具与 PDF / 文本相关入口），首页 + 编辑器：支持打开 PDF / DOCX / XLSX / PPTX / TXT / MD / HTML / CSV 与 JPG / PNG / WebP / BMP/TIFF 图片；多选图片批量 OCR（`tessdata_best` 中英文离线模型 + 图像增强/多遍择优）与扫描件 PDF 逐页 OCR（最多 30 页）；五标签 Ribbon（开始 / 插入 / 排版 / 视图 / 导出）提供撤销重做、标题/加粗/斜体/行内代码/列表/引用/表格/代码块/链接、一键排版、**实时分屏 / 全屏 HTML 预览**、字号调节、查找替换与 DOCX / XLSX / PDF / HTML / 排版 TXT / CSV 导出；XLSX 支持 `SUM/AVERAGE/MIN/MAX/COUNT/IF/ROUND` 等常用公式与样式，DOCX 支持标题样式/表格/页脚页码，PDF 按 A4 排版（标题/列表/表格/页眉页脚）；旧版二进制 `.doc/.xls/.ppt` 会明确提示；由于排除了 BouncyCastle，加密/签名 PDF 不做解密。
- **只处理公开且你有权保存的内容**：保留作者、来源链接与原始链接，不绕过登录、付费、DRM、访问控制或平台风控；请遵守平台规则与版权要求。遇到验证页 / 风控 / 权限限制会如实报错并停止该路径。

## 已知限制

- 仅支持公开可访问的内容；通用链接遇到登录墙、付费墙、验证码、401/403/429 或 DRM 时会直接报错，不绕过限制；HLS/DASH（`.m3u8`/`.mpd`）只记录地址，不下载分片流。
- 1.15 未执行真机 / 模拟器仪器测试，模型管理页、顶部切换与共享顶栏排版等均基于源码实现、JVM 单测（266/266）、Lint（0 error / 88 warning）、clean 构建与 `aapt2` / `apksigner` 静态校验，未做真机截图/触控/帧率/下载验收；旧 `androidTest` 中依赖旧 Activity / 旧顶部导航的运行时用例未运行（仅确认编译通过）。1.15 新增的 Gemma 3 / Llama 3.2 / SmolLM2 / Phi-3.5 / Mistral 总计 7 个非千问模型均**未纳入 1.10 主机基准或手机实测**，其中文输出质量、JSON 遵循度与生成速度尚未验证，只提供按模型家族匹配的对话模板；6GB / 8GB / 12GB 内存与 GB 级存储建议为估算值；新增模型的文件大小与 SHA-256 均取自 HuggingFace 官方 LFS 元数据，并已用 HEAD/Range 核对三路下载源文件大小与 GGUF 魔数。非千问模型受各自许可约束（Gemma Terms、Llama 3.2 Community License、MIT、Apache-2.0 等），应用只提供下载入口、不打包模型文件。内置浏览器使用设备系统 Android System WebView，WebView 过旧或缺失时不可用，未实现多标签、书签历史、无痕模式与自定义 UA；`content://` 预览是选中时快照；PDF 预览上限 30 页，表格预览上限 500 行。1.10 的本地文字大模型 JNI 仅打包 `arm64-v8a`，32 位或 x86 设备/模拟器上自动回退离线规则；模型质量与耗时数据来自 2 核 Linux 主机 llama.cpp CLI + 真实 Java 后处理器（非手机实测）：6 模型 × 3 场景原始综合分 Qwen3 1.7B Q3_K_M 最高（78.0），后处理后 79.8；18 份输出平均分 67.4 → 77.7；其中 Qwen2.5 1.5B Q4_K_M 综合分约 62.5、0.5B Q4_K_M 约 62.8，低于 Qwen3 1.7B；详见 `docs/VERSION_1.10_REPORT.md` 与 `docs/model_bench_1.10/`。OCR 原生库仅打包 `arm64-v8a` 与 `armeabi-v7a`，x86 设备或模拟器上 OCR 不可用；YouTube 解析/下载以 MockHttpServer 单测验证。
- CI 每次都用新的 Android debug 密钥签名，APK 证书每次不同；从旧版升级前需先卸载旧版（包名 `com.douyin.extractor` 与现有签名配置未改动，本地同一 debug key 构建可覆盖升级）。**不要提交签名文件、API Key 或其他密钥。**
- Android 的 PDF 编辑 / 水印 / 压缩基于 `PdfRenderer` 栅格重渲染，输出文字不可再编辑，原文件保留；文本编辑支持 `.txt` / `.md`，文档排版工具额外支持 `.html` / `.htm` 与粘贴文本。
- APK 约 54.04 MiB（56.67 MB，1.15 本地 clean 构建 56,670,513 字节，较 1.14 +4,100 字节，约 +0.007%）：只保留一套 Noto Sans SC 字体（压缩后约 7.2 MB），其余体积来自 `tessdata_best` 中英文模型（压缩后约 25.0 MB）、Tesseract4Android 4.9.0 原生库、llama.cpp 最小 JNI `libomni_llm.so`（arm64-v8a，已 strip，7,406,296 字节，约 7.4 MB）及 PDFBox-Android / 文档解析库与代码；**不包含 GGUF 模型文件，也不包含 GeckoView 等第三方浏览器内核**（浏览器使用系统 Android System WebView；Qwen / Gemma / Llama / SmolLM2 / Phi / Mistral 模型由用户按需下载到应用私有目录），不是空文件或字体填充。
- 平台图标来自 Simple Icons 16.42.0（CC0-1.0）与 Material Icons（Apache-2.0）；仅用于标识对应平台入口，商标归各自权利人所有。
- YouTube 仅处理公开可访问内容，不下载无音轨分离流、不绕过登录/付费/DRM/签名/风控；产物保留作者、频道与原始链接，请遵守 YouTube 服务条款与版权要求。

## 文档

- [1.15 交付报告（新增 Gemma / Llama / SmolLM2 / Phi / Mistral 非千问模型与对话模板）](docs/VERSION_1.15_REPORT.md)
- [1.14 交付报告（本地大模型下载目录扩展为 8 个 GGUF 模型）](docs/VERSION_1.14_REPORT.md)
- [1.13 交付报告（顶部三页单 Activity 内嵌切换、零窗口转场）](docs/VERSION_1.13_REPORT.md)
- [1.12 交付报告（顶部流畅化、底部工具箱、实时文件预览与内置浏览器）](docs/VERSION_1.12_REPORT.md)
- [1.11 交付报告（顶部三段切换，参考抖音顶部页签）](docs/VERSION_1.11_REPORT.md)
- [1.10 交付报告（独立文字分析大模型接入与多轮模型对比）](docs/VERSION_1.10_REPORT.md) · [评测数据](docs/model_bench_1.10/methodology.md)
- [1.063 交付报告（评论区分析增强与文字分析大模型接口）](docs/VERSION_1.063_REPORT.md)
- [1.062 交付报告（WPS 级文档工作台与 OCR 升级）](docs/VERSION_1.062_REPORT.md) · [OCR 实测数据](docs/OCR_BENCH_1.062.json)
- [1.061 交付报告（提取质量提升与真实语料对比）](docs/VERSION_1.061_REPORT.md) · [机器可读对比数据](docs/QUALITY_1.061.json)
- [1.06 交付报告（YouTube 公开视频提取）](docs/VERSION_1.06_REPORT.md)
- [1.052 交付报告（X HTTP 403：FxTwitter 备用解析与下载 Referer 回退）](docs/VERSION_1.052_REPORT.md)
- [1.051 交付报告（评论区分析返回控件修复）](docs/VERSION_1.051_REPORT.md)
- [1.05 交付报告（单字体、OCR 代码集成、版本 1.05）](docs/VERSION_1.05_REPORT.md)
- [1.04 交付报告（Omni 改名、控件修复、图标轮盘）](docs/VERSION_1.04_REPORT.md)
- [1.02 控件缺陷修复记录](docs/CONTROLS_FIX_1.02.md)
- [调研与许可证记录](docs/RESEARCH.md)
- [1.02 轮盘平台、XGIF、文档工具箱与评论区分析交付报告](docs/VERSION_1.02_REPORT.md)
- [1.02 性能对比](docs/PERFORMANCE_1.02.md)
- [1.01 抖音账号爬取优化与验收](docs/VERSION_1.01_REPORT.md)
- [1.00 账号抓取修复、图片预览与验收](docs/VERSION_1.00_REPORT.md)
- [Android 详细说明、构建与验收记录](android/README.md)
- [CHANGELOG](CHANGELOG.md) · [第三方参考与致谢](THIRD_PARTY_NOTICES.md) · [贡献指南](CONTRIBUTING.md) · [安全政策](SECURITY.md)

## 测试

```bash
cd android && gradle :app:testDebugUnitTest --no-daemon   # JVM 266 项
```

## 发布

推送到 `main` 后，GitHub Actions 依次运行 Android 单元测试、Lint、构建 APK，发布 `android-debug` 预发布并按 APK 的 `versionName` 发布 `v<版本号>` 发行版；资产名为 `douyin-image-extractor-<版本号>.apk`（为兼容既有升级链保持文件名与包名不变）。

## 许可证

[MIT](LICENSE)
