# BILI · Android TV 开发与 AI 协作规则

本文件适用于整个仓库，供人类开发者与 AI 编程助手共同遵循。完整架构、环境配置、测试与排障说明见 [docs/development.md](docs/development.md)，参与流程与 PR 规范见 [CONTRIBUTING.md](CONTRIBUTING.md)。项目约定以仓库内文件和当前源码为准；需求与其他文档冲突时，以当前源码和明确的新需求为准。

## 项目与入口

- BILI 是非官方、免费、开源的哔哩哔哩 Android TV 客户端，使用 Kotlin、Jetpack Compose 与 AndroidX Media3；许可为 Apache License 2.0。
- 公开仓库：`Yaronluo/BILI-For-Android-TV`（源代码与 APK Release 统一托管）。操作远端前先核对 remote，避免误推目标仓库。
- 主要目录：`app/src/main`（应用代码）、`app/src/test`（JVM 单测）、`app/src/androidTest`（设备测试）、`baselineprofile`（基线配置）、`tools/`（诊断/统计服务端）、`docs/`（开发与设计文档）、`scripts/`（构建脚本）。
- 版本、SDK、依赖与小版本号要求以 Gradle 文件和脚本为准，不在本文件写死容易过期的数字。

## 环境与工具

- 各平台统一使用 JDK 17 与仓库 Gradle Wrapper（Windows `gradlew.bat`，macOS/Linux `./gradlew`）。
- 应用代码完整检查入口：Windows `scripts/verify.ps1`，macOS/Linux/云端 `bash scripts/verify.sh`（均执行 `:app:testDebugUnitTest :app:lintBeta :app:assembleBeta`）。
- 使用仓库相对路径，不写死盘符、用户名、SDK/JDK 路径、电视 IP 或模拟器名称。通过 `JAVA_HOME`、`ANDROID_HOME`/`ANDROID_SDK_ROOT` 或本机未提交的 `local.properties` 配置工具。
- 不能假定本机存在未跟踪脚本、个人技能、签名文件或之前使用过的设备；缺少环境时明确指出缺项，并继续能完成的源码工作。
- 开始修改前先确认仓库根目录、当前分支、HEAD、工作区状态和所需工具；保留已有及无关改动。

## 核心不变量（修改前必读）

- **TV 遥控器优先**：方向键、确认键和返回键是主要交互。修改列表、弹窗或导航时检查焦点可见性、焦点恢复与滚动恢复，以及加载、空结果和失败状态；请求焦点使用 `requestFocusConfirmed`（见 `ui/components/FocusRequestSupport.kt`）。
- **播放器生命周期**：离开前台时在 API 24+ 的 `ON_STOP` / API 23 的 `ON_PAUSE` 先释放播放器再清 `PlayerView`；返回时保留点播进度与播放/暂停意图，后台不保活不自动重试。自动恢复必须是有限的（备用线路 → 刷新取址 → 兼容 MP4 → 降画质 → 显式错误面板），不要通过放大超时或改用 `TextureView` 掩盖问题。
- **账号与访客隔离**：账号与访客数据按 profile（`account:<mid>` / `guest`）分开存储；切换会话递增 `sessionRevision` 并清理旧缓存，旧异步结果不得回写新账号。
- **隐私与遥测边界**：
  - 自动统计与质量摘要只使用白名单字段，不上传账号、Cookie、Token、搜索词、观看历史、视频标题/ID 或播放地址。
  - 完整诊断日志仅在用户于“设置 → 问题反馈”手动确认后上传，或扫码下载；禁止恢复自动上传。
  - 新增诊断字段/证据前检查 `com.bili.tv.diagnostics.DiagnosticPrivacy` 脱敏规则并补测试。
  - 设备测试统一使用 `com.bili.tv.BiliTestRunner`，保持遥测队列与本地拦截隔离；真实网络/真实上传需显式 instrumentation 参数。
- **配置与许可测试**：修改版本号时同步 `app/build.gradle.kts` 与 `BuildConfigVersionTest`；修改声明/许可文案时保持 `NoticeTextTest`、`LicenseMetadataTest` 通过。
- 详细架构、数据存储位置、测试列表与常见任务流程见 [docs/development.md](docs/development.md)。

## 修改与验证

- 改动保持聚焦；发现同类问题需扩大范围时，先说明范围、收益和影响并征得同意，不要默默扩大改动。
- 根据改动运行相关单元测试；应用代码改动运行 `:app:testDebugUnitTest`、`:app:lintBeta`、`:app:assembleBeta`（或统一 `verify` 脚本）；纯文档变更检查内容、相对链接与 `git diff --check` 即可。
- 自动化设备测试与交互验证默认只在模拟器执行；实体电视验证仅在明确要求时进行，且模拟器通过不能证明实体电视的 4K、HDR、杜比或特定解码器表现。
- 报告中区分：源码检查 / 构建与 Lint / 模拟器验证 / 实体电视验证；缺少设备或签名时明确说明未验证项。
- 运行设备测试前通过 `adb devices -l` 确认目标，多设备时指定 `-s`；不要误覆盖用户正在使用的模拟器/设备数据。

## 安全与 Git 规则

- 不提交登录 Cookie、Token、密码、签名密钥、`.env`、`local.properties`、APK/AAB、构建缓存、临时截图或包含私人信息的日志。
- 正式版签名密钥必须安全保管，同一应用升级使用同一签名证书；不要把密码或密钥写入仓库、命令输出、日志或发布说明。
- 未经明确授权不得使用 `reset --hard`、`clean` 或强制推送；只暂存本任务确认的路径，提交前检查暂存 diff 与 `git diff --check`。
- 不自动将本地分支推到其他远端；需要合并或推送时确认目标分支与远端。
- 发布公开 Release 需明确授权；只发布指定的 APK、校验值与发布说明。
- 交付用中文说明改了什么、验证结果、未完成项/限制，以及分支与提交状态；未推送时明确说明其他环境尚不能获取。

## 相关文档

- [docs/development.md](docs/development.md) — 完整开发指南（面向开发者与 AI）
- [CONTRIBUTING.md](CONTRIBUTING.md) — 贡献流程、Issue/PR 模板与代码约定
- [docs/diagnostics.md](docs/diagnostics.md) — 诊断、脱敏、上传与接收服务
- [docs/telemetry.md](docs/telemetry.md) — 自动统计、播放错误摘要与统计服务
- [docs/dashboard-recommendations.md](docs/dashboard-recommendations.md) — 首页横幅推荐规则
