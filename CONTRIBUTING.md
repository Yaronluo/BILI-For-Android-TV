# 参与开发与贡献指南

感谢你关注 BILI · Android TV！本项目是非官方、免费开源的 Android TV 客户端，采用 [Apache License 2.0](LICENSE)。无论是问题反馈、文档改进、代码修复还是新功能建议，都很欢迎。

在提交 Issue 或 Pull Request 前，请先阅读本指南、[开发指南（面向开发者与 AI 协作者）](docs/development.md) 与 [AGENTS.md](AGENTS.md)。

## 行为准则与边界

- 本项目与哔哩哔哩及相关权利方不存在隶属、授权或背书关系，不包含付费、破解、下载或越权访问功能。请勿提交绕过官方权限、DRM 或破坏官方服务的改动。
- 保持尊重与建设性沟通；不要发布他人的账号凭证、Cookie、Token、未脱敏的日志或私人信息。
- 涉及安全或隐私问题（如凭证泄露、统计/诊断脱敏缺陷），请勿在公开 Issue 中粘贴敏感数据，请按照 [SECURITY.md](SECURITY.md) 通过 GitHub 私密安全渠道报告。

## 反馈问题

1. 先搜索 [Issues](https://github.com/Yaronluo/BILI-For-Android-TV/issues) 是否已有相同问题。
2. 提交时尽量提供：应用版本（设置 → 关于应用）、运行渠道（正式版 / Beta / Debug）、设备型号与 Android 版本、复现步骤、预期结果与实际结果。
3. 需要排查播放或界面故障时，可使用应用内“设置 → 问题反馈”记录并手动上传日志或手机扫码下载。上传前请确认内容不含账号 Cookie、Token、搜索词或播放地址。
4. 4K、HDR、杜比与特定电视芯片解码表现依赖实体电视，请注明测试设备；模拟器结果不能替代实体电视验证。

## 开发环境

- JDK 17（配置 `JAVA_HOME`）
- Android SDK（`compileSdk` 与构建工具以 `app/build.gradle.kts` 和 `gradle/` 配置为准；配置 `ANDROID_HOME` 或 `local.properties`）
- 仓库自带 Gradle Wrapper，无需安装全局 Gradle；设备测试媒体夹具已直接随源码提供，无需配置 Git LFS。

详细步骤、Beta 安装、模拟器专项测试与正式版签名说明见 [开发指南](docs/development.md)。

## 本地检查

提交代码前，请在仓库根目录运行统一检查入口：

```powershell
# Windows
.\scripts\verify.ps1
```

```sh
# macOS / Linux
bash scripts/verify.sh
```

该入口等价于 `:app:testDebugUnitTest :app:lintBeta :app:assembleBeta`（具体以 Gradle 与脚本配置为准）。根据改动范围：

- 纯文档变更：检查内容、链接和 `git diff --check` 即可。
- 界面或逻辑改动：补充或更新 `app/src/test` 单元测试，并执行完整检查。
- 播放器、弹幕、焦点或弱网改动：建议在 Android TV 模拟器运行相关 `app/src/androidTest` 专项测试；自动化设备测试默认只在模拟器上执行。
- 不要提交 APK、签名密钥、`.env`、`local.properties`、构建缓存、临时截图或包含私人数据的日志。

## 代码约定

- **遥控器优先**：Android TV 以方向键、确认键和返回键为主要交互。修改列表、弹窗或导航时，检查焦点可见性、返回后的焦点/滚动恢复，以及加载、空结果和失败状态。
- **播放器生命周期**：页面离开前台时先释放播放器再清理 `PlayerView`；返回时保留点播进度与播放/暂停意图，避免后台保活或自动无限重试。修改播放恢复逻辑时同步检查 `PlaybackNetworkRecoveryDeviceTest`、`PlaybackLifecycleSessionDeviceTest`、`PlaybackCodecRecoveryDeviceTest` 等相关测试。
- **账号与访客隔离**：账号和访客的本地进度、搜索历史和偏好必须分开存储；不要将账号信息缓存到访客命名空间。
- **隐私与遥测边界**：
  - 自动统计与质量摘要不使用账号、Cookie、Token、搜索词、观看历史或播放地址。
  - 完整诊断日志只在用户主动确认后上传，禁止恢复自动上传。
  - 诊断字段脱敏逻辑在 `com.bili.tv.diagnostics.DiagnosticPrivacy`；新增字段时先确认脱敏与边界测试。
  - 设备测试统一使用 `com.bili.tv.BiliTestRunner`，避免测试遥测写入正常队列或访问真实统计接口。
- **版本与发布标识**：修改应用版本号时同步更新 `app/build.gradle.kts` 与 `BuildConfigVersionTest`；`LICENSE`/`NOTICE` 变更需保持 `LicenseMetadataTest` 通过。
- **依赖与兼容风格**：遵循 Kotlin 官方代码风格；非必要不引入新依赖；不要写死本机路径、电视 IP、账号或签名文件。
- **文档同步**：修改对外行为、隐私说明、构建脚本或诊断字段时，同步更新 `README.md`、`docs/` 或 `AGENTS.md`。

## 提交 Pull Request

1. 从 `main` 创建独立分支，保持单个 PR 聚焦一个主题，避免混入无关格式化改动。
2. 提交前检查：
   - `git diff --check` 通过；
   - 相关单元测试或完整 `verify` 检查通过；
   - 如有界面/焦点改动，说明模拟器或实体设备验证结果与未覆盖项；
   - 不包含凭证、密钥、构建产物或私密日志。
3. PR 描述请写清问题背景、改动内容、验证方式（单元测试 / Lint / 构建 / 模拟器 / 实体电视）与风险或限制。
4. 提交贡献即表示你同意按 [Apache License 2.0](LICENSE) 授权该贡献，并同意保留 [NOTICE](NOTICE) 中的版权与归属声明。

## 相关文档

- [开发指南（面向开发者与 AI 协作者）](docs/development.md)
- [诊断说明](docs/diagnostics.md)
- [统计与质量摘要说明](docs/telemetry.md)
- [首页大横幅推荐规则](docs/dashboard-recommendations.md)
