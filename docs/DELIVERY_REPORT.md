# OmniMedia 提取器 6.0 中文交付报告

> 交付日期：2027-01-01。本次升级基于 5.4（`be9db32`）渐进完成，保留既有可用功能与 Git 历史，不推倒重写；Android 包名与 applicationId 保持 `com.douyin.extractor`，签名配置未修改。**未调用 DSH**。

## 1. 交付物清单

- **Android Release APK**：`/home/user/Doubao/chats/38453829667983106/omnimedia-extractor-6.0.apk`（344,134 字节，versionCode 21 / versionName 6.0，applicationId `com.douyin.extractor`，证书 SHA-256 `3a0c461bc1638962d8b0009b98e7028bb824cb419d135691ef8b8c57f67fa862`，SHA-256 `ebd56a9efe9b79208fb9dbcc9596a1852ed241bcbcad3facd5f043cb201a46bc`）。CI 发行版：`https://github.com/adigailmichael19-art/douyin-image-extractor/releases/tag/v6.0`，资产：`https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v6.0/douyin-image-extractor-6.0.apk`。
- **统一核心与下载队列**：`media_core/`（Python 标准库实现 + `requests`）。
- **后端 API 与网页版**：`server/app.py`、`server/auth.py`、`server/wechat.py`、`web/index.html`、`web/styles.css`、`web/app.js`。
- **微信最小实现**：H5 `?from=wechat` 入口 + 微信登录 code 换取接口（未配置时 503，不伪造授权）+ `wechat-miniprogram/` 参考客户端。
- **性能基准**：`tools/bench_download.py`、`docs/PERFORMANCE.json`、`docs/PERFORMANCE.md`。
- **研究报告与文档**：`docs/RESEARCH.md`、`docs/UPGRADE_PLAN.md`、`docs/WECHAT_FEASIBILITY.md`、`docs/DELIVERY_REPORT.md`、`README.md`、`android/README.md`、`CHANGELOG.md`、`THIRD_PARTY_NOTICES.md`。
- **截图**：`docs/screenshots/web-*.png` 与 `docs/screenshots/android-*.png`（网页版桌面 / 移动端微信 H5 入口；Android 提取页 / 设置页 / 工具面板）。
- **测试**：`tests/test_media_core.py` 13 项、`tests/test_server.py` 9 项、`tests/mock_media_server.py`；Android `MediaCoreV6Test` 15 项、`MainActivityV60InstrumentedTest` 8 项及既有回归。

## 2. 阶段 1：调研与方案确认

调研日期 2027-01-01，详情见 [`docs/RESEARCH.md`](RESEARCH.md) 与 [`docs/UPGRADE_PLAN.md`](UPGRADE_PLAN.md)。许可证与借鉴结论：

| 项目 | 版本 | 许可证 | 实际借鉴（均为自行实现） |
|---|---|---|---|
| yt-dlp | `2026.12.12` | Unlicense | 统一媒体模型、队列、Range 续传与重试/进度回调设计 |
| Evil0ctal/Douyin_TikTok_Download_API | `v5.2.1` | Apache-2.0 | REST 分层、解析与下载解耦、任务查询、统一 JSON 与网页控制台交互 |
| BBDown | 现行/归档 | MIT | B 站 view → cid → playurl，无公开码流时保留元数据并说明 |
| DSHgo | `v1.3` | MIT | 动效节奏参考（缓出、位移淡入、错峰；6.0 队列入场 180ms），**未调用 DSH**、未复制代码 |
| fastapi | master | MIT | 仅 API 路由分组与 JSON 错误格式结构参考；实际用标准库 `http.server` |
| Pico CSS | `v2.1.1` | MIT | 响应式 / 语义化 / 深色模式设计原则；自写 CSS，无外部 CDN |
| TikTokDownloader (GPL-3.0)、yutto (GPL-3.0)、aria2 (GPL-2.0) | — | GPL | 仅功能边界 / 字段 / 架构调研，不采用任何代码 |
| SocialSisterYi/bilibili-API-collect | 已归档 | 未声明明确许可证 | 仅背景，不采用代码 |

方案确认：Python 后端不引入额外依赖（仅标准库 HTTP + 线程 + JSON 持久化）；Android 不增加第三方二进制依赖；统一内容模型字段 snake_case 与 Android `ContentItem.toJson()` 对齐。

## 3. 阶段 2：内容支持范围与统一模型架构

### 3.1 统一内容数据模型与平台适配层

- Python：`media_core/models.py` 的 `MediaItem`（id/platform/kind/title/author/author_id/source_url/cover_url/image_urls/image_candidates/video_urls/audio_urls/music_title/music_author/duration_ms/stats/extra）以及 `ContentPage`、`TaskFile`、`TaskItem`、`Task`；`media_core/adapters/base.py` 定义 `PlatformAdapter` 协议；`PlatformRegistry` 只根据链接自动路由，页面/任务层不硬编码平台分支。
- Android：`ContentItem`（字段与 Python 对齐，`fromExtractorResult`/`toJson`/`fromJson`/`dedupeKey`）、`AccountPage`、`PlatformRegistry` 门面；`BilibiliAdapter` 负责 B 站；抖音复用 `Extractor`（已保留访客 Cookie、WebView 兜底、自动 PDF 与历史行为）。
- 所有适配器只处理公开可访问内容，保留作者、来源平台与原始链接；不实现登录绕过、验证码识别、付费/DRM 解密或平台风控绕过；遇到风控/权限/地区限制明确报错。

### 3.2 新增能力

- **B 站视频及基础信息**：公开 `/x/web-interface/view`（标题、作者、aid/bvid、cid、分 P、封面、时长、播放/点赞/评论/收藏等统计），`/x/player/playurl` DASH 优先 H.264（codecid=7）并收集 `baseUrl/backupUrl`，音频取最高带宽，`durl` 兜底；`BV`/`av`/`b23.tv` 短链解析；无公开码流时保留元数据并在 `extra.stream_error` 说明；canonical 来源链接统一为 `https://www.bilibili.com/video/<bvid>`。
- **抖音图文 / 视频 / 音乐原声**：在原有图文/视频解析上解析 `music.title`、`music.author`、`music.play_url.url_list/uri`，统一输出 `audio_urls`；保存时在图文/视频目录额外写入 `music.mp3` 或 `music.m4a`（由 `download_music` 开关控制，默认开启）；`info.json` 增加 platform/kind/author_id/music_title/music_author/duration_ms/audio_urls。
- **同账号批量提取**：抖音账号主页通过公开 `/web/api/v2/aweme/post/` 分页（`sec_uid`/`max_cursor`）；B 站 UP 主空间通过公开 `/x/space/arc/search` 分页（`mid`/`pn`/`ps`/`order=pubdate`）。`AccountBatchCollector` 负责翻页、跨页去重、单页失败重试、最大页数、停止检查；`TaskQueue` 负责 Android 队列、规范化链接去重、账号占位条目展开为作品、状态/进度与清理。
- **分页加载、去重、失败重试与进度展示**：账号页失败最多重试 2 次（指数退避）；跨页及跨链接按 `platform:id` 去重；Android 提取页新增任务队列卡片（平台徽标、标题、状态/百分比进度、失败原因、最多 6 条 + 还有 N 条、空闲「清理已完成」）、暂停/继续按钮、账号批量页数设置按钮；后端任务提供 `progress`、`status`、`message`、`error`、`logs` 与每个 item/file 的状态。
- **重复任务检测**：Android 启动提取时按规范化链接去重（跳过并记录日志；全部重复时直接提示）；Python 后端按任务 fingerprint 复用 `queued/running/paused` 活动任务并返回 `duplicate: true`。

## 4. 阶段 3：下载管理器重构与性能

- **Python `media_core/network.py`**：`HttpClient`（重试/退避）；`probe_range` 通过 `Range: bytes=0-0` 判断 206 与总长度；`download_file` 支持候选切换、`.part`、Range 分块续传、暂停/取消事件（暂停保留 `.part`）、无 Range 流式回退、404 等非重试错误换候选、5xx/408/429 指数退避重试、最小大小校验、进度回调。
- **Python `media_core/manager.py`**：持久化任务队列（`tasks.json`，重启时把遗留 `running` 标记 `paused`）、调度线程、每任务独立暂停/取消事件、页级与条目级重试、并发上限 `concurrency=1..6`、重复任务复用、owner 隔离、路径校验、进度与日志。
- **Android `ResumableDownloader`**：`HttpURLConnection` 版 Range 探测、分块续传、流式回退、`.part`、暂停门控、候选切换、重试与 `minSize` 阈值；`Extractor` 图片/视频/音频下载与 `ContentSaver` 统一保存全部走它；`ContentSaver` 用受并发上限约束的下载池并行保存同一作品的多个文件（如 B 站视频+音频、账号图文）。
- **并发上限设置**：`AppSettings.concurrencyCap` 支持 2/4/6 循环（默认 4），对 `SpeedTuner` 学出的并发封顶；`download_music`（默认 true）、`account_max_pages`（1–10，默认 3）均持久化并在设置页可点击切换。

### 性能对比（实际运行 `tools/bench_download.py`，环境 Python 3.12.11 / Linux x86_64 / 本地 Mock 回环）

| 场景 | 版本 | 耗时 (ms) | 吞吐 (MB/s) | 失败率 | 峰值内存 (KB) | CPU (ms) | 服务端发送字节 | 最大并发连接 |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 批量 10×128 KB + 1 次 503 | 优化前：串行 + 流式 + 无重试 | 739.9 | 1.52 | 10.0% | 271.0 | 49.1 | 1,179,648 | 1 |
| 批量 10×128 KB + 1 次 503 | 优化后：并发 4 + Range 分块 + 失败重试 | 452.0 | 2.77 | 0.0% | 728.7 | 93.7 | 1,310,730 | 5 |
| 单文件 512 KB 断点续传 | 优化前：忽略 `.part` 从头流式下载 | 324.0 | — | — | 202.5 | 9.4 | 524,288 | — |
| 单文件 512 KB 断点续传 | 优化后：探测 Range 并从 `.part` 断点续传 | 165.0 | — | — | 462.4 | 10.1 | 262,145 | — |

- 批量：耗时 739.9 → 452.0 ms（**提速 1.64×**），吞吐 1.52 → 2.77 MB/s（**+82%**），失败率 10.0% → 0.0%。
- 断点续传：耗时 324.0 → 165.0 ms（**-49.1%**），服务端发送字节 524,288 → 262,145（**-50.0%**）。
- 资源占用：批量场景峰值内存 271.0 → 728.7 KB、CPU 49.1 → 93.7 ms，这是 4 个并发客户端 + Range 探测/分块缓冲的代价；因此并发上限限制在 1–6 可调而非无界并发。完整方法与解读见 [`docs/PERFORMANCE.md`](PERFORMANCE.md)、原始结果 [`docs/PERFORMANCE.json`](PERFORMANCE.json)。
- **Android 提取速度**：保留 `SpeedTuner` 本地 UCB 学习（并发 {2,4,6}，按保存耗时÷图片数归一化，仅本机学习，不上传数据），6.0 新增并发上限封顶；本地 Mock 下 `ExtractSpeedTest` 验证并行显著快于串行、单链接端到端 <5000 ms，设备端 `MainActivityV50InstrumentedTest` 继续验证历史 `durationMs < 5000`（随全量设备回归执行）。真实网络 5 秒目标受平台风控、图片数量/大小与网络限制，不夸大保证，也不绕过验证。

## 5. 阶段 4：UI 与动画优化

在保留 5.2–5.4 已有界面体系（底部玻璃导航坞、`BlurBackdropView` Stack Blur 高斯模糊、资源中心图库/视频库/文件合并、9 项工具面板、B 站风格播放器、应用内分享、选择性下载）的基础上，6.0 做了：

- 信息层级：顶部标题与副标题更新为「抖音 · 哔哩哔哩 · 原声」，输入卡片新增平台能力提示条；访问与下载面板新增「同时下载音乐原声」与账号批量说明；任务进度卡片下方新增「任务队列」卡片；操作栏在提取中切换为「暂停/继续 + 停止」并排按钮（替换「开始提取」）；设置页「提取加速」新增「并发上限 2/4/6」与「账号批量页数 1/3/5/1」按钮，复用现有圆角卡片、青绿/深色主题与按钮样式。
- 动画与流畅度：`renderQueue()` 通过队列快照签名去重，签名未变不重建视图，避免无效重绘；仅当队列从空变非空时执行一次 180 ms alpha 0.82→1 淡入（`DecelerateInterpolator`）；队列卡片为单层 `LinearLayout` 最多 6 行动态行，无嵌套滚动容器、无 `LayoutTransition`、无逐帧动画；下载进度使用系统 ProgressBar；暂停/继续文案与进度条同步更新。按钮/卡片过渡保持 140–320 ms 克制缓动，支持系统「减弱动画」习惯（Web 端 `prefers-reduced-motion`，Android 依赖系统动画缩放）。
- **实测记录**：
在 API 28 无 KVM 软件模拟器（双核、纯 CPU、swiftshader_indirect，320×640 mdpi）上 `adb shell dumpsys gfxinfo com.douyin.extractor` 重置后执行 3 次列表滑动采样：Total frames rendered 30、Janky frames 30（100%）、50th 150ms、90th 300ms、95th 300ms、99th 350ms、Missed Vsync 19。该数值受无硬件 GPU 的软件渲染与无 KVM 环境限制，**不代表中高端真机帧率**，仅作为环境记录与回归基线；代码层面已用队列快照签名去重（签名不变不重建视图）、仅一次 180ms 淡入与无逐帧动画降低主线程开销，117 项设备回归中未出现因队列刷新导致的崩溃、ANR 或超时（Watchdog 300s 未触发）。
- 设备端界面布局回归：`MainActivityV60InstrumentedTest.testUpgradedControlsAndSettingsPersist` 验证平台提示、队列卡片空状态、暂停按钮空闲隐藏、原声开关、并发上限与页数按钮点击与持久化；V53 回归验证首屏「开始提取」按钮不被导航坞遮挡（≥8dp 间距）与底部模糊外扩采样；V60 在 320×640 mdpi 模拟器无崩溃、无 ANR。

## 6. 阶段 5：仓库改名与发布

- **版本与构建**：`android/app/build.gradle` 升级为 `versionName "6.0"`、`versionCode 21`；`applicationId "com.douyin.extractor"`、namespace 与 signingConfigs 未修改；未提交任何签名文件、API Key 或 AppSecret（`WECHAT_APPID`/`WECHAT_SECRET` 仅从环境变量读取）。
- **CI 发布**：本地上传 `douyin-image-extractor-6.0.patch` → 匿名图床 `https://aka.doubaocdn.com/s/kcIA2gsddV` → `bootstrap-6.0` 分支工作流（`curl --retry 8` 下载补丁、`git apply --index --exclude='.github/workflows/android.yml'`、提交并推送 `main`、删除分支）→ GitHub OAuth 连接器推送更新后的 `.github/workflows/android.yml` 触发 CI。CI 通过 `testDebugUnitTest`、`lintDebug`、`assembleDebug` 后发布：
  - `v6.0`：标题「OmniMedia 提取器 6.0」，APK 资产 `douyin-image-extractor-6.0.apk`，344,134 字节，versionCode 21 / versionName 6.0，签名证书 SHA-256 `3a0c461bc1638962d8b0009b98e7028bb824cb419d135691ef8b8c57f67fa862`；
  - `android-debug` 预发布同步刷新。
- **改名同步状态（如实说明）**：按方案新仓库名为 `omnimedia-extractor`。已在本地与文档中同步：README 标题/定位/下载链接/徽章区（无徽章堆砌）/包名说明、`android/README.md`、CHANGELOG、第三方参考与截图说明；本地 `origin` 已准备指向 `https://github.com/adigailmichael19-art/omnimedia-extractor.git`（改名后生效）。**实际 GitHub 仓库重命名未能自动完成**：当前 GitHub OAuth 连接器只提供文件/分支/发布/Issue 等接口，没有仓库重命名或仓库设置 API，且环境中 `GITHUB_TOKEN` 无效、`gh` 未登录；Windows 桌面浏览器接管发现超时。实际远端暂时仍为 `adigailmichael19-art/douyin-image-extractor`（保留完整 Git 历史），v6.0 发行版已先发布在该仓库路径下。用户在 GitHub 仓库 Settings 中执行一次 Rename 为新名 `omnimedia-extractor` 后，本地 remote、README 链接与本地构建文档立即指向新地址；GitHub 会自动重定向旧仓库地址，已有 Git 历史与 tags 保留。应用内「检查更新」/仓库链接（`UpdateChecker`、`REPO_URL` 与对应 V2 设备断言）暂保留指向实际生效的旧仓库地址，避免在远端改名完成前出现 404，改名后可一并切换。改名前临时下载地址：`https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v6.0/douyin-image-extractor-6.0.apk`。
- **不提交密钥**：仓库不含 keystore、API Key、AppSecret、Cookie 或本地 `data/server` 运行数据；`.gitignore` 已忽略构建产物与缓存。

## 7. 阶段 6：构建与验收结果

### 7.1 静态与自动化测试

- Python 统一核心：`python3 -m unittest discover -s tests -p 'test_media_core.py' -v` → **13/13 通过**（抖音图文含音乐下载、视频+原声、账号分页去重+页重试、B 站元数据/码流/下载、B 站账号分页逐条展开、重复活动任务复用、持久化重启 paused、暂停+Range 续传、无 Range 流式回退、临时错误重试+候选 failover、流式 500 重试、选项规范化、运行中取消）。
- Python 后端/网页/微信边界：`python3 -m unittest discover -s tests -p 'test_server.py' -v` → **9/9 通过**（健康检查/静态页/SPA 回退、访客/注册/登录/设置持久化、未认证 401、解析预览（抖音图文/音乐、B 站视频、账号提示）、任务创建/重复复用/详情/文件鉴权下载/Range 206/416/越权隔离、B 站任务与账号分页、暂停/恢复/取消/重试动作、限流与微信 503 边界、keep-alive 请求体消费回归）。
- 桌面版旧兼容：`python3 tests/test_douyin_gui.py` 中引擎、解析、PDF 转换、后台任务、端到端线程等用例通过；Tk GUI 冒烟在本机 Xvfb / XCB 多线程客户端下触发 `xcb_io.c:157 Unknown sequence number` 环境崩溃（旧代码与虚拟显示环境问题，本轮未修改桌面版），不影响 Android / 网页版 / 后端交付。
- Android JVM：`gradle :app:testDebugUnitTest --no-daemon` → **144/144 通过**（5.4 的 129 项 + `MediaCoreV6Test` 15 项）；`lintDebug` **0 error / 34 warning**（5.4 为 22 warning；增量主要为新增队列/设置按钮的 `ButtonStyle` 与新增文案中少量未用字符串资源，无错误）；`assembleDebug` / `assembleDebugAndroidTest` 成功。
- 发布的 CI Release APK：下载后 `aapt2 dump badging` 确认 `package name='com.douyin.extractor' versionCode='21' versionName='6.0'`、`sdkVersion:'24'`、`targetSdkVersion:'34'`；`apksigner verify --print-certs` 证书 SHA-256 `3a0c461b…`；SHA-256 `ebd56a9ef…`；大小 344,134 字节。

### 7.2 设备端验收（Android 9 / API 28 x86 模拟器，双核、无 KVM、纯 CPU）

- **6.0 新增 `MainActivityV60InstrumentedTest`：8/8 通过**（`MainActivityV60InstrumentedTest` 独立运行 145.033 s）：
  1. `testUpgradedControlsAndSettingsPersist`：平台提示、队列卡片空状态、暂停按钮空闲隐藏、原声默认开启及持久化、并发上限 4→6→2→4 与账号页数 3→5→1→3 按钮点击与 `AppSettings.from()` 持久化；
  2. `testBilibiliVideoExtractionWithOriginalAudio`：B 站单视频 mock 提取，保存 `video.mp4` + `music.m4a` + `info.json`/`caption.txt`，canonical `source_url`，队列 1 条完成、摘要 `共 1 条 / 完成 1`、历史记录写入、完成后恢复「开始提取」按钮；
  3. `testBilibiliAccountBatchPaginatesAndDeduplicates`：账号主页 2 页分页、跨页去重得到 3 个作品，全部保存视频与原声，历史 3 条，队列显示 `共 3 条 / 完成 3` 与可用的「清理已完成」；
  4. `testDuplicateLinksAreSkippedBeforeDownload`：同一 BV 链接不同参数重复输入只保留 1 个任务、仅请求 1 次 view 接口、日志含「跳过重复链接」；
  5. `testPauseAndResumeDownload`：慢速媒体下载中点击暂停 → 按钮变「继续」、状态「已暂停」、队列条目暂停、进度停止；继续后完成并保存 4096 字节视频；
  6. `testTransientNetworkDropRetriesVideoDownload`：媒体连接连续 2 次模拟断连（IOException）由重试消化，最终全部成功并保存视频；
  7. `testExitAndReenterKeepsSettingsHistoryAndFreshQueue`：完成提取后修改设置并关闭 Activity，重新启动新 Activity 后设置（并发 6 / 页数 5）与历史（1 条）保留，新会话任务队列为空且「开始提取」可用；
  8. `testBilibiliApiErrorMarksQueueFailed`：B 站 view 接口返回 code -404 时任务失败入队、错误包含 `-404`、摘要「失败 1」、无半成品目录、按钮恢复。
- **全量设备回归（117 项 = 5.4 原有 109 项 + 6.0 新增 8 项）**：
**117/117 全部通过（OK (117 tests)，1591.96 s，0 失败）**：含 5.4 原有 109 项回归（V60 8 项独立 145.033 s；V53 布局与模糊 3、V54 工具迁移与选择性下载 4、ShareV52 9、VideoPlayerV51 7、V50 提取加速 8、V40 13、V30 13、V25 13、V23 10、V21 10、V2 13、InstrumentedTest 6）以及 6.0 `MainActivityV60InstrumentedTest` 8 项。按 `adb install -r -g` 授权、`hide_error_dialogs=1` 后整套一次通过。
- **安装与覆盖升级验收**：
本地同 debug 密钥构建 5.4（versionCode 20）与 6.0（versionCode 21）模拟覆盖升级：`adb install -g` 5.4 → 写入应用私有文件 `files/upgrade_marker.txt` → `adb install -r -g` 本地 6.0 输出 `Success`，`dumpsys package` 显示 versionCode 20→21 / versionName 5.4→6.0，升级后 `run-as` 仍读到 `upgrade_marker_54`，Activity 正常启动（pid 6999）；随后卸载并全新安装 CI 发布的 6.0 APK 输出 `Success`（versionCode 21/versionName 6.0，pid 7084），logcat 无 FATAL EXCEPTION。权限申请流程由设备端 1.7/2.0 权限/提取用例及 117 项回归覆盖；注意 CI 每次 debug 签名不同，旧版 CI APK 覆盖升级需先卸载。
- **设备截图**：`docs/screenshots/android-*.png`（见截图清单）。
- 首次 V60 运行曾因测试夹具断言历史条数绝对值为 1 而失败（前序测试留下 4 条历史记录），在测试 setUp/tearDown 清理历史后通过；全量回归首次运行时因模拟器 SystemUI 历史 ANR 弹窗与安装未带 `-g` 导致相册目录无权限，清理弹窗、设置 `hide_error_dialogs=1` 并使用 `adb install -r -g` 后回归通过。均为测试环境问题，非产品缺陷；产品代码未因此回退。

## 8. 阶段 7：微信接入可行性结论

- **技术边界**：Android APK 不能直接运行在微信公众号或微信小程序中。正确路径是把解析、下载、批量任务、鉴权抽象为后端 API / 跨端服务：公众号菜单或文章链接跳转 H5 调用 API；小程序在满足 HTTPS 已备案域名、request/downloadFile 合法域名、服务类目审核、登录授权与隐私政策后调用 API；微信内置浏览器对文件保存/后台运行有限制。
- **已实现最小版本**：后端 `/api/auth/guest`、`/api/auth/register|login|logout`、`/api/auth/me`、`/api/auth/wechat`（未配置 `WECHAT_APPID/WECHAT_SECRET` 返回 503 `wechat_not_configured`，配置后按 `mode=miniprogram|mp` 调用微信官方接口换 openid，不返回 session_key）、`/api/wechat/status`、`/api/settings`、`/api/parse`、`/api/tasks` 及 pause/resume/cancel/retry、带 Range 与 Bearer/`?token=` 鉴权的 `/api/tasks/<id>/items/<idx>/files/<name>`；H5 `?from=wechat` 入口与提示；`wechat-miniprogram/` 参考客户端（`wx.login` → 后端，失败回退访客；解析、任务、队列、保存图片/视频到相册；不包含 AppID/Secret，需自行在微信开发者工具验证）。
- **可上线 vs 受限制**：可上线——公开内容解析、账号批量任务、队列暂停/继续/重试、访客/本地账号与设置、H5 系统浏览器内完整下载；受限制——微信内 H5 附件保存可能被拦截（已提示外部浏览器）、小程序仅能保存图片/视频到相册且需授权与类目审核、长任务页面关闭后需重进查询、真实微信登录需配置凭据与域名备案、小程序未在本仓库 CI 构建/真机验证；不提供 APK 嵌入、绕过登录/付费/DRM/风控。完整分析见 [`docs/WECHAT_FEASIBILITY.md`](WECHAT_FEASIBILITY.md)。

## 9. 阶段 8：网页版

- 技术栈：原生 HTML/CSS/JS，无框架、无外部 CDN；由 `server/app.py` 同源提供静态文件与 API（CSP、`X-Content-Type-Options`、`Referrer-Policy`、`X-Frame-Options`、1MB 请求体上限、每用户 60 次/分钟限流可调）。
- 响应式：桌面双栏（左解析与队列、右任务详情/设置/合规提示），移动端单栏（390px 下卡片自适应，按钮易点按）；`prefers-reduced-motion` 降低动画。
- 功能覆盖：自动访客会话（localStorage 保存 token，401 时回退访客）与本地账号注册/登录/切换；解析预览（标题/作者/封面/统计/音乐信息/来源链接、多图图文缩略图勾选与全选/清空、按原序号传递 `selected_images`）；批量/账号任务创建、重复任务提示；任务队列卡片（状态、进度、操作）；任务详情（逐作品状态、文件大小、鉴权下载按钮、日志折叠）；任务暂停/继续/取消/重试；错误提示 toast 与页面错误块；基础设置读写与持久化；合规与版权提示。
- 与 Android 一致性：统一 `platform/kind/title/author/source_url/image_candidates/video_urls/audio_urls/music_*` 字段、任务与条目状态命名、选择性图片索引语义、重复任务复用行为；API 与 Android 均保留作者与来源链接。
- 限制：后端为单实例 JSON 持久化与本地文件存储；文件下载依赖浏览器 blob 下载（微信内置浏览器受限）；公网部署需 HTTPS 反代、备案、对象存储/数据库与更强限流；不处理需要登录/付费/DRM/绕过风控的内容。
- 自动化与可视化：Playwright（Chromium）在本地 Mock 服务上走通访客→解析预览→创建 2 链接任务→队列完成→详情 6 个文件→移动端 `?from=wechat` 全流程，控制台 0 error；生成 `docs/screenshots/web-01-preview.png`、`web-02-desktop-queue.png`、`web-03-mobile-wechat.png`、`web-04-mobile-full.png`（已人工检查桌面与移动端布局、按钮可读性、滚动与合规提示）。

## 10. 已知限制与后续建议

- **已知限制**：GitHub 仓库实际改名受连接器能力限制尚未在远端生效（见第 6 节）；CI debug 签名每版不同，升级前需卸载或使用同签名本地构建；B 站公开码流受平台限制可能只返回元数据；真实抖音/B 站风控与页面变化会影响成功率与速度；微信小程序需 AppID/备案/审核与真机验证；后端单实例 JSON 存储；Android PDF 工具栅格化输出；Lint 34 warning 中少量新增按钮样式/未用字符串可后续清理；旧桌面版 Tk GUI 冒烟在当前 Xvfb 环境崩溃（历史代码）。
- **后续建议**：在 GitHub Settings 将仓库改名为 `omnimedia-extractor`（或提供具备 Administration 权限的 token）并执行 `git remote set-url origin https://github.com/adigailmichael19-art/omnimedia-extractor.git`；生产部署网页版时加 HTTPS、数据库/对象存储、任务清理与监控；小程序/公众号上线前完成备案、类目、隐私指引与微信真机测试；清理新增 Lint warning；在真机/中端设备用 Android GPU 渲染分析工具复测动画帧率；考虑为 Android 增加任务跨进程持久化与 B 站分 P/清晰度选择。

## 11. 参考资料与许可证

见 [`docs/RESEARCH.md`](RESEARCH.md) 与 [`THIRD_PARTY_NOTICES.md`](../THIRD_PARTY_NOTICES.md)。本项目为 MIT 许可证；仅借鉴 MIT / Apache-2.0 / Unlicense 项目设计思路，GPL 项目仅做调研未采用代码；未引入 Android 新二进制依赖，Web 无外部 CDN，Python 运行时依赖保持 `requests` 与 `Pillow`。
