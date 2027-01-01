# 第三方参考与致谢

本项目的 Android 端 4.0 起使用了以下公开实现或设计思路，均未额外引入二进制依赖：

- **Stack Blur（Java 移植）**：`StackBlur.java` 的算法来自 Mario Klingemann 的 Stack Blur
  （`Stack Blur Algorithm by Mario Klingemann <mario@quasimondo.com>`），Java 移植参考
  [wasabeef/Blurry](https://github.com/wasabeef/Blurry)（Copyright (C) 2020 Wasabeef,
  Apache License 2.0），并按原要求保留署名。
- **玻璃背景模糊方案**：`BlurBackdropView.java` 采用「截取目标视图（含模糊半径外扩边缘）→ 缩小采样 →
  模糊 → 裁切中间区域」的通用做法，参考 [Dimezis/BlurView](https://github.com/dimezis/blurview) 与
  [wasabeef/Blurry](https://github.com/wasabeef/Blurry) 的公开设计。5.3 起所有 Android 版本统一使用上面的
  Stack Blur 处理带外扩边缘的快照，避免只采样导航坞自身范围时在边缘产生拉伸色带，也避免不同系统版本模糊
  观感不一致；未复制上述项目库代码。
- **动画节奏参考**：[just-a-FA-for-name/DSHgo](https://github.com/just-a-FA-for-name/DSHgo)
  （MIT）的开机与抽屉动画：三次缓出、自右向左的位移淡入、层叠错峰出现。本项目的底部工具坞、
  工具面板与页签切换动画参考了这一节奏，但由原生 Android 属性动画重新实现。

## 5.0 参考的公开实现

5.0 的资源中心、并行下载与本地提取加速在方案阶段检索了以下 GitHub 公开项目，
仅借鉴其交互设计、接口划分或算法思路，代码均由本项目自行编写（纯 Java / 原生 Android 属性动画），
未复制源码、也未引入新的二进制依赖：

- **分段控件**：[truefedex/segmented-button](https://github.com/truefedex/segmented-button)、
  [Kaopiz/android-segmented-control](https://github.com/Kaopiz/android-segmented-control)
  （`SegmentedGroup.java`）：选中块滑动与分段状态管理的交互参考。
- **合并式资源管理界面**：[hepiao3/MaterialFiles](https://github.com/hepiao3/MaterialFiles)、
  [Anicomig/AniFileExplorer](https://github.com/Anicomig/AniFileExplorer)：
  把图库、视频库、文件合并为单一资源中心并用顶部分类切换的信息架构参考。
- **并行下载**：[Dragos-Traistaru/Parallel-Downloader](https://github.com/Dragos-Traistaru/Parallel-Downloader)、
  [vvb2060 DownloadEngine gist](https://gist.github.com/vvb2060/d8f91040cb156473fad79a27887aeda6)、
  [linkedin/parseq](https://github.com/linkedin/parseq/wiki/User's-Guide/09fa90c5af0069f78b93dffb3c2f40bad39e98fd)：
  固定并发池拉取分片 / 图片并保持结果顺序的思路参考；`Extractor` 用 JDK 自带 `ExecutorService` 实现。
- **UCB / 多臂老虎机**：[lilianweng/multi-armed-bandit](https://github.com/lilianweng/multi-armed-bandit/blob/master/solvers.py)、
  [Skiftet/skiftet_statistical](https://github.com/Skiftet/skiftet_statistical)、
  [ghais/bandit](https://github.com/ghais/bandit)：`SpeedTuner` 的 UCB 置信上界与奖励归一化思路参考。
- **动画节奏**：继续参考 [just-a-FA-for-name/DSHgo](https://github.com/just-a-FA-for-name/DSHgo)（MIT）
  的缓出、位移淡入与错峰节奏，由本项目用 `ValueAnimator` / `ViewPropertyAnimator` 重新实现。

## 5.1 参考的公开实现（B 站风格视频播放器）

5.1 的本地视频播放器在方案阶段检索了以下 GitHub 公开项目与功能说明，仅借鉴交互流程、视觉层次与播放器设计思路；
本项目使用 Android 框架自带 `MediaPlayer`、`TextureView`、`ValueAnimator` 与自绘 `PlayerSeekBar` 重新实现，
未复制源码、未引入第三方播放器二进制依赖，也不包含哔哩哔哩的商标、Logo 或专有素材：

- **第三方 B 站客户端播放体验**：[ybbhai/PiliPalaX](https://github.com/ybbhai/PiliPalaX)、
  [YukawaAS/PiliPlus](https://github.com/YukawaAS/PiliPlus)、
  [cnctem/PiliPlusX](https://github.com/cnctem/PiliPlusX)：公开列出的「双击快进 / 快退」「双击播放 / 暂停」
  「垂直方向调节亮度 / 音量」「水平方向手势快进 / 快退」「倍速选择 / 长按 2 倍速」「横屏适配」等交互清单。
- **仿 B 站播放器界面**：[wanwenfeng4798/GstPlayer](https://github.com/wanwenfeng4798/GstPlayer)：
  其 README 描述的 Bilibili-inspired 双行控制区（`#FB7299` 粉色进度条、剩余时间、倍速 / 设置 / 全屏）、
  居中播放 / 重播按钮、侧边锁定按钮、锁定后忽略表面手势、剩余时间与手势 HUD 文案等，是本轮布局与状态机的直接参考。
- **Android 手势与多布局播放器**：[CarGuo/GSYVideoPlayer](https://github.com/CarGuo/GSYVideoPlayer)：
  全屏 / 非全屏布局切换、播放中亮屏、手势调整亮度与音量、锁定 / 解锁全屏点击、拖动进度与倍速等通用做法参考。
- **轻量本地播放器**：[shockergit/Player（Just Player）](https://github.com/shockergit/Player)、
  [NextPlayerCloud/mpv-android-anime4k](https://github.com/NextPlayerCloud/mpv-android-anime4k)：
  水平滑动与双击快进、垂直滑动调亮度 / 音量、音频焦点处理、纯黑沉浸窗口与简洁控件层次参考。

## 5.2 参考的公开实现（应用内分享）

5.2 的应用内分享在方案阶段检索了以下 GitHub 公开实现与说明，仅借鉴分享面板交互、`FileProvider` 最小权限配置、
`ACTION_SEND` / `ACTION_SEND_MULTIPLE` 与 `ClipData` 用法、目标应用过滤与显式转发流程；本项目受「不引入 AndroidX /
第三方依赖」约束，用框架自带 `ContentProvider` 与原生 View 自行实现 `ShareFileProvider`、`SharePlan`、
`ShareIntentFactory` 与 `ShareSheet`，未复制上述项目源码、未新增任何二进制依赖：

- [codepath/Android_guides — Sharing Content with Intents](https://github.com/codepath/Android_guides/wiki/Sharing-Content-with-Intents)：
  `FileProvider` 声明、`ACTION_SEND` / `ACTION_SEND_MULTIPLE`、`EXTRA_STREAM`、`ClipData` 与
  `FLAG_GRANT_READ_URI_PERMISSION` 的用法说明。
- [ekke/ekkesSHAREexample](https://github.com/ekke/ekkesSHAREexample)（`QShareUtils.java`）：
  用 `queryIntentActivities` 枚举可接收分享的应用、过滤自身并打开自定义 / 系统选择器的做法。
- [2gis/qtandroidextensions](https://github.com/2gis/qtandroidextensions)（`DesktopUtils.java`）：
  按包含 / 排除列表过滤分享目标、以显式 `ComponentName` 启动目标应用并授予 URI 读权限的流程。
- [Blankj/AndroidUtilCode](https://github.com/Blankj/AndroidUtilCode)（`IntentUtils.java`）：
  分享 Intent 与选择器 Intent 的封装方式。
- [fushengqianye/So-boring](https://github.com/fushengqianye/So-boring)：
  `FileProvider` + `ACTION_SEND_MULTIPLE` + `createChooser` 的多文件分享示例。
- [nuvyntralabs/Plugin.Maui.SharePlus](https://github.com/nuvyntralabs/Plugin.Maui.SharePlus)：
  把 `FileProvider` 可访问目录限制到最小范围、只读共享的思路（对应本项目的四类白名单根目录与路径穿越防护）。
- [fluttercommunity/plus_plugins](https://github.com/fluttercommunity/plus_plugins)（`share_plus`）：
  单文件 / 多文件分享的 MIME 类型与平台差异处理参考。
- [zhouteng0217/ShareExtend](https://github.com/zhouteng0217/ShareExtend)：
  多图、视频、文件及混合类型分享时的 MIME 归类与系统选择器说明。

## 6.0 参考的公开实现（跨平台内容模型与下载队列）

6.0 在 `docs/RESEARCH.md` 中记录了 2027-01-01 的 GitHub 调研结果（项目、版本、许可证与借鉴点）。总结如下：**只采用许可证兼容（MIT / Apache-2.0 / Unlicense）项目的设计思路与公开接口约定，GPL 项目仅做功能与字段调研、不复制代码；没有新增 Android 第三方二进制依赖。**

- [yt-dlp/yt-dlp](https://github.com/yt-dlp/yt-dlp)（Unlicense，`2026.12.12`）：统一媒体信息模型、下载队列、Range 续传与重试/进度回调的设计思路；`ResumableDownloader.java` 为独立实现。
- [nilaoda/BBDown](https://github.com/nilaoda/BBDown)（MIT，归档）：B 站公开 view → cid → playurl 流程、无公开码流时保留元数据并明确提示的思路；`BilibiliAdapter.java` 自行实现。
- [just-a-FA-for-name/DSHgo](https://github.com/just-a-FA-for-name/DSHgo)（MIT，`v1.3`）：继续参考 4.0 起的动效节奏（三次贝塞尔缓出、位移淡入、错峰出现）；6.0 队列卡片与平台标签采用克制的 180–320ms 缓动，未复制代码，也未调用 DSH。

以下项目为 GPL 许可或未声明明确许可证，仅作功能边界、字段清单或竞品体验调研，**未采用其任何代码或二进制**：

- [JoeanAmier/TikTokDownloader](https://github.com/JoeanAmier/TikTokDownloader)（GPL-3.0，`5.8`）：抖音作品字段与账号分页游标思路调研。
- [yutto-dev/yutto](https://github.com/yutto-dev/yutto)（GPL-3.0，`v2.3.1`）：队列进度 / 清晰度 / 音视频分离呈现方式体验调研。
- [aria2/aria2](https://github.com/aria2/aria2)（GPL-2.0，`release-1.9.5`）：并发上限、`.part` 断点续传、重复任务判定等通用架构思路调研。
- `SocialSisterYi/bilibili-API-collect`（仓库未声明明确许可证且已归档）：仅作背景了解，不作为代码来源。


## 7.0 引入的开源文档处理库与许可证

7.0 起，Android 端为支持任意公开分享链接解析与 TXT 排版，实际引入以下宽松许可的 Maven 依赖（此前 4.0–6.0 的代码均无新增第三方二进制依赖）：

| Maven 依赖 | 版本 | 许可证 | 用途与署名 |
| --- | --- | --- | --- |
| `org.jsoup:jsoup` | `1.18.3` | MIT | Copyright (c) 2009-2026 Jonathan Hedley。HTML 抓取与解析（OpenGraph/Twitter Card/媒体标签/正文清洗）、HTML 转纯文本。https://github.com/jhy/jsoup |
| `org.commonmark:commonmark` 及扩展 `commonmark-ext-gfm-tables`、`commonmark-ext-autolink`、`commonmark-ext-gfm-strikethrough`、`commonmark-ext-task-list-items`、`commonmark-ext-yaml-front-matter`、`commonmark-ext-ins`、`commonmark-ext-image-attributes`、`commonmark-ext-heading-anchor` | `0.22.0` | BSD-2-Clause | Copyright (c) 2015, Robin Stocker。Markdown 解析、扩展语法与 HTML 渲染，用于 Markdown → TXT 排版。https://github.com/commonmark/commonmark-java |
| `org.apache.commons:commons-text` | `1.11.0` | Apache-2.0 | Copyright The Apache Software Foundation。HTML 实体反转义、文本清洗与折行辅助。https://github.com/apache/commons-text |
| `org.apache.commons:commons-lang3`（`commons-text` 传递依赖） | `3.13.0` | Apache-2.0 | Copyright The Apache Software Foundation。空白归一化、字符串安全处理。https://github.com/apache/commons-lang |

许可证全文链接：

- MIT：https://github.com/jhy/jsoup/blob/master/LICENSE
- BSD-2-Clause：https://github.com/commonmark/commonmark-java/blob/main/LICENSE.txt
- Apache-2.0：https://www.apache.org/licenses/LICENSE-2.0

以上依赖仅作为未修改的 Maven 二进制库使用，未复制或改写其源码；本项目自有代码继续以 MIT 发布。调研但未集成/未采用代码的项目（yt-dlp、you-get、lux、streamlink、mediago、NewPipe、gallery-dl、Ghost-Downloader-3、Readability4J、PdfBox-Android 等）见 `docs/RESEARCH.md` 7.0 章节。


## 1.02 新增开源组件与参考声明

1.02 起实际集成以下与 MIT 兼容的组件（仅作为未修改依赖或字体资源使用）：

| 组件 | 版本 | 许可证 | 用途与署名 |
| --- | --- | --- | --- |
| `com.tom-roush:pdfbox-android` | `2.0.27.0` | Apache-2.0 | Copyright Tom Roush / PDFBox-Android contributors；PDF 文本提取（`PdfBoxText`）。https://github.com/TomRoush/PdfBox-Android 。打包时排除 `org.bouncycastle` 传递依赖以控制 APK 体积。 |
| Noto Sans SC（Noto CJK） | `main` 快照（2027-01-01） | SIL Open Font License 1.1 | Copyright Google / Adobe；`android/app/src/main/assets/fonts/NotoSansSC-Regular.otf`，许可证全文见同目录 `OFL.txt`。https://github.com/notofonts/noto-cjk |

1.02 调研但**未复制代码、未引入二进制**的项目（仅设计/交互参考，许可证以调研记录为准）：SSalem00/XFetch、Jaie55/XtoGIF、Matin-B/TwiGram、xgif.org、gawwr4v/RadialMenu（Apache-2.0）、kalinaji/WheelPicker、BCsl/CursorWheelLayout、caneryilmaz52/LuckyWheelView。详见 `docs/RESEARCH.md` 1.02 章节。轮盘视图、GIF89a 编码、XGIF 适配器、Office 文档内核、评论抓取与分析均为本项目独立实现。


## 1.04 新增开源组件与资源声明

1.04 新增以下与 MIT 兼容的字体与图标资源，均随 APK 原样打包或仅做 tint 绘制，未修改原始图标/字体文件：

| 组件 | 版本 / 快照 | 许可证 | 用途与署名 |
| --- | --- | --- | --- |
| Noto Serif SC（Noto CJK） | `notofonts/noto-cjk` `main`（2027-01-01 获取） | SIL Open Font License 1.1 | `android/app/src/main/assets/fonts/NotoSerifSC-Regular.otf`，许可证见同目录 `OFL-NotoSerifSC.txt`。https://github.com/notofonts/noto-cjk |
| Ma Shan Zheng | `google/fonts` 提交 `d50d12f162efc7bde4ce60f64b03949c56c9f317` | SIL Open Font License 1.1 | Copyright 2018 The Ma Shan Zheng Project Authors；`android/app/src/main/assets/fonts/MaShanZheng-Regular.ttf`，许可证见同目录 `OFL-MaShanZheng.txt`。https://github.com/google/fonts/tree/main/ofl/mashanzheng |
| Simple Icons | `16.42.0` | CC0-1.0 | 平台矢量图标（bilibili / x / xiaohongshu / sinaweibo / kuaishou / wechat / zhihu / youtube / tiktok / instagram / facebook / reddit / pinterest / vimeo），转写为 Android Vector Drawable 存放在 `res/drawable/ic_platform_*.xml`。https://github.com/simple-icons/simple-icons （图标对应的平台商标归各自权利人所有） |
| Material Icons | Google Material Design Icons | Apache-2.0 | 抖音音乐符号、今日头条资讯符号与通用地球符号三个补充矢量路径（`ic_platform_douyin.xml`、`ic_platform_toutiao.xml`、`ic_platform_generic.xml`）。https://github.com/google/material-design-icons |

1.04 轮盘选中放大动画、图标徽章绘制、文档字体切换控件均为本项目独立实现，未复制第三方代码。


## 1.05 新增开源组件与调整声明

1.05 移除 1.04 引入的 Noto Serif SC 与 Ma Shan Zheng 字体，仅保留 Noto Sans SC；新增离线 OCR 组件：

| 组件 | 版本 | 许可证 | 用途与署名 |
| --- | --- | --- | --- |
| `cz.adaptech.tesseract4android:tesseract4android` | `4.9.0`（JitPack） | Apache-2.0 | Copyright 2019 Adaptech s.r.o., Robert Pösel；Android 端 Tesseract OCR 封装（`OcrEngine` 调用 `TessBaseAPI`），内含 Tesseract OCR 5.5.1（Apache-2.0）、Leptonica 1.85.0（BSD-2-Clause）、libjpeg v9f、libpng 1.6.48 原生库；APK 仅打包 `arm64-v8a` 与 `armeabi-v7a`。https://github.com/adaptech-cz/Tesseract4Android |
| `tessdata_best` 语言模型 | `main` 快照（2027-01-02 获取，1.062 起替换 `tessdata_fast`） | Apache-2.0 | `android/app/src/main/assets/tessdata/chi_sim.traineddata`（13,077,423 B）、`eng.traineddata`（15,400,601 B），许可证见 `assets/tessdata/LICENSE-tessdata.txt`。https://github.com/tesseract-ocr/tessdata_best |
| `androidx.annotation:annotation` | `1.3.0`（Tesseract4Android 传递依赖） | Apache-2.0 | 仅作为注解依赖打包；项目启用 `android.useAndroidX=true`。https://developer.android.com/jetpack/androidx/releases/annotation |

OCR 集成代码（`OcrEngine`、语言数据解压、图片扩展名判断、文档工具箱接入）为本项目独立实现，Tesseract4Android 仅作为未修改的 Maven 依赖使用。


## 1.052 新增参考项目声明

1.052 的 X 备用解析接入 FxTwitter 公开只读 API（`https://api.fxtwitter.com/status/{id}`），后端项目 FxEmbed / FxTwitter（https://github.com/FxEmbed/FxEmbed ）采用 **MIT License**。本项目仅通过 HTTP 调用其公开 API 并按其公开响应结构独立实现 `XGifAdapter.extractViaFxTwitter` 解析逻辑，未复制其源代码。该 API 为第三方服务，可能随时调整或不可用；受限、受保护或已删除帖子仍会报错，不会绕过任何访问控制。


## 1.06 参考项目声明

1.06 的 YouTube 适配器（`YouTubeAdapter`）为独立实现，未新增 Maven 依赖、未复制任何第三方代码。协议字段调研参考了公开项目 yt-dlp（https://github.com/yt-dlp/yt-dlp ，Unlicense）与 NewPipe（https://github.com/TeamNewPipe/NewPipe ，GPL-3.0）的公开文档/行为说明；GPL 项目仅作边界参考，未复用源码或二进制。默认仅访问公开 watch 页面；不内置任何 API Key，不破解签名/PO Token，不下载 DRM 流，受限内容明确报错。


## 1.10 新增开源组件与模型声明

1.10 接入本地文字分析大模型运行时，不把 GGUF 模型文件打进 APK；以下组件/模型按需使用：

| 组件 | 版本 / 提交 | 许可证 | 用途与署名 |
| --- | --- | --- | --- |
| llama.cpp（ggml-org/llama.cpp） | 固定提交 `02c61cb395bddf6fd516077b73d95982cfd18b29` | MIT | Copyright (c) 2023-2026 The ggml authors。以 NDK r27d 编译为最小 JNI 运行时 `android/app/src/main/jniLibs/arm64-v8a/libomni_llm.so`（仅链接 `llama` 与 ggml CPU 后端，已 strip），许可证全文见 `android/llama-jni/LICENSE-llama.cpp.txt`。JNI 封装与模型目录/下载器/提示词/语法/后处理为 Omni 自有代码。https://github.com/ggml-org/llama.cpp |
| Qwen3 系列 GGUF 模型（unsloth 量化仓库） | `Qwen3-1.7B-Q3_K_M.gguf`、`Qwen3-0.6B-Q4_K_M.gguf`（发布时快照） | Apache-2.0（模型） | Copyright Alibaba Cloud / Qwen team。模型文件不随 APK 分发，仅在用户主动点击「下载模型」或自行导入 GGUF 时从 ModelScope / hf-mirror / Hugging Face 下载到应用私有目录；下载前后均按目录中固定 SHA-256 校验，用户可随时删除。https://github.com/QwenLM/Qwen3 、https://huggingface.co/unsloth/Qwen3-1.7B-GGUF 、https://huggingface.co/unsloth/Qwen3-0.6B-GGUF |

构建脚本 `android/llama-jni/build-android.sh` 固定上游提交并排除 common/tools/examples/tests/server/OpenSSL/kleidiai，不修改 llama.cpp 源码；模型下载源为第三方托管服务，网络可达性由用户网络环境决定。
