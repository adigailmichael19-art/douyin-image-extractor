# Omni 1.052 交付报告（X HTTP 403 修复）

- 应用显示名：**Omni**；版本：`1.052`（`versionCode 29`）
- 包名 / `applicationId`：`com.douyin.extractor`（未改）；构建配置与依赖同 1.05/1.051
- Release 资产名：`douyin-image-extractor-1.052.apk`

## 1. 修复内容

### 1.1 X 主接口 403：增加公开备用解析与回退

- **根因**：`XGifAdapter` 仅请求 `https://cdn.syndication.twimg.com/tweet-result`。该公开接口在不同网络/地区可能返回 HTTP 403（或 429/5xx、上游超时），此前没有备用通道，用户直接看到「该 X 帖子不可公开访问（HTTP 403）」。
- **主接口失败回退**：`XGifAdapter.Config` 新增 `fallbackBase`，默认 `https://api.fxtwitter.com/status`；当主接口出现 HTTP 错误（含 401/403/404/429/5xx）、网络失败、空响应或非 JSON 时，记录日志并请求 `{fallbackBase}/{tweetId}`（支持 `{id}` 占位符）。
- **FxTwitter 响应解析**：新增 `extractViaFxTwitter` + `addFxMediaEntry` + `buildItem`：
  - 读取 `tweet.text`、`tweet.author.name/screen_name`、`tweet.created_at`；
  - 解析 `tweet.media.all`（缺失时回退 `photos`/`videos`），支持 `photo`、`mosaic_photo`（取 `formats.jpeg`）、`video`、`gif`（`animated_gif` 依然在保存时转换为 GIF89a）；
  - 视频/动图优先从 `variants` 选择最高码率 MP4，其次从 `formats` 选择 `container/type/url` 为 mp4 的最高码率地址，最后回退条目 `url`；
  - FxTwitter `duration` 为秒，换算为毫秒写入 `item.durationMs`；`thumbnail_url` 作为封面；保留统一 `sourceUrl`、作者、标题、`tweet_id`、`published_at` 等字段。
- **不绕过访问控制**：备用接口同样只返回公开帖子；若主接口与备用接口均返回 401/403，最终错误包含 HTTP 403 与「本工具不绕过限制」；404/429 给出对应说明。测试中旧行为（自定义 Config 单接口 403）仍保持原错误语义。

### 1.2 下载端 403：去掉 Referer 安全回退

- `ResumableDownloader` 在首次 Range 探测返回 403 且请求头带 `Referer` 时，复制请求头并移除 `Referer` 重新探测；若返回 200/206 成功，后续分段/流式下载沿用无 `Referer` 的请求头，不改动其他鉴权头，也不绕过登录或访问控制。
- `XGifAdapter` 不再写入 `download_referer`（X 的 `pbs.twimg.com` / `video.twimg.com` 公开媒体 CDN 不要求 Referer，带 `x.com` Referer 在部分网络下反而触发 403）；下载端使用桌面 UA 直接请求。

### 1.3 版本与测试

- `versionName` `1.051` → `1.052`，`versionCode` `28` → `29`。
- `V1051ReleaseTest` 更新为 `V1052ReleaseTest`（5 项：轮盘、单字体/OCR 数据、OCR 扩展名、评论区返回按钮回归、版本号 1.052/29）。
- 新增 `XGifFallbackV1052Test`（5 项）：主接口 403 回退 FxTwitter 解析 GIF 动图；主接口 503 回退解析图文与 mosaic；纯文字帖子回退；主/备接口均 403 时保留 403 与不绕过提示；下载器 Referer 403 回退。

## 2. 验证结果

### 2.1 本地 VM 构建（2027-01-01）

- JVM 单测：**183/183** 通过
- Lint：**0 error / 75 warning**
- `assembleDebug`：通过
- 本地 APK：`android/app/build/outputs/apk/debug/app-debug.apk`
  - 大小：**27,889,779 字节（约 27.89 MB / 26.60 MiB）**
  - SHA-256：`78f59f7309cee6b31f125392a9fc6b935cb2285fec213c25f00421c8ddb3b666`
  - `aapt2`：`application-label:'Omni'`，`versionCode='29'`，`versionName='1.052'`
- **真实网络验证（默认 Config）**：主接口对 NASA 公开视频帖 `x.com/NASA/status/2138687927471223073` 返回 HTTP 503，自动回退 `https://api.fxtwitter.com/status/2138687927471223073` 成功解析为视频，选中最高码率 1920×1080 MP4，时长 220,186 ms；`x.com/jack/status/20` 成功解析为纯文字帖子；日志明确记录「尝试 FxTwitter 公开备用接口」。
- 设备端仪器测试：当前环境无可用 Android 模拟器，下载与界面流程未做真机验证；已通过 183 项单测、Lint、构建、aapt2 静态校验与真实网络接口验证。

### 2.2 GitHub Actions 发布验证

- 触发提交：待回填
- 工作流：待回填
- Release：待回填
- CI APK 大小 / SHA-256 / 签名证书：待回填
- 应用标签校验：待回填

## 3. 已知限制与后续建议

- FxTwitter 是第三方公开镜像，不是 X 官方接口；若其不可用或限流，仍会回退失败并明确报错，不绕过平台限制。
- 本版未改动 1.05 的单字体、Tesseract OCR（arm64-v8a / armeabi-v7a 原生库）等限制；其余说明见 `docs/VERSION_1.05_REPORT.md`。
