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
