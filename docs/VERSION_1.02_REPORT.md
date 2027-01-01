# 1.02 交付报告（轮盘平台 · XGIF · 文档工具箱 · 评论区分析 · 运行提速）

- 版本：`1.02`（`versionCode 25`）
- 包名 / `applicationId`：`com.douyin.extractor`（未改，兼容既有升级链）
- 最低 / 目标 SDK：24 / 34；Gradle 8.7；JDK 17
- 仓库：`adigailmichael19-art/douyin-image-extractor`（远端改名尚未落地，本文下载地址统一使用当前可用仓库路径）

## 1. 改动内容

### 1.1 轮盘式布局与分应用平台解析

- 新增 `PlatformApp`（17 个平台描述：id、名称、徽标字、颜色、能力提示、示例、域名、预编译链接正则、是否进轮盘）与 `PlatformWheelView` + `WheelMath`：
  - 提取页顶部轮盘包含 14 个平台：抖音、B站、XGIF、小红书、微博、快手、公众号、知乎、头条、YouTube、TikTok、Instagram、Reddit、通用；
  - 手势旋转 / 点击扇区 / 指针指示 / `ValueAnimator` 吸附，中央枢纽显示当前平台；
  - 输入链接自动识别平台并把轮盘旋转到对应扇区，能力提示与示例同步更新。
- `TaskQueue` / `PlatformRegistry` / `MainActivity` 路由扩展：
  - 抖音、B 站保持原有提取路径；
  - XGIF 走 `XGifAdapter`；其余国内外平台与通用链接走 `GenericWebAdapter`，并由 `PlatformRegistry.extractWebPlatform` 保真平台标识；
  - 队列展示平台中文名，保存的 `info.json` / `caption.txt` / `content.txt` 保留平台、作者、来源链接；
  - XGIF 去重键为 `xgif:<tweet_id>`，同一条推文的不同域名/参数链接不会重复入队。
- 合规边界：只访问公开页面/公开接口；对登录墙、验证码、403/401/429、DRM 或签名保护内容直接报错，不绕过；UI 明示仅处理有权保存的公开内容并遵守平台规则与版权要求。

### 1.2 XGIF（X/Twitter 动图）提取

- `XGifAdapter`：识别 `x.com` / `twitter.com` / `fxtwitter.com` / `vxtwitter.com` 的 `/user/status/<id>` 与 `/i/web/status/<id>`；只调用公开 `cdn.syndication.twimg.com/tweet-result`，解析文字、作者、图片、MP4 变体（选最高码率）与 `animated_gif` 标记；401/403/404/429 返回明确中文错误。
- `GifEncoder`：纯 Java GIF89a 动画编码（216 色 Web 安全调色板、LZW、NETSCAPE 循环、GCE 帧延迟），不依赖 ffmpeg/Android 类，可 JVM 单测。
- `VideoToGif`：Android `MediaMetadataRetriever` 抽帧（默认宽 320px、最多 80 帧、90ms/帧）→ `GifEncoder` 输出 `animation.gif`。
- `ContentSaver`：XGIF `animated_gif` 下载原始 MP4 后自动转换 GIF，成功时保留 MP4 与 GIF，失败保留 MP4 并记录日志；纯文字推文也能成功生成 TXT。

### 1.3 独立 WPS 文档工具箱（与提取工具分开）

- 提取页新增两个独立入口按钮：**WPS 文档工具箱**、**评论区分析**；原底部 dock 与 10 项工具面板保持不变，避免破坏既有交互与测试。
- `DocumentToolsActivity` + `OfficeDocumentToolkit` + `PdfBoxText`：
  - 打开：PDF（PDFBox-Android 文本提取）、DOCX、XLSX、PPTX、TXT、MD、HTML（系统文件选择器，复制到缓存后后台解析）；
  - 编辑：内置多行编辑区；
  - 查找替换：DOCX / XLSX / PPTX 通过重写 Office zip 中对应 XML 文本节点实现，保留原始 zip 结构、样式与其它部件；TXT/MD/HTML/PDF 走文本替换；
  - 导出：DOCX（最小 OOXML）、XLSX（最小 workbook + sheet1）、38 字宽排版 TXT；支持字数/词数/段落/行数统计；
  - 离线中文字体：`NotoSansSC-Regular.otf`（SIL OFL 1.1，附 `OFL.txt`），后台线程加载后应用，避免阻塞首屏。
  - 限制：旧版 `.doc/.xls/.ppt` 会提示不支持；排除 BouncyCastle 后不处理加密/签名 PDF；轻量 OOXML 不包含公式、图表、宏与完整样式引擎。

### 1.4 评论区抓取与分析（属于提取工具）

- `CommentFetcher`：
  - B 站：解析 BV/av → 公开 `x/web-interface/view` 取 aid/标题/评论数 → 公开 `x/v2/reply` 分页（最多 3 页、每页 20，按 rpid 去重，并收集每条前 3 条子回复；可填 Cookie 提高额度），403/-412 等提示风控/限流；
  - 其它公开网页：jsoup 启发式抽取静态评论区（class/id 含 comment/reply/review 等，过滤容器与去重，最多 60 条）；
  - 抖音评论（需平台签名/登录态）与 X 评论（不在公开 syndication 接口中）明确拒绝，不绕过访问控制。
- `CommentAnalyzer` + `CommentAnalysisActivity`：输出总数、独立作者、总赞、平均长度、提问数、正向/中性/负向计数、Top5 热评、CJK 二元组+英文高频词 Top15，生成可编辑报告并可保存为 `comment_reports/comments_<时间>.txt`。

### 1.5 性能优化

- `DocumentFormatter.cleanText` 由逐行 `replaceAll` + `split` + 多次正则替换改为单次字符扫描（保留 HTML 实体反转义与原输出语义，测试做旧新等值断言）。
- `PlatformApp.detect` 使用预编译域名正则 + 64 项 LRU 缓存，避免热路径重复编译/全量扫描。
- 文档/评论页 8MB 字体异步加载；轮盘采用单 View Canvas 自绘与角度动画，不构建大量子 View。
- 实测对比与构成见 `docs/PERFORMANCE_1.02.md` 与 `docs/PERFORMANCE_1.02.json`。

## 2. 架构变化

```
UI 层：MainActivity（轮盘 + 队列 + 提取） / DocumentToolsActivity / CommentAnalysisActivity / ToolSheet…
         │ 只消费统一模型
平台适配层：PlatformApp（平台目录 + 链接识别 + LRU）
         ├─ PlatformRegistry.extractWebPlatform
         │     ├─ XGifAdapter（XGIF：公开 syndication + animated_gif）
         │     └─ GenericWebAdapter / BilibiliAdapter / Extractor（抖音）
         └─ 队列：TaskQueue（去重键 / 分页展开 / 进度）
下载与保存层：ContentSaver → ResumableDownloader（并发 / Range / 续传 / Gate）
         └─ VideoToGif → GifEncoder（XGIF 动图，纯 Java GIF89a）
文档内核：OfficeDocumentToolkit + PdfBoxText + DocumentFormatter
评论：CommentFetcher → CommentItem → CommentAnalyzer
```

## 3. 参考资料与许可证

完整清单见 `docs/RESEARCH.md` 1.02 章节、`THIRD_PARTY_NOTICES.md`。摘要：

- **实际新增依赖/资源（与 MIT 兼容）**：`com.tom-roush:pdfbox-android:2.0.27.0`（Apache-2.0，已排除 BouncyCastle 传递依赖）、Noto Sans SC 字体（SIL OFL 1.1，许可证随包 `assets/fonts/OFL.txt`）。
- **仅设计/交互调研，未复制代码**：SSalem00/XFetch、Jaie55/XtoGIF、Matin-B/TwiGram、xgif.org、gawwr4v/RadialMenu（Apache-2.0）、kalinaji/WheelPicker、BCsl/CursorWheelLayout、caneryilmaz52/LuckyWheelView（其中调研时未能确认许可证的项目一律不引用源码/二进制）。
- **合规**：未引入 GPL/AGPL 代码；平台访问只走公开接口/公开页面。

## 4. 性能对比（JVM 微基准，同环境 5 轮中位数）

| 指标 | 1.01 旧实现 | 1.02 新实现 | 提升 |
| --- | --- | --- | --- |
| `cleanText` 49,090 字符语料 × 60 次 | 164.42 ms | 79.76 ms | **2.06×** |
| 平台识别 12,800 次 | 219.56 ms | 42.71 ms | **5.14×** |
| APK 体积 | 1,053,818 字节（1.005 MiB） | 本地干净 debug：10,959,567 字节；CI v1.02 资产：10,959,575 字节（10.45 MiB） | 约 10.4×，达成约 10MB |

> 环境限制：本轮没有可运行设备端测试的 Android 模拟器/真机加速（历史 QEMU 写锁），因此不虚构设备帧率；动画优化以「单 View 自绘轮盘 + ValueAnimator 仅更新角度 + 字体异步加载」的实现方式与构建产物为依据。JVM 微基准真实可复跑，复跑命令见 `docs/PERFORMANCE_1.02.md`。

## 5. 测试与验收结果

- **Android 单元测试**：`:app:testDebugUnitTest` **169/169 通过**（原有 160 项全部回归通过 + 新增 `V102FeaturesTest` 8 项、`RuntimePerfV102Test` 1 项）。
  - 新增覆盖：20+ 国内外链接平台识别、轮盘平台目录完整性、队列平台路由与 XGIF 去重、XGIF Mock 公开接口解析（animated_gif/最高码率 MP4）、403 不绕过报错、GIF89a 结构解析与 LZW 解码验证 2 帧像素、DOCX/XLSX 生成与提取、保留 zip 结构的查找替换、B 站评论 Mock 分页/去重/子回复/分析、抖音/X 评论拒绝路径、旧新 `cleanText` 输出等值。
- **Lint**：`:app:lintDebug` **0 error / 68 warning**（warning 为既有依赖/资源提示及新增字体/布局提示，无阻断）。
- **构建**：`:app:assembleDebug` 与 `:app:assembleDebugAndroidTest` 成功（干净构建）。
- **设备端关键流程**：本轮环境无可用模拟器，未能执行设备端仪器测试；可通过 `android/README.md` 既有步骤在真机/模拟器上补测：全新安装、覆盖升级（同签名）、权限申请、链接解析、暂停/恢复、批量任务、异常断网重试、退出重进缓存、XGIF GIF 转换、文档工具箱打开/替换/导出、评论抓取。**编译成功不等于设备端已验证**，此处如实标注。
- **本地 APK（干净 debug 构建，与 CI 同源但 CI 会重新签名）**：
  - 体积：`10,959,567` 字节（约 `10.45 MiB`）
  - SHA-256：`641404ebcbd323a176a89ea8ddb132b02337dc3e03a450fd93161f5068758842`
  - `aapt2 dump badging`：`com.douyin.extractor`，`versionCode 25`，`versionName 1.02`，`minSdk 24`，`targetSdk 34`
- **CI 发布产物**（GitHub Actions `Android APK` run #55 成功，Release `v1.02` 已发布并已下载校验）：
  - APK：https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.02/douyin-image-extractor-1.02.apk
  - 体积：`10,959,575` 字节（约 `10.45 MiB`）
  - SHA-256：`5bf07047b6170c004f0cc7f4b85c41668e81977d7ff8d5b578b194e3ca500a30`
  - `aapt2 dump badging`：`com.douyin.extractor`，`versionCode 25`，`versionName 1.02`；签名 `CN=Android Debug`
  - 签名证书 SHA-256：`2294e48c6ac8e9d5a75c088d001c1aa641b3d11c3296e64c238603d5360bf9e1`（CI debug 密钥，每版不同；覆盖升级需先卸载旧版或使用相同签名构建）

## 6. 仓库范围、网页版与运行限制

- **仓库范围变化**：远端 main 在本轮 1.02 发布前已由维护者清理为 Android 单端仓库（提交 `6dfe73d chore: remove web and Windows editions, keep Android only`），`web/`、`server/`、`wechat-miniprogram/`、`media_core/`、Windows 桌面版及相关文档已从当前 main 移除，历史可在 Git 中查看。本轮 1.02 已基于最新 main 变基并保留该清理结果，只恢复/新增 Android 端能力，不再把网页版和 Python 后端带回仓库。
- **网页版**：当前 main 不再包含可运行的网页版源码；如需继续使用，可从 Git 历史中的上一阶段提交取回，或后续按 `docs/WECHAT_FEASIBILITY.md` 的历史研究重新建立后端 API 与响应式前端。1.02 的 XGIF 动图转 GIF、WPS 文档工具箱、评论区分析目前为 Android 端实现。
- **Android 运行限制**：平台页面/接口可能改版、限流或要求登录；XGIF 依赖公开 syndication 与设备端 GIF 抽帧；文档内核为轻量离线实现（不支持旧版 .doc/.xls/.ppt、加密 PDF、公式/图表/宏）；评论抓取仅限 B 站公开接口与静态公开页；所有平台均不绕过访问控制、DRM 或风控。
- **APK 体积**：本地干净 debug 构建与 CI v1.02 资产均为 10.45 MiB（约 10.96 MB 十进制），链接与校验值见第 5 节。

## 7. 微信接入结论（延续前期可行性研究）

> 原 `docs/WECHAT_FEASIBILITY.md` 已随仓库清理从 main 移除，仍可在 Git 历史中查阅；结论不变。

- Android APK 不能运行在微信公众号或小程序中。正确路径仍是把解析、下载队列、鉴权抽象为 HTTPS 后端 API：
  - 公众号：菜单/文章链接 → H5 页面 → 后端 API；
  - 小程序：满足 HTTPS 域名、备案、类目审核、登录授权与隐私政策后调用后端；
  - 1.02 新增的评论分析与文档工具同样应后端化（B 站评论抓取、PDF/Office 解析在服务端完成），客户端只做展示与编辑；XGIF 动图转 GIF 在服务端可用 ffmpeg 或纯 Java 方案实现。
- 成本与风险：服务器带宽/存储、平台频率限制、版权与内容审核、微信域名/类目/隐私审核等约束不变；未备案域名与未授权抓取能力不上线。

## 8. 后续建议

1. 若后续重新提供网页版/后端，可将 XGIF、XGIF→GIF、评论区分析与文档内核以 API 形式接入后端，保持与 Android 数据模型一致（当前仓库已精简为 Android 单端）。
2. 在真机/可用模拟器上补齐设备端验收（尤其是 GIF 抽帧、字体异步加载、轮盘手势与文档选择器）。
3. 为各平台适配器增加真实网络下的错误分类与重试上限监控，避免触发限流；在 README/应用内持续提示版权与平台规则。
4. 若未来需要真正的富文本/表格公式编辑，可评估引入更多 Apache-2.0 兼容库或独立文档引擎，并重新评估 APK 体积预算。
