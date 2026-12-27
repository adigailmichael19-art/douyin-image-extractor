# 抖音图文提取器

保存抖音公开作品页的图文原图、文案和作者：Windows 桌面版 + 原生 Android 版。
仅供个人学习与技术研究，不绕过登录、验证码、付费或任何访问控制。

## 安装

- Android（7.0+）：[v2.5 APK](https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v2.5/douyin-image-extractor-2.5.apk)（versionCode 13）· [android-debug 预发布](https://github.com/adigailmichael19-art/douyin-image-extractor/releases/tag/android-debug)
- Windows（10/11，Python 3.12+）：

```powershell
python -m pip install -r requirements.txt
python src/douyin_gui.py        # 或双击 launch.vbs 静默启动
```

## 用法

Android 2.5 是底部五栏：提取 / 图库 / 视频库 / 文件 / 设置，切换页签时带淡入上滑与图标回弹动画。

1. 在抖音里「分享 → 复制链接」，切回 App，链接会自动填进输入框（每行一个，可批量）。
2. 点「开始提取」。原图自动进系统相册 `Pictures/DouyinExtractor`，图文作品按原顺序合成一个 PDF，存到应用外部目录 `Documents/douyin_pdfs/`。
3. 「图库」页按作品浏览已提取内容（图片和 MP4 一起显示）：多选、删除所选文件、合成 PDF、保存相册；长按图片进全屏查看器。列表行或详情页的「删除作品」会删掉整个作品文件夹，没有媒体文件的残留文件夹也能这样清掉。
4. 「视频库」页集中管理应用下载到本机的 MP4：每行显示首帧缩略图、标题、作者、大小、时长与时间，顶部汇总视频数、总大小与总时长；点一行在应用内播放，点右侧圆环或长按可多选，点「全选 / 取消选择」「删除所选」→「直接删除」会删掉选中的本地 MP4（只动应用图库目录里的视频，图片、info.json 与相册副本不受影响）。
5. 「文件」页在应用内管理本机文件：列出应用生成的 PDF（`Documents/douyin_pdfs/`）和相册副本（`Pictures/DouyinExtractor`、`Movies/DouyinExtractor`），显示大小、时间与位置；点选或全选后「删除所选」会直接从本机存储删除选中的文件（确认框写明数量和大小，删除后无法恢复；Android 11+ 遇到非本应用创建的相册条目会弹系统确认）。
6. 「设置」页「通用」卡片里会显示当前缓存大小，点「一键清除缓存」即可清空应用缓存目录（缩略图、网页临时文件等），不影响已下载的作品、PDF 与设置。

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
cd android && gradle :app:testDebugUnitTest --no-daemon    # 38 个 JVM 用例
cd android && gradle :app:assembleDebug --no-daemon        # 产物 app/build/outputs/apk/debug/app-debug.apk
```

设备端测试（2.5 新功能 13 项 + 2.3 新功能 10 项 + 2.1 新功能 10 项 + 2.0 回归 13 项 + 1.7 回归 6 项）和验收记录见 [android/README.md](android/README.md) 与 [CHANGELOG.md](CHANGELOG.md)。

推送到 `main` 后 CI 依次跑单测、lint、构建，再把 APK 发布到 `android-debug` 预发布，并按 APK 里的版本号发布 `v<版本号>` 发行版。只改文档或 `LICENSE` 不会触发构建。

## 许可证

[MIT](LICENSE) · [贡献指南](CONTRIBUTING.md) · [安全政策](SECURITY.md)