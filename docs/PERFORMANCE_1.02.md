# 1.02 运行速度与体积实测对比

测试环境：云端 Linux VM（JDK 17）上的 JVM 单元测试运行时；本轮没有可用的 Android 模拟器/真机加速，因此不虚报设备端帧率，以下为同一环境、同一负载下的旧实现 vs 新实现微基准（5 轮取中位数，`RuntimePerfV102Test` 可复跑）。

| 指标 | 旧实现（1.01） | 新实现（1.02） | 提升 |
| --- | --- | --- | --- |
| `DocumentFormatter.cleanText`：49,090 字符语料 × 60 次 | 164.42 ms | 79.76 ms | **2.06×**（耗时下降约 51.5%） |
| 平台识别：12,800 次链接识别（含 8 类平台 URL） | 219.56 ms | 42.71 ms | **5.14×**（耗时下降约 80.5%） |
| APK 体积（1.01 CI 资产 → 1.02 本地干净 debug 构建） | 1,053,818 字节（1.005 MiB） | 10,959,567 字节（10.45 MiB） | 约 10.4×，达到约 10MB 目标 |

## 优化点

1. **平台识别热路径**：`PlatformApp` 在类加载时为各平台预编译域名 `Pattern`，`detect()` 使用 64 项 LRU 缓存；不再每次识别都遍历并重新编译正则（旧基准模拟了逐域名 `Pattern.compile` 的实现）。
2. **文本清洗**：`DocumentFormatter.cleanText()` 由「按行 `replaceAll` + `split("\n")` + 多次 `replaceAll`」改为单次字符扫描完成空白压缩、空行压缩与首尾裁剪，并保留 HTML 实体反转义；提取正文、排版 TXT 与 `content.txt` 生成都会受益。
3. **字体加载不阻塞首屏**：文档工具箱与评论分析页把 8MB 中文字体改为后台线程加载，首屏先使用系统字体，加载完成后在主线程一次性应用。
4. **轮盘绘制**：`PlatformWheelView` 是一个自绘 View，所有扇区/文字/指针在一帧 Canvas 内完成，旋转与吸附只用 `ValueAnimator` 更新角度，没有大量子 View 重建或布局开销。

## 体积构成（约 10.45 MiB）

- `assets/fonts/NotoSansSC-Regular.otf`：8,331,336 字节（压缩后约 7.23MB），用于离线中文排版字体。
- `classes*.dex`：约 3.9MB（包含 jsoup / commonmark / PDFBox-Android 文本提取所需类）。
- PDFBox 与 fontbox 的 cmap/afm 等资源：约 2MB；已排除 BouncyCastle 传递依赖（原会额外增加约 4MB 压缩资源）。

## 复跑方式

```bash
cd android
gradle :app:testDebugUnitTest --tests 'com.douyin.extractor.RuntimePerfV102Test' --rerun-tasks --no-daemon
# 在 android/app/build/test-results/testDebugUnitTest/ 的 XML system-out 中查找 PERF_V102 行
```
