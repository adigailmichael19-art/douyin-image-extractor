# Omni

一个本地优先的 Android 内容提取与批量下载工具：抖音图文 / 视频 / 音乐原声、哔哩哔哩视频、YouTube 公开视频，以及任意公开分享链接 / 直链媒体；提取内容自动排版为 TXT 文档。

## 安装与运行

- Android 7.0+：[v1.063 APK](https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.063/douyin-image-extractor-1.063.apk)（versionCode 33，约 46.91 MiB / 49.19 MB；1.063 升级评论区抓取分析：修复输入链接看不到文字、显式可读配色与失败原因直写报告、B 站短链/置顶/楼中楼与页面回退、Reddit 公开嵌套评论、通用网页 JSON-LD + DOM 评论抽取、完整评论摘录与主题/提问分析；新增可插拔文字分析大模型接口与 AI 数据导出，为下个版本独立文字分析模型预留；默认解析公开页面、不内置任何 API Key；显示名 Omni，仅保留 Noto Sans SC 一套离线字体，不新增依赖）· [android-debug 预发布](https://github.com/adigailmichael19-art/douyin-image-extractor/releases/tag/android-debug)

Android 自行构建（JDK 17、Android SDK 34、Gradle 8.7）：

```bash
cd android
gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --no-daemon
# 首次构建会从 Maven Central 下载 jsoup、commonmark-java、commons-text、pdfbox-android 等宽松许可依赖
# 建议用 gradle clean :app:assembleDebug 做干净构建，确保 APK 不含增量打包空洞
# 产物：android/app/build/outputs/apk/debug/app-debug.apk
```

## 用法

- 轮盘包含 14 个平台入口：抖音、B站、XGIF、小红书、微博、快手、公众号、知乎、头条、YouTube、TikTok、Instagram、Reddit、通用；每个扇区使用平台主题色与应用图标，选中扇区常驻放大并在切换时回弹放大，输入链接自动旋转到对应平台。
- YouTube：输入 `watch?v=` / `youtu.be` / `shorts` / `live` / `embed` 链接即可解析公开视频的标题、作者、频道、时长、封面、发布日期、观看次数与简介，优选带音轨渐进 MP4（常见 360p / 720p）保存为 `video.mp4` 并自动排版 TXT；仅支持公开可播放且返回带音轨 MP4 的视频，登录/年龄/会员/地区限制、DRM、`signatureCipher`/PO Token 签名流与正在进行的直播会明确报错，不绕过限制；不合并分离音视频流，也不内置任何 API Key（默认解析公开 watch 页面内嵌数据，InnerTube 公开客户端 key 仅作为本地 `Config` 可选配置，不提交仓库）。
- 账号分页批量仅抖音 / B 站账号主页支持；YouTube 走专用公开视频适配器，其余平台仅按单条公开链接解析，且依赖公开页面结构，平台改版或登录墙可能导致失败。XGIF 仅支持公开可访问的 X/Twitter 帖子；受保护账号（401/403）、限流（429）直接报错；GIF 转换依赖设备 `MediaMetadataRetriever`，JVM 单测只验证 GIF 编码器与接口逻辑。
- 评论区分析支持 B 站公开评论接口（含 `b23.tv`/`bili2233.cn` 短链、置顶与楼中楼展开，可填 Cookie 提高额度，触发风控/限流会如实提示）、Reddit 公开帖子评论（`/comments/<id>.json` 嵌套评论）与静态公开网页评论区（JSON-LD + 可见 DOM 抽取）；页面报告区显示完整评论摘录（按热度最多 100 条）。抖音评论需要平台签名、X 评论不在公开 syndication 接口中，均不绕过。评论抓取频率受平台限制，请勿批量滥用。
- 评论区分析页面提供「导出 AI 数据」，按 `TextAnalysisContract v1.0` 生成最多 80 条评论样本、统计指标、提示词与输出 Schema 的 JSON，供下个版本独立文字分析大模型使用；当前版本内置离线规则分析引擎，并支持运行时注册 `TextAnalysisBackend` 模型后端，不可用时自动回退离线规则。
- 文档工作台独立于提取页（工具面板第 10 项「文档工作台」），WPS 风格首页 + 编辑器：支持打开 PDF / DOCX / XLSX / PPTX / TXT / MD / HTML / CSV 与 JPG / PNG / WebP / BMP/TIFF 图片；多选图片批量 OCR（`tessdata_best` 中英文离线模型 + 图像增强/多遍择优）与扫描件 PDF 逐页 OCR（最多 30 页）；五标签 Ribbon（开始 / 插入 / 排版 / 视图 / 导出）提供撤销重做、标题/加粗/斜体/行内代码/列表/引用/表格/代码块/链接、一键排版、实时 HTML 预览、字号调节、查找替换与 DOCX / XLSX / PDF / HTML / 排版 TXT / CSV 导出；XLSX 支持 `SUM/AVERAGE/MIN/MAX/COUNT/IF/ROUND` 等常用公式与样式，DOCX 支持标题样式/表格/页脚页码，PDF 按 A4 排版（标题/列表/表格/页眉页脚）；旧版二进制 `.doc/.xls/.ppt` 会明确提示；由于排除了 BouncyCastle，加密/签名 PDF 不做解密。
- **只处理公开且你有权保存的内容**：保留作者、来源链接与原始链接，不绕过登录、付费、DRM、访问控制或平台风控；请遵守平台规则与版权要求。遇到验证页 / 风控 / 权限限制会如实报错并停止该路径。

## 已知限制

- 仅支持公开可访问的内容；通用链接遇到登录墙、付费墙、验证码、401/403/429 或 DRM 时会直接报错，不绕过限制；HLS/DASH（`.m3u8`/`.mpd`）只记录地址，不下载分片流。
- 1.063 未执行真机 / 模拟器仪器测试；OCR 原生库仅打包 `arm64-v8a` 与 `armeabi-v7a`，x86 设备或模拟器上 OCR 不可用（其余纯 Java 功能不受影响）；当前环境无可用 Android 模拟器，验收基于 JVM 单测（232/232）、Lint（0 error / 64 warning）、`assembleDebug` 与 `aapt2` 静态校验。PDF 导出/预览、扫描件 PDF OCR、多选图片 OCR 与草稿恢复仅通过编译、源码断言与纯 Java 单测验证，未做真机渲染核对；OCR 对比数据来自 Linux Tesseract CLI 4.1.1 + 同一模型/`OcrPreprocessor` 的合成夹具实验（清晰图字符准确率 96.72% → 99.18%，退化增强后 94.67% → 99.18%，详见 `docs/OCR_BENCH_1.062.json`），不等同于 Android 真机实测；本构建环境到 `www.youtube.com` 出口仍返回 HTTP 503，YouTube 解析/下载以 MockHttpServer 单测验证。
- CI 每次都用新的 Android debug 密钥签名，APK 证书每次不同；从旧版升级前需先卸载旧版（包名 `com.douyin.extractor` 与现有签名配置未改动，本地同一 debug key 构建可覆盖升级）。**不要提交签名文件、API Key 或其他密钥。**
- Android 的 PDF 编辑 / 水印 / 压缩基于 `PdfRenderer` 栅格重渲染，输出文字不可再编辑，原文件保留；文本编辑支持 `.txt` / `.md`，文档排版工具额外支持 `.html` / `.htm` 与粘贴文本。
- APK 约 46.91 MiB（49.19 MB，低于 50 MB 预算；1.063 包大小不限但本次仅增加约 28 KB 代码，未新增字体/依赖）：只保留一套 Noto Sans SC 字体（压缩后约 7.2 MB），其余体积来自 Tesseract4Android 4.9.0 原生库（约 13 MB）、`tessdata_best` 中英文模型（压缩后约 25.0 MB）及 PDFBox-Android / 文档解析库与代码；不是空文件或字体填充。
- 平台图标来自 Simple Icons 16.42.0（CC0-1.0）与 Material Icons（Apache-2.0）；仅用于标识对应平台入口，商标归各自权利人所有。
- YouTube 仅处理公开可访问内容，不下载无音轨分离流、不绕过登录/付费/DRM/签名/风控；产物保留作者、频道与原始链接，请遵守 YouTube 服务条款与版权要求。

## 文档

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
cd android && gradle :app:testDebugUnitTest --no-daemon   # JVM 232 项
```

## 发布

推送到 `main` 后，GitHub Actions 依次运行 Android 单元测试、Lint、构建 APK，发布 `android-debug` 预发布并按 APK 的 `versionName` 发布 `v<版本号>` 发行版；资产名为 `douyin-image-extractor-<版本号>.apk`（为兼容既有升级链保持文件名与包名不变）。

## 许可证

[MIT](LICENSE)
