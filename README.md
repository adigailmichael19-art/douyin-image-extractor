# OmniMedia 提取器

一个本地优先的跨平台内容提取与批量下载工具：抖音图文 / 视频 / 音乐原声、哔哩哔哩视频，以及任意公开分享链接 / 直链媒体；提取内容自动排版为 TXT 文档。Android 客户端、Python 统一核心、后端 API 与响应式网页版共用同一套内容模型。

## 安装与运行

- Android 7.0+：[v1.01 APK](https://github.com/adigailmichael19-art/omnimedia-extractor/releases/download/v1.01/douyin-image-extractor-1.01.apk)（versionCode 24，约 1.05 MB，内置 jsoup / commonmark-java / Apache Commons 文档处理库；版本号重置为 1.0x 系列，versionCode 继续递增以支持覆盖升级）· [android-debug 预发布](https://github.com/adigailmichael19-art/omnimedia-extractor/releases/tag/android-debug)

网页版 / 后端（Python 3.12+，仅使用标准库 HTTP 服务；依赖仅 `requests` 与 `Pillow`）：

```bash
python -m pip install -r requirements.txt
python -m server.app --host 127.0.0.1 --port 8765 --data-dir data/server
# 浏览器打开 http://127.0.0.1:8765/
# 微信内 H5 入口：http://127.0.0.1:8765/?from=wechat
```

Windows 桌面版（保留兼容的抖音 Tkinter 工具）：

```powershell
python -m pip install -r requirements.txt
src\douyin_gui.py             # 或双击 launch.vbs 静默启动
```

Android 自行构建（JDK 17、Android SDK 34、Gradle 8.7）：

```bash
cd android
gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --no-daemon
# 首次构建会从 Maven Central 下载 jsoup、commonmark-java、commons-text 等宽松许可依赖
# 产物：android/app/build/outputs/apk/debug/app-debug.apk
```

## 用法

- **Android**：粘贴任意公开分享链接、直链媒体、抖音 / B 站链接或分享口令（每行一个，支持系统分享与剪贴板自动填入）→ 展开「访问与下载」选择是否下载视频 / 原声 / 选择性下载图文图片 → 点「开始提取」。任务中可暂停 / 继续 / 停止；提取页下方「任务队列」显示平台、排队与下载状态；右下角「工具」面板提供 10 项常用文档处理（打开资源库、图片转 PDF、合并 / 拆分 / 编辑 / 水印 / 转图片 / 压缩 PDF、文本编辑、文档排版：HTML / Markdown / TXT → 排版 TXT）。每个作品目录都会自动生成排版好的 `content.txt`（标题、作者、平台、来源、字数与正文）。底部「资源库」合并图库、视频库与文件：图库内单击图片直接进入应用内全屏预览（左右滑动切换、双指缩放、双击放大、拖动平移、分享当前图片），长按切换多选后批量分享/删除/导出 PDF；支持原图序号、B 站风格本地视频播放器、搜索排序与缓存清理。
- **网页版 / API**：自动以访客会话进入（也可注册 / 登录本地账号保存设置），支持解析预览（多图图文可勾选要下载的图片）、批量与账号主页任务、队列进度、暂停 / 继续 / 取消 / 重试、文件下载（带 Range 与鉴权）与基础设置。API 见 `server/app.py`，健康检查 `/api/health`。
- **微信内 H5**：访问 `/?from=wechat` 会显示内置浏览器限制提示；解析、队列、设置可正常使用，文件下载建议在系统浏览器完成。小程序最小参考客户端在 `wechat-miniprogram/`，需自备 AppID 与已备案 HTTPS 域名。
- **平台支持**：抖音图文（图片 + 音乐原声）、抖音视频（MP4 + 原声）、抖音账号主页分页批量；B 站 BV/av/b23 视频元数据与公开码流（视频 + 音频）、B 站 UP 主投稿分页批量；**通用平台**支持任意公开 http(s) 分享链接与直链媒体：通过 OpenGraph、Twitter Card、JSON-LD、`video/audio/img` 标签抽取标题、作者、站点、图片、视频、音频与 Readability 风格正文，无法获取媒体但能抽取正文的页面会以纯文字任务完成并输出 TXT。分页自动去重、页级失败重试，重复任务复用队列中的活动任务。
- **只处理公开且你有权保存的内容**：保留作者、来源链接与原始链接，不绕过登录、付费、DRM、访问控制或平台风控；请遵守平台规则与版权要求。遇到验证页 / 风控 / 权限限制会如实报错并停止该路径。

## 已知限制

- 仅支持公开可访问的内容；通用链接遇到登录墙、付费墙、验证码、401/403/429 或 DRM 时会直接报错，不绕过限制；HLS/DASH（`.m3u8`/`.mpd`）只记录地址，不下载分片流；未集成 OCR，图片文字不自动识别。
- 通用链接的账号分页批量不适用（仅抖音 / B 站账号主页支持分页）；直链媒体和网页结构变化可能导致解析失败，需按日志/错误提示排查。
- Python 后端为防 SSRF，默认拒绝访问本机 / 内网 / 保留地址；仅在本地测试 Mock 中通过 `generic.allow_private=True` 放开。
- 5 秒内完成提取是本地 Mock 基准目标（并发 + 重试 + Range）；真实网络受平台风控、图片数量、文件大小与网络状况影响，不保证任意链接都 <5 秒，也不绕过验证页。
- CI 每次都用新的 Android debug 密钥签名，APK 证书每次不同；从旧版升级前需先卸载旧版（包名 `com.douyin.extractor` 与现有签名配置未改动，本地同一 debug key 构建可覆盖升级）。**不要提交签名文件、API Key 或其他密钥。**
- Android 的 PDF 编辑 / 水印 / 压缩基于 `PdfRenderer` 栅格重渲染，输出文字不可再编辑，原文件保留；文本编辑支持 `.txt` / `.md`，文档排版工具额外支持 `.html` / `.htm` 与粘贴文本。
- APK 体积从约 0.34 MB 提升到约 1.05 MB，主要来自实际集成的开源文档处理库（jsoup、commonmark-java 及扩展、Apache Commons Text/Lang），不是填充空资源。
- 设备端验证在无 KVM 的 API 28 x86 模拟器上完成；真机 / 中高端设备的绝对动画帧率需用 Android GPU 渲染分析工具进一步采样。
- 网页版后端当前为单实例、本地 JSON 持久化（`data/server/tasks.json`、`users.json`）与本地文件存储，适合个人 / 小规模使用；公网多实例部署需接入数据库、对象存储、HTTPS 反向代理与更严格的限流。
- 微信小程序参考客户端未在本仓库 CI 构建或微信真机验证；公众号 / 小程序正式上线需要已备案 HTTPS 域名、AppID/AppSecret、类目审核与隐私政策，详见 [微信接入可行性研究](docs/WECHAT_FEASIBILITY.md)。
- 不要把 Cookie、AppSecret 或签名材料放进公开仓库、截图或日志。

## 文档

- [调研与许可证记录（含 7.0 开源文档处理库）](docs/RESEARCH.md)
- [7.0 升级说明与验收](docs/UPGRADE_7.0_REPORT.md)
- [1.00 账号抓取修复、图片预览与验收](docs/VERSION_1.00_REPORT.md)
- [1.01 抖音账号爬取优化与验收](docs/VERSION_1.01_REPORT.md)
- [6.0 性能与动画优化记录](docs/PERFORMANCE.md)
- [微信接入可行性研究与最小实现](docs/WECHAT_FEASIBILITY.md)
- [6.0 中文交付报告](docs/DELIVERY_REPORT.md)
- [Android 详细说明、构建与验收记录](android/README.md)
- [CHANGELOG](CHANGELOG.md) · [第三方参考与致谢](THIRD_PARTY_NOTICES.md) · [贡献指南](CONTRIBUTING.md) · [安全政策](SECURITY.md)

## 测试

```bash
python3 -m unittest discover -s tests -p 'test_media_core.py' -v   # 统一核心 19 项
python3 -m unittest discover -s tests -p 'test_server.py' -v       # API / 静态网页 / 通用链接 / 微信边界 10 项
python3 -m unittest discover -s tests -p 'test_douyin_gui.py' -v   # 桌面版旧兼容测试
python3 tools/bench_download.py --json-out docs/PERFORMANCE.json   # 下载性能对比基准
cd android && gradle :app:testDebugUnitTest --no-daemon            # JVM 160 项
```

设备端测试（Android 9 / API 28 模拟器）与验收记录见 [android/README.md](android/README.md) 与 [docs/DELIVERY_REPORT.md](docs/DELIVERY_REPORT.md)。

## 发布

推送到 `main` 后，GitHub Actions 依次运行 Android 单元测试、Lint、构建 APK，发布 `android-debug` 预发布并按 APK 的 `versionName` 发布 `v<版本号>` 发行版；资产名为 `douyin-image-extractor-<版本号>.apk`（为兼容既有升级链保持文件名与包名不变）。

## 许可证

[MIT](LICENSE)
