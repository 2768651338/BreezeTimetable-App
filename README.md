# 晚风课表 Android

晚风课表（包名 `com.yunshu.timetable`）的原生 Android 客户端，使用 Kotlin、Jetpack Compose 和 Gradle 构建。应用提供课表与考试查看、课程编辑、教务导入、提醒、桌面小组件、日历/图片导出，以及账号、云端同步和分享相关功能。本文介绍 Android 工程的构建入口；仓库中的 `manifest.json` 是 uni-app/DCloud 相关元数据，不是此 Gradle 工程的构建入口。

## 工程结构

| 路径 | 用途 |
| --- | --- |
| `app/src/main/java/com/yunshu/time/` | Android 应用 Kotlin 源码；`ui/` 按课表、登录、教务、设置等功能组织，`data/` 含本地数据库、设置与网络访问，另有提醒、推送、小组件和导出代码。 |
| `app/src/main/assets/edu/` | 教务网页采集与课表导入使用的 JavaScript 资源。 |
| `app/src/main/res/` | Android 清单资源、主题、图标、桌面小组件布局与网络安全配置。 |
| `app/src/diagnostic/` | 诊断构建专用配置；可为诊断包指定 API 基址。 |
| `app/src/androidTest/` | Android 仪器测试源码。目前的 `GetuiBindingInstrumentation` 是依赖隔离 API 与真实个推 SDK 注册的专项验证，不是免配置的通用冒烟测试。 |
| `gradle/libs.versions.toml` | Gradle Version Catalog：插件与主要依赖版本。 |
| `docs/` | Android 功能接入、验证和交付记录。 |
| `signing/` | 本机签名与服务配置；目录由 `.gitignore` 排除，不应提交密钥或凭据。 |
| `uniCloud-alipay/` | 随仓库保留的 uniCloud 支付宝云函数，不属于 `:app` Android 模块。 |

Gradle 设置只包含 `:app` 模块。应用入口为 `MainActivity`；`YunshuTimeApp` 负责应用级初始化，依赖注入使用 Hilt。主要 UI 使用 Compose；网络层使用 Retrofit/OkHttp，偏好设置使用 Preferences DataStore，本地课表数据使用 Room。

## 环境要求

- JDK 17（源码与 Kotlin 编译目标为 JVM 17）。
- Android SDK Platform 36；设备或模拟器运行最低版本为 Android 8.0 / API 26。
- Windows 使用仓库提供的 `gradlew.bat`；macOS/Linux 可使用 `gradlew`。首次构建需要从配置的仓库下载 Gradle 与依赖。

## 构建与运行

在本目录（包含 `settings.gradle.kts` 的 `BreezeTimetable-App`）执行。Windows PowerShell 示例：

```powershell
# 编译并打包 Debug APK
.\gradlew.bat :app:assembleDebug --console=plain

# 可选：连接已授权设备或已启动模拟器后直接安装 Debug 版本
.\gradlew.bat :app:installDebug
```

使用 Android Studio 打开本目录，等待 Gradle Sync 完成后，可选择 `app` 运行配置并启动设备。Debug APK 的标准输出目录为 `app/build/outputs/apk/debug/`。

### 诊断构建与 API 地址

诊断变体可通过 Gradle 属性 `yunshuDiagnosticApiBaseUrl` 设置 API 基址；未指定时使用项目构建配置中的默认地址。生产 API 主机地址不在本文公开。例如 Android Emulator 访问宿主机上的本地服务：

```powershell
.\gradlew.bat :app:assembleDiagnostic `
  -PyunshuDiagnosticApiBaseUrl="http://10.0.2.2:8080/" `
  --console=plain
```

诊断包的网络安全配置允许 `10.0.2.2` 与 `127.0.0.1` 的明文 HTTP，也保留教务网站所需域名配置；不要据此将正式包改为明文 HTTP。真机访问本机服务时应使用设备可访问的 HTTPS 服务地址。诊断 APK 输出于 `app/build/outputs/apk/diagnostic/`。

### Release 签名

Release 构建要求本机的 `signing/release-credentials.json` 指向有效 PKCS12 密钥库并提供所需签名项；该文件、密钥库和 `signing/` 目录不随 Git 提交。不要把密码、私钥或本地签名配置复制到 README、源码或分发包。没有可用签名配置时，不应将 Release 构建结果当作可发布安装包。

```powershell
.\gradlew.bat :app:assembleRelease --console=plain
```

Release APK 的标准输出目录为 `app/build/outputs/apk/release/`。项目当前配置的 Android `applicationId` 为 `com.yunshu.timetable`，`versionName` 为 `1.0.0`，`versionCode` 为 `1001`；构建不会自动替你决定或递增版本号。发布或覆盖安装前，另行核对签名证书与设备上现有版本。

## 本地服务配置

- API 地址在 `app/build.gradle.kts` 中注入 `BuildConfig.API_BASE_URL`，由 `AppEnvironment` 使用；生产 API 主机地址不在本文公开。仅诊断变体接受 `-PyunshuDiagnosticApiBaseUrl=...` 覆盖。
- 一键登录与个推使用的本地服务配置由 `signing/uni-services.local.json` 提供。缺少对应 App ID 时，构建会把相应“已配置”标记设为 false；未配置的能力不应假定可用。
- 邮箱能力的 `MAIL_CONFIGURED` 当前在 Android 构建配置中固定为 `false`。不要仅通过添加本地配置就认为邮箱验证码入口已启用；须与服务端接口及能力下发配置一并确认。
- 当前教务 AI 解析流程仍依赖服务端；后续计划迁移为前端解析。完成实现并通过验证前，不应把迁移计划视作已上线能力。

## 测试说明

`app/src/androidTest/` 目前包含个推账号绑定生命周期的专项 Instrumentation。它要求诊断 API 指向隔离测试服务（源码校验的地址为 `http://10.0.2.2:18995/`）、提供专用测试账号参数，并有真实个推 SDK 注册 CID；普通开发环境缺少这些条件时不能把它当作通用测试直接运行。近期构建、签名、装机和功能验证的范围与限制请查看 `docs/` 中对应日期的记录。

## 项目文档

- [正式包构建与交付（2026-12-11）](docs/Android正式包构建与交付-20261211.md)：最近的 Android 正式包构建和交付记录。
- [教务课表 AI 自主解析验证（2026-12-03）](docs/教务课表AI自主解析与验证-20261203.md)：教务导入、服务端解析契约及已验证范围。
- [个推推送接入与验证（2026-11-14 起）](docs/个推推送接入与验证-20261114.md)：个推接入及后续修复验证记录。
- [独立后端使用与验证（历史记录）](docs/独立后端使用与验证-20261117.md)：文档本身说明其部署和地址信息已由后续记录更新；请勿将旧段落当作当前部署配置。
- [签名目录说明](signing/README.md)：本地 Release 签名和证书交接说明；此目录仅供本地维护，勿提交秘密材料。

仓库根目录的 Android/HarmonyOS/服务端验证记录也可用于了解跨端协议与发布边界；具体行为以当前源码、构建配置和最新验证记录为准。
