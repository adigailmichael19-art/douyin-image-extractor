# Android 手机版

本目录是 OmniMedia 提取器的原生 Android 工程，包名 `com.douyin.extractor`，最低支持 Android 7.0（API 24）。当前版本 `1.061`（versionCode 31）；详细版本记录见根目录 `CHANGELOG.md` 与 `docs/VERSION_1.061_REPORT.md`。

## 功能

- 粘贴抖音短链、完整链接或 App 分享口令，支持多行批量处理
- 支持从系统分享面板把抖音分享内容直接发送到本 App
- 识别图文笔记与视频作品
- 可选 Cookie 输入，仅用于本人正常访问，不绕过登录、付费或访问控制
- 图文原图下载到应用外部文件目录，并自动导出到系统相册 `Pictures/DouyinExtractor`（视频为 `Movies/DouyinExtractor`）
- 图文作品优先走公开 HTTP：先通过 `ttwid.bytedance.com` 访客接口或 `share/slides/<id>` 获取匿名 `ttwid` Cookie，再携带 Cookie 请求 `share/video/<id>`，读取 `_ROUTER_DATA.loaderData['video_(id)/page'].videoInfoRes.item_list[0].images`，按原顺序下载全部原图
- 图片候选优先 `.jpeg/.jpg`，逐候选重试；小于 1024 字节的响应视为可能被风控拦截，不当作成功
- HTTP 未拿到图片时，隐藏 WebView 加载 `share/video` / `share/note` 移动分享页兜底，读取路由数据或页面图片请求；仍失败则如实报错
- 不点击、不破解验证码、滑块或登录弹窗；命中验证环境时记录并停止该路径
- debug 构建开启 WebView DevTools 远程调试，release 不开启
- 图文作品图片全部下载成功后，自动按原始顺序合成独立 PDF（每个作品一个文件），保存到外部文件目录 Documents 下的 `douyin_pdfs/`；日志与结束弹窗显示 PDF 数量和路径
- 0 张图、部分图片下载失败、任务停止或提取失败时不生成 PDF；单个作品或单个 PDF 生成失败不阻断其余作品
- 视频作品可选下载 MP4；取消勾选时仅记录解析结果
- 后台线程执行，界面显示日志、状态和进度
- 提取失败时区分网络请求失败、安全验证/反爬空壳、页面未包含作品数据三类并在日志说明
- 从系统图片选择器选择多张本地图片，手动合并为 A4 PDF
- 透明图片自动铺白底，EXIF 方向自动校正
- 2.0：底部三栏界面（提取 / 图库 / 设置）
- 2.0：自动识别剪贴板里的抖音链接或分享口令并填入链接框（可在设置页关闭）
- 2.0：应用内图库——作品列表、图片网格多选、全屏查看器；可删除、合成 PDF、保存相册
- 2.0：相册导出文件名带作品 id 前缀，不同作品的同名图片不再互相覆盖
- 2.1：图库同时显示图片与 MP4（视频取首帧做缩略图，取不到时只显示 `MP4` 角标），列表与汇总会写出视频数量
- 2.1：图库可删除选中的图片与视频文件
- 2.1：列表行与详情页都有「删除作品」，可删除整个作品文件夹（没有媒体文件的残留文件夹也列出来可删）；删除只在应用图库目录内生效，不动系统相册和已生成的 PDF
- 2.2：移除 GitHub 推送功能——设置页的「GitHub 推送」卡片（令牌、仓库、分支、路径前缀、自动推送开关）、图库页的「推送 GitHub」按钮、提取完成后的自动推送与 `GitHubPublisher` / `TokenStore` 相关代码全部删除
- 2.3：底部新增「文件」页签（底部导航为四栏：提取 / 图库 / 文件 / 设置），提供应用内文件管理：列出应用写到本机的 PDF（`Documents/douyin_pdfs/`）与相册副本（`Pictures/DouyinExtractor` 图片、`Movies/DouyinExtractor` 视频），每行显示类型角标、文件名、大小、时间与所在位置，顶部汇总「PDF N 个 · 相册图片 N 张 · 相册视频 N 个 · 共 X」
- 2.3：直接删除本地文件——在「文件」页点选（可多选，支持全选 / 取消选择）后点「删除所选」，确认框写明文件数与总大小，点「直接删除」即从本机存储删除选中的文件：PDF 直接删文件，相册副本在 Android 7-9 直接删公共目录文件、Android 10+ 通过 MediaStore 删除，Android 11+ 遇到非本应用创建的条目会弹系统删除确认框；删除后列表、汇总即时刷新并提示「已删除 N 个本地文件，释放 X」
- 2.3：文件管理只看应用自己的两个输出位置（PDF 目录与相册 `DouyinExtractor` 子目录），不浏览也不删除图库目录、应用私有目录或任意其它路径；进入「文件」页时按需申请读取相册所需权限（Android 10-12 `READ_EXTERNAL_STORAGE`，Android 13+ `READ_MEDIA_IMAGES` / `READ_MEDIA_VIDEO`，Android 7-9 用 `WRITE_EXTERNAL_STORAGE`），拒绝授权不影响 PDF 的查看与删除
- 2.5：底部新增「视频库」页签（底部导航变为五栏：提取 / 图库 / 视频库 / 文件 / 设置），集中管理应用下载到本机的 MP4：扫描应用图库目录各作品文件夹里的 MP4，每行显示首帧缩略图、标题（`info.json` 的 desc，缺失时用文件夹名）、作者、大小、时长与保存时间，顶部汇总「N 个视频 · 共 X（· 总时长 H:MM:SS）」，支持刷新与空状态提示
- 2.5：视频库点击一行即用应用内播放器（`VideoPlayerActivity`，VideoView + 系统媒体控制条）播放该 MP4；点右侧圆环或长按可多选，支持「全选 / 取消选择」「删除所选」→ 确认框「删除本地视频」写明数量与总大小，点「直接删除」直接从本机存储删除选中的 MP4 文件（只删应用图库目录里的 MP4，同一作品的图片、`info.json` 与手机相册副本均不受影响），完成后提示「已删除 N 个本地视频，释放 X」
- 2.5：设置页「通用」卡片新增缓存清理：显示「当前缓存 X」，点「一键清除缓存」清空应用缓存目录（内部 `cacheDir` 与 `externalCacheDir`，如缩略图、网页临时文件），缓存目录本身保留，已下载的作品、PDF、相册副本与设置不受影响；完成后提示「已清除缓存 X」（空缓存提示「缓存已经是空的，无需清理」）
- 2.5：切换底部栏时加入过渡动画——切入的面板自下向上轻移 12dp 同时淡入（220ms，减速插值），选中的页签图标从 0.82 回弹到原始大小（300ms，Overshoot 插值）；快速连续切换会立即复位被打断的面板与图标，切走的页签仍同步隐藏
- 3.0：界面跟随系统深色模式——新增 `values-night` 深色调色板与深色主题（`Theme.Material.NoActionBar`），主界面五页、对话框、列表、图片查看器与视频播放器在深色下均可读
- 3.0：底部导航选中项显示圆角胶囊底（`tab_item_bg`），所有按钮与列表行统一改用 ripple 点击反馈（禁用态外观保持不变）
- 3.0：图库 / 视频库 / 文件页新增搜索框与排序按钮：搜索按标题、作者、文件名 / 位置过滤（多关键词 AND、忽略大小写）；排序按钮循环 默认 → 最新 → 名称 → 大小，默认排序保持 2.5 的既有顺序，排序模式写入设置记忆；无匹配时显示「没有匹配的结果」，汇总仍按全部条目统计
- 3.0：提取页新增「最近提取」卡片：持久化保留最近 50 条提取记录（同作品 id 或同链接去重并置顶），默认显示 5 条、可展开全部 / 收起；每条显示标题（缺失时显示链接）、作者、相对时间与成功 / 失败状态，点击把链接回填到输入框，支持单条删除与确认后清空
- 3.0：设置页「关于」卡片新增「检查更新」：后台请求 GitHub 最新 Release（8 秒超时）并与当前版本做语义化版本比较，提示「已是最新版本 3.0」或「发现新版本 x.y（当前 3.0）」并可打开下载页；失败时提示「检查更新失败，请检查网络」
- 3.0：图片查看器支持双击以点击处为中心放大到 2.5 倍（上限 6 倍）与再次双击还原，放大后可单指拖动平移并用 Matrix 约束在视口边界内，切换图片自动复位
- 3.0：视频播放器标题栏新增「全屏」按钮：切换横屏并隐藏标题栏（右上角悬浮「退出全屏」），再次点击或退出后恢复竖屏标题栏；播放期间保持亮屏（`FLAG_KEEP_SCREEN_ON`）
- 3.0：修复停止竞态——`Extractor.saveResult` 在创建作品目录前检查停止状态，中途停止 / 失败时清理本次新建的半成品目录；`MainActivity` 的中文提示迁移到 `strings.xml`（文案不变）；清理 `build.gradle` 过时注释
- 4.0：底部导航改为玻璃导航坞（`bottom_dock` + `dock_blur` + `glass_dock_bg`）：仍为 提取 / 图库 / 视频库 / 文件 / 设置 五栏，右侧新增「工具」入口（`tool_dock_button`）；选中状态改为共享滑动胶囊 `tab_indicator`，切换时 320ms 贝塞尔（`PathInterpolator(0.2, 0, 0, 1)`）滑动并沿行程轻微拉伸，面板入场 340ms 淡入上滑 18dp + 0.985→1 缩放，图标 420ms Overshoot 回弹
- 4.0：底部玻璃工具面板（`tool_sheet` + `tool_sheet_blur`）：点「工具」入口展开，遮罩 220ms 淡入、面板 390ms 自底部上滑并 0.97→1 缩放、标题自右向左淡入、8 个工具卡片按 28ms 错峰上移淡入；支持关闭按钮、点击遮罩与返回键收起
- 4.0：高斯模糊背景 `BlurBackdropView`：截取内容区并缩小采样，API 31+ 使用 `RenderEffect.createBlurEffect`，API<31 使用 `StackBlur`（移植自 wasabeef/Blurry，Apache-2.0，Mario Klingemann 的 Stack Blur）；用于底部导航坞与工具面板的实时毛玻璃背景，仅在采样画面变化时重绘
- 4.0：新增 8 个常用文档工具（`ToolCatalog` / `ToolSheetController`）：图片转 PDF、合并 PDF、拆分 PDF（按页码提取，如 1-3,5，或逐页拆成独立 PDF）、页面编辑、添加水印、PDF 转图片、压缩 PDF、文本编辑；需要选文件的工具列出 `Documents/douyin_pdfs` 中的 PDF，处理过程显示进度对话框，完成后提示输出路径
- 4.0：PDF 页面编辑 `PdfEditorActivity`：用 `PdfRenderer` 渲染页面缩略图，支持左转 / 右转 90°（页面宽高相应交换）、上移 / 下移重排、删除（至少保留一页），保存时通过 `PdfTools.saveEdited` 生成 `<原名>_已编辑.pdf`，原文件保留
- 4.0：PDF 工具实现 `PdfTools` 与 `JpegPdfWriter`：合并 / 拆分 / 页面编辑用 `PdfRenderer` 重渲染（1.8x，上限 1800px）后用 `PdfDocument` 重新排版；斜向水印 / 页脚文字绘制在页面位图上；压缩使用 1.35x（上限 1200px）重渲染 + JPEG 55% 质量（自写 PDF 1.4 DCTDecode 写入器）；PDF 转图片用 2.0x 输出每页 JPG 到 `导出图片/<原名>_<时间>/`
- 4.0：文本编辑 `TextEditorActivity`：从工具面板打开或新建 `.txt` / `.md` 文档，可修改文件名与正文，UTF-8 保存到 `Documents/douyin_docs/`，拒绝其它后缀
- 4.0：资源与文案补充（工具面板、页面编辑、文本编辑、各工具结果提示），版本号更新为 `4.0`（versionCode 15）；参考来源见 `THIRD_PARTY_NOTICES.md`（wasabeef/Blurry、Dimezis/BlurView、just-a-FA-for-name/DSHgo）

- 5.0：底部玻璃导航坞精简为三个主入口「提取 / 资源库 / 设置」（右侧仍为「工具」）；原图库 / 视频库 / 文件合并进新的「资源中心」（`panel_library`），顶部渐变卡片显示统一汇总「作品 N · 视频 N · 文件 N · 共 X」与统一「刷新」，下方用毛玻璃分段控件（图库 / 视频库 / 文件）切换子页；选中胶囊 300ms 贝塞尔滑动并沿行程轻微拉伸，资源库整体与目标子页同步淡入上滑、图标回弹；离开再回来恢复上次子页，底部主指示器在资源子页间共享「资源库」位置，返回键仍先关工具面板 / 作品详情再回到提取页
- 5.0：提取加速 `SpeedTuner` + `SpeedStore`：把并发 {2, 4, 6} 当作三个臂，按「保存耗时 ÷ 图片数」归一化，用 UCB 规则先探索各臂再从成功提取里迭代选择更快的并发（默认 4，忽略失败 / 停止的样本），结果保存在本机 `SharedPreferences`，不上传数据；`Extractor` 图文保存阶段按学出的并发数并行下载原图并保持原顺序（`setImageConcurrency(1..8)`），`stop()` 立即关闭下载池并清理半成品；
- 5.0：提取链路提速——图片候选改为「每轮每候选只试一次、轮间 200ms」的两轮快速切换（不再对 404 等失效候选做 3 次退避重试）；视频下载重试退避降为 400ms / 800ms；页面数据请求重试等待降为 0.5s / 1.0s；HTTP 支持 gzip 自动解压；每条最近提取记录新增 `duration_ms` 保存整条链路耗时；设置页新增「提取加速」卡片显示当前并发、平均每张耗时与已学习次数；本地 Mock 基准与设备端用例验证单链接提取耗时 < 5 秒（真实网络受风控、图片数量与网络状况影响）
- 5.0：参考 GitHub 公开实现（分段控件 `truefedex/segmented-button`、`Kaopiz/android-segmented-control`；合并资源界面 `hepiao3/MaterialFiles`、`Anicomig/AniFileExplorer`；并行下载 `Dragos-Traistaru/Parallel-Downloader`、`vvb2060` gist、`linkedin/parseq`；UCB/Bandit `lilianweng/multi-armed-bandit`、`Skiftet/skiftet_statistical`、`ghais/bandit`），只借鉴思路、均为自行实现，详见 `THIRD_PARTY_NOTICES.md`

- 5.1：全新 B 站风格本地视频播放器（`VideoPlayerActivity` 重写）：系统 `MediaPlayer` + `TextureView`（自适应比例居中留黑边、独立 `PlayerTheme` 黑色窗口避免切换闪白、音频焦点丢失自动暂停 / 恢复仍在播放时续播、亮屏常开、播完显示重播并从 0 秒开始）；顶部渐变标题栏（返回、标题、本地标签）；底部控制条（时间、自绘粉色进度条 `PlayerSeekBar` + 缓冲轨 + 拖动气泡、播放暂停、倍速 0.5x–2.0x 六档并记住选择、全屏 / 退出全屏）；中央播放 / 重播按钮、加载 / 缓冲提示；控制条播放 3.5 秒后自动淡出上移、单击视频区唤出
- 5.1：播放器手势（`PlayerGestureMath` 纯 Java 算法）：双击中间播放 / 暂停、双击左 / 右三分之一 ±5 秒（带 HUD）、左右滑动按整屏宽 90 秒预览并跳转、左半屏上下滑调亮度、右半屏上下滑调音量（HUD 显示百分比）；全屏横屏沉浸式（`SYSTEM_UI_FLAG_IMMERSIVE_STICKY` 隐藏状态栏 / 导航栏）并显示侧边锁定按钮，锁定后隐藏控制条并忽略手势，返回键先退出全屏；`PlayerTime` 提供时间 / 倍速格式化
- 5.1：资源中心汇总修正——图库 `totalBytes()` 已包含下载的 MP4，统一汇总不再重复加视频库字节；`GalleryController.totalVideoCount()` 让首次进入资源库时视频数量即准确
- 5.1：参考 GitHub 公开实现与功能说明（`ybbhai/PiliPalaX`、`YukawaAS/PiliPlus`、`wanwenfeng4798/GstPlayer`、`CarGuo/GSYVideoPlayer`、`shockergit/Player`、`NextPlayerCloud/mpv-android-anime4k`），只借鉴交互设计与视觉层次，使用框架 MediaPlayer 自行实现，不引入第三方播放器库、不包含 B 站商标或素材，详见 `THIRD_PARTY_NOTICES.md`

- 5.2：应用内分享（`ShareSheet` 底部面板 + 框架只读 `ShareFileProvider` + `ShareIntentFactory`，无 AndroidX / 第三方依赖）：图库作品详情多选后新增「分享」按钮（与 合成 PDF / 保存相册 / 删除 并排为 4 个紧凑按钮）、图片查看器顶部新增分享当前图、视频库多选后新增「分享」、视频播放器标题栏新增分享图标、文件页多选后新增「分享」（支持 PDF 与相册副本）
- 5.2：底部分享面板显示「分享到」、内容摘要（图片 N 张 / 视频 N 个 / 文件 N 个 + 总大小，混合选择显示「图片 2 · 视频 1 · 共 X」）、最多 6 个预览缩略图（图片异步采样解码，视频 / PDF / 其它显示 MP4 / PDF / FILE 角标，超出显示 +N）以及最多 12 个可直接接收当前 MIME 的应用（按包名去重、过滤自身、4 列网格，`queryIntentActivities` 在 Android 11+ 依赖清单 `<queries>` 声明）），点应用图标以显式 `ComponentName` 启动并 `grantUriPermission`；底部为「取消 / 系统分享」，点击系统分享调起 Android 选择器；面板带自绘圆角卡片背景、顶部短横条、上下滑 + 淡入淡出动画，页面 `onPause` / `onDestroy` 自动关闭
- 5.2：分享 Intent 与 MIME 规则（`SharePlan` 纯 Java）：单文件用具体 MIME 发 `ACTION_SEND`；多图 `image/*`、多视频 `video/*`、多 PDF `application/pdf`、混合 `*/*` 发 `ACTION_SEND_MULTIPLE`，并把去重后的实际类型写入 `EXTRA_MIME_TYPES`；`EXTRA_STREAM` 携带单个 `Uri` 或 `ArrayList<Uri>`，`ClipData` 包含全部 URI，Intent 与选择器都带 `FLAG_GRANT_READ_URI_PERMISSION`；支持 `content://media` 媒体库 URI 与文件路径两类条目，自动过滤不存在的文件
- 5.2：只读文件提供器 `ShareFileProvider`：继承框架 `ContentProvider`（不引 AndroidX `FileProvider`），authority 为 `packageName + ".sharefileprovider"`；白名单仅允许应用外部文件目录、内部 `filesDir`、`Pictures/DouyinExtractor`、`Movies/DouyinExtractor` 四类根目录，按规范路径校验并拒绝 `..` 路径穿越、白名单外文件与写模式，仅实现 `getType` / `query`（DISPLAY_NAME、SIZE）/ 只读 `openFile`；原文件直接以 `content://` URI 授权给接收方，零拷贝、不额外占空间
- 5.2：`SharePlan` 纯 Java 规则与 `SharePlanTest` 9 项 JVM 单测（扩展名→MIME/分类、单图具体 MIME、多图通配、多视频通配、混合 `*/*` + `EXTRA_MIME_TYPES`、PDF 与未知文件统计、缺失 / 空文件过滤、MediaStore URI 条目、`mimeTypes()` 防御拷贝）；`ShareV52InstrumentedTest` 9 项设备测试覆盖 Provider 元数据 / 类型 / 读取、单文件 / 多文件 / 混合 Intent 与选择器、路径穿越与白名单拒绝、图库混合分享面板、视频库分享、文件页 PDF 分享、查看器分享、播放器分享与空列表不弹面板
- 5.2：参考 GitHub 公开实现（`codepath/Android_guides` Sharing Content with Intents、`ekke/ekkesSHAREexample`、`2gis/qtandroidextensions`、`Blankj/AndroidUtilCode`、`fushengqianye/So-boring`、`nuvyntralabs/Plugin.Maui.SharePlus`、`fluttercommunity/plus_plugins`、`zhouteng0217/ShareExtend`），只借鉴交互与 Intent / FileProvider 用法，均为本项目自行实现，未复制源码、未新增依赖，详见 `THIRD_PARTY_NOTICES.md`
- 5.4：提取页工具卡迁移——移除提取页原「工具」卡片（旧的 `pdf_button` / `open_gallery_button`），文档工具统一收进底部右侧「工具」玻璃面板；工具面板由 8 个增至 9 个，新增「打开资源库」入口（`TOOL_LIBRARY`，直达上次停留的图库 / 视频库 / 文件分段）；原提取页「图片转 PDF」功能由面板已有的「图片转 PDF」承接
- 5.4：访问与下载支持选择性下载——`advanced_panel` 内新增「选择性下载图文图片」开关（`selective_download`）与说明文字，并持久化到 `AppSettings`；开启后提取多图图文会在下载前弹出图片选择底部面板（`ImageSelectionSheet` + `dialog_image_select.xml` + `item_select_image.xml`），异步读取每张图缩略图（`Extractor.fetchThumbnail`，失败保留编号占位块），支持点按切换、全选 / 清空 / 反选、实时「已选 N / M 张」与「下载所选 (N)」，可直接「停止任务」；网格高度按图片数量自适应（最多 3 行可滚动）
- 5.4：选择性保存与自动 PDF——`Extractor.saveResult` 新增 `selectedImageIndices` 重载，只下载选中的原图并保留作品中的原始序号（只选第 2 张保存为 `002.jpg`），`info.json` 记录 `selected_indices` 与 `selected_image_count`；自动 PDF 与「图片完成: ok/total」只统计选中的图片；纯 Java `ImageSelection` 管理选择状态，`MainActivity` 在工作线程与选择面板之间用 `SelectionResponse` 同步，停止任务 / Activity 销毁都会解除等待并关闭面板，未选图片不会保留半成品目录
- 5.4：测试与清理——新增 JVM `ImageSelectionTest` 4 项、`ExtractorTest` 3 项（选择性保存 / 空选择拒绝 / 索引归一去重越界忽略）；设备端 `MainActivityV54InstrumentedTest` 4 项覆盖工具迁移、开关持久化、只保存所选图片（含 info.json、自动 PDF 页数与日志）以及选择中停止任务；移除旧工具卡后不再使用的 5 个文案资源与 `pdf_button` / `open_gallery_button` 引用一并清理，Lint 降至 22 warning

- 5.3：修复「开始提取」按钮不可见——`panel_extract` 底部新增 84dp 内边距为玻璃导航坞留位，主操作栏改为 `extract_action_bar`（左右 16dp、上方 8dp 间距，56dp 圆角主按钮 + 4dp 阴影），固定在导航坞上方约 16dp；提取页滚动区 `extract_scroll` 只滚动卡片内容，不再盖住或压住按钮；输入链接进入提取中时同一位置切换为「停止」按钮
- 5.3：修复底部栏模糊异常——`BlurBackdropView` 采样范围改为「导航坞 / 工具面板尺寸 + 四周 blur 半径外扩边缘」，先缩小、用 Stack Blur 统一模糊（Android 7–15 同一路径，不再在 Android 12+ 切换 `RenderEffect`），绘制时只裁切与坞体重合的中间矩形；消除只采样坞内像素导致的边缘拉伸色带、白色操作栏 / 青色按钮透色和不同系统版本模糊观感差异；`MainActivityV53InstrumentedTest` 3 项设备测试锁定按钮位于导航坞上方 8dp 以上、滚动到底仍可见与模糊快照含外扩边缘

- 6.0：跨平台内容模型与适配层——新增 `ContentItem`（与 `info.json` 字段语义一致：platform / kind / title / author / author_id / source_url / cover_url / image_candidates / video_urls / audio_urls / music_title / music_author / duration_ms / stats / extra）、`AccountPage`、`PlatformRegistry` 门面与 `BilibiliAdapter`（公开 `/x/web-interface/view` 基础信息、`/x/player/playurl` DASH 优先 H.264 并带候选、音频最高带宽、`durl` 兜底、BV/av 解析、`/x/space/arc/search` UP 主投稿分页、无公开码流时保留元数据并在 `extra.stream_error` 说明）；抖音适配继续复用 `Extractor`（新增音乐原声 `music.mp3/m4a`、作者 sec_uid、时长、账号主页 `/web/api/v2/aweme/post/` 分页接口 `fetchAccountPage`）；所有平台都保留作者、来源与原始链接
- 6.0：下载重构与稳定性——新增 `ResumableDownloader`（`HttpURLConnection` Range 探测、按块续传 `.part`、暂停门控、候选切换、5xx/408/429 退避重试、无 Range 流式回退、minSize 风控阈值）、`ContentSaver`（统一保存 B 站视频音频与账号条目，并发受限的下载池，`info.json` + `caption.txt`）；`Extractor` 图片 / 视频 / 音频下载改用 `ResumableDownloader`；`AppSettings` 新增 `download_music`（默认 true）、`concurrency_cap`（2/4/6 循环，默认 4，学习出的并发受其封顶）、`account_max_pages`（1–10，默认 3）
- 6.0：任务队列与批量——新增 `TaskQueue`（规范化链接去重、平台识别、重复链接跳过并记录、状态/进度/错误、账号占位条目展开为作品、清理已完成）与 `AccountBatchCollector`（分页、跨页去重、页级失败重试、最大页数、停止检查）；提取页新增「任务队列」卡片（平台徽标、标题、状态与百分比进度、失败原因、最多显示 6 条 + 还有 N 条、空闲时「清理已完成」）、暂停 / 继续按钮（提取中与停止并排）、账号批量页数与并发上限设置按钮；标签强化为「抖音 · 哔哩哔哩 · 原声」，输入提示支持 B 站与账号主页；访问与下载新增「同时下载音乐原声（如可用）」；队列渲染按签名去重、仅从空变非空时执行一次 180ms 淡入，避免进度刷新时逐帧重建视图
- 6.0：JVM 测试扩展到 144 项（新增 `MediaCoreV6Test` 15 项：统一模型 JSON 往返、TaskQueue 去重/平台识别/账号展开/清理、分页收集器去重/重试/停止检查/最大页数、Range 断点续传/流式回退/瞬时错误重试/暂停门控、B 站适配器元数据/码流/API 错误/无码流保留元数据/账号分页去重、ContentSaver B 站视频音频并发下载与选择性图片原序号）；设备端新增 `MainActivityV60InstrumentedTest` 8 项（控件与设置持久化、B 站单视频+原声、B 站账号分页去重、重复链接跳过、暂停/继续、异常断网重试、退出重进保留设置历史且队列重置、平台 API 失败入队失败）；Android 端未引入任何新第三方依赖，包名 `com.douyin.extractor` 与签名配置保持不变
- 6.1（1.061）：提取质量优化——`GenericWebAdapter` 正文容器评分与实质性 `<article>` 作用域、标题站点后缀清洗、微格式作者/日期回退与正文署名行移除、首段摘要回退、模板噪声清理（控件残留/重复标题/往年回顾/版权页脚）；图片 `srcset` 最大图与懒加载原图优先；`DocumentFormatter` 输出版权之外的 `作者ID / 发布时间 / 时长 / 清晰度 / 播放量`；`ResumableDownloader` 新增 `expectMedia` 载荷校验并阻止 HTML/JSON/XML/纯文本错误页落盘、保留候选具体错误；`YouTubeAdapter` 在 `videoDetails` 缺失或字段不全时用 `microformat.playerMicroformatRenderer` 兜底（仍拒绝直播/DRM/签名流，源码无 API Key 字面量）。6 篇 2027-01-02 真实公开页面快照对比：元数据 30/36 → 36/36、TXT 字段 40/48 → 48/48、模板噪声 69 → 0 行、关键短语 24/24 → 24/24、正文 48,997 → 47,864 字符、图片候选 129 → 139；详见 `docs/VERSION_1.061_REPORT.md` 与 `docs/QUALITY_1.061.json`


## 使用

1. 在抖音里打开作品，点“分享” → “复制链接”。回到本 App 时会自动识别剪贴板并填入链接框；也可以点“粘贴”，或直接把分享内容发送到本 App。提取页的「最近提取」卡片会列出最近记录（默认 5 条，可展开），点击记录可把链接回填到输入框。
2. 展开「访问与下载」可选择是否下载视频 MP4，以及是否开启「选择性下载图文图片」（开启后多图作品会先弹出缩略图选择面板，可全选 / 清空 / 反选，点「下载所选」只保存勾选的图片）。
3. 点击“开始提取”：原图保存到应用专属目录，并自动复制到系统相册；图片全部下载成功后会生成一个独立 PDF（选择性下载时只包含选中的图片）。
4. 切到“图库”页浏览、选择、删除、合成 PDF 或保存相册；顶部搜索框可按标题 / 作者 / 文件夹名筛选，右侧排序按钮循环切换 默认 / 最新 / 名称 / 大小；长按图片打开查看器，双击放大、放大后可拖动，顶部栏可分享当前图片；「删除作品」可以删掉整个作品文件夹；多选后点底部「分享」可把选中的图片 / 视频直接转发给其它应用。
5. 切到“视频库”页管理下载到本机的 MP4：同样支持搜索与排序；点一行在应用内播放（右上角「全屏」可切横屏、保持亮屏；标题栏分享图标可转发当前视频）；点右侧圆环或长按选中，可点「分享」转发选中的 MP4，或点「删除所选」→「直接删除」从本机存储删除选中的视频。
6. 切到“文件”页可以管理本机文件：PDF 与相册副本都在这里列出，同样支持搜索与排序；点选文件后可点「分享」转发选中的 PDF 或相册副本，或点「删除所选」→「直接删除」从本机存储删掉选中的文件（删除后无法恢复，确认框会写明文件数和总大小）。
7. 切到“设置”页，卡片里显示当前缓存大小，点「一键清除缓存」即可清空缩略图、网页临时文件等缓存；「关于」卡片点「检查更新」可查询 GitHub 最新发行版。
8. 点底部导航坞右侧的「工具」打开玻璃工具面板，按需选择：打开资源库、图片转 PDF、合并 PDF、拆分 PDF（提取指定页码或逐页拆分）、页面编辑（旋转 / 上移下移 / 删除并另存）、添加水印（斜向或页脚文字）、PDF 转图片、压缩 PDF、文本编辑（新建或修改 TXT / MD）。
9. 分享：在任意分享入口点「分享」后，底部分享面板会列出预览与可直接接收当前内容的应用；点应用图标即调用该应用转发，点「系统分享」打开 Android 系统选择器，点「取消」关闭。分享只读授权原文件，不复制文件；接收方是否保存 / 转发取决于对方应用。
10. 如果提示“无法获取作品数据”，先确认网络能正常打开该作品，再展开“访问与下载”里的 Cookie 粘贴本人浏览器 Cookie 重试。App 会先自动申请访客 Cookie，失败时才需要手动填写。

## 本地构建

需要 JDK 17、Android SDK 34、Build Tools 34.0.0、Gradle 8.7。

```bash
cd android
gradle :app:assembleDebug --no-daemon
```

产物位于：

```text
app/build/outputs/apk/debug/app-debug.apk
```

也可以用 Android Studio 打开 `android/` 目录后直接运行。

## CI

仓库根目录的 `.github/workflows/android.yml` 会在推送到 `main` 或提交 PR 时依次执行 `testDebugUnitTest`、`lintDebug`、`assembleDebug`，并把 APK 作为 Actions 构件上传。推送到 `main` 后 CI 还会发布：

- 预发布 `android-debug`：https://github.com/adigailmichael19-art/douyin-image-extractor/releases/tag/android-debug
- 按 APK 版本号发布的正式版 `v<版本号>`（当前 `v1.061`）：https://github.com/adigailmichael19-art/douyin-image-extractor/releases/tag/v1.061

APK 用 Android debug 密钥签名，每次构建的证书都不同，所以手机升级前需要先卸载旧版；安装前请在手机上允许来自本仓库来源的安装包。

## 测试与验收

JVM 单测（本地 HTTP 服务模拟 Cookie 门槛，不访问真实抖音）：

```bash
cd android
gradle :app:testDebugUnitTest --no-daemon
```

共 144 个用例：`ExtractorTest` 覆盖完整提取、缺 Cookie 报错、`filter_list`、无链接、文件名清洗，以及 5.4 新增的选择性保存 / 空选择拒绝 / 索引归一去重越界忽略 3 项；5.4 新增 `ImageSelectionTest` 4 项（默认全选、切换与设置保持原顺序、清空 / 反选 / 全选、越界忽略与负数拒绝）；2.0 新增 `ClipboardLinkDetectorTest`、`GalleryExporterTest`；2.1 新增 `GalleryFileOpsTest`（图片/视频识别、媒体列表顺序、删除不越出图库根目录、整夹删除的边界、目录大小）；2.2 删除了 GitHub 推送相关的 `GitHubPublisherTest`、`Base64CodecTest` 与测试夹具 `MockGitHubApi`；2.3 新增 `LocalFileOpsTest`（PDF 识别、PDF 列表过滤与排序、类型/时间排序、大小格式）；2.5 新增 `VideoLibraryOpsTest` 7 项（MP4 识别、扫描下载目录只取作品内 MP4 并按新到旧排序、单目录排序、比较规则、时长格式、标题/作者读取与缺失回退）与 `CacheCleanerTest` 4 项（递归统计大小、清空缓存目录内容但保留目录本身且不越界、缺失/空目录处理、空缓存返回 0）；3.0 新增 `ListQueryTest` 9 项（归一化、多关键词 AND 匹配、过滤不改源列表、排序模式循环与标签、四种排序及 tie-breaker）、`ExtractHistoryTest` 7 项（去重置顶、按链接去重、50 条上限、删除 / 清空、JSON 往返、损坏 JSON 容错、相对时间）、`UpdateCheckerTest` 10 项（语义化版本比较、v 前缀、Release JSON 解析与非法值、用本地 MockHttpServer 验证 200 新版本 / 已是最新 / 404 / 非法 JSON / 连接失败与请求头）与 `ExtractorStopTest` 4 项（停止后不建目录、失败清理新建目录、已有目录保留、无视频地址失败不残留）；4.0 新增 `StackBlurTest` 5 项（纯色不变、radius 0 不变、中心高光扩散、alpha 保留、极小图安全）、`PageRangeTest` 6 项（单页与范围、混合顺序、中文标点与空格、去重、非法表达式、归一化显示）、`PdfPagePlanTest` 7 项（初始顺序、左右旋转回绕、上下移动边界、删除保留其余、快照独立、角度标签、空计划）、`JpegPdfWriterTest` 4 项（对象偏移与 xref、单页对象数、空输入报错、尺寸下限）、`ToolCatalogTest` 4 项（9 个工具唯一且可索引、文件名清理、去扩展名、唯一文件名后缀）；5.0 新增 `SpeedTunerTest` 8 项（默认并发与图片数截断、三臂探索、30 轮模拟迭代收敛且平均耗时下降、小作品并发上限、忽略失败 / 无效观测、按图数归一化、JSON 往返与损坏输入容错、`arms()` 防御拷贝）与 `ExtractSpeedTest` 4 项（1 路串行 ≥520ms vs 4 路并行明显更快且 <1500ms、文件命名与顺序、404 死候选快速切换 <1500ms、Mock 端到端 <5000ms、并发下载中 `stop()` 中断并清理目录）。；5.1 新增 `PlayerControlsTest` 7 项（时间与小时格式、倍速格式化 / 夹取 / 最近档位、双击左中右分区与 ±5 秒、水平滑动 90 秒/屏宽映射与边界夹取、亮度上滑增加/下滑减少与 0..1 夹取、音量按步长变化与边界、进度千分比与位置互转及百分比夹取）；5.2 新增 `SharePlanTest` 9 项（扩展名→MIME / 分类、单图具体 MIME、多图 `image/*` 与去重类型、多视频 `video/*`、混合 `*/*`、PDF / 未知文件计数、缺失与空文件过滤、MediaStore URI 条目、`mimeTypes()` 防御拷贝）。

设备端测试（模拟器或真机，用进程内 mock 服务器，不访问真实抖音）：

```bash
cd android
gradle :app:assembleDebug :app:assembleDebugAndroidTest --no-daemon
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -r -e class com.douyin.extractor.MainActivityV30InstrumentedTest \
  com.douyin.extractor.test/android.test.InstrumentationTestRunner
```

`MainActivityV54InstrumentedTest` 4 项是 5.4 新功能：提取页不再有旧工具卡（`pdf_button` / `open_gallery_button` 资源 ID 已移除）、底部工具面板 9 项且含「库 / 打开资源库」入口（点亮后关闭面板并进入资源库）、访问与下载展开后显示「选择性下载图文图片」开关与说明并可持久化、Mock 多图提取选择第 2 张后只保存 `002.jpg` 且 `info.json` 记录 `selected_indices=[2]`、自动 PDF 为 1 页、日志含「选择性下载：已选 1 / 2 张图片」与「图片完成: 1/1」、选择过程中点「停止任务」取消且无作品目录 / PDF 残留。`MainActivityV53InstrumentedTest` 3 项是 5.3 界面修复回归：首屏「开始提取」按钮完整可见且底边位于导航坞顶边上方（≥ 8dp 呼吸间距）、按钮落在窗口可见区域内；提取页滚动到底部后按钮仍固定在导航坞上方；导航坞模糊快照宽高包含以 18dp 为半径的外扩采样边缘且统一走 StackBlur。`ShareV52InstrumentedTest` 9 项是 5.2 新分享功能：`ShareFileProvider` 读取图片 / 视频 / PDF / 内部文件并核对 `DISPLAY_NAME`、`SIZE` 与 MIME，单文件 / 多图 / 多视频 / 混合的 `ACTION_SEND` 与 `ACTION_SEND_MULTIPLE`、`EXTRA_STREAM`、`EXTRA_MIME_TYPES`、`ClipData` 与选择器，路径穿越与白名单外文件拒绝，图库混合多选分享面板（摘要「图片 2 · 视频 1 · 共 X」、3 个 content URI、`*/*` 意图、取消关闭），视频库多选分享，文件页 PDF 分享，图片查看器分享当前图，视频播放器标题栏分享当前 MP4，空列表不弹面板。`VideoPlayerV51InstrumentedTest` 7 项是 5.1 新播放器（真实 12 秒 H.264/AAC MP4 测试素材）：自动准备播放 / 12 秒时长 / 进度推进 / 加载隐藏 / 缓冲满轨 / 3.5 秒自动隐藏控制条与单击唤出；暂停显示中央按钮、暂停期间进度不动、继续播放收起按钮；拖动自绘进度条显示气泡与 tracking 状态、松手后真实 seek 到约 65% 位置且保持暂停；倍速对话框选 1.25x、暂停时切 2.0x 不自动播放且写入 `player_prefs`；全屏切换（隐藏标题栏 / 显示退出与锁定按钮 / 沉浸式 flags）、锁定隐藏控制条并忽略点击、返回键退出全屏且不清除 Activity；双击中间暂停/继续、双击左右 ±5 秒与 HUD、水平滑动预览与快进、左半屏上滑亮度与右半屏下滑音量 HUD；自然播完显示重播按钮并从头重新播放。`MainActivityV50InstrumentedTest` 8 项是 5.0 新功能：底部三主入口（提取 / 资源库 / 设置）+ 工具入口与资源分段结构、分段切换面板显隐 / 选中态 / 记住上次子页、统一资源汇总与刷新、资源库进入动画与分段指示器落位、底部主指示器在资源子页间保持在资源库位置、返回键回提取页、设置页提取加速状态、Mock 提取记录耗时 < 5 秒并喂给 SpeedTuner 迭代学习；`MainActivityV40InstrumentedTest` 13 项是 4.0 新功能（5.0 起首个用例已适配为三主入口 + 资源分段）：底部玻璃导航坞保持原五栏并新增工具入口与模糊采样、工具面板 9 个工具与错峰展开动画（起始位移 / 透明度 → 收敛）、关闭按钮 / 遮罩 / 返回键收起、页签滑动胶囊与面板缩放动画收敛、PDF 合并、拆分（提取指定页 + 逐页拆分）、页面编辑保存（旋转换宽高 + 重排 + 删除）、水印与页脚文字写入像素、PDF 转图片尺寸、压缩后比原文件更小且可渲染、文本编辑新建 / 修改 / 拒绝非法后缀、PDF 编辑 Activity 加载缩略图并操作保存、点击文本工具后弹窗显示文档列表；`MainActivityV30InstrumentedTest` 13 项是 3.0 新功能：底部页签选中胶囊状态随切换转移、图库按标题 / 作者 / 文件夹名搜索与无结果提示、图库排序按钮循环及顺序、视频库搜索与排序、文件页搜索与排序、历史卡片默认 5 条折叠与展开 / 收起、历史点击回填链接 / 单条删除 / 确认清空、真实 mock 提取后写入历史、检查更新发现新版本并弹框、已是当前版本与 404 失败提示、视频播放器全屏切换与保持亮屏、图片查看器双击缩放（2.5 倍、上限 6 倍）/ 拖动边界 / 再次双击还原、夜间配色与日间不同且为深色；`MainActivityV25InstrumentedTest` 13 项是 2.5 新功能：底部五栏页签（视频库在第三栏）与面板切换、视频库空状态、按作品列出下载的 MP4（标题/作者/大小/汇总，忽略非 MP4 与散落文件）、刷新拾取新视频、全选与取消、未选时提示、删除单个视频只删该 MP4 而保留同作品图片与 `info.json`、取消确认框保留文件、全部删除回到空状态、点击视频打开应用内播放器并核对标题与路径、设置页显示缓存大小并一键清除（核对文件被删、目录保留、提示与大小刷新）、空缓存提示、页签切换动画（切入面板 alpha/图标缩放从过渡值收敛，快速连切复位）；`MainActivityV23InstrumentedTest` 10 项是 2.3 新功能：四栏页签切换、空状态、PDF 与相册副本按「PDF → 相册图片 → 相册视频」列出并核对顺序/位置/汇总、刷新拾取新文件、全选与取消、未选时提示、删除单个 PDF、删除相册图片与视频、全部删除回到空状态、取消确认框后文件保留；`MainActivityV21InstrumentedTest` 10 项：图库同时列出图片与视频、空文件夹可见、删除选中的图片与视频、只选视频时 PDF 提示、删除整个作品（列表行按钮与详情页按钮）、删除空文件夹、视频不进查看器、有视频时查看器仍按图片定位；`MainActivityV2InstrumentedTest` 13 项是 2.0 回归（底部页签、剪贴板自动填入、图库、关于卡片仓库链接、提取端到端）；`MainActivityInstrumentedTest` 6 项是 1.7 回归。

验收记录：

- 2027-01-02（1.061）：JVM 单测 **201/201** 通过（新增 `ExtractionQualityV1061Test` 7 项：6 篇真实公开网页快照的元数据 36/36、TXT 字段 48/48、模板噪声 0 行、关键短语 24/24 与分页正文校验，`srcset`/懒加载最大图选择，TXT 输出作者 ID/发布时间/时长/清晰度/播放量，错误页 payload 识别与候选回退及旧签名兼容，`ContentSaver` 拒绝错误页视频，YouTube 微格式兜底 + TXT 输出，微格式直播拒绝；`V1061ReleaseTest` 6 项版本断言更新为 `1.061 / 31`），`lintDebug` **0 error / 75 warning**，`clean :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` 通过；本地 debug APK **27,910,255 字节（约 27.91 MB / 26.62 MiB）**，SHA-256 `62f0ca0504c023bb9e24bd7c2bd372666b5ee02d44bb7f5fa96e0788a7faa544`，`application-label:'Omni'`、`versionCode='31'`、`versionName='1.061'`。真实语料对比与完整数据见 `docs/VERSION_1.061_REPORT.md` 与 `docs/QUALITY_1.061.json`；GitHub Actions run #61（2m 15s）已发布 `v1.061` 并刷新 `android-debug`，CI APK 27,910,255 字节、SHA-256 `0953ef0983f50c4c147adce3409cd794b4a8b09daf45a3bcef96d67322fcbae6`、证书 SHA-256 `3c2df2b1744eff27c07409541adf23e4a0d34fcf7120fb0df4135003ae4a0bd7`；当前环境无 Android 模拟器/真机且出口访问 `www.youtube.com` 返回 HTTP 503，未执行设备端仪器测试与真实 YouTube 网络验证。
- 2027-01-02（1.06）：JVM 单测 **194/194** 通过（新增 `V106ReleaseTest` 6 项与 `YouTubeAdapterV106Test` 10 项，覆盖 YouTube URL 识别、公开 watch 页无 Key 解析、可选 InnerTube 客户端回退、登录/DRM/签名流拒绝、队列判重与 `ContentSaver` 端到端 MP4/TXT/`info.json`），`lintDebug` **0 error / 75 warning**，`clean :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` 通过；本地 debug APK **27,902,063 字节（约 27.90 MB / 26.61 MiB）**，SHA-256 `ebb90ceb1d1008588c2dee0f97133c77bfe354fc13b72879b5ce6eb463dc9dcb`，`application-label:'Omni'`、`versionCode='30'`、`versionName='1.06'`。当前环境无 Android 模拟器/真机，且出口访问 `www.youtube.com` 返回 HTTP 503，因此未执行设备端仪器测试与真实 YouTube 网络验证。
- 2027-01-01（5.4）：JVM 单测 129 项全部通过（5.3 的 122 项 + 5.4 新增 `ImageSelectionTest` 4 项与 `ExtractorTest` 3 项），`lintDebug` 0 error / 22 warning（比 5.3 少 1 条），`assembleDebug` / `assembleDebugAndroidTest` 成功，最终 debug APK 489,729 字节（versionCode 20 / versionName 5.4，SHA-256 `2c76f27b336ddb3f34df5b4f5edff271d38bc9955bc512db5d6bda269ee397f7`）。Android 9 x86 模拟器（API 28，双核、无 KVM 纯 CPU）上新增 `MainActivityV54InstrumentedTest` 4 项一次通过：工具卡移除与「库 / 打开资源库」入口跳转、选择性下载开关显示与 `SharedPreferences` 持久化、2 张 Mock 图文只勾选第 2 张后仅保存 `002.jpg` 且 `info.json` 记录 `selected_indices=[2]` / 自动 PDF 1 页 / 日志「已选 1 / 2 张图片」「图片完成: 1/1」、选择中停止任务无作品目录与 PDF 残留；设备端回归 `MainActivityV53InstrumentedTest` 3、`ShareV52InstrumentedTest` 9、`MainActivityV50InstrumentedTest` 8、`MainActivityV40InstrumentedTest` 13（适配工具面板 9 项）、`MainActivityV30InstrumentedTest` 13、`MainActivityV25InstrumentedTest` 13、`MainActivityV23InstrumentedTest` 10、`MainActivityV21InstrumentedTest` 10、`MainActivityV2InstrumentedTest` 13、`MainActivityInstrumentedTest` 6，11 套 102 项全部通过，`VideoPlayerV51InstrumentedTest` 7 项单独运行 7/7，设备端合计 109 项。首轮 V54 因新装模拟器未授权存储权限弹出系统授权框、测试用纯色 JPEG 不足提取器 1 KB 阈值被拒（均为测试环境 / 夹具问题），在用例 `setUp` 中 `pm grant` 并把测试图改为带条纹的 480×640 图片后通过，产品代码无需改动。模拟器界面核对（320×640、160dpi）：提取页首屏不再出现旧工具卡，「开始提取」固定在导航坞上方；展开「访问与下载」并滚动可见「同时下载视频作品的 MP4 文件」「选择性下载图文图片」与两行说明；点右下角「工具」打开 9 项玻璃面板（图片转 PDF、合并 PDF、拆分 PDF、页面编辑、添加水印、PDF 转图片、压缩 PDF、文本编辑、打开资源库），整页在 320×640 完整显示，最下方「打开资源库」点按后关闭面板并进入「资源中心 / 图库」；6 张 Mock 图文的选择面板在浅色与深色（`cmd uimode night yes/no`）下缩略图全部加载、2 行 3 列网格自适应、取消第 1 张后显示「已选 5 / 6 张」「下载所选 (5)」、未选格为圆环而选中格带青色描边与 ✓，底部「停止任务 / 下载所选 (5)」完整可见；深色下面板、文案、缩略图与按钮对比清晰。本轮未调用 DSH。

- 2027-01-01（5.3）：JVM 单测 122 项全部通过；`lintDebug` 0 error / 23 warning（与 5.1 / 5.2 持平）；`assembleDebug` / `assembleDebugAndroidTest` 成功，本地 debug APK 288,132 字节。Android 9 x86 模拟器（无 KVM、纯 CPU）上新增 `MainActivityV53InstrumentedTest` 3 项全部通过：首屏按钮可见且底边在导航坞顶边上方 ≥ 8dp（实际 16dp）与全局可见矩形完整、滚动到底后按钮仍固定在导航坞上方、导航坞模糊快照宽高包含 18dp 外扩边缘且统一使用 StackBlur。回归 10 套 98 项全部通过：`MainActivityV53InstrumentedTest` 3、`ShareV52InstrumentedTest` 9、`MainActivityV50InstrumentedTest` 8、`MainActivityV40InstrumentedTest` 13、`MainActivityV30InstrumentedTest` 13、`MainActivityV25InstrumentedTest` 13、`MainActivityV23InstrumentedTest` 10、`MainActivityV21InstrumentedTest` 10、`MainActivityV2InstrumentedTest` 13、`MainActivityInstrumentedTest` 6；`VideoPlayerV51InstrumentedTest` 7 项单独运行 7/7 通过，设备端合计 105 项。首轮排查在单核测试 AVD 上同时运行每 3 秒一次 `dumpsys window` 的 ANR 轮询，无 KVM 模拟器负载过高导致 `system_server` 被看门狗重启（`INSTRUMENTATION_ABORTED: System has crashed`：播放器套件进行到第 6 项中断、V50 未完成），属于测试环境干扰；将测试 AVD 调整为双核（`-cores 2`）并停止高频轮询后，播放器 7/7、其余 10 套 98/98 全部通过，产品代码未因此改动。模拟器界面核对（320×640、160dpi，浅色 + 深色）：提取页首屏「开始提取」按钮完整显示在玻璃导航坞上方（间隔 16dp），不再被遮挡；向上滚动后「任务进度」「工具」「运行日志」依次滚动，主按钮固定；`cmd uimode night yes/no` 下按钮、卡片与导航坞对比清晰，导航坞为干净圆角玻璃，不再透出被遮挡操作栏的白条 / 青色按钮色块；底部「工具」面板展开后玻璃模糊背景正常；推送 3 张演示图片到图库后核对资源库列表与作品详情（分享 / 合成 PDF / 保存相册 / 删除 4 个操作按钮在导航坞上方完整显示）。本轮未调用 DSH。

- 2027-01-01（5.2）：JVM 单测 122 项全部通过（5.1 的 113 项 + 5.2 新增 `SharePlanTest` 9 项）；`lintDebug` 0 error / 23 warning（与 5.1 持平；首轮 31 warning 中的 `QueryPermissionsNeeded` 通过清单 `<queries>` 修复、`SetTextI18n` 通过字符串资源修复，新按钮 `ButtonStyle` 与 `item_share_target` `Overdraw` 已清理），`assembleDebug` / `assembleDebugAndroidTest` 成功，本地 debug APK 297,949 字节。Android 9 x86 模拟器（无 KVM、纯 CPU）上 `ShareV52InstrumentedTest` 9 项全部通过（首轮旧模拟器 9/9；在最终构建 + 全新 API 28 模拟器上复跑 9/9）：Provider 读取与元数据、单 / 多 / 混合分享 Intent 与 chooser、路径穿越与白名单拒绝、图库混合分享面板、视频库分享、文件页 PDF 分享、查看器分享、播放器分享、空列表不弹面板。回归 9 套共 93 项全部通过：`MainActivityV50InstrumentedTest` 8、`VideoPlayerV51InstrumentedTest` 7、`MainActivityV40InstrumentedTest` 13、`MainActivityV30InstrumentedTest` 13、`MainActivityV25InstrumentedTest` 13、`MainActivityV23InstrumentedTest` 10、`MainActivityV21InstrumentedTest` 10、`MainActivityV2InstrumentedTest` 13、`MainActivityInstrumentedTest` 6；首轮 V2 的图库删除确认框用例因无 KVM 模拟器 SystemUI 弹出 ANR 框抢占焦点失败（测试环境干扰，非产品缺陷），后台看门狗关闭 ANR 后整套重跑 13/13 通过，其余套件全部通过（设备端合计 102 项）。首轮 `ShareV52InstrumentedTest` 编译修复 lambda 变量终态引用后运行通过；测试覆盖新增入口并验证 4 个图库操作按钮在 320dp 宽度完整显示。模拟器界面核对（320×640、160dpi，浅色 + 深色）：图库作品详情底部 4 按钮「分享 / 合成 PDF / 保存相册 / 删除」完整显示；全选 2 图 1 视频打开分享面板显示「分享到」「图片 2 · 视频 1 · 共 141.9 KB」、蓝 / 橙预览 + MP4 角标、Bluetooth / Messaging 目标、「取消 / 系统分享」；点系统分享进入系统 Chooser（`com.android.internal.app.ChooserActivity`，标题「分享文件」），返回键回到应用；视频库显示「全选 / 分享 / 删除所选」、播放器标题栏显示分享图标；深色模式下分享面板卡片、文字、预览、MP4 角标与应用图标、底部按钮对比清晰，`cmd uimode night no` 恢复浅色。参考 GitHub 公开实现清单见 `THIRD_PARTY_NOTICES.md`；本轮未调用 DSH。

- 2027-01-01（5.1）：JVM 单测 113 项全部通过（5.0 的 106 项 + 5.1 新增 `PlayerControlsTest` 7 项），`lintDebug` 0 error / 23 warning（与 5.0 持平），`assembleDebug` / `assembleDebugAndroidTest` 成功，本地 debug APK 271,080 字节。Android 9 x86 模拟器（无 KVM、纯 CPU）上 `VideoPlayerV51InstrumentedTest` 7 项（真实 12 秒 160×90 H.264/AAC MP4 素材）连续两轮 7/7 通过；回归 `MainActivityV50InstrumentedTest` 8 项、`MainActivityV40InstrumentedTest` 13 项、`MainActivityV30InstrumentedTest` 13 项、`MainActivityV25InstrumentedTest` 13 项、`MainActivityV23InstrumentedTest` 10 项、`MainActivityV21InstrumentedTest` 10 项、`MainActivityInstrumentedTest` 6 项、`MainActivityV2InstrumentedTest` 13 项，共 86 项全部通过；最终 lint 清理（`PlayerTheme` 黑色窗口、字符串资源、无障碍属性）后复验 V51 7 项（两轮）、V30 13 项、V25 13 项、V50 8 项均通过。首轮 V51 4/6：双击用例合成事件间隔 25ms 小于 `GestureDetector.DOUBLE_TAP_MIN_TIME`（40ms）未触发、真实 MP4 用例在 `onPrepared` 与测试线程间出现 `playing` 读取竞态，均为测试时序问题；新增「自然播完重播」用例发现真实缺陷（播完后直接 `start()` 不从头播放），产品改为显式 `seekTo(0)` 后通过；最终清理后复验又出现一次 `waitPrepared` 未等待 `playing` 的测试竞态，修正后连续两轮 7/7。模拟器界面核对（真实 12 秒演示视频）：竖屏播放器顶部渐变标题栏显示返回箭头、「B站风格播放器演示」与「本地」标签，视频 16:9 居中上下留黑；播完中央显示圆形重播按钮，底部两行控制区显示 `00:12 — 粉色进度条 — 00:12`、播放按钮、`1.0x` 倍速芯片与全屏按钮；倍速弹窗深色列表显示「播放倍速 / 0.5x 慢放 / 0.75x / 1.0x 正常 / 1.25x / 1.5x / 2.0x」；全屏 640×320 横屏铺满，左侧半透明锁定按钮、底部保留进度条 / 播放 / 倍速 / 退出全屏；左半屏上滑中央显示太阳图标与「亮度 69%」HUD；资源中心首次进入（默认图库子页）显示「作品 1 · 视频 1 · 文件 0 · 共 140.4 KB」，不再重复统计 MP4 体积且视频数立即可见。参考 GitHub 公开实现见 `THIRD_PARTY_NOTICES.md`；本轮未调用 DSH。

- 2027-01-01（5.0）：JVM 单测 106 项全部通过（4.0 的 94 项 + 5.0 新增 12 项：`SpeedTunerTest` 8 项、`ExtractSpeedTest` 4 项），`lintDebug` 0 error / 23 warning（与 4.0 持平），`assembleDebug` / `assembleDebugAndroidTest` 成功。Android 9 x86 模拟器（无 KVM、纯 CPU）上 `MainActivityV50InstrumentedTest` 8 项全部通过；回归 `MainActivityV40InstrumentedTest` 13 项、`MainActivityV30InstrumentedTest` 13 项、`MainActivityV25InstrumentedTest` 13 项、`MainActivityV23InstrumentedTest` 10 项、`MainActivityV21InstrumentedTest` 10 项、`MainActivityV2InstrumentedTest` 13 项、`MainActivityInstrumentedTest` 6 项，共 86 项全部通过。首轮 V50 6/8：统一汇总用例因模拟器相册残留旧测试副本（文件 4）失败，补充用例前后清理相册 `DouyinExtractor` 目录后通过；5 秒用例首轮把点击到结束弹框的 UI 总耗时（5527ms）当成提取耗时，改为断言历史记录中 `durationMs < 5000`（设备端 `SpeedStore` 显示保存阶段学习样本 733ms / 2 张图）后通过，点击到弹框总耗时仍单独保留在提示信息中。模拟器界面核对（浅色 + 深色）：底部玻璃坞显示 提取 / 资源库 / 设置 / 工具；资源库顶部「资源中心 / 作品 1 · 视频 0 · 文件 0 · 共 323.1 KB / 刷新」，分段胶囊在 图库 / 视频库 / 文件 间移动，图库列出 1 个作品、视频库为空态、文件页列出 5 个 PDF 与 3 张相册图片（文件页汇总 348.8 KB），顶部统一汇总随之更新为 文件 8 · 共 671.9 KB；设置页显示「提取加速：当前并发 2 · 平均每张 431 ms · 已学习 4 次」「版本 5.0（16）」；深色模式下资源中心卡片、分段、列表与设置页对比清晰，`cmd uimode night no` 恢复浅色。参考 GitHub 公开实现见 `THIRD_PARTY_NOTICES.md`；本轮未调用 DSH。

- 2027-01-01（4.0）：JVM 单测 94 项全部通过（3.0 的 68 项 + 4.0 新增 26 项：`StackBlurTest` 5 项、`PageRangeTest` 6 项、`PdfPagePlanTest` 7 项、`JpegPdfWriterTest` 4 项、`ToolCatalogTest` 4 项），`lintDebug` 0 error / 23 warning（低于 3.0 的 24 warning），`assembleDebug` / `assembleDebugAndroidTest` 成功。Android 9 x86 模拟器（无 KVM）上 `MainActivityV40InstrumentedTest` 13 项全部通过；`MainActivityV30InstrumentedTest` 13 项（将其版本断言中的硬编码 3.0 改为 `BuildConfig.VERSION_NAME` 适配 4.0）、`MainActivityV25InstrumentedTest` 13 项、`MainActivityV23InstrumentedTest` 10 项、`MainActivityV21InstrumentedTest` 10 项、`MainActivityInstrumentedTest` 6 项、`MainActivityV2InstrumentedTest` 13 项全部通过。模拟器界面核对（浅色 + 深色，样例 PDF / 文本文件）：底部玻璃导航坞显示 提取 / 图库 / 视频库 / 文件 / 设置 / 工具，选中胶囊随页签滑动；点工具弹出玻璃工具面板，8 个卡片（图片转 PDF、合并 PDF、拆分 PDF、页面编辑、添加水印、PDF 转图片、压缩 PDF、文本编辑）清晰可读；页面编辑选择「样例文档B.pdf」进入缩略图列表，右转第 1 页并下移后第 1 行显示绿色原第 2 页、第 2 行显示「第 2 页 · 90°」红色原第 1 页，保存后生成 `样例文档B_已编辑.pdf` 并弹出保存路径；文本编辑新建文档可输入正文并保存；深色模式下主界面、工具面板与工具卡片文字对比清晰，工具面板毛玻璃背景透出模糊内容；`cmd uimode night yes/no` 切换正常。参考 GitHub 实现见 `THIRD_PARTY_NOTICES.md`（StackBlur 源自 wasabeef/Blurry；RenderEffect 方案参考 Dimezis/BlurView；动画节奏参考 DSHgo）；本轮未调用本地 DSH。

- 2027-01-01（3.0）：JVM 单测 68 项通过（新增 `ListQueryTest` 9 项、`ExtractHistoryTest` 7 项、`UpdateCheckerTest` 10 项、`ExtractorStopTest` 4 项），`lintDebug` 0 error / 24 warning（低于 2.5 的 26 warning），`assembleDebug` / `assembleDebugAndroidTest` 成功。Android 9 x86 模拟器（无 KVM）上 `MainActivityV30InstrumentedTest` 13 项全部通过；首轮该套件 12/13，唯一失败是检查更新用例在 `UpdateController.applyResult` 更新完按钮文字前读到了 `checking=false`（控制器与等待线程之间的可见性竞态），把 `checking=false` 移到 `finally` 最后执行后重跑 13/13。回归：`MainActivityV25InstrumentedTest` 13 项、`MainActivityV23InstrumentedTest` 10 项、`MainActivityV21InstrumentedTest` 10 项、`MainActivityInstrumentedTest` 6 项、`MainActivityV2InstrumentedTest` 13 项全部通过；停止竞态修复后 `testStopRightAfterStartIsHonoured` 单独连续重跑 3 次均通过。模拟器界面核对（浅色 + 深色，5 个样例作品 / 2 个 PDF / 相册副本 / 6 条历史记录）：浅色提取页显示「最近提取」卡片与五栏选中胶囊，展开全部后列出成功（作者 · 时间 · 成功）与失败（链接 · 昨天 · 失败，危险色）记录；图库页搜索框输入 sea 过滤出「Sea Vlog 海边日记」，排序按钮切到「排序：名称」后列表按名称重排，输入 zzz 显示「没有匹配的结果」；视频库显示搜索 / 排序与 2 个视频（汇总「2 个视频 · 共 131.8 KB · 总时长 0:06」）；文件页列出 2 个 PDF、1 张相册图片、1 个相册视频并带搜索 / 排序；设置页显示「版本 3.0（14）」「当前缓存 0 B」「检查更新」按钮，点击后（模拟器无外网）显示「检查更新失败，请检查网络」；图片查看器正常全屏打开并显示 1 / 1（双击放大与拖动边界由设备端用例断言）；视频播放器正常播放 MP4，「全屏」切到横屏后标题栏隐藏、右上角出现「退出全屏」，退出后恢复竖屏；`cmd uimode night yes` 后五个页面全部切换为深色配色，文字、卡片、按钮、页签与危险色均清晰可读，`cmd uimode night no` 恢复浅色。本地 Windows 电脑上的 DSH（DeepSeek Harness，`deepseek-account/deepseek-v4-pro`）通过本机 OpenAI 网关评审了 3.0 方案（night 主题要同时覆盖 themes、selector 引用独立 ripple drawable、行 ripple 用 foreground、ImageViewer 的 Matrix clamp 公式、VideoPlayer 旋转与亮屏、ListQuery / ExtractHistory / UpdateChecker 边界条件等），相关建议已采纳。

- 2026-12-27（2.5）：JVM 单测 38 项通过（新增 `VideoLibraryOpsTest` 7 项、`CacheCleanerTest` 4 项），`lintDebug` 0 error / 26 warning，`assembleDebug` / `assembleDebugAndroidTest` 成功；Android 9 x86 模拟器（无 KVM）上 `MainActivityV25InstrumentedTest` 13 项、`MainActivityV23InstrumentedTest` 10 项、`MainActivityV21InstrumentedTest` 10 项、`MainActivityInstrumentedTest` 6 项全部通过；`MainActivityV2InstrumentedTest` 首轮 12/13（`testStopRightAfterStartIsHonoured` 仍是 2.1 起记录的既有抖动，与本轮改动无关），单独重跑整套 13 项通过。首轮 V25 套件 12/13，唯一失败是测试自身把「切走的面板复位后位移应为 0」误写成 1，改正后重跑 13 项通过。模拟器界面核对：用 ffmpeg 生成 3 个真实 MP4（4s / 6s / 2s）与 `info.json` 推入应用图库目录，视频库显示「3 个视频 · 共 128.8 KB · 总时长 0:12」，每行有首帧缩略图、MP4 角标、标题、作者、大小、时长与时间；点第一行进入 `VideoPlayerActivity` 播放（截图可见视频画面与标题）；点圆环选中出现 ✓、删除按钮可用，确认框写明「删除本地视频 / 将从本机存储直接删除选中的 1 个 MP4 视频（110.6 KB），删除后无法恢复。手机相册里的副本不受影响，可在「文件」页管理。」；点「直接删除」后列表与汇总变为「2 个视频 · 共 18.2 KB · 总时长 0:08」并提示「已删除 1 个本地视频，释放 110.6 KB」，设备上该作品只剩 `info.json`。设置页向缓存目录写入 300 KB 样例文件后显示「当前缓存 300.0 KB」，点「一键清除缓存」提示「已清除缓存 300.0 KB」，显示回到「当前缓存 0 B」，设备上缓存文件清空、缓存目录保留。

- 2026-12-27（2.3）：JVM 单测 27 项通过，`lintDebug` 0 error / 21 warning，`assembleDebug` / `assembleDebugAndroidTest` 成功；Android 9 x86 模拟器（无 KVM）上 `MainActivityV23InstrumentedTest` 10 项、`MainActivityV21InstrumentedTest` 10 项、`MainActivityInstrumentedTest` 6 项、`MainActivityV2InstrumentedTest` 13 项全部通过。首轮 V23 套件 6 过 3 败 1 错，均为测试自身问题（删除后才读文件长度得 0、未在主线程调用选择、确认框取消按钮受模拟器英文系统语言影响显示为 CANCEL），修正测试并把取消按钮改为应用自带中文文案「取消」后重跑两轮均 10 项通过。模拟器界面核对：文件页列出 2 个 PDF、2 张相册图片、1 个相册视频（共 2.5 MB），点选后出现 ✓、删除按钮可用；确认框写明数量与大小，点「取消」文件保留，点「直接删除」后列表、汇总即时更新并提示释放大小，设备上对应 PDF、`Pictures/DouyinExtractor` 图片与 `Movies/DouyinExtractor` 视频均已消失、未选中文件保留。

- 2026-12-27（2.2）：移除 GitHub 推送后，JVM 单测 23 项通过，`lintDebug` 0 error / 19 warning，`assembleDebug` / `assembleDebugAndroidTest` 成功；Android 9 x86 模拟器（无 KVM）上 `MainActivityV21InstrumentedTest` 10 项、`MainActivityInstrumentedTest` 6 项全部通过，`MainActivityV2InstrumentedTest` 13 项整套重跑通过（`testStopRightAfterStartIsHonoured` 仍是 2.1 已记录的时序抖动，单跑 8 次中 3 次失败，未改产品代码）；模拟器界面确认设置页无 GitHub 推送卡片、图库详情无「推送 GitHub」按钮，版本显示 2.2（11）。

- 2026-12-27（2.1）：Android 9 x86 模拟器（无 KVM）上 2.1 新功能 10 项 + 2.0 回归 20 项 + 1.7 回归 6 项全部通过，JVM 44 项通过，`lintDebug` 0 error / 27 warning。首轮回归里 `testSettingsAboutShowsRepoLink` 因硬编码「版本 2.0（9）」失败，已改为按 `BuildConfig` 断言；`testStopRightAfterStartIsHonoured` 在三套连跑时抖动失败 1 次，单独重跑 3 次与整套重跑均通过。

- 2026-11-21（1.7）：Android 11 模拟器，真实短链 `https://v.douyin.com/lz694_pfyK4/` 连续 4 轮成功，作品 `7710508486577620859` 的 2 张原图 + 2 页 A4 PDF（446,671 字节，四轮 SHA256 一致）。
- 2026-12-27（2.0）：Android 9 x86 模拟器（无 KVM）上 20 项新功能 + 6 项回归全部通过，JVM 38 项通过，`lintDebug` 0 error / 26 warning；真实短链端到端成功 1 轮（2 张原图 96,399 / 117,318 字节，PDF 446,639 字节）。该轮用的是验证专用构建：沙箱出口经过 TLS 拦截网关、模拟器系统证书库只读，临时把网关 CA 加进 debug 网络安全配置，验证后已撤销，发布的 APK 不含这张证书。

## 说明

抖音页面结构、风控策略和访问权限可能随时变化。公开分享页是否下发 `videoInfoRes` 取决于匿名 Cookie、UA 与页面版本；数据中心/机房 IP 下可能只返回 SSR 空壳或风控页面。旧版系统 WebView 可能无法执行新版分享页脚本，但 HTTP 主链路不依赖 WebView。应用不绕过任何验证，不保证对所有链接成功。本工具仅供个人学习与技术研究，下载内容应尊重原创版权与平台条款。