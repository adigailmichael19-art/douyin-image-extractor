# OmniMedia 提取器 7.0 升级与验收报告

日期：2027-01-01  
版本：`7.0`（versionCode 22）  
包名：`com.douyin.extractor`（未改）  
签名配置：未改（CI 使用 Android debug 密钥）  
本地 debug APK：`android/app/build/outputs/apk/debug/app-debug.apk`，**1,051,986 字节（约 1.00 MiB / 1.05 MB）**

## 1. 本轮目标与交付概览

| 用户要求 | 交付情况 |
| --- | --- |
| 广泛搜集 GitHub 上相似项目 | 新增 `docs/RESEARCH.md` 7.0 章节：补充调研 yt-dlp、you-get、lux、streamlink、mediago、NewPipe、gallery-dl、Ghost-Downloader-3、Readability4J、PdfBox-Android、jsoup、commonmark-java、Apache Commons Text/Lang、Mozilla Readability 等，记录链接、版本、许可证、借鉴点与不采用原因。 |
| APK 大小提升到 1MB | 通过真实集成 jsoup（MIT）、commonmark-java 0.22.0 及 8 个官方扩展（BSD-2-Clause）、Apache Commons Text 1.11.0 + Lang 3.13.0（Apache-2.0），APK 从 6.0 的约 0.34MB 提升到 **约 1.05MB（1,051,986 字节，≥1 MiB）**，非填充空资源。 |
| 不局限于抖音 B 站，任何媒体平台只要有分享链接即可提取 | 新增统一 `generic` 平台适配器（Python + Android）：任意公开 http(s) 分享链接与媒体直链；支持 OpenGraph、Twitter Card、JSON-LD、`video/audio/img/source` 标签、`link[rel=canonical]`、Readability 风格正文抽取；图片/视频/音频/纯文字页面统一入队；选择性下载同样适用于多图通用图文；Python 后端增加 SSRF 防护，遇到登录/验证码/付费墙/401/403/429 如实报错，不绕过限制。 |
| 文字内容自动转 TXT 文档排版 | 新增 `media_core/doc_processing.py` 与 Android `DocumentFormatter.java`：每次提取自动写出 `content.txt`（标题、作者、平台/站点、链接、字数、生成时间、【正文】、中文按显示宽度 38 列折行）。TXT 作为 `TaskFile(kind=text)` 进入任务文件列表，可通过网页版 API 下载；纯文字通用链接也能无媒体完成任务并产出 TXT。 |
| 把 GitHub 上开源文档处理代码融入项目 | Android 实际集成 jsoup、commonmark-java 及扩展、Apache Commons Text/Lang：用于网页解析去噪、HTML→TXT、Markdown→TXT（表格/自动链接/删除线/任务列表/Front Matter/上下标/图片属性/标题锚点）、HTML 实体反转义与空白规范化；许可证与署名完整记录于 `THIRD_PARTY_NOTICES.md`。 |

## 2. 架构与代码变更

### 2.1 Python 核心 / 后端

- `media_core/adapters/generic.py`（新）：`GenericAdapter`——直链媒体识别（按扩展名/Content-Type）、HTML 解析、JSON-LD 递归提取、OpenGraph/Twitter Card、正文块抽取与 Readability 风格容器评分、噪声图片过滤、HLS/DASH 仅记录不下载、SSRF 防护（默认拒绝 loopback/内网/保留地址，`generic.allow_private=True` 仅测试放开）。
- `media_core/doc_processing.py`（新）：`html_to_text`、`markdown_to_text`、`normalize_text`、CJK 显示宽度折行 `wrap_line/wrap_paragraphs`、`format_content_as_txt`、`write_content_txt`、`format_document_text`。
- `media_core/models.py`：新增 `KIND_TEXT = "text"`。
- `media_core/adapters/registry.py`：适配器顺序 `douyin → bilibili → generic`，任意 http(s) 链接都由 generic 兜底。
- `media_core/manager.py`：内容落盘时自动写出 `content.txt` 并加入任务文件列表；纯文字内容无需媒体文件即可完成；不阻断后续图片/视频/音频任务计划。
- `server/app.py`：`/api/health` 平台列表动态返回适配器名（`douyin`, `bilibili`, `generic`）；解析提示文案更新为任意公开分享链接。
- `web/index.html`、`web/app.js`：增加「通用平台」标签、任意分享链接输入示例与自动 TXT 说明。

### 2.2 Android 客户端

- `GenericWebAdapter.java`（新）：使用 jsoup 抓取/解析公开页面；支持直链媒体、OpenGraph/Twitter Card/JSON-LD/媒体标签、Readability 风格正文、噪声过滤、HLS 仅保留 `extra.hls_urls`、403/429/登录验证页明确拒绝；`ContentItem.extra` 写入 `site_name/host/description/content_text/page_title/download_referer/generic` 等字段。
- `DocumentFormatter.java`（新）：HTML→排版纯文本（jsoup 去噪 + 标题/段落/列表/引用/代码块/表格处理 + 保留绝对链接）、Markdown→排版纯文本（commonmark-java 0.22.0 + 扩展）、纯文本折行、统一 `content.txt` 头部格式。
- `ContentItem.java`：新增 `PLATFORM_GENERIC`、`KIND_TEXT`。
- `PlatformRegistry.java`：新增 `GENERIC`、`displayName`「通用平台」与 `extractGeneric`。
- `TaskQueue.java`：`detectPlatform` 对任意 http(s) 返回 `generic`；`canonicalKey` 使用 `generic:url:<链接>` 去重；初始 kind 为 `text`，解析后由元数据更新。
- `MainActivity.java`：提取循环新增通用平台分支：解析 → 元数据更新队列 → 多图选择性下载弹窗（复用 `ImageSelectionSheet`）→ `ContentSaver` 下载媒体与生成 `content.txt` → 日志输出 TXT 路径 → 历史记录与队列完成。
- `ContentSaver.java`：保存时自动生成 `content.txt`；通用平台/哔哩哔哩使用桌面 UA 与来源 Referer；纯文字通用内容即使无媒体也成功返回 `textFile`。
- `Extractor.java`：抖音单作品保存同样写出排版 `content.txt`。
- `ToolCatalog.java`：第 10 项工具「文档排版」（`TOOL_DOC=9`，字形「排」，副标题「HTML / MD 转 TXT 排版」）。
- `ToolSheetController.java`：新增文档排版流程——选择 `docDirectory/douyin_docs` 下 `.txt/.md/.html/.htm` 或直接粘贴文本/Markdown/HTML，后台转换为排版 TXT（`<原名>_排版.txt` / `排版_<时间戳>.txt`），完成后显示路径。
- `strings.xml`：更新首屏能力条、链接提示、平台能力提示，新增 `platform_generic`、`log_text_done` 与文档排版工具文案。
- `android/app/build.gradle`：版本升至 `7.0` / versionCode `22`；新增依赖：
  - `org.jsoup:jsoup:1.18.3`（MIT）
  - `org.commonmark:commonmark:0.22.0` 及 `commonmark-ext-gfm-tables/autolink/gfm-strikethrough/task-list-items/yaml-front-matter/ins/image-attributes/heading-anchor`（BSD-2-Clause）
  - `org.apache.commons:commons-text:1.11.0`（Apache-2.0，传递依赖 `commons-lang3:3.13.0`）
- `.github/workflows/android.yml`：顶部版本注释更新为 7.0。

## 3. 开源项目调研与许可结论

详见 `docs/RESEARCH.md` 7.0 章节与 `THIRD_PARTY_NOTICES.md`：

- **实际集成的二进制依赖**全部为宽松许可：jsoup（MIT）、commonmark-java 及扩展（BSD-2-Clause）、Apache Commons Text/Lang（Apache-2.0）；未修改其源码，未引入 GPL/AGPL 代码或二进制。
- **仅作调研、未采用代码**：yt-dlp（Unlicense，借鉴 generic extractor 分层策略）、you-get（MIT）、lux（MIT）、streamlink（BSD-2-Clause）、mediago（MIT）；NewPipe（GPL-3.0）、gallery-dl（GPL-2.0）、Ghost-Downloader-3（GPL-3.0）、yutto / TikTokDownloader / aria2（GPL）仅记录设计思路，不复制代码。
- **评估未集成**：Readability4J（Apache-2.0，Kotlin stdlib 体积大，改为自行实现轻量正文评分）、PdfBox-Android（Apache-2.0，AAR 约 3.2MB，会使 APK 远超 1MB 目标）。

## 4. 测试与验证结果

### Python

- `python3 -m unittest discover -s tests -p 'test_media_core.py' -v`：**16/16 通过**（新增通用页面 OpenGraph/JSON-LD/正文/噪声过滤、直链媒体与纯文字类型、HTML/Markdown/TXT 折行排版测试；原有 13 项全部通过，已更新含 `content.txt` 的文件清单断言）。
- `python3 -m unittest discover -s tests -p 'test_server.py' -v`：**10/10 通过**（新增通用链接 `/api/parse`、任务下载图片 + `content.txt` 并通过鉴权接口下载验证；原有 9 项全部通过）。

### Android

- `gradle :app:testDebugUnitTest`：**152/152 通过**（新增 `MediaCoreV7Test` 8 项：通用页面解析与噪声过滤、直链媒体与纯文字、403 报错不绕过、通用 ContentSaver 媒体+TXT、纯文字保存、HTML/Markdown/中文折行排版、TXT 头部字段、平台注册与队列识别；`ToolCatalogTest` 更新为 10 项）。
- `gradle :app:lintDebug`：**0 error / 37 warning**。
- `gradle :app:assembleDebug` / `assembleDebugAndroidTest`：成功；本地 debug APK **1,051,986 字节**，`aapt2` 确认 `versionCode=22 versionName=7.0`，`applicationId=com.douyin.extractor`。
- 设备端 `MainActivityV70InstrumentedTest`（Android 9 / API 28 x86 无 KVM 模拟器）：**3/3 通过（64.054 s）**：
  1. `testGenericShareLinkExtractsMediaAndWritesFormattedTxt`：输入任意分享链接 → 解析为通用平台 note → 保存封面/正文 2 张图片 → 自动写出 `content.txt`，校验标题、作者、平台站点、正文、无导航噪声及日志出现「文字排版 TXT」。
  2. `testGenericTextOnlyLinkCompletesWithFormattedTxt`：纯文字文章无媒体仍完成任务并输出 TXT。
  3. `testDocumentFormatToolVisibleAndFormatterWorksOnDevice`：工具面板共 10 项，可见「排 / 文档排版 / HTML / MD 转 TXT」，设备端 HTML/Markdown 排版与写文件成功。
- 6.0 全量设备回归基线：117/117 通过（1591.96 s）；7.0 修改的旧工具面板数量断言已同步更新为 10（`MainActivityV40InstrumentedTest`、`MainActivityV54InstrumentedTest`），本轮因模拟器环境临时回收仅完成 V70 独立设备验证，未重复跑 6.0 全量 117 项（如实记录）。

### 网页版

- `node --check web/app.js` 通过；后端 API 测试覆盖通用链接解析、队列与 TXT 文件下载。既有 6.0 网页版 Playwright 验收与截图仍保留在 `docs/screenshots/`。

## 5. APK 体积构成说明

- 6.0 APK：约 344 KB。
- 7.0 本地 debug APK：**1,051,986 字节**（1.003 MiB / 1.052 MB）。
- 体积增长来自真实编译进 APK 的开源文档处理库与新增通用解析/排版代码（classes.dex 等），不是占位资源；`assembleDebug` 干净构建后测得，包含 `META-INF/jsoup/LICENSE` 等依赖元数据。
- CI 发布构建结果：GitHub Actions `Android APK` 工作流成功（提交 `03f38a62` 触发），发布 Release `v7.0` 与 `android-debug` 预发布。CI 资产 `douyin-image-extractor-7.0.apk` 大小 **1,051,994 字节（约 1.003 MiB / 1.052 MB，≥1 MiB）**，versionCode 22 / versionName 7.0，SHA-256 `2fad28cda273d3972aa814dfb07f97b9c1872eb8518b47849abd9d7735a49bc7`，签名证书 SHA-256 `89ecf15e6b46fc6a89c6ab9758fd8a2da453a7073ba337e61ff23ce41004b9c9`（CI debug 密钥）。下载地址：`https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v7.0/douyin-image-extractor-7.0.apk`（远端改名完成前使用旧仓库路径；改名后 GitHub 自动重定向到 `omnimedia-extractor`）。

## 6. 已知限制与后续建议

- 通用适配器只处理公开页面；遇到 401/402/403/407/429/451、登录墙、验证码、付费墙、DRM 时直接报错，不绕过访问控制或平台风控。
- HLS/DASH（`.m3u8`/`.mpd`）当前只记录到 `extra.hls_urls`，不下载分片流；未集成 OCR，图片内文字不会自动识别为 TXT。
- 通用链接不支持账号主页分页批量（仅抖音/B 站账号主页支持分页）。
- Python 后端默认拒绝本机/内网/保留地址防 SSRF；仅测试 Mock 通过 `generic.allow_private=True` 放开。
- 实际 GitHub 仓库改名仍由用户侧安排（当前新地址尚未生效，本地 remote 与新名链接已准备）；CI 仍发布到现有远端仓库并提供兼容链接。
- 后续可考虑：可选接入 PDF 文字抽取（如 PDFBox-Android，需接受 APK 体积增加）、HLS 合规下载模块、通用站点分页规则扩展、OCR（TXT 识别）以及真机 GPU 帧率采样。
