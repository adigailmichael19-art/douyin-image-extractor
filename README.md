# 抖音图文提取器

保存抖音公开作品页的图文原图、文案和作者：Windows 桌面版 + 原生 Android 版。
仅供个人学习与技术研究，不绕过登录、验证码、付费或任何访问控制。

## 安装

- Android（7.0+）：[v2.3 APK](https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v2.3/douyin-image-extractor-2.3.apk)（versionCode 12）· [android-debug 预发布](https://github.com/adigailmichael19-art/douyin-image-extractor/releases/tag/android-debug)
- Windows（10/11，Python 3.12+）：

```powershell
python -m pip install -r requirements.txt
python src/douyin_gui.py        # 或双击 launch.vbs 静默启动
```

## 用法

Android 2.3 是底部四栏：提取 / 图库 / 文件 / 设置。

1. 在抖音里「分享 → 复制链接」，切回 App，链接会自动填进输入框（每行一个，可批量）。
2. 点「开始提取」。原图自动进系统相册 `Pictures/DouyinExtractor`，图文作品按原顺序合成一个 PDF，存到应用外部目录 `Documents/douyin_pdfs/`。
3. 「图库」页按作品浏览已提取内容（图片和 MP4 一起显示）：多选、删除所选文件、合成 PDF、保存相册；长按图片进全屏查看器。列表行或详情页的「删除作品」会删掉整个作品文件夹，没有媒体文件的残留文件夹也能这样清掉。
4. 「文件」页在应用内管理本机文件：列出应用生成的 PDF（`Documents/douyin_pdfs/`）和相册副本（`Pictures/DouyinExtractor`、`Movies/DouyinExtractor`），显示大小、时间与位置；点选或全选后「删除所选」会直接从本机存储删除选中的文件（确认框写明数量和大小，删除后无法恢复；Android 11+ 遇到非本应用创建的相册条目会弹系统确认）。

Windows 版流程相同：粘贴链接 → 选输出目录 → 开始提取；「图片转 PDF」把本地多张图片合并成 A4 PDF（自动铺白底、校正 EXIF 方向）。

## 提取链路

短链解析出作品 ID 后，图文作品优先走公开 HTTP：

1. 申请匿名 `ttwid` Cookie（`ttwid.bytedance.com` 访客接口，失败就请求 `share/slides/<id>` 公开页拿服务端下发的 Cookie）。
2. 带 Cookie 请求 `share/video/<id>`（移动 UA），读 `window._ROUTER_DATA.loaderData['video_(id)/page'].videoInfoRes.item_list[0]` 里的 `desc`、`author.nickname` 和 `images[].url_list`。
3. 候选图优先 `.jpeg/.jpg`，逐个重试；小于 1024 字节的响应当作被风控拦截，不算成功。
4. HTTP 拿不到图片时，用隐藏 WebView 加载 `share/video`、`share/note` 兜底；仍然失败就如实报错。

## 已知限制

- 页面结构和风控策略随时会变；机房/数据中心 IP 下分享页可能只返回空壳或验证页。
- 旧版系统 WebView 可能跑不动新版分享页脚本（HTTP 主链路不依赖它）。
- 不点击、不破解验证码、滑块或登录弹窗，命中验证环境就停在那一步。
- CI 每次构建都用新的 debug 密钥签名，所以手机升级前要先卸载旧版。
- 不要把 Cookie 或签名材料放进公开仓库、截图或日志。

## 开发

```bash
python tests/test_douyin_gui.py                            # 桌面版测试，模拟会话，不访问抖音
cd android && gradle :app:testDebugUnitTest --no-daemon    # 27 个 JVM 用例
cd android && gradle :app:assembleDebug --no-daemon        # 产物 app/build/outputs/apk/debug/app-debug.apk
```

设备端测试（2.3 新功能 10 项 + 2.1 新功能 10 项 + 2.0 回归 13 项 + 1.7 回归 6 项）和验收记录见 [android/README.md](android/README.md) 与 [CHANGELOG.md](CHANGELOG.md)。

推送到 `main` 后 CI 依次跑单测、lint、构建，再把 APK 发布到 `android-debug` 预发布，并按 APK 里的版本号发布 `v<版本号>` 发行版。只改文档或 `LICENSE` 不会触发构建。

## 许可证

[MIT](LICENSE) · [贡献指南](CONTRIBUTING.md) · [安全政策](SECURITY.md)