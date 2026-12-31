# 第三方参考与致谢

本项目的 Android 端 4.0 起使用了以下公开实现或设计思路，均未额外引入二进制依赖：

- **Stack Blur（Java 移植）**：`StackBlur.java` 的算法来自 Mario Klingemann 的 Stack Blur
  （`Stack Blur Algorithm by Mario Klingemann <mario@quasimondo.com>`），Java 移植参考
  [wasabeef/Blurry](https://github.com/wasabeef/Blurry)（Copyright (C) 2020 Wasabeef,
  Apache License 2.0），并按原要求保留署名。
- **玻璃背景模糊方案**：`BlurBackdropView.java` 采用「截取目标视图 → 缩小采样 → 模糊」的通用做法，
  参考 [Dimezis/BlurView](https://github.com/dimezis/blurview) 的公开设计：Android 12+ 使用系统
  `RenderEffect.createBlurEffect`（高斯模糊），旧系统回退到上面的 Stack Blur；未复制其库代码。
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
