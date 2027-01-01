# OmniMedia 提取器 1.00 升级与验收报告

日期：2027-01-01  
版本：`1.00`（versionCode 23）  
包名：`com.douyin.extractor`（未改）  
签名配置：未改（CI 使用 Android debug 密钥）

## 1. 本轮改动

### 1.1 应用内图片预览

- 图库内 **单击图片** 直接打开应用内 `ImageViewerActivity` 全屏预览：左右滑动切换图片、双指缩放、双击放大/还原、拖动平移并限制边界、右上角「分享」调用应用内分享面板、关闭按钮返回。
- **长按图片** 改为切换多选，保留全选/反选、批量分享、删除、导出 PDF、保存到相册等原有能力。
- 此前版本中预览只绑定在长按事件上，单击只会切换选择，导致预览入口不易发现；本轮调整交互并保留原有 `openViewer()` 行为与查看器内测试接口。

### 1.2 账号内容抓取多轮测试与修复

针对抖音账号主页与 B 站 UP 主投稿分页抓取，新增多轮自动化回归（Android JVM 6 项 + Python 3 项），修复以下问题：

1. **作品链接被误判为账号主页**：`TaskQueue.isAccountLink()` 与 `Extractor.parseSecUid()` 原实现只要链接中出现 `sec_uid=` 就当作账号链接。带 `?sec_uid=...` 追踪参数的作品链接因此会错误进入账号分页流程。修复为优先识别 `/video/`、`/note/`、`/slides/`、`modal_id=`、`aweme_id=` 作品路径，仅 `/user/`、`/share/user/` 或纯 `sec_uid=` 链接才作为账号；Python `DouyinAdapter.is_account_url()` / `parse_sec_uid()` 同步修复并支持 `sec_uid=` 账号链接。
2. **3 页及以上游标循环**：Android `AccountBatchCollector` 原来只比较当前页与上一页游标，3 页循环（A→B→C→A）会重复请求直至达到页数上限；现使用已访问游标集合，遇到重复游标即记录日志并停止，且不会重复加载该页。Python `MediaManager._collect_items()` 增加同样的游标循环保护。
3. **null / 空分页健壮性**：`AccountBatchCollector` 对 `loader.load()` 返回 `null` 视为可重试失败（错误信息「分页返回为空」），对空 `items` 列表与空条目安全跳过，避免 NPE。
4. **抖音 `has_more` 类型兼容**：`Extractor.fetchAccountPage()` 兼容布尔、数字、字符串 `"1"/"0"/"true"/"false"`；Python `DouyinAdapter.list_account()` 同样通过 `_has_more()` 解析，避免字符串 `"0"` 被当作继续翻页。
5. **单条异常作品隔离**：抖音账号页中单条作品构建抛出异常时记录日志并跳过，不使整页失败。
6. **账号无作品/失败保留队列占位**：`MainActivity` Phase A 在账号返回空列表或失败时不再移除账号占位，改为保留并标记失败原因，同时照常记录历史；日志与结束状态仍如实提示失败。

### 1.3 版本号

- `versionName` 从 `7.0` 重置为 `1.00`。
- `versionCode` 从 `22` 递增为 `23`（而非回落为 1），确保已安装 7.0 的设备在签名一致时可覆盖升级；`applicationId` 与签名配置未改。

## 2. 多轮测试记录

| 轮次 | 测试 | 结果 |
| --- | --- | --- |
| 第 1 轮（缺陷复现） | 新增 `AccountCrawlV100Test` 与 Python `AccountCrawlRegressionTests`，覆盖抖音三页翻页+重试+混合图文/视频、字符串 `has_more`、带 `sec_uid` 视频链接、三页游标循环、null 分页、B 站两轮重试/去重/-412 风控、账号展开与直链去重 | 暴露并修复上述 5 类缺陷 |
| 第 2 轮（定向回归） | `gradle :app:testDebugUnitTest --tests AccountCrawlV100Test` | 6/6 通过 |
| 第 3 轮（全量回归） | Android JVM 全量单测 | **158/158 通过** |
| 第 4 轮（Python） | `test_media_core.py`（19 项，含 3 项账号回归）与 `test_server.py`（10 项） | **19/19、10/10 通过** |
| 第 5 轮（静态检查与构建） | `gradle :app:lintDebug :app:assembleDebug` | Lint **0 error / 37 warning**；本地 debug APK **1,053,034 字节（约 1.004 MiB）**，versionCode 23 / versionName 1.00 |
| 设备端说明 | 本轮 Linux 模拟器因 QEMU 磁盘写锁错误无法启动（`Failed to get "write" lock`，新建 AVD 仍复现），未重复执行设备端仪器测试；既有 7.0 设备测试 `MainActivityV70InstrumentedTest` 3/3 与 6.0 全量 117/117 记录保留在既有报告中。 | 如实记录 |

## 3. 发布与 APK

GitHub Actions `Android APK` 工作流成功（提交 `3e5dcd3e` 触发），发布 Release `v1.00` 与 `android-debug` 预发布。CI 资产 `douyin-image-extractor-1.00.apk` 大小 **1,053,042 字节（约 1.004 MiB / 1.053 MB）**，versionCode 23 / versionName 1.00，SHA-256 `bfa4a7940b936cd27c97f5d03ca8eee029f3f85f65604ab5faf0b9a7c5216a6f`，签名证书 SHA-256 `73290ba9c21d0be583153d8967a168dc42debad2e7b018696335c1aa7398a4e2`（CI debug 密钥）。下载地址：`https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.00/douyin-image-extractor-1.00.apk`（远端改名完成前使用旧仓库路径；改名后 GitHub 自动重定向到 `omnimedia-extractor`）。

## 4. 已知限制

- 账号抓取仅使用公开接口/页面，遇到登录验证、验证码、权限限制、HTTP 403/412/429 等会如实报错，不绕过平台风控或访问控制。
- 通用链接不支持账号主页分页批量（仅抖音/B 站账号主页支持分页）。
- 图片预览长按多选与原有图库批量操作保持一致；视频仍通过视频库/播放器打开。
- CI 每次使用新的 debug 签名证书，若与已安装版本签名不同，覆盖安装前需先卸载旧版。
