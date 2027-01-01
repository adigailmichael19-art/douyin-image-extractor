# Omni

一个本地优先的 Android 内容提取与批量下载工具：抖音图文 / 视频 / 音乐原声、哔哩哔哩视频、YouTube 公开视频，以及任意公开分享链接 / 直链媒体；提取内容自动排版为 TXT 文档。

## 安装与运行

- Android 7.0+：[v1.11 APK](https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.11/douyin-image-extractor-1.11.apk)（versionCode 35，约 54.01 MiB / 56.64 MB；1.11 把「提取器 / 文档工具 / 大模型评论区」三个入口改为顶部抖音风格三段切换：深色通栏、选中白色加粗、粉色短指示条滑动、点按水波纹，并移除提取卡片内旧按钮；1.10 的评论区本地文字分析大模型保持可用：llama.cpp + GGUF 在手机端完全离线运行，应用内「本地模型管理」按需下载 Qwen3 1.7B Q3_K_M（推荐）/ Qwen3 0.6B Q4_K_M（极速）或导入本地 GGUF，支持多源回退、Range 断点续传与 SHA-256 校验；模型不打包进 APK，未下载模型或 32 位设备自动回退离线规则；仅保留 Noto Sans SC 一套离线字体，不内置任何 API Key）· [android-debug 预发布](https://github.com/adigailmichael19-art/douyin-image-extractor/releases/tag/android-debug)

Android 自行构建（JDK 17、Android SDK 34、Gradle 8.7）：

```bash
cd android
gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --no-daemon
# 首次构建会从 Maven Central 下载 jsoup、commonmark-java、commons-text、pdfbox-android 等宽松许可依赖
# 建议用 gradle clean :app:assembleDebug 做干净构建，确保 APK 不含增量打包空洞
# 产物：android/app/build/outputs/apk/debug/app-debug.apk
```

## 用法

- **顶部三段切换（1.11，参考抖音顶部页签）**：提取器 / 文档工具 / 大模型评论区三个核心入口固定在软件上方，所有页面都能直接横切：选中页签白色加粗并放大、未选中灰绿弱化、底部 20dp 粉色短条 240ms 滑动、点按有水波纹；从二级页切回「提取器」会回到提取首页，文档工具与大模型评论区用 `REORDER_TO_FRONT` 复用实例保留输入与报告；提取器卡片内旧的「WPS 文档工具箱」「评论区分析」按钮已移除。
- 轮盘包含 14 个平台入口：抖音、B站、XGIF、小红书、微博、快手、公众号、知乎、头条、YouTube、TikTok、Instagram、Reddit、通用；每个扇区使用平台主题色与应用图标，选中扇区常驻放大并在切换时回弹放大，输入链接自动旋转到对应平台。
- YouTube：输入 `watch?v=` / `youtu.be` / `shorts` / `live` / `embed` 链接即可解析公开视频的标题、作者、频道、时长、封面、发布日期、观看次数与简介，优选带音轨渐进 MP4（常见 360p / 720p）保存为 `video.mp4` 并自动排版 TXT；仅支持公开可播放且返回带音轨 MP4 的视频，登录/年龄/会员/地区限制、DRM、`signatureCipher`/PO Token 签名流与正在进行的直播会明确报错，不绕过限制；不合并分离音视频流，也不内置任何 API Key（默认解析公开 watch 页面内嵌数据，InnerTube 公开客户端 key 仅作为本地 `Config` 可选配置，不提交仓库）。
- 账号分页批量仅抖音 / B 站账号主页支持；YouTube 走专用公开视频适配器，其余平台仅按单条公开链接解析，且依赖公开页面结构，平台改版或登录墙可能导致失败。XGIF 仅支持公开可访问的 X/Twitter 帖子；受保护账号（401/403）、限流（429）直接报错；GIF 转换依赖设备 `MediaMetadataRetriever`，JVM 单测只验证 GIF 编码器与接口逻辑。
- 评论区分析支持 B 站公开评论接口（含 `b23.tv`/`bili2233.cn` 短链、置顶与楼中楼展开，可填 Cookie 提高额度，触发风控/限流会如实提示）、Reddit 公开帖子评论（`/comments/<id>.json` 嵌套评论）与静态公开网页评论区（JSON-LD + 可见 DOM 抽取）；页面报告区显示完整评论摘录（按热度最多 100 条）。抖音评论需要平台签名、X 评论不在公开 syndication 接口中，均不绕过。评论抓取频率受平台限制，请勿批量滥用。
- 顶部「大模型评论区」页签进入评论区分析页面，页面提供「本地模型管理」：下载或导入 Qwen3 GGUF 后，抓取并分析会调用本地文字分析大模型（llama.cpp + GBNF 语法约束 + 后处理校验），输出摘要、整体情感与正/中/负比例、讨论主题（含评论依据摘录）、代表性观点、高频提问、建议与风险提示；下载源按 ModelScope → hf-mirror → HuggingFace 自动回退。未下载模型、非 arm64-v8a 设备或推理失败时自动回退内置离线规则引擎并在报告里说明原因；模型与评论都不上传云端。页面仍保留「导出 AI 数据」（`TextAnalysisContract v1.0`）。
- 顶部「文档工具」页签进入独立于提取页的 WPS 风格文档工作台（底部工具面板仍保留 9 个常用 PDF / 文本工具），首页 + 编辑器：支持打开 PDF / DOCX / XLSX / PPTX / TXT / MD / HTML / CSV 与 JPG / PNG / WebP / BMP/TIFF 图片；多选图片批量 OCR（`tessdata_best` 中英文离线模型 + 图像增强/多遍择优）与扫描件 PDF 逐页 OCR（最多 30 页）；五标签 Ribbon（开始 / 插入 / 排版 / 视图 / 导出）提供撤销重做、标题/加粗/斜体/行内代码/列表/引用/表格/代码块/链接、一键排版、实时 HTML 预览、字号调节、查找替换与 DOCX / XLSX / PDF / HTML / 排版 TXT / CSV 导出；XLSX 支持 `SUM/AVERAGE/MIN/MAX/COUNT/IF/ROUND` 等常用公式与样式，DOCX 支持标题样式/表格/页脚页码，PDF 按 A4 排版（标题/列表/表格/页眉页脚）；旧版二进制 `.doc/.xls/.ppt` 会明确提示；由于排除了 BouncyCastle，加密/签名 PDF 不做解密。
- **只处理公开且你有权保存的内容**：保留作者、来源链接与原始链接，不绕过登录、付费、DRM、访问控制或平台风控；请遵守平台规则与版权要求。遇到验证页 / 风控 / 权限限制会如实报错并停止该路径。

## 已知限制

- 仅支持公开可访问的内容；通用链接遇到登录墙、付费墙、验证码、401/403/429 或 DRM 时会直接报错，不绕过限制；HLS/DASH（`.m3u8`/`.mpd`）只记录地址，不下载分片流。
- 1.11 未执行真机 / 模拟器仪器测试，顶部栏视觉与点击切换基于源码实现、JVM 单测、`aapt2` 静态校验与 clean 构建，未做真机截图/触控验收；320dp 窄屏 + 系统大字体模式下「大模型评论区」可能截断，建议真机验收时重点检查。1.10 的本地文字大模型 JNI 仅打包 `arm64-v8a`，32 位或 x86 设备/模拟器上自动回退离线规则；当前环境无可用 Android 模拟器，验收基于 JVM 单测（245/245）、Lint（0 error / 66 warning）、clean `assembleDebug` 与 `aapt2` / `apksigner` 静态校验。模型质量与耗时数据来自 2 核 Linux 主机 llama.cpp CLI + 真实 Java 后处理器（同一份 `llama_engine.cpp`，非手机实测）：6 模型 × 3 场景原始综合分 Qwen3 1.7B Q3_K_M 最高（78.0），后处理后 79.8；18 份输出平均分 67.4 → 77.7，提问召回 0.21 → 0.40、提问精度 0.52 → 0.89、证据接地 0.51 → 1.00；详见 `docs/VERSION_1.10_REPORT.md` 与 `docs/model_bench_1.10/`。未在真机验证 JNI 端到端推理；下载源可达性取决于网络环境，模型文件本身不在 APK 内。OCR 原生库仅打包 `arm64-v8a` 与 `armeabi-v7a`，x86 设备或模拟器上 OCR 不可用（其余纯 Java 功能不受影响）；本构建环境到 `www.youtube.com` 出口仍返回 HTTP 503，YouTube 解析/下载以 MockHttpServer 单测验证。
- CI 每次都用新的 Android debug 密钥签名，APK 证书每次不同；从旧版升级前需先卸载旧版（包名 `com.douyin.extractor` 与现有签名配置未改动，本地同一 debug key 构建可覆盖升级）。**不要提交签名文件、API Key 或其他密钥。**
- Android 的 PDF 编辑 / 水印 / 压缩基于 `PdfRenderer` 栅格重渲染，输出文字不可再编辑，原文件保留；文本编辑支持 `.txt` / `.md`，文档排版工具额外支持 `.html` / `.htm` 与粘贴文本。
- APK 约 54.01 MiB（56.64 MB，1.11 本地 clean 构建 56,636,205 字节，较 1.10 仅 +152 字节）：只保留一套 Noto Sans SC 字体（压缩后约 7.2 MB），其余体积来自 `tessdata_best` 中英文模型（压缩后约 25.0 MB）、Tesseract4Android 4.9.0 原生库、llama.cpp 最小 JNI `libomni_llm.so`（arm64-v8a，已 strip，7,406,296 字节，约 7.4 MB）及 PDFBox-Android / 文档解析库与代码；**不包含 GGUF 模型文件**（Qwen3 模型由用户按需下载到应用私有目录），不是空文件或字体填充。
- 平台图标来自 Simple Icons 16.42.0（CC0-1.0）与 Material Icons（Apache-2.0）；仅用于标识对应平台入口，商标归各自权利人所有。
- YouTube 仅处理公开可访问内容，不下载无音轨分离流、不绕过登录/付费/DRM/签名/风控；产物保留作者、频道与原始链接，请遵守 YouTube 服务条款与版权要求。

## 文档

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
cd android && gradle :app:testDebugUnitTest --no-daemon   # JVM 245 项
```

## 发布

推送到 `main` 后，GitHub Actions 依次运行 Android 单元测试、Lint、构建 APK，发布 `android-debug` 预发布并按 APK 的 `versionName` 发布 `v<版本号>` 发行版；资产名为 `douyin-image-extractor-<版本号>.apk`（为兼容既有升级链保持文件名与包名不变）。

## 许可证

[MIT](LICENSE)
