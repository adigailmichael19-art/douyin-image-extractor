# 1.02 控件缺陷修复记录（含应用名 Omni）

- 应用显示名：`Omni`（`app_name`），包名与 `applicationId` 保持 `com.douyin.extractor` 不变
- 版本：`1.02`（`versionCode 25`）
- 修复范围：轮盘平台选择器、分享口令平台识别、WPS 文档工具箱、评论区抓取分析页

## 已修复问题

| 控件 | 现象 / 根因 | 修复 |
| --- | --- | --- |
| 轮盘 `WheelMath` | `indexAt` / `indexForTouch` 额外加了 `sector/2`，点按扇区、拖拽吸附、指针读数整体错位到相邻平台 | 改为 `floor(local / sector)` 与 `floor(pointer / sector)` 映射，并取模归一化；新增 1–24 扇区全量回归测试 |
| 轮盘手势 | 位于 `ScrollView` 内，纵向拖动被列表滚动拦截；点在中央枢纽会按 0° 误选扇区；`ACTION_CANCEL` 仍触发平台切换 | 按下期间禁止父视图拦截；枢纽点击不选中扇区；取消手势回弹到当前平台且不回调切换 |
| 轮盘绘制 | 顶部指针在 286dp 卡片中会超出上边界 1–2dp 被裁切 | 半径按中心到上下边距与指针高度计算，保留 18dp/6dp 安全边距 |
| 轮盘无障碍 | 代码调用 `selectPlatform` 自动旋转后描述未更新 | 选择与吸附后统一刷新 `contentDescription`；监听只在选中项变化时触发，避免重复提示 |
| 平台识别 | 带分享口令前缀或多行链接时，`detect` 因不以 `http` 开头返回空，轮盘不联动 | 提取第一条完整 URL 后再匹配 17 个平台域名，并新增 4 条断言 |
| WPS 文档工具箱 | 打开文件复制/解析部分在主线程；导出/替换可并发点击写同一秒级文件；旧任务回调可能覆盖新打开文档；手工编辑后“保留格式替换”会无提示丢弃编辑 | 打开改为后台复制+解析；忙时禁用打开/替换/导出按钮和编辑区；替换使用源文件快照并在编辑区有改动时弹窗确认；文件名精确到毫秒；后台回调校验 Activity 状态 |
| 评论区分析 | 抓取中可重复点击或编辑输入；空报告保存按钮常亮；异步回调未校验页面生命周期 | 抓取时锁定输入与按钮并显示「抓取中…」；保存按钮随报告内容启停；文件名精确到毫秒；回调和字体加载校验 Activity 状态 |

## 验证结果（本地 VM）

- JVM 单测：**173/173** 通过（原 169 + `WheelMathTest` 4 项；平台识别测试补充分享口令/多行链接断言）
- Lint：**0 error / 67 warning**（`lintDebug` 通过）
- 构建：`assembleDebug` 通过
- 本地 APK：`android/app/build/outputs/apk/debug/app-debug.apk`
  - 大小：11,261,177 字节（约 10.74 MiB）
  - SHA-256：`8e6678d93d852e32cf4973a7c4c9d335118b2d4337fc46a81ccc581035de6f68`
  - `aapt2`：`application-label:'Omni'`，`versionCode='25'`，`versionName='1.02'`
- 设备端仪器测试：当前环境无可用 Android 模拟器，未执行真机测试；已通过单测、Lint、构建与 `aapt2` 静态校验。

## 发布资产

GitHub Actions 将在本次修改推送到 `main` 后自动重新构建并刷新 Release `v1.02` 与 `android-debug` 预发布；最终 CI APK 的体积、SHA-256 与签名证书以 Release 页面与 Actions 构建日志为准。
