# OmniMedia 6.0 微信小程序最小参考客户端

> 这是与 `server/app.py` 配套的最小可读示例，不能在微信外直接运行；需要自备 AppID、已备案 HTTPS 域名与微信开发者工具。本仓库 CI 不构建小程序，也不包含任何 AppID / AppSecret。

## 使用前必须完成

1. 在 `app.js` 中把 `apiBase` 替换为已部署 `server/app.py` 的 HTTPS 域名（已完成 ICP 备案），并在小程序后台「开发管理 → 开发设置 → 服务器域名」配置 `request` 与 `downloadFile` 合法域名。
2. 在服务端设置环境变量 `WECHAT_APPID` / `WECHAT_SECRET` 后启动后端；未配置时 `/api/auth/wechat` 会返回 503，客户端自动回退访客会话（不伪造微信授权）。
3. 在小程序后台配置用户隐私保护指引、选择与功能匹配的服务类目并通过审核；保存图片/视频到相册需要用户授权 `scope.writePhotosAlbum`。
4. 小程序内只能保存图片 / 视频到系统相册；压缩包、文档、PDF 等文件请使用网页版或 Android 客户端。所有能力仅处理公开且用户有权保存的内容，不绕过登录、付费、DRM、访问控制或平台风控。

详细技术边界、成本与审核风险见 [`docs/WECHAT_FEASIBILITY.md`](../docs/WECHAT_FEASIBILITY.md)。
