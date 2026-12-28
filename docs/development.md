# BILI 开发指南（面向开发者与 AI 协作者）

本文件面向所有希望阅读、修改、测试或协助开发 BILI 的贡献者——既包括人类开发者，也包括 AI 编程助手。它说明如何搭建环境、理解代码结构、修改功能、运行测试与提交改动。

除本文件外，建议同时阅读：

- 参与流程、PR 规范与行为边界：[CONTRIBUTING.md](../CONTRIBUTING.md)
- 仓库级 AI/协作规则：[AGENTS.md](../AGENTS.md)
- 项目介绍与功能：[README.md](../README.md)

## 目录

- [仓库与入口](#仓库与入口)
- [快速开始与环境配置](#快速开始与环境配置)
- [构建、运行与版本标识](#构建运行与版本标识)
- [项目架构与代码地图](#项目架构与代码地图)
- [本地数据与 Profile 隔离](#本地数据与-profile-隔离)
- [测试体系](#测试体系)
- [核心设计约定](#核心设计约定)
- [常见开发任务](#常见开发任务)
- [服务端工具](#服务端工具)
- [正式版签名与发布](#正式版签名与发布)
- [跨环境协作与 AI 助手工作流](#跨环境协作与-ai-助手工作流)
- [相关文档](#相关文档)

## 仓库与入口

- **项目定位**：免费、非官方、开源的哔哩哔哩 Android TV 客户端，与哔哩哔哩及相关权利方无隶属、授权或背书关系，不包含付费、破解、下载或越权访问功能。
- **公开仓库**：`Yaronluo/BILI-For-Android-TV`（源代码与 APK Release 统一托管，Apache License 2.0）。
- **主要语言与框架**：Kotlin、Jetpack Compose、AndroidX Media3（ExoPlayer）、OkHttp、Coil、DataStore、ZXing、Brotli。
- **应用包名**：
  - 正式版：`com.bili.tv`
  - Beta：`com.bili.tv.beta`（使用各构建机的 debug 签名，R8 混淆与资源压缩配置与正式版一致）
  - Debug：`com.bili.tv.debug`
- **最低支持系统**：Android 6.0（API 23）；构建版本、SDK 与依赖版本一律以 `app/build.gradle.kts`、根 `build.gradle.kts` 与 `gradle/` 配置为准。

### 顶层目录

| 路径 | 说明 |
| :--- | :--- |
| `app/` | Android 应用模块：主代码、资源、单元测试与设备测试 |
| `baselineprofile/` | 启动与帧率基线配置（Benchmark Macro / Baseline Profile 生成器） |
| `buildSrc/` | 自定义 Gradle 构建逻辑（`compilePlaybackSurface` 等） |
| `scripts/` | 跨平台检查脚本与 Windows 构建/签名脚本 |
| `docs/` | 开发指南、诊断/统计说明与首页推荐规则 |
| `tools/diagnostic-service/` | 完整诊断包接收、存储与管理服务（Node.js） |
| `tools/telemetry-service/` | 使用统计、质量摘要与问题管理控制台（Python） |
| `.github/` | Issue 表单与 Pull Request 模板 |
| `gradle/`、`gradlew`、`gradlew.bat` | 仓库 Gradle Wrapper |

## 快速开始与环境配置

### 必备环境

1. **JDK 17**：将 `JAVA_HOME` 指向 JDK 17 安装目录，运行 `java -version` 确认。不要依赖自动选到的其他 Java 大版本。
2. **Android SDK**：安装与 `compileSdk` 对应的 SDK Platform、Build Tools 与 Platform Tools，并接受 SDK 许可。通过环境变量 `ANDROID_HOME` / `ANDROID_SDK_ROOT` 或本机未提交的 `local.properties`（`sdk.dir=...`）指定路径。
3. **Android TV 模拟器或设备（运行 `androidTest` 时需要）**：建议使用 API 34 的 Android TV x86/arm64 模拟器；`adb` 位于 SDK 的 `platform-tools/` 下。设备测试媒体夹具（`app/src/androidTest/assets/`）已直接随仓库提供，无需额外配置 Git LFS。

克隆仓库：

```sh
git clone https://github.com/Yaronluo/BILI-For-Android-TV.git
```

### 不提交到仓库的内容

`local.properties`、SDK/JDK 路径、AVD、签名密钥、`.env`、Cookie/Token、APK/AAB、构建缓存与临时截图均不得提交；`.gitignore` 已忽略常见产物。

## 构建、运行与版本标识

### 统一检查入口

Windows、macOS、Linux 与云端使用相同的 Gradle 任务：

```powershell
# Windows，在仓库根目录运行
.\scripts\verify.ps1
```

```sh
# macOS / Linux / 云端，在仓库根目录运行
bash scripts/verify.sh
```

脚本先校验 JDK 17，再执行：

```sh
./gradlew :app:testDebugUnitTest :app:lintBeta :app:assembleBeta --console=plain --no-configuration-cache
```

直接运行 Gradle 命令（Windows 使用 `gradlew.bat`）：

- 仅构建 Beta：`./gradlew :app:assembleBeta --console=plain --no-configuration-cache`（Windows 也可用 `.\scripts\build-beta.ps1`）
- 构建 Debug 与测试 APK：`./gradlew :app:assembleDebug :app:assembleDebugAndroidTest --console=plain --no-configuration-cache`
- 单独运行单元测试：`./gradlew :app:testDebugUnitTest --console=plain --no-configuration-cache`

> 说明：`gradle.properties` 中关闭了 Gradle configuration cache（`org.gradle.configuration-cache=false`），因为 `DIAGNOSTIC_BUILD_ID` 在配置阶段读取 Git HEAD 并计算源码指纹。若遇到 Gradle daemon 被旧构建占用导致文件锁报错，可先在空白目录或无并发构建时重试。

### 产物路径与安装

| 渠道 | APK 路径 | 包名 |
| :--- | :--- | :--- |
| Release（未签名 Gradle 产物） | `app/build/outputs/apk/release/app-release-unsigned.apk` | `com.bili.tv` |
| Beta | `app/build/outputs/apk/beta/app-beta.apk` | `com.bili.tv.beta` |
| Debug | `app/build/outputs/apk/debug/app-debug.apk` | `com.bili.tv.debug` |
| 设备测试 APK | `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk` | `com.bili.tv.debug.test` |

安装与启动（替换设备序列号，多设备时必须带 `-s`）：

```sh
adb devices -l
adb -s <设备序列号> install -r app/build/outputs/apk/beta/app-beta.apk
adb -s <设备序列号> shell am start -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER -n com.bili.tv.beta/com.bili.tv.MainActivity
```

Beta 使用本机构建机的 debug 签名，不同电脑生成的 Beta 可能因签名不一致报 `INSTALL_FAILED_UPDATE_INCOMPATIBLE`；不要为了覆盖安装修改正式版签名，测试时可卸载旧 Beta（会清除应用数据）或统一使用同一测试签名。

### 版本与构建标识

- 版本号在 `app/build.gradle.kts` 的 `defaultConfig` 中维护（`versionCode` / `versionName`）。修改后需同步更新 `app/src/test/java/com/bili/tv/BuildConfigVersionTest.kt`，否则单元测试会失败。
- `BuildConfig.DIAGNOSTIC_BUILD_ID` 在 Gradle 配置阶段生成，格式为 `<git HEAD>-<源码指纹>`，指纹覆盖 `app/src` 与 `app/build.gradle.kts`。发布或排查问题时可通过该标识确认安装包对应的源码范围（前提是工作区与提交一致）。
- `LICENSE`、`NOTICE` 与开源声明受 `LicenseMetadataTest` 与 `NoticeTextTest` 守护，修改相关文案时需同步维持测试通过。
- 首次运行须知版本在 `data/FirstRunNoticeStore.kt`（`acknowledged_telemetry_v6`）；仅当数据收集或隐私告知发生实质变更时才提升版本，不随普通构建过期。

## 项目架构与代码地图

入口为 `BiliApplication`（初始化诊断、遥测、系统监控与全局 Coil 图片加载器）与单 Activity `MainActivity`（Compose 容器，`BiliApp`）。主代码位于 `app/src/main/java/com/bili/tv/`：

### `data/` — 接口、网络与本地存储

| 文件/分组 | 职责 |
| :--- | :--- |
| `BiliApiClient.kt`、`BiliApiFeedAndAccount.kt`、`BiliApiPgc.kt`、`BiliApiPlayback.kt`、`BiliApiFormatters.kt` | B 站 Web / App / 直播 / 搜索 / 番剧接口封装、WBI 签名、WBI 密钥缓存、游客 Cookie 获取与 SPI 兜底、JSON 解析与格式化。 |
| `BiliHttpClient.kt`、`TimeoutDns.kt`、`ApiNetworkGate.kt` | 统一 OkHttp 客户端（含超时、取消、连接驱逐、诊断拦截器与事件监听器）、DNS 超时控制与 API 主机 DNS 失败短时熔断。 |
| `BiliAuthStore.kt` | 多账号会话存储（`bili_account_session`），按 `mid` 去重，管理当前账号与访客切换。 |
| `BiliSettingsStore.kt`、`PlaybackPreferences.kt` | DataStore（`bili_global_settings_datastore`）持久化全局设置、播放画质/音轨/字幕/弹幕/缓存限制等偏好，并处理旧版设置迁移。 |
| `BiliSearchHistoryStore.kt`、`FirstRunNoticeStore.kt` | 本地搜索历史（`bili_search_history`）与使用须知确认状态（`bili_first_run_notice`）。 |
| `BiliPlaybackProgressStore.kt`、`PlaybackSyncRepository.kt`、`PlaybackHistorySync.kt` | 按 Profile 保存本地播放进度；云端同步出箱队列（`bili_playback_progress` / `bili_playback_sync`）与合并策略。 |
| `AccountLibraryRepository.kt`、`FollowedBangumiRepository.kt`、`WatchLaterRepository.kt` | 账号维度的共享预览缓存（历史、追番、追剧、稍后再看、收藏夹、关注 UP），以 `sessionRevision` 隔离账号切换。 |
| `LiveDanmakuClient.kt`、`BiliDanmakuProto.kt`、`DanmakuWindow.kt`、`DanmakuWindowStore.kt`、`DanmakuResponse.kt` | 直播间 WebSocket 弹幕连接、zlib/Brotli 二进制包解压与解析、弹幕窗口缓存与响应校验。 |
| `AppUpdateChecker.kt`、`AppUpdateInstaller.kt`、`DeviceNetworkInfoProvider.kt`、`TvRefreshPolicy.kt`、`PopularCatalog.kt`、`PgcWebBanner.kt`、`ExternalActivity.kt` | GitHub Releases 更新检查与安装器、网络/显示刷新率信息、热门目录与番剧横幅辅助逻辑。 |

### `player/` — 播放器、弹幕与恢复策略

| 文件/分组 | 职责 |
| :--- | :--- |
| `PlayerScreen.kt`、`PlayerControlBar.kt`、`PlayerPanels.kt`、`PlayerErrorPanel.kt`、`PlayerPlaybackSupport.kt` | 点播/直播统一播放页：Media3 `ExoPlayer` 绑定、控制栏、画质/音轨/字幕/选集面板、错误面板与遥控器焦点。 |
| `PlaybackRecoveryPolicy.kt`、`PlaybackNetworkRecovery.kt`、`PlaybackLifecycleSession.kt`、`PlaybackBufferBudget.kt`、`PlaybackTail.kt`、`PlaybackSourceFreshness.kt` | 播放故障分类与有界自动恢复（切换备用线路、刷新取址、兼容 MP4 回退、降画质）、窗口前后台生命周期会话、缓冲预算与片尾处理。 |
| `PlaybackFailureDiagnostics.kt`、`PlaybackRenderersFactory.kt`、`PlaybackScreenOn.kt`、`PlaybackDuration.kt`、`PlaybackSpeedSubtitleSupport.kt`、`SubtitleTrackValidation.kt` | 上游 HTTP 拒绝与故障摘要字段、渲染器/MediaCodec 工厂配置、常亮控制、字幕轨道校验与倍速支持检测。 |
| `DanmakuRenderView.kt`、`DanmakuClock.kt`、`DanmakuSpecial.kt`、`DanmakuTextCache.kt`、`LiveDanmakuPlacement.kt` | 自定义 Canvas 弹幕渲染、滚动/顶部/底部/彩色/特殊弹幕、后台排版与绘制统计、有界文本测量缓存。 |

### `diagnostics/` — 本地诊断与手动上传

| 文件/分组 | 职责 |
| :--- | :--- |
| `DiagnosticLogger.kt`、`DiagnosticStore.kt` | 有界异步写入队列（512 等待任务）、按会话分片日志、轮转清理、崩溃/异常退出/问题复现记录、ZIP 导出与最近 5 条异常摘要 `incidents-recent.txt`。 |
| `DiagnosticPrivacy.kt`、`DiagnosticNetworkInterceptor.kt`、`DiagnosticNetworkListener.kt`、`DiagnosticImageListener.kt`、`DiagnosticPlayerListener.kt`、`DiagnosticSystemMonitor.kt` | 统一脱敏规则（字段/请求头/正文）、网络与媒体阶段耗时/错误证据、图片解码异常、播放器指标、主线程停顿与系统资源采样。 |
| `DiagnosticIncident.kt`、`DiagnosticTrace.kt`、`DiagnosticMediaFields.kt`、`DiagnosticMetrics.kt`、`DiagnosticResult.kt`、`DiagnosticSettings.kt` | 异常分类文案、会话/页面/操作/焦点追踪上下文、媒体字段白名单与统计直方图。 |
| `DiagnosticUploader.kt`、`DiagnosticUploads.kt`、`DiagnosticUploadSession.kt`、`UploadAdmission.kt`、`DiagnosticDownloadServer.kt` | 手动确认后的完整诊断包上传（前台切换页面继续、离开前台停止、不自动重传）、冷却记录与局域网扫码下载临时 HTTP 服务。 |
| `DiagnosticDialog.kt`、`DiagnosticFocus.kt`、`DiagnosticUi.kt` | 诊断专用弹窗、焦点/窗口诊断钩子与 UI 预览辅助。 |

### `telemetry/` — 自动使用统计与质量摘要

- `Telemetry.kt`、`TelemetryQueue.kt`、`TelemetryBackoff.kt`、`HeartbeatSchedule.kt`：基于须知确认（v6）的自动统计与在线心跳；入队文件位于 `noBackupFilesDir/telemetry`，失败退避与 `Retry-After`；只包含白名单字段。
- `PlaybackQuality.kt`、`PlaybackErrorInfo.kt`、`PlaybackRecoveryEvidence.kt`、`TelemetryDimensions.kt`：播放完成质量计数、播放错误技术摘要（错误码、异常类、最多 6 行精简调用栈、HTTP 状态等）与恢复观察。

详细字段与口径见 [统计与质量摘要说明](telemetry.md)；完整诊断打包与上传见 [诊断说明](diagnostics.md)。

### `ui/` — 页面、导航、主题与组件

- `BiliApp.kt`：应用根组合、手写路由栈 `Route`（`Home` / `Search` / `Live` / `Dynamic` / `Mine` / `Settings` / `FollowedCreators` / `PgcIndex` / `FavoriteCollection` / `Creator` / `Detail` / `Player`）与 `RootDestination` 根导航、首次须知、更新提示、会话切换。
- `navigation/SideNavigation.kt`：电视侧边导航与头像账号切换入口。
- `screens/`：`HomeScreen`（推荐/热门/番剧/影视与悬浮标签）、`PersonalDashboard` 与 `Dashboard*`（主页横幅推荐、继续播放、关注/收藏栏目）、`PopularScreen`、`PgcIndexScreen`、`DetailScreen`、`SearchScreen` / `SearchIme`、`LiveScreen`、`DynamicScreen`、`MineScreen` / `MineComponents`、`CreatorProfileScreen`、`FollowedCreatorsScreen`、`SettingsScreen`、`DiagnosticLogContent`。
- `components/`：`TvComponents`、`FocusRequestSupport`（`requestFocusConfirmed`）、`StableFocusRow`、`PagingSupport`、`AsyncContentFrames`、`VideoCoverImage`、`QrCode`、`AppUpdateDialog` 等共用焦点与列表组件。
- `theme/BiliTheme.kt`、`TvUiScale.kt`、`BackNavigationSupport.kt`、`ProtectedLruCache.kt`、`AppInfo.kt`：主题与紧凑布局、返回栈辅助、LRU 缓存与开源/版权文案常量。

### `buildSrc/` 与 `app/src/playbackSurface/`

- `compilePlaybackSurface` 任务在编译期用最小 stub 编译 `app/src/playbackSurface/java/com/bili/tv/player/PlaybackSurface.java`：在 `SurfaceView` 销毁 surface 前先触发回调释放播放器，避免主线程阻塞；相关释放顺序验证见 `PlaybackReleaseDeviceTest`。

## 本地数据与 Profile 隔离

- **Profile 命名规则**：`resolvePlaybackProfile` 以稳定 `mid` 命名空间区分账号（如 `account:<mid>`）与访客（`guest`）；切换账号必须递增 `sessionRevision` 并使相关缓存失效。
- **偏好与数据位置**（均在应用私有目录，不参与系统云备份，`AndroidManifest` 已关闭 `allowBackup`）：
  - 账号会话：`SharedPreferences("bili_account_session")`
  - 全局设置：DataStore `bili_global_settings_datastore`（含旧版设置迁移逻辑）
  - 本地播放进度 / 云同步出箱：`bili_playback_progress`、`bili_playback_sync`
  - 搜索历史：`bili_search_history`
  - 首页栏目与轮播状态：`bili_dashboard`（`guest` 与 `account:<mid>` 两套 profile）
  - 首次须知确认：`bili_first_run_notice`
  - 封面缓存：`cacheDir/cover_image_cache`（Coil 软件位图解码、有界内存/磁盘缓存）
  - 诊断日志：`filesDir/diagnostics`；导出与上传临时文件在 `cacheDir/diagnostic-exports`、`cacheDir/diagnostic-upload-active`；上传冷却在 `noBackupFilesDir/diagnostic-upload-after`
  - 遥测队列：`noBackupFilesDir/telemetry`
- **账号与访客隔离要求**：账号的观看历史、收藏、追番、进度、搜索历史与偏好不得泄漏到访客命名空间；账号切换后旧协程结果不得回写新会话（见 `AccountLibraryRepository.startSession`、`PgcPlaybackState` 与各页面 `sessionRevision` 守卫）。

## 测试体系

### 1. JVM 单元测试（`app/src/test`）

- 运行：`./gradlew :app:testDebugUnitTest --console=plain --no-configuration-cache`
- 特点：不依赖设备与真实网络（使用 MockWebServer、夹具 JSON、假时钟/假回调），覆盖接口解析、WBI/游客 Cookie、账号隔离、播放恢复策略、缓冲预算、弹幕协议、诊断隐私脱敏、焦点与配置校验（`BuildConfigVersionTest`、`LicenseMetadataTest`、`NoticeTextTest`）。
- 新增/修改纯逻辑、协议解析或状态机时，应当补充对应单元测试；修复缺陷时优先先写能复现问题的测试。

### 2. 设备 / 仪器测试（`app/src/androidTest`）

- 准备：
  ```sh
  ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest --console=plain --no-configuration-cache
  adb -s <设备序列号> install -r app/build/outputs/apk/debug/app-debug.apk
  adb -s <设备序列号> install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
  ```
- 统一使用自定义 Runner `com.bili.tv.BiliTestRunner`：
  ```sh
  adb -s <设备序列号> shell am instrument -w \
    -e class <测试类或方法全名> \
    com.bili.tv.debug.test/com.bili.tv.BiliTestRunner
  ```
- **遥测隔离**：`BiliTestRunner` 在首个 Activity 启动前把遥测队列切到每个测试进程独立的缓存目录，并拦截自动事件与心跳请求；测试异常不会留在正常 Debug 队列等待下次启动上传。完整日志上传测试需显式传入 `-e diagnosticLiveUpload true`，遥测真实上报测试需显式传入 `-e telemetryLivePlaybackError true`。不要绕过该 Runner 运行测试。
- **常用专项分类**：
  - 播放恢复与网络：`PlaybackNetworkRecoveryDeviceTest`、`PlaybackFailureClassificationDeviceTest`、`PlaybackFailureDiagnosticsDeviceTest`、`PlaybackLifecycleSessionDeviceTest`、`PlaybackCodecRecoveryDeviceTest`、`PlaybackReleaseDeviceTest`、`PlaybackBufferBudgetDeviceTest`、`PlaybackTailDeviceTest`、`LivePlaybackRouteDeviceTest`
  - 弱网与网络门控：`WeakNetworkDeviceTest`、`WeakMediaNetworkDeviceTest`、`ApiNetworkGateTest`（单测）
  - 弹幕：`DanmakuPlaybackDeviceTest`、`DanmakuHighQualityDeviceTest`、`DanmakuTextCacheDeviceTest`、`LiveDanmakuPlaybackDeviceTest`、`LiveDanmakuNetworkDeviceTest`
  - 首页/焦点/导航/设置：`HomeFloatingTabsDeviceTest`、`HomeCompactSectionLayoutDeviceTest`、`DashboardDeviceTest`、`DashboardBannerPreloadDeviceTest`、`DashboardBannerRetryDeviceTest`、`DashboardRecommendationsDeviceTest`、`SettingsFocusNavigationDeviceTest`、`FirstRunNoticeDeviceTest`、`PlayerControlFocusDeviceTest`
  - 诊断与遥测：`DiagnosticDeviceTest`、`DiagnosticAppFocusDeviceTest`、`TelemetryDeviceTest`、`TelemetryEvidenceCompatibilityDeviceTest`、`InstrumentationTelemetryIsolationDeviceTest`、`AdmissionDeviceTest`
- **测试边界**：
  - 自动化设备测试默认只在模拟器执行；模拟器通过不能证明实体电视的 4K、HDR、杜比、特定厂商解码器或 API 23/Sony 原机表现。
  - `PlaybackTestErrors` 仅在测试中停止真实播放器并注入错误回调，不代表复现厂商解码器或线上 CDN 故障。
  - 播放器/弱网/诊断测试使用的本地代理、HTTP 夹具与故障注入不会修改系统网络；结束后恢复客户端并关闭代理。
  - 部分设备测试依赖模拟器状态（如首页横幅元数据缓存 `cache/dashboard-season-metadata-v2.bin` 或相连设备状态）；失败时先排查缓存/残留进程/时序，再判断是否为真实回归。
- 关键专项的具体命令示例与夹具说明保留在下方“专项测试命令”。

#### 专项测试命令

弱网超时恢复专项（真实接口需要公开首页/直播接口与非会员片源）：

```sh
adb -s <设备序列号> shell am instrument -w \
  -e class com.bili.tv.ui.screens.WeakNetworkDeviceTest,com.bili.tv.ui.screens.WeakMediaNetworkDeviceTest \
  com.bili.tv.debug.test/com.bili.tv.BiliTestRunner
```

`PlaybackNetworkRecoveryDeviceTest`（503/567 与 HTTP 403 有界恢复、单一音频备用线路、后台返回恢复等，进程内 HTTP 夹具，不依赖公网）：

```sh
adb -s <模拟器序列号> shell am instrument -w \
  -e class com.bili.tv.player.PlaybackNetworkRecoveryDeviceTest \
  com.bili.tv.debug.test/com.bili.tv.BiliTestRunner
```

`LivePlaybackRouteDeviceTest`（HLS 503 后切 FLV、刷新取址避开失败线路、画质面板焦点，全部请求进程内拦截）：

```sh
adb -s <模拟器序列号> shell am instrument -w \
  -e class com.bili.tv.player.LivePlaybackRouteDeviceTest \
  com.bili.tv.debug.test/com.bili.tv.BiliTestRunner
```

`app/src/androidTest/assets/live-fallback.flv` 由同目录 `duration-tail.mp4` 无重新编码循环封装生成，随源码提供，运行测试不要求本机安装 FFmpeg。

### 3. 服务端工具测试

```sh
# 诊断接收服务（Node.js 22.16+，无额外 npm 依赖）
cd tools/diagnostic-service
node --test

# 统计与管理控制台服务（Python 3.10+ 标准库）
cd tools/telemetry-service
python3 -m unittest -v test_server test_auth test_governance
node --test test_playback_evidence.cjs test_report_format.cjs
```

## 核心设计约定

### 1. TV 遥控器与焦点

- Android TV 以方向键（`DPAD_*`）、确认键（`KEYCODE_DPAD_CENTER` / Enter）和返回键（`BACK`）为主要操作方式，触屏不是主要交互。
- 请求焦点统一使用 `requestFocusConfirmed(requester, isFocused)`（`ui/components/FocusRequestSupport.kt`），它会在多帧内确认焦点实际落点，而不是把 `requestFocus()` 未抛异常当作成功。
- 修改列表、网格、弹窗或返回逻辑时，检查：
  - 焦点高亮是否可见、是否被侧边栏或弹窗拦截/逃逸；
  - 进入详情/播放后返回时，焦点是否恢复到原卡片，列表滚动位置是否保留；
  - 加载中、空结果、加载失败与重试按钮是否可被遥控器到达；
  - 顶部悬浮标签/横幅隐藏与恢复逻辑（`HomeScreen`、`PersonalDashboard`、`SideNavigation`）。
- 页面路由采用手写 `backStack`（`BiliApp.kt`），不是 Navigation Compose；新增页面需同步处理 `Route` 定义、返回键消费、根导航映射与恢复焦点。`BackHandler` 与对话框关闭优先级应保持“先关弹层，再返回上一页”。

### 2. 播放器与生命周期

- 播放器随窗口生命周期释放：API 24+ 在 `ON_STOP`、API 23 在 `ON_PAUSE` 先释放 `ExoPlayer` 引擎，再清理 `PlayerView`；回到启动阶段时重建播放器，点播保留进度与播放/暂停意图，直播回到默认实时位置。后台不启动新媒体引擎、缓冲恢复或播放器轮询。
- 播放故障恢复必须是有界、可观测的（`PlaybackRecoveryPolicy.kt`、`PlaybackNetworkRecovery.kt`、`PlaybackBufferBudget.kt`）：按备用线路 → 刷新取址 → 兼容 MP4 回退 → 降画质的受控路径推进，耗尽预算后进入显式错误面板等待用户重试，不在后台无限重试。
- 不要通过放大超时值、改用 `TextureView` 等方式掩盖 Surface 生命周期或解码器问题；只有明确带 `TIMEOUT_OPERATION_DETACH_SURFACE` 的 1003 可与 1004 共用一次重建预算。
- 修改播放逻辑后建议运行相关模拟器专项（如 `PlaybackLifecycleSessionDeviceTest`、`PlaybackCodecRecoveryDeviceTest`、`PlaybackNetworkRecoveryDeviceTest`、`LivePlaybackRouteDeviceTest`），并注意保留实体电视复测边界。

### 3. 账号与多 Profile 隔离

- 所有按账号隔离的本地数据与缓存必须使用当前 profile 命名空间（`guest` 或 `account:<mid>`），不得使用全局无前缀键存储新偏好（旧键迁移由 `PlaybackPreferences`/`BiliSettingsStore` 处理）。
- 账号/访客切换递增 `sessionRevision`；协程读取结果返回时须校验会话仍一致，避免旧请求覆盖新账号状态。
- 仪表盘/首页状态在切换账号或重新登录时调用对应 `reset(...)`，清空上一账号的推荐理由与私人数据。

### 4. 隐私、遥测与诊断

- **自动使用统计与质量摘要**：确认当前使用须知（v6）后启用，当前无关闭入口；只允许 `Telemetry.kt` 白名单字段（随机安装 ID、版本渠道、设备信息、播放计数/错误技术摘要等），不上传账号、Cookie、Token、搜索词、观看历史、视频标题/ID 或播放地址。
- **完整诊断日志**：只在用户于“设置 → 问题反馈”手动确认后上传，或通过“手机扫码下载”获取；**禁止恢复自动上传**。应用离开前台时停止上传，不自动重传。
- **脱敏边界**：诊断字段、响应头与文本在 `DiagnosticPrivacy.kt` 统一脱敏（Cookie、Token、Authorization、搜索词、账号标识、URL 等）；新增日志字段或证据文件前必须检查脱敏规则并补单测。4xx/5xx 错误正文最多 32 KiB 写入 `evidence/http-error-*.txt`，成功响应正文不保留。
- **最近异常摘要**：`DiagnosticLogger.incident(...)` 保留最近 5 条脱敏异常（`incidents-recent.txt`），用于问题反馈页提示与上传确认弹窗，不包含完整堆栈。
- **设计说明**：详见 [诊断说明](diagnostics.md) 与 [统计说明](telemetry.md)。

### 5. 首页横幅与推荐

- 首页大横幅（6 张）由 `DashboardBannerLoader.kt`、`DashboardRecommendations.kt`、`DashboardMetadataStore.kt`（v2 缓存）与 `PersonalDashboard.kt` 协作生成：按本地历史与追番信号个性化 + 公共新番发现补位；动画、纪录片等分门类匹配；详情解析失败保留官方横图。
- 规则、名额分配、理由文案与验收边界见 [首页大横幅推荐规则](dashboard-recommendations.md)。

## 常见开发任务

### 修改页面或交互

1. 定位对应 `ui/screens/*` 或 `ui/components/*`，检查相邻的单元测试（`app/src/test/.../ui/...`）与设备测试（`app/src/androidTest/.../ui/...`）。
2. 保持遥控器焦点路径与返回恢复语义；如修改了导航或列表结构，补充/更新对应焦点测试。
3. 运行 `./scripts/verify.ps1`（或 `bash scripts/verify.sh`）；涉及焦点/播放时在模拟器运行对应设备测试。

### 修复播放问题

1. 先根据日志（`DiagnosticLogger` / `设置 → 问题反馈`）确认错误码、HTTP 状态、媒体格式、恢复观察与源地址年龄，而非凭空猜测接口故障。
2. 检查 `PlayerScreen.kt`、`PlaybackRecoveryPolicy.kt`、`PlaybackNetworkRecovery.kt` 与 `PlaybackLifecycleSession.kt`；通过可复现的夹具测试验证边界。
3. 不要通过放宽错误处理或隐藏失败状态来“修复”问题；保持恢复预算与用户显式重试能力。

### 新增或修改诊断/遥测字段

1. 检查 `DiagnosticPrivacy.kt` 是否覆盖新字段/头名称，并补充 `DiagnosticPrivacyTest` / `DiagnosticNetworkInterceptorTest` / `PlaybackFailureDiagnosticsTest`。
2. 若是完整诊断字段，确认 `DiagnosticLogger` 截断上限与 `DiagnosticStore` 证据清理逻辑；若是自动遥测字段，确认 `Telemetry` 白名单与 `docs/telemetry.md` 同步。
3. 涉及使用须知文案或收集范围变化时，同步 `FirstRunNoticeStore` 版本与 `FirstRunNoticeDeviceTest`。

### 修改依赖、版本或签名配置

- 依赖与新版本要求以 `app/build.gradle.kts`、`gradle/wrapper/gradle-wrapper.properties` 为准；修改构建工具版本时同步更新本文件的“快速开始与环境配置”说明。
- 提升应用版本时同步更新 `app/build.gradle.kts` 与 `BuildConfigVersionTest.kt`；发布前按“正式版签名与发布”重新构建并保存 `mapping.txt`。

## 服务端工具

仓库内包含两套可选的自建后端源码，官方安装包默认使用 `stats.yaronluo.com`。从源码自行构建时，可通过 `-PdiagnosticUploadUrl=` 覆盖或置空诊断上传地址；若需切换或关闭自动统计与心跳，请同步调整 `app/build.gradle.kts` 中的 `TELEMETRY_URL` 与 `TELEMETRY_HEARTBEAT_URL`。自建部署、环境变量、数据保留与 API 细节见对应文档：

- **诊断接收服务**（`tools/diagnostic-service`）：Node.js 22.16+，使用内置 `node:sqlite`；默认监听 `127.0.0.1:8787`，接收 `POST /api/reports`，管理凭证通过环境变量或只读文件注入。详见 [诊断说明](diagnostics.md)。
- **统计与管理控制台**（`tools/telemetry-service`）：Python 3.10+ 标准库 + SQLite；公网入口提供 `/health`、`/v1/events`、`/v1/heartbeat`（可配置转发 `/api/reports`），管理端提供账号密码登录、播放质量、版本设备、问题报告与诊断包下载。详见 [统计说明](telemetry.md)。

两套服务均不提交运行数据、`admin-token`、`identity-salt`、数据库或管理员密码。

## 正式版签名与发布

- 构建正式版时使用自有签名文件，通过环境变量提供凭证：`BILI_RELEASE_KEYSTORE`、`BILI_RELEASE_KEY_ALIAS`、`BILI_RELEASE_STORE_PASSWORD`、`BILI_RELEASE_KEY_PASSWORD`。不要把密码或密钥写入仓库、日志、脚本或聊天。
- Windows 入口脚本为 `scripts/build-release.ps1`，依次执行：`:app:clean`、`:app:testDebugUnitTest`、`:app:lintRelease`、`:app:assembleRelease`、`zipalign`、`apksigner sign`、`apksigner verify --min-sdk-version 23`，并输出 `release/BILI-<versionName>.apk` 与 `.sha256`。
- macOS/Linux 可按脚本中相同步骤执行 Gradle 任务并用 Android SDK 的 `zipalign` / `apksigner` 签名。
- 发布时保留对应构建的 `app/build/outputs/mapping/release/mapping.txt` 与 APK 的 SHA-256；正式版本号与已发布历史需保持单调递增，升级必须使用同一签名证书。

## 跨环境协作与 AI 助手工作流

### 面向所有人的约定

- 开始修改前先确认仓库根目录、当前分支、`git rev-parse HEAD`、`git status` 与所需工具；保留已有及无关改动。
- 改动聚焦单一主题；发现相关同类问题需要扩大范围时先与维护者沟通。
- 每次提交前检查 `git diff --check`；只暂存任务相关路径，避免提交本机配置、凭证、截图、日志、APK 或构建缓存。
- 验证结论按来源区分：**源码检查 / 构建与 Lint / 模拟器设备测试 / 实体电视验证**；缺失设备或签名条件时明确说明未验证项。
- 公开 Release 发布需维护者授权；不自动创建 Release、不自动推送公开分支。

### 给 AI 编程助手的建议阅读顺序与边界

1. 先读 `AGENTS.md`（简明规则）→ 本文件（完整架构与约定）→ 与任务相关的专项文档（如 `docs/diagnostics.md`、`docs/telemetry.md`、`docs/dashboard-recommendations.md`）。
2. 修改前用搜索/读取定位真实实现与对应测试，不凭记忆修改；历史对话与源码冲突时以当前仓库源码为准。
3. 修改应用代码后至少运行相关单元测试；按需运行 `:app:lintBeta` 与 `:app:assembleBeta`（或统一入口脚本）。纯文档改动检查链接、内容与 `git diff --check` 即可。
4. 自动化设备测试默认仅在模拟器执行；启动模拟器或操作页面验证时注意不影响用户当前数据（除非用户明确要求安装正式/测试包）。
5. 不执行未经授权的破坏性操作：不使用 `reset --hard`、`clean`、强制推送或改写历史；不泄露或打印签名密码、Token、Cookie 或真实播放地址。
6. 交付报告用中文说明：改了什么、验证结果（区分层级）、未完成项/限制、分支与提交（及是否已推送）。

### 常见问题排查

| 现象 | 排查方向 |
| :--- | :--- |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | Beta/Debug 在本机构建签名变化；卸载旧测试包或统一测试签名，不要改动正式版签名。 |
| `JDK 17 is required` | 检查 `JAVA_HOME` 与脚本 `scripts/resolve-java.ps1` / `scripts/verify.sh` 的版本检测。 |
| 播放器模拟器测试找不到首帧/缓存污染 | 清理应用缓存/数据或卸载重装（例如 `cache/dashboard-season-metadata-v2.bin`），并确认无旧进程占用；先区分模拟器环境问题与真实回归。 |
| 模拟器无法访问网络 | 检查主机网络、模拟器 DNS（如 `-dns-server`）与代理；应用不提供关闭自动统计的开关，测试请使用 `BiliTestRunner` 隔离。 |

## 相关文档

- [README](../README.md) — 项目介绍、功能、截图、隐私与自建服务器说明
- [CONTRIBUTING](../CONTRIBUTING.md) — 参与贡献流程、Issue/PR 规范与代码风格
- [AGENTS](../AGENTS.md) — 面向 AI 与协作者的简明规则
- [诊断说明](diagnostics.md) — 问题反馈、复现记录、诊断脱敏与诊断服务部署
- [统计与质量摘要](telemetry.md) — 自动统计字段、心跳、播放错误摘要与统计服务部署
- [首页大横幅推荐规则](dashboard-recommendations.md) — 首页 6 张横幅的选片、理由与加载行为
