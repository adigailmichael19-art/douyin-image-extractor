# 抖音图文提取器

保存抖音公开作品页的图文原图、文案和作者，并在手机里管理提取结果与常用文档：Windows 桌面版 + 原生 Android 版。
仅供个人学习与技术研究，不绕过登录、验证码、付费或任何访问控制。

## 安装

- Android（7.0+）：[v5.1 APK](https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v5.1/douyin-image-extractor-5.1.apk)（versionCode 17）· [android-debug 预发布](https://github.com/adigailmichael19-art/douyin-image-extractor/releases/tag/android-debug)
- Windows（10/11，Python 3.12+）：

```powershell
python -m pip install -r requirements.txt
src\douyin_gui.py             # 或双击 launch.vbs 静默启动
```

## 用法

Android 5.1 底部是玻璃导航坞：**提取 / 资源库 / 设置**，右侧是「工具」入口；图库、视频库、文件合并进「资源库」的多功能区，用毛玻璃分段控件切换；界面跟随系统深浅色。

1. 在抖音里「分享 → 复制链接」，切回 App 会自动填进输入框（每行一个，可批量）；提取页的「最近提取」卡片保留最近 50 条记录，点一条可回填链接，也能单条删除或清空。
2. 点「开始提取」。原图自动进系统相册 `Pictures/DouyinExtractor`，图文作品按原顺序合成一个 PDF，存到应用外部目录 `Documents/douyin_pdfs/`。
3. 「资源库」顶部卡片汇总作品 / 视频 / 文件数量与占用空间，下方分段切换三个子页；离开后再回来会停在上次看的子页：
   - 图库：按作品浏览图片与 MP4，可按标题 / 作者 / 文件夹名搜索，排序在 默认 / 最新 / 名称 / 大小 间切换；长按图片进全屏查看器（双击放大，放大后可拖动平移）；「删除作品」删掉整个作品文件夹。
   - 视频库：集中管理应用下载到本机的 MP4，支持搜索与排序，点一行进入应用内的 B 站风格播放器（见下文），长按或点圆环多选后「直接删除」。
   - 文件：列出应用生成的 PDF 和相册副本，支持搜索、排序与多选「直接删除」。
4. 「设置」页可一键清除缓存，「提取加速」卡片显示当前选用的并发数、平均每张耗时与学习次数；「关于」卡片可「检查更新」。
5. 点底部右侧「工具」打开玻璃工具面板，8 个常用文档工具：
   - 图片转 PDF、合并 PDF
   - 拆分 PDF（按页码提取，如 `1-3,5`；或逐页拆成独立 PDF）
   - 页面编辑（缩略图列表：左/右转、上移/下移、删除，另存为新 PDF，原文件保留）
   - 添加水印（斜向半透明水印或页脚文字，可自定义文字）
   - PDF 转图片（每页导出 JPG 到 `Documents/douyin_pdfs/导出图片/`）
   - 压缩 PDF（重渲染后以 JPEG 重编码，减小体积）
   - 文本编辑（新建或修改 `.txt` / `.md`，UTF-8，保存在 `Documents/douyin_docs/`）

工具面板与导航坞带实时背景模糊：Android 12+ 用系统 `RenderEffect` 高斯模糊，旧系统回退到 Stack Blur（算法来源、分段 / 并行 / Bandit 参考见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)）。

Windows 版流程相同：粘贴链接 → 选输出目录 → 开始提取；「图片转 PDF」把本地多张图片合并成 A4 PDF（自动铺白底、校正 EXIF 方向）。

## 视频播放器

5.1 的本地 MP4 播放器参考了 GitHub 上公开的 B 站风格播放器交互（`THIRD_PARTY_NOTICES.md` 有来源清单），用系统 `MediaPlayer` + `TextureView` + 自绘控件重新实现，不依赖第三方播放器库：

- **界面**：纯黑沉浸窗口 + 顶部渐变标题栏（返回、标题、本地标签）；底部控制条包含当前 / 总时长、粉色进度条与拖动时间气泡、缓冲轨、播放暂停、倍速按钮（0.5x / 0.75x / 1.0x / 1.25x / 1.5x / 2.0x）和全屏按钮；中央大号播放 / 重播按钮与加载 / 缓冲提示；播放 3.5 秒后控制条自动淡出上移，单击视频区可重新唤出。
- **手势**：双击中间播放 / 暂停；双击左、右三分之一分别后退 / 前进 5 秒（带 HUD 提示）；左右滑动按「整屏宽 = 90 秒」预览并跳转；左半屏上下滑调亮度，右半屏上下滑调音量；拖动进度条时时间气泡跟随滑块。
- **全屏与锁定**：全屏切横屏并进入沉浸式（隐藏状态栏 / 导航栏），左侧出现锁定按钮；锁定后隐藏控制条并忽略手势，再点锁解除；返回键在全屏时先退出全屏而不是关闭播放器。
- **播放体验**：播完显示重播并从 0 秒重新开始；暂停时切换倍速保持暂停；离开应用自动暂停、回来续播；音频焦点丢失 / 被其它应用占用时自动暂停并在重新获得焦点后续播；亮屏常开；视频按 16:9 等原始比例居中留黑边；倍速选择会记住到下次打开播放器。
- **已知边界**：解码能力取决于手机系统自带的 MediaPlayer 编解码器（H.264 / AAC 的 MP4 兼容性最好）；没有弹幕、字幕与画中画，倍速在个别机型 / 编码上可能被系统忽略。

## 提取链路与加速

短链解析出作品 ID 后，图文作品优先走公开 HTTP：

1. 申请匿名 `ttwid` Cookie（`ttwid.bytedance.com` 访客接口，失败就请求 `share/slides/<id>` 公开页拿服务端下发的 Cookie）。
2. 带 Cookie 请求 `share/video/<id>`（移动 UA，支持 gzip），读 `window._ROUTER_DATA.loaderData['video_(id)/page'].videoInfoRes.item_list[0]` 里的 `desc`、`author.nickname` 和 `images[].url_list`；数据请求失败重试等待 0.5s / 1.0s。
3. 图片按候选列表快速切换：每轮每个候选只试一次，轮间等 200ms（不再对单个失效候选做 3 次退避重试）；小于 1024 字节的响应当作被风控拦截。
4. 下载阶段按本机「提取加速」学出的并发数并行拉图（默认 4 路，最多 8 路，保存顺序与作品原顺序一致），单作品耗时（整条链路，毫秒）写入最近提取记录。
5. HTTP 拿不到图片时，用隐藏 WebView 加载 `share/video`、`share/note` 兜底；仍然失败就如实报错。

「提取加速」是**本地在线学习**，不是云端大模型训练：`SpeedTuner` 把并发 {2, 4, 6} 当作三个臂，按「保存耗时 ÷ 图片数」归一化，用 UCB 风格规则（先各探索一次，再按均值减探索奖励选最小）从每次成功提取的耗时里迭代选更快的并发；结果存在本机 `SharedPreferences`，不上传任何数据。5 秒内目标在本地 Mock 基准中验证，真实网络受页面风控、图片数量与网络状况影响。

## 已知限制

- 页面结构和风控策略随时会变；机房/数据中心 IP 下分享页可能只返回空壳或验证页。
- 旧版系统 WebView 可能跑不动新版分享页脚本（HTTP 主链路不依赖它）。
- 不点击、不破解验证码、滑块或登录弹窗，命中验证环境就停在那一步。
- 5.0 的并发选择只从 2 / 4 / 6 三档里学，失败或停止的提取不参与学习；5 秒目标不代表任意真实链接都能达到，弱网或大图集仍可能超时。
- 资源中心的「文件」页只列应用自己的 PDF 目录与相册 `DouyinExtractor` 子目录；Android 10+ 通过 MediaStore 查询相册副本，系统媒体库尚未收录的副本可能不会立刻出现。
- 4.0 的 PDF 编辑 / 水印 / 压缩用框架 `PdfRenderer` 重渲染后生成新 PDF，输出页面为栅格化内容（文字不可再编辑），原文件不会被覆盖；文本编辑只支持 `.txt` / `.md`。
- CI 每次构建都用新的 debug 密钥签名，所以手机升级前要先卸载旧版。
- 5.1 播放器是本地离线播放器：手势只在视频区域生效，横屏锁定仅在全屏下可用；倍速写入本机 `player_prefs`，如遇系统解码器不支持会保持原速播放；不包含 B 站弹幕 / 版权素材，也没有复制其专有代码或资源。
- 不要把 Cookie 或签名材料放进公开仓库、截图或日志。

## 开发

```bash
python tests/test_douyin_gui.py                            # 桌面版测试，模拟会话，不访问抖音
cd android && gradle :app:testDebugUnitTest --no-daemon    # 113 个 JVM 用例
cd android && gradle :app:assembleDebug --no-daemon        # 产物 app/build/outputs/apk/debug/app-debug.apk
```

设备端测试（5.1 播放器 7 项 + 5.0 新功能 8 项 + 4.0 13 项 + 3.0 13 项 + 2.5 13 项 + 2.3 10 项 + 2.1 10 项 + 2.0 13 项 + 1.7 6 项，共 93 项）和验收记录见 [android/README.md](android/README.md) 与 [CHANGELOG.md](CHANGELOG.md)。

推送到 `main` 后 CI 依次跑单测、lint、构建，再把 APK 发布到 `android-debug` 预发布，并按 APK 里的版本号发布 `v<版本号>` 发行版。只改文档或 `LICENSE` 不会触发构建。

## 许可证

[MIT](LICENSE) · [贡献指南](CONTRIBUTING.md) · [安全政策](SECURITY.md) · [第三方参考与致谢](THIRD_PARTY_NOTICES.md)
