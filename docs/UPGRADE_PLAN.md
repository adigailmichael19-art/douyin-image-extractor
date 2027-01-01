# 阶段 1：6.0 升级方案确认（自审通过）

## 目标与边界

在 5.4 可运行版本上渐进升级，不推倒重写，保留 Android 包名 `com.douyin.extractor`、现有资源中心 / 工具面板 / 播放器 / 分享 / 选择性下载等功能与既有测试；不使用绕过登录、付费、DRM、验证码或风控的方式。

## 统一模型与平台适配层

- **Android（Java）**
  - `MediaItem`：平台（DOUYIN / BILIBILI）、类型（NOTE / VIDEO / AUDIO）、作品 ID、标题/文案、作者与作者 ID、来源链接、封面、图片候选、视频候选、音乐信息与音频候选、时长、统计信息。
  - `PlatformAdapter` 接口 + `DouyinAdapter` / `BilibiliAdapter` + `PlatformRegistry`；页面只依赖注册表和统一模型，不出现平台专属解析分支。
  - 账号批量：适配器返回 `AccountPage { items, nextCursor, hasMore }`；`BatchFetchPolicy` 负责分页、按 `platform:id` 去重、每页失败重试与最大页数保护；任务进度在提取页状态与队列卡片展示。
- **Python（共享核心，供网页版、桌面 CLI 与微信 H5 / 小程序后端复用）**
  - `media_core/models.py` 使用与 Android 字段一一对应的 dataclass（JSON 字段为 snake_case，与 Android `ContentItem.toJson()` 一致）；
  - `media_core/adapters/`：`douyin.py`、`bilibili.py`、`registry.py`；
  - `media_core/network.py`：统一 `HttpClient`、Range 探测、`.part` 续传、重试/退避、暂停事件；
  - `media_core/manager.py`：持久化任务队列（受离线依赖与单实例部署约束，最终采用线程安全 JSON 持久化 `tasks.json` 而非 SQLite）、并发上限、暂停/继续/取消/重试、重复任务检测、进度与分页去重。

## 下载管理器

- 统一 `.part` 临时文件；请求带 `Range: bytes=N-`，`206` 追加、`200` 截断重下、`416` 校验已完整；服务器不支持 Range 时退化为流式下载。
- 任务状态：`queued → running → paused → running → completed / failed / cancelled`；暂停保留 `.part`，继续时优先 Range 续传；网络错误指数退避重试（默认 3 次）。
- 并发上限：可设置 1–6，默认 2；批量任务顺序调度，单任务内部按上限并发下载媒体文件，避免无界并发。
- 重复检测：按规范化源链接 / `platform:id` 去重；同一批重复链接跳过并记录，同一任务指纹在队列中复用已有任务。
- 性能对比：本地 Mock 服务器提供固定延迟/固定体积媒体，测量优化前（串行、无 Range、失败即弃）与优化后（并发 + Range 续传 + 重试）的吞吐、耗时、失败率与内存。

## Android UI

- 提取页：输入框支持抖音与 B 站链接/账号主页；新增平台标签、账号批量状态、任务队列卡片（排队/下载/暂停/完成/失败、单条进度）、暂停/继续按钮与并发上限设置；保留原有开始/停止、选择性下载、历史等。
- 视觉统一：平台标识、队列状态、空状态与错误反馈沿用现有青绿/深色主题与圆角玻璃风格；动画控制在 160–320ms，列表复用视图，避免主线程 IO。
- 仓库：改为 `omnimedia-extractor`；更新 remote、README、CHANGELOG、下载链接、包名说明、截图与构建文档；Git 历史完整保留；applicationId 与签名配置不变。

## 微信与网页版

- `docs/WECHAT_FEASIBILITY.md` 说明 APK 不能在公众号/小程序内直接运行，给出 H5 / 小程序 + 后端 API 的服务边界、成本、合规与审核风险。
- 最小实现：`server/app.py` 提供游客与本地账号会话、解析、批量任务、队列控制、文件下载、设置接口；`web/index.html` 响应式单页应用，通过 `?from=wechat` 展示微信 H5 入口提示，覆盖解析、批量、队列进度、错误与设置。
- 明确限制：真实微信公众号菜单 / 小程序发布需要已备案 HTTPS 域名、微信认证与审核，本仓库仅交付可本地运行的 H5 最小实现与接入骨架，不伪造微信授权。

## 验收标准

- Android：JVM 单测与 Lint 通过；新增 B 站解析、抖音音乐、账号分页去重、下载队列 Range/暂停/重试/重复检测单测；设备端新增 6.0 回归；最终 APK 由 CI 自动构建并完成全新安装与覆盖升级冒烟。
- Python：`unittest` 覆盖适配器、分页、去重、Range 续传、暂停恢复、重试、重复任务、API 与静态网页；启动服务并用浏览器/HTTP 检查响应式页面与完整任务流；输出性能对比数据。
- 交付文档：`docs/RESEARCH.md`、`docs/WECHAT_FEASIBILITY.md`、`docs/DELIVERY_REPORT.md`、更新 README / CHANGELOG / 截图。
