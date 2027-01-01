# 阶段 1：开源项目调研与借鉴记录

检索时间：2027-01-01。以下版本号为当日通过 GitHub 仓库/标签查询到的最近标签或现行分支；星标与许可证来自 GitHub 仓库元数据。**本项目只借鉴许可兼容项目的设计思路与公开接口约定，没有复制 GPL 项目代码，也没有引入新的 Android 第三方二进制依赖。**

| 项目 | 链接 | 版本 / 状态 | 许可证 | 调研内容与本项目实际借鉴 |
| --- | --- | --- | --- | --- |
| yt-dlp | https://github.com/yt-dlp/yt-dlp | `2026.12.12`（master） | Unlicense（公有领域） | 调研其媒体信息模型（id / 标题 / 作者 / 来源链接 / 多格式候选）、下载队列、分片/Range 续传、重试与进度回调设计。本项目在 Python `media_core` 中独立实现统一 `MediaItem`、队列状态机与 Range 续传（`Accept-Ranges` / `Content-Range` 判断），Android 端用 `HttpURLConnection` 自行实现同样的 Range 逻辑；未复制源码。 |
| Evil0ctal/Douyin_TikTok_Download_API | https://github.com/Evil0ctal/Douyin_TikTok_Download_API | `v5.2.1` | Apache-2.0 | 调研其 REST API 分层、统一解析响应、异步任务与状态查询、网页控制台的交互。借鉴「解析与下载解耦 + 任务查询接口 + 统一 JSON 数据模型」的接口划分，以及下载失败重试的显式错误信息；本项目用 Python 标准库自行实现 `server/` 与 `web/`。 |
| BBDown | https://github.com/nilaoda/BBDown | 现行仓库（MIT，归档） | MIT | 调研 B 站公开视频信息（BV/av 号、cid、分 P、清晰度）与公开 playurl 返回结构的处理方式。借鉴「先取 view 元数据，再按 cid 取可用公开码流、无可用码流时保留元数据并明确说明限制」的流程；本项目用 Java / Python 从零实现适配器，不包含其代码或二进制。 |
| JoeanAmier/TikTokDownloader | https://github.com/JoeanAmier/TikTokDownloader | `5.8` | GPL-3.0 | **仅作功能边界与字段清单调研，不采用其任何代码**（GPL 与本项目 MIT 不兼容）。了解抖音作品字段（aweme_id、desc、author、images、video、music.play_url、music.title/author）与账号批量作品的分页游标思路。 |
| yutto | https://github.com/yutto-dev/yutto | `v2.3.1` | GPL-3.0 | **仅作竞品体验调研，不采用代码**。观察其队列进度、清晰度与音视频分离下载的呈现方式，用于设计本项目的队列状态文案。 |
| aria2 | https://github.com/aria2/aria2 | `release-1.9.5` | GPL-2.0 | **仅作下载器架构调研，不采用代码**。借鉴「同任务并发上限、断点续传的 `.part` 文件与已完成长度校验、重复任务判定」的通用思路；本项目 Android / Python 均用标准库自行实现。 |
| DSHgo | https://github.com/just-a-FA-for-name/DSHgo | `v1.3` | MIT | 继续沿用 4.0 起的动效节奏参考：三次贝塞尔缓出、自右向左淡入、卡片错峰出现；本轮 6.0 新增的队列卡片、平台标签与网页端过渡继续采用克制的 180–320ms 缓动。未复制代码。 |
| fastapi | https://github.com/fastapi/fastapi | 现行 `master`（MIT） | MIT | 仅作为 Python Web API 的结构参考（路由分组、自动文档、JSON 错误格式）。受离线环境依赖限制，本项目后端使用 Python 标准库 `http.server` + 线程实现等价 REST 接口，不引入额外运行依赖。 |
| Pico CSS | https://github.com/picocss/pico | `v2.1.1` | MIT | 调研响应式、语义化 HTML、自动深色模式的设计原则；本项目网页版自行编写 CSS 变量与响应式布局，兼容桌面与手机，不引入外部 CDN，保证离线可用。 |

## 明确不采用的部分

- `TikTokDownloader`、`yutto`、`aria2` 为 GPL 许可：仅记录设计思路，不复制代码、不引入其代码或构建产物。
- `SocialSisterYi/bilibili-API-collect`（仓库元数据未声明明确许可证且已归档）：不作为代码来源；本项目 B 站适配器只使用公开网页/公开 API 的基础请求方式，任何接口变动都以实际返回与错误提示为准。
- 所有平台适配器都**不实现登录绕过、验证码识别、付费内容解析、DRM 解密或平台风控绕过**；遇到风控/验证/权限错误时保留原始提示并停止该路径，保留作者、原始链接与来源平台，提示用户遵守平台规则与版权要求。
