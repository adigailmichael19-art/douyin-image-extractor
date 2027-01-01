# Omni 1.06 交付报告（YouTube 公开视频提取）

- 应用显示名：**Omni**；版本：`1.06`（`versionCode 30`）
- 包名 / `applicationId`：`com.douyin.extractor`（未改）；签名配置、资产名 `douyin-image-extractor-1.06.apk` 与既有升级链保持兼容
- 构建配置 / 依赖：JDK 17、Android SDK 34、Gradle 8.7；未新增依赖，仅保留单一 Noto Sans SC 字体与既有 OCR 能力

## 1. 新增能力

### 1.1 YouTube 专用适配器（统一模型，不把平台逻辑写进页面）

- 新增 `YouTubeAdapter`，与 `BilibiliAdapter`、`XGifAdapter`、`GenericWebAdapter` 同级；`PlatformRegistry.extractWebPlatform` 对 `youtube` 平台（以及识别为通用平台但含 YouTube 链接的分享文本）路由到该适配器，页面继续只消费 `ContentItem`。
- 支持链接形态：`youtube.com/watch?v=ID`（含额外查询参数）、`youtu.be/ID`、`/shorts/ID`、`/live/ID`、`/embed/ID`、`/v/ID`、`m.youtube.com`、`music.youtube.com`、`youtube-nocookie.com` 及带中文分享文案的文本。
- `ContentItem` 新增 `PLATFORM_YOUTUBE = "youtube"`；`PlatformApp.YOUTUBE` 的提示更新为「公开视频元数据与带音轨 MP4 提取（360p/720p 渐进流）；登录/会员/DRM/签名流不绕过」，轮盘主题色、图标保持既有配置。

### 1.2 两段解析策略，默认不提交任何 API Key

1. **默认路径（无需 Key）**：GET 公开 `https://www.youtube.com/watch?v=<id>&hl=zh-CN&gl=US`，解析页面内嵌的 `ytInitialPlayerResponse`。JSON 提取使用「定位赋值标记 + 括号配对 + 字符串转义跳过」的扫描器，不依赖容易误截断的正则，并能跳过脚本中随后出现的干扰对象。
2. **可选路径（本地配置）**：`YouTubeAdapter.Config` 提供 `androidApiKey` / `iosApiKey`，默认值均为空字符串，项目源码与仓库不包含任何 `AIzaSy...` 形式 API Key；只有调用方在本地配置公开 InnerTube 客户端 key 时才依次尝试 ANDROID / IOS 公开 player 端点（若首个客户端返回登录/不可用则尝试下一个），随后仍可回退公开 watch 页面。该 key 属于公开客户端标识，不作为项目密钥提交。

### 1.3 元数据与 TXT 排版

- 写入统一字段：`id=videoId`、`platform=youtube`、`kind=video`、`title`、`author`、`authorId`（频道 ID）、`sourceUrl`（规范化为 `https://www.youtube.com/watch?v=<id>`）、`coverUrl`（取最大宽缩略图，缺失回退 `hqdefault.jpg`）、`durationMs`、`stats.view_count`、`extra`（`site_name`、`host`、`description`、`content_text`、`page_title`、`platform_name`、`youtube`、`video_id`、`watch_url`、`channel_id`、`thumbnail_url`、`published_at`、`duration_seconds`、`quality_label`、`format_itag`、`mime_type`、`available_formats`）。
- `ContentSaver` 复用既有流程：`videoUrls` 下载为 `video.mp4`；`DocumentFormatter.formatContent` 生成 `content.txt`（标题 / 作者 / 平台 / 链接 / 正文，正文为视频简介，简介为空时自动生成标题、作者、时长、清晰度与来源摘要）；`info.json` 保留完整平台字段；若勾选下载音乐但视频无独立 `audioUrls`，不会错误生成空音频。

### 1.4 流选择与合规边界

- **只选带音轨渐进 MP4**：扫描 `streamingData.formats` 与 `adaptiveFormats`，仅保留 `mimeType` 含 `video/mp4`、含音频标识（`mp4a` 或 `audioQuality` / `audioSampleRate` / `audioChannels`）且 `url` 非空的条目；按高度、码率降序排序，最多提供 6 个候选直链（供 `ResumableDownloader` 失败重试切换），常见为 itag 18（360p）与 itag 22（720p）。跳过无音轨视频流、HLS/DASH 协议、DRM（`drmInfos` / `licenseInfos`）与仅 `signatureCipher` / `cipher` 的条目。
- **受限内容明确报错**：`LOGIN_REQUIRED`、`AGE_VERIFICATION_REQUIRED`、`UNPLAYABLE`、`ERROR`、`LIVE_STREAM_OFFLINE`、正在进行的直播、仅 DRM、仅签名/PO Token 流、仅分离音视频流、无视频数据的同意/验证页，均抛出中文 `ExtractorException` 并包含「不绕过限制」及「遵守平台规则与版权要求」提示；不伪造可用性，不尝试登录、Cookie、付费、破解签名或下载 DRM。
- `TaskQueue.detectPlatform` 对非 URL 开头的分享文案也调用 `PlatformApp.detect` 提取链接；`canonicalKey` 将 YouTube 链接归并为 `youtube:<videoId>`，同视频的 `watch` / `youtu.be` / `shorts` 形式判重；条目 `id` 为视频 ID、类型为 `video`。

### 1.5 版本与测试

- `versionName` `1.052` → `1.06`，`versionCode` `29` → `30`；`V1052ReleaseTest` 更新为 `V106ReleaseTest`（6 项），新增 `YouTubeAdapterV106Test`（10 项）。
- 新增覆盖：
  1. 多形态 URL 识别与无关链接排除；
  2. 带音轨渐进 MP4 选择（720p 优先、跳过无音轨 1080p）、元数据与 TXT 字段、POST 请求体与客户端头；
  3. ANDROID 返回 `LOGIN_REQUIRED` 时回退 IOS 公开客户端成功；
  4. 登录限制视频明确拒绝且不绕过；
  5. DRM 保护流拒绝；
  6. 仅 `signatureCipher` 签名流拒绝；
  7. 队列 `youtube:<id>` 判重与不同视频区分；
  8. 默认无 Key 解析公开 watch 页 + `ContentSaver` 端到端写 `video.mp4` / `content.txt` / `info.json`；
  9. 默认配置无 API Key、源码无 `AIzaSy` 字面量、默认不请求 InnerTube；
  10. 无视频数据的同意/验证页明确报错。

## 2. 验证结果

### 2.1 本地 VM 构建（2027-01-02）

- JVM 单测：**194/194** 通过（0 failure / 0 error / 0 skipped）
- Lint：**0 error / 75 warning**
- `clean :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`：通过
- 本地 APK：`android/app/build/outputs/apk/debug/app-debug.apk`
  - 大小：**27,902,063 字节（约 27.90 MB / 26.61 MiB）**，较 1.052 的 27,889,779 字节增加 12,284 字节（纯 Java 代码，无新增资源/依赖）
  - SHA-256：`ebb90ceb1d1008588c2dee0f97133c77bfe354fc13b72879b5ce6eb463dc9dcb`
  - `aapt2`：`application-label:'Omni'`、`versionCode='30'`、`versionName='1.06'`、`package name='com.douyin.extractor'`
- 真实网络验证限制：本环境 `curl https://www.youtube.com/watch?v=...`、`https://youtu.be/...`、`https://www.youtube.com/youtubei/v1/player` 均返回 HTTP 503（`upstream connect error ... remote connection failure`）或空响应，无法完成真实 YouTube 网络实测；未尝试绕过网络出口限制。解析/下载行为以 `MockHttpServer` 单元与集成测试验证。
- 设备端仪器测试：当前环境无可用 Android 模拟器/真机，未进行真机安装、权限申请、实际网络下载与界面流程验证。

### 2.2 GitHub Actions 发布验证（2027-01-02）

- 触发提交：`9723079d16d00d31a8c9518be09b1a6d7ee50f6a`（`ci(1.06): trigger Android build and release`；其前为 bootstrap workflow 推送的 1.06 功能提交 `90b7f185f94569ebc5c7abe2a6747e3e2ff854a0`，bootstrap workflow run `53170076121` 耗时 `3m 28s` 成功并删除分支）
- 工作流：`Android APK`，run id `53170569409`（run #60），耗时 `2m 7s`，结论成功
- Release：`v1.06`（标题「Omni 提取器 1.06」）与 `android-debug` 预发布（标题「Omni 调试版 APK」，资产 `app-debug.apk` 同为 27,902,063 字节）均已刷新
- 下载地址：`https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.06/douyin-image-extractor-1.06.apk`
- CI APK：**27,902,063 字节（约 27.90 MB / 26.61 MiB）**
  - SHA-256：`1d9dba3124db0cc46bbedd3c7ed553eaa4d7aa795dd5b7b4a23d8e68f48fe90d`
  - 签名证书 SHA-256：`8819ab708cee7fcaa183d1e3908608d50be895cc6af948e89c53a74a9043f1b8`（Android Debug，每次 CI 证书不同，升级前需先卸载旧版）
- 应用标签校验：`aapt2 dump badging` 确认 `application-label:'Omni'`、`versionCode='30'`、`versionName='1.06'`、`package name='com.douyin.extractor'`
- 本地验收 APK 与 CI APK 字节数一致（27,902,063 字节），因签名/构建时间戳不同 SHA-256 不同（本地 `ebb90ceb…`，CI `1d9dba31…`），应用代码内容一致

## 3. 已知限制与后续建议

- **仅公开可播放且返回带音轨渐进 MP4 的视频**：YouTube 若仅提供分离音视频流（高码率视频 + 独立音频）或 `signatureCipher`/PO Token 签名流，本版不下载、不合并、不破解签名，会明确报错；后续若需更高清晰度，建议在合规前提下引入 Android `MediaMuxer` 或原生合并库并补充真机测试，而不是伪造可用性。
- **未内置 API Key**：默认只解析公开 watch 页面；如果实际网络中 watch 页面因同意条款/登录/地区限制不包含 `ytInitialPlayerResponse`，可在本地 `Config` 配置公开 InnerTube 客户端 key（不要提交到仓库）后重试，或将来自行部署的服务端解析 API。
- **未做真实 YouTube 网络与真机验证**：本环境出口 503 且无模拟器；建议在可访问 YouTube 的 Android 真机上重点验证：公开视频解析、360p/720p 下载、TXT 排版、受限/DRM/签名视频报错、弱网重试、合并队列判重与升级安装。
- **现有 1.05 限制不变**：仅保留单一 Noto Sans SC 字体；OCR 原生库仅 `arm64-v8a` / `armeabi-v7a`；CI debug 每次证书不同，升级前需卸载旧版。
- 合规提醒：仅处理用户有权访问和保存的公开内容，保留作者、频道与原始链接；请遵守 YouTube 服务条款与版权要求。
