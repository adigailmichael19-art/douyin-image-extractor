# GitHub 仓库改名交接单（给执行的 Agent）

## 目标

将 GitHub 仓库从 `adigailmichael19-art/douyin-image-extractor` 重命名为：

```
adigailmichael19-art/omnimedia-extractor
```

只改仓库名，**不要改** Android `applicationId`（`com.douyin.extractor`）、签名配置、Git 历史、标签或 Release 资产文件名。

## 当前状态

- 本地仓库：`/home/user/Doubao/chats/38453829667983106/douyin-image-extractor-2.0`
- 本地分支：`release/6.0`（初始 6.0 提交 `9e65db6` 已推送到远端 main 并触发 CI）
- 本地 `origin` 已指向 `https://github.com/adigailmichael19-art/omnimedia-extractor.git`
- 但实际 GitHub 远端**尚未改名**，所以当前 `origin` 暂时不可直接推送
- 最新 Release：`v6.0`，asset `douyin-image-extractor-6.0.apk`（344,134 字节，versionCode 21 / versionName 6.0）
- 本地 README、`android/README.md`、SECURITY、Issue 模板已按新仓库名写好链接
- 应用内 `UpdateChecker`、`MainActivity.REPO_URL`、`about_repo` 仍指向旧仓库 slug，这是有意保留，避免改名完成前检查更新 404

## 执行方式（任一）

### 方式 A：GitHub 网页

1. 打开 `https://github.com/adigailmichael19-art/douyin-image-extractor/settings`
2. Repository name 改为 `omnimedia-extractor`
3. 点击 Rename；GitHub 会自动保留提交历史、标签、Release，并重定向旧链接

### 方式 B：GitHub CLI（若已登录且有权限）

```bash
gh repo rename omnimedia-extractor \
  -R adigailmichael19-art/douyin-image-extractor --yes
```

## 改名后验证清单

- [ ] `gh repo view adigailmichael19-art/omnimedia-extractor` 可访问，仓库名正确
- [ ] 旧地址 `https://github.com/adigailmichael19-art/douyin-image-extractor` 自动 301 到新地址
- [ ] 标签与历史仍在：`git ls-remote --tags origin`、`git ls-remote origin main`
- [ ] `v6.0` Release 仍在，且以下两个地址可访问：
  - `https://github.com/adigailmichael19-art/omnimedia-extractor/releases/tag/v6.0`
  - `https://github.com/adigailmichael19-art/omnimedia-extractor/releases/download/v6.0/douyin-image-extractor-6.0.apk`
- [ ] 本地 `git remote -v` 显示新地址；`git fetch origin` 成功

## 改名后可选的代码同步（建议交给原开发 Agent 做）

如果要让应用内「检查更新」和关于页也指向新名：

1. `android/app/src/main/java/com/douyin/extractor/UpdateChecker.java` 中 API URL 改为 `repos/adigailmichael19-art/omnimedia-extractor/releases/latest`
2. `android/app/src/main/java/com/douyin/extractor/MainActivity.java` 的 `REPO_URL` 改为新地址
3. `android/app/src/main/res/values/strings.xml` 的 `about_repo` 改为 `adigailmichael19-art/omnimedia-extractor`
4. `MainActivityV2InstrumentedTest.java` 对应断言同步改为新 slug
5. 跑 JVM 单测与相关设备测试后，通过直接推送 main 触发 CI，发布新版本（例如 6.1）

## 禁止事项

- 不要提交签名文件、API Key、WeChat AppSecret 等密钥
- 不要重建或删除现有 Git 历史、标签和 `v6.0` Release
- 不要修改 `applicationId` 或签名配置
- 不需要、也不要调用 DSH

## 剩余本地未推送文档（改名后可用新地址正常 push）

- `docs/DELIVERY_REPORT.md`
- `CHANGELOG.md`
- `SECURITY.md`
- `.github/ISSUE_TEMPLATE/config.yml`
- `docs/screenshots/android-*.png`
