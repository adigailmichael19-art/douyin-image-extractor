# OmniMedia 提取器 1.01 升级与验收报告

日期：2027-01-01  
版本：`1.01`（versionCode 24）  
包名：`com.douyin.extractor`（未改）

## 1. 本轮改动（抖音账号爬取优化）

1. **账号分页请求规范化**：`Extractor.fetchAccountPage()` 请求补充公开 Web 参数 `aid=1128`，以及 `Accept: application/json, text/plain, */*`、`Referer: https://www.douyin.com/user/<sec_uid>`、`Origin: https://www.douyin.com` 请求头；保留 gzip 压缩传输与同一 `Extractor` 实例内 Cookie 复用；Python `DouyinAdapter.list_account()` 同步补齐。仅访问公开接口，不生成、不绕过平台签名或风控。
2. **消除请求放大**：原实现每页在 `fetchAccountPage()` 内部最多重试 3 次，外层 `AccountBatchCollector` 又重试 3 次，最坏可达 9 次/页；现移除内层重试，统一由收集器重试，最坏 3 次/页，降低延迟与触发平台限流的风险。
3. **错误分类与指数退避**：新增 `AccountFetchException` 携带 `retryable` 标记；收集器对可重试错误采用 200ms → 400ms → 800ms 指数退避（上限 1.5s，可被停止中断）；HTTP 403/404/412、业务 `status_code != 0`、HTML 验证页/风控页等不可重试，单次请求即停止。B 站账号分页同步采用相同分类（如 `-412` 风控不再重试）。
4. **响应健壮性**：空响应、HTML 验证/拦截页、非 JSON 数据、业务错误码分别返回清晰可理解的错误信息；仍坚持不绕过登录、验证码、付费墙或平台风控。
5. **测试补强**：`AccountCrawlV100Test` 扩展到 **8 项**，新增：
   - 请求参数（`sec_uid`、`count`、`max_cursor`、`aid=1128`）与请求头（`Referer`、`Accept`）断言；
   - 抖音 403 不重试（1 次请求）、429 重试一次后成功（2 次请求）、业务 `status_code=8` 不重试（1 次请求）、HTML 验证页不重试且不绕过；
   - B 站 `-412` 风控在 `retries=2` 下仍只请求 1 次。

## 2. 测试与验证

| 项目 | 结果 |
| --- | --- |
| Python `test_media_core.py` | **19/19** 通过 |
| Python `test_server.py` | **10/10** 通过 |
| Android JVM 全量单测 | **160/160** 通过（账号回归 8 项全通过） |
| Android Lint | **0 error / 37 warning** |
| 本地构建 | `assembleDebug` / `assembleDebugAndroidTest` 成功；本地 debug APK **1,053,818 字节（约 1.005 MiB）**，`versionCode 24 / versionName 1.01` |
| 设备端仪器测试 | 本轮模拟器环境仍受 QEMU 写锁错误限制未执行；既有设备测试记录保留在 1.00 / 7.0 报告中。 |

## 3. 发布与 APK

GitHub Actions `Android APK` 工作流成功（提交 `ded76754` 触发），发布 Release `v1.01` 与 `android-debug` 预发布。CI 资产 `douyin-image-extractor-1.01.apk` 大小 **1,053,818 字节（约 1.005 MiB / 1.054 MB）**，versionCode 24 / versionName 1.01，SHA-256 `3798b6d4894b99641c92b36b0ff17c50cbe6fae727c35513f4ad5a1357624403`，签名证书 SHA-256 `25a992dfd900f5ff8aae09833ff8e591e022db7be51496e0b1156e2fd5fa80f2`（CI debug 密钥）。下载地址：`https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.01/douyin-image-extractor-1.01.apk`（远端改名完成前使用旧仓库路径；改名后 GitHub 自动重定向到 `omnimedia-extractor`）。

## 4. 已知限制

- 抖音账号接口只使用公开 Web 接口；若平台要求登录、验证码或签名参数，会返回明确错误，不绕过访问控制或风控。
- 账号分页串行依赖 `max_cursor`，无法并发预取；已在单页内去重、跨页去重、游标循环保护与请求重试策略上优化。
- CI 使用新的 Android debug 签名证书；若与已安装版本签名不同，覆盖安装前需先卸载旧版。
