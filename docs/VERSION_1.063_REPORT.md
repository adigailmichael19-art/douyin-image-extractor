# Omni 1.063 交付报告：评论区分析增强与文字分析大模型接口

- 版本：`1.063`（`versionCode 33`），显示名 `Omni`，包名保持 `com.douyin.extractor`
- 日期：2027-01-02
- 范围：提升评论区分析功能，修复“输入链接但看不到文字”，并为下个版本独立文字分析大模型预留数据结构与可插拔接口
- 未新增 Maven / 原生依赖，未新增字体（仍只保留 `NotoSansSC-Regular.otf` 一套）；包大小不限，本次仅因功能代码增加约 28 KB

## 1. 修复“输入链接但看不到文字”

根因与修复：

1. **配色不确定**：评论区分析页此前依赖系统主题默认文字色，部分 ROM / 深色模式下浅色卡片上出现白字或浅灰字。1.063 改为固定浅色页面背景 `#F4F6FB`、卡片 `#FFFFFF`、正文 `#0F172A`、次要文字 `#475569`、主色 `#1D4ED8`、危险色 `#B91C1C`、提示色 `#94A3B8`，输入框、Cookie 输入框、状态行、报告区与顶部说明全部显式设置文字/提示颜色。
2. **反馈位置不显眼**：点击「抓取并分析」后自动收起软键盘并滚动到报告区；状态行随进行中/成功/失败切换颜色。抓取失败不再只提示一行小字或 Toast，而是把失败原因与 5 条排查建议直接写入大报告区，保证用户一定能看到文字。
3. **操作入口补齐**：新增「粘贴」（读取剪贴板链接）、「保存」（报告写入应用文档目录）、「复制报告」、「导出 AI 数据」（保存 `comments_<时间>_ai.json`）；报告区本身可编辑，顶部显示当前文字分析引擎说明。

## 2. 评论抓取覆盖与稳定性

### 2.1 链接解析
- `CommentFetcher.extractFirstUrl` 从分享文案中提取首个 URL，并去掉尾部中文标点、英文句点等；无 URL 时识别裸 `BV` / `av` 号并补全为 B 站视频地址。
- 对 `b23.tv`、`bili2233.cn` 等短链使用 `HttpURLConnection` 跟随最多 6 跳重定向（相对 Location 自动解析），拿到真实视频地址后再识别平台。
- `Result` 新增 `resolvedUrl` 与 `strategy`（抓取方式），报告与 AI 数据会记录实际来源。

### 2.2 B 站公开评论
- 主评论接口分页抓取（页面默认 5 页），支持置顶 `data.top`（对象或数组）、热门 `data.hots`、嵌套回复最多 3 层。
- `fetchSubReplies` 展开楼中楼（`reply/reply` 接口），默认最多 4 个下载线程、每线程最多 20 条，可配置并发；控制请求频率与失败回退。
- `view` 接口返回风控/限流/缺 `aid`/缺标题时，自动回退请求公开视频页 HTML，解析标题与 `"aid":(\d+)` 继续抓取评论。
- 错误码 `12002` / `12009` 等转为明确中文提示；可选 Cookie 仅用于本人正常访问提高额度，不绕过登录、付费或访问控制。

### 2.3 Reddit 公开评论
- 识别 Reddit 帖子链接，通过公开 `/comments/<id>.json` 端点递归解析嵌套评论与楼中楼，保留作者、正文、点赞、时间、父评论 ID。
- 跳过 `[deleted]` / `[removed]` 条目；非 JSON 响应（登录墙、风控页、HTML 错误页）明确报错，不把空结果当成功。
- Reddit 平台字段写入 `CommentItem.platform`，报告显示平台与抓取策略。

### 2.4 通用公开网页评论区
- 先解析页面 JSON-LD 中的 `Comment` / `UserComments`（支持 `BlogPosting.comment` 数组、`@graph` 嵌套）。
- 再读取可见 DOM 评论正文：显式选择器（`[itemprop=commentText]`、`comment-content`、`comment-body`、`comment-text`、`comment-message`、`reply-content`、`reply-body`、`review-text`、`review-content`）优先，通用 `comment` 类容器兜底；作者、点赞（支持“万 / w / k / m”）、时间从评论项容器读取并去重。
- 页面无静态评论时给出可操作错误：提示可能需要登录、评论由脚本动态加载或页面没有公开评论区，并给出排查建议。

## 3. 评论区分析能力提升

- **完整评论摘录**：报告新增「完整评论摘录」，按热度（点赞数）最多展示 100 条评论正文，含作者、点赞、时间与楼中楼标识；解决“只有统计数字、看不到评论文字”的体验问题。
- **情感分析**：扩展正向/负向词典，处理否定词翻转、中性寒暄屏蔽与常见表情符号；输出正/负/中性数量与百分比。
- **关键词与主题**：扩充中文停用词/停用字；关键词按出现文档数与频次排序；自动归纳最多 4 个讨论主题、最多 5 条高频提问（按点赞与频次排序）。
- **报告结构**：平台与抓取方式 → 概览（评论数、回复/楼中楼数、提问数、情感占比、平均长度）→ 讨论主题 → 高频关键词 → 代表性热评 Top5 → 高频提问 → 完整评论摘录 → 文字分析引擎说明。
- **兼容性**：保留 `CommentAnalyzer.analyze(CommentFetcher.Result)` 旧调用与原有字段（`topComments`、`keywords`、`positive`、`negative`、`neutral`、`questions`、`avgLength` 等）。

## 4. 为独立文字分析大模型预留接口

| 组件 | 作用 |
| --- | --- |
| `TextAnalysisContract` | 定义 Schema v1.0、Prompt `omni-text-analysis-v1`：最多 80 条评论、单条最多 500 字、总字符预算 18,000；构造 `Request`（`schema_version`、`prompt_version`、`source`、`stats`、`sampling`、`comments`、`prompt.system`、`prompt.user`、`prompt.output_schema`）与 JSON Schema 输出要求 |
| `TextAnalysisBackend` | 可插拔模型后端接口：`id()`、`modelName()`、`isAvailable()`、`analyze(Request)` |
| `TextAnalysisEngine` | 默认离线规则引擎 `offline-rules-1.063`；支持运行时 `registerModelBackend` / `clearModelBackendForTests`；有可用模型时调用并追加模型分析段落，不可用或抛异常时自动回退离线规则并在报告中说明失败原因 |
| `TextAnalysisResult` | 容错解析模型返回 JSON（支持 ```json 代码块、对象数组包裹），字段含 `summary`、`overallSentiment`、`modelId`、`latencyMs`、`topics`、`highlights`、`questions`、`suggestions`、`riskFlags`；`toReportSection()` 输出「【文字分析大模型】」段落 |
| `CommentAnalysisActivity` | 「导出 AI 数据」保存包含评论样本、统计指标、提示词与输出 Schema 的 `comments_<时间>_ai.json`，下个版本可直接作为模型输入 |

## 5. 测试、Lint 与构建验证

- **JVM 单测**：**232/232** 通过（`V1063ReleaseTest` 8 项 + `V1063CommentAnalysisTest` 14 项，替换旧 `V1062ReleaseTest` 并保留原有回归断言）。
  - 覆盖：UI 显式颜色与失败提示直写报告、URL/短链解析、B 站置顶/嵌套/楼中楼、view 接口风控后页面回退、Reddit 嵌套评论、Reddit 非 JSON 拒绝、JSON-LD + DOM 混合抽取、无静态评论错误提示、情感/主题/提问/完整摘录、分析元数据、契约请求 JSON、按赞抽样与 80 条/500 字截断、模型结果解析、模型后端注册/不可用/异常回退、轮盘主题色与图标、单字体与 tessdata_best、版本号断言等。
- **Lint**：**0 error / 64 warning**（1.062 为 0 error / 62 warning）。
- **构建**：`:app:testDebugUnitTest :app:lintDebug :app:assembleDebug` 通过。
- **APK 体积**：本地 debug APK **49,189,343 字节**（约 49.19 MB / 46.91 MiB），比 1.062 的 49,160,671 字节增加 28,672 字节；未新增字体/依赖。
- **本地 APK 静态校验**：`aapt2 dump badging` 确认 `package name='com.douyin.extractor' versionCode='33' versionName='1.063'`、`application-label:'Omni'`、`minSdk 24`、`targetSdk 34`；SHA-256 `54b196e82bf975ca20855bc96fecfe90873ad370c15e278d0126aee7f5f5765b`；本地 debug 证书 SHA-256 `6db5d44d0c4ba6bc92be4e8ace4b434b51f7e8623d13c54e9a48c6a817dc8750`。
- **GitHub Actions 发布**：`Android APK` run #63 成功（2m 33s），发布 `v1.063` 并刷新 `android-debug` 预发布；CI APK **49,189,343 字节**（与本地 clean build 一致），SHA-256 `b893da64417ea4fc6922c157322b257ccfab417da9dfda7648f7bf1b16db3b7c`，证书 SHA-256 `126a0112ccf6f5c8fb931b6bb993fa8375bda4fb0ee119cae288d7932daf917b`；`aapt2` 确认 `package name='com.douyin.extractor' versionCode='33' versionName='1.063'`、`application-label:'Omni'`、`minSdk 24`、`targetSdk 34`；资产 `https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.063/douyin-image-extractor-1.063.apk`。

## 6. 验证边界与已知限制

- 当前环境无 Android 模拟器/真机，未执行设备端仪器测试；页面可见性通过源码断言、编译、Lint 与纯 Java 单测验证，未做真机截图核对。
- 评论抓取、短链跟随、Reddit 嵌套 JSON、JSON-LD/DOM 抽取与模型回退均由 `MockHttpServer` 单测验证，未在本环境对真实 B 站/Reddit/网页做联网回归；平台页面结构、登录墙或风控变化可能影响线上结果。
- 抖音评论接口需要平台签名、X 评论不在公开接口中，本工具不绕过访问控制；仅处理公开可访问内容并建议控制抓取频率。
- 下个版本接入独立文字分析大模型时只需实现 `TextAnalysisBackend` 并在应用启动时注册；模型返回需符合 `TextAnalysisContract.outputSchema()`，解析失败会自动回退离线规则。
