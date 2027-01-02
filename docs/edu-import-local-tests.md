# Android 教务本地解析与 AI 直连测试记录

## 范围

本记录对应 Android 端 QZ（强智）、Kingosoft（青果）、GUAT 本地课程解析和用户自配 OpenAI-compatible HTTPS 服务直连改造。普通教务网页只在设备内解析；GUAT 的可见 DOM 结构在本地校验；AI HTML 仅在用户确认后由本机直发到设置的服务商，不经过晚风课表 API。API Key 使用 Android Keystore 派生的 AES-GCM 密钥加密保存。

## 单元测试覆盖

- `app/src/test/java/com/yunshu/time/edu/LocalEduTableParserTest.kt`
  - 强智 QZ 表格：weekday 表头、星期列映射、课程字段、显式周次/节次。
  - 青果 `#mytable` / `.kbcontent`：按课程块解析课程名、老师、时间、地点，不从表格行号猜节次。
  - 同一物理列映射实际 weekday（含缺少周末列）；展开 `rowspan`，忽略嵌套课程表。
  - 多行表头的 `rowspan`/`colspan` 映射；重复 weekday 表头必须拒绝。
  - 不支持/多表、空课表、缺少课程/节次、重复节次标记、单双周冲突、非法周次范围必须整批拒绝。
- `app/src/test/java/com/yunshu/time/edu/EduAiEndpointTest.kt`
  - 要求 HTTPS，拒绝 URL 中的账号口令、查询参数和片段。
  - OpenAI-compatible chat-completions 路径保持用户配置的基础路径。
  - 解析标准兼容响应；拒绝截断响应和无效内容；配置字符串不得泄露 API Key。

这些用例源自 Android 仓库中的解析器实现，并参考 API 仓库 `BreezeTimetable-Api/test/edu-parse.test.js` 的匿名化强智/青果样例；没有使用真实用户课表或凭据。

## 执行状态（2026-12-18 最终集成后）

- 集成冻结后执行 `gradlew.bat :app:testDebugUnitTest :app:assembleDebug --no-daemon`，输出 `BUILD SUCCESSFUL`（1m57s）。
- 从 `app/build/test-results/testDebugUnitTest` 核对四套 XML：`LocalEduTableParserTest` 8/8，`EduAiEndpointTest` 4/4，`AppApiRoutePolicyTest` 2/2，`AppConfigPolicyTest` 1/1；合计 15 通过、0 失败、0 错误、0 跳过。
- 交付的调试 APK 为 `app/build/outputs/apk/debug/app-debug.apk`，16,088,682 字节，SHA-256 `C3B64394A4E88F7B021AA313CED49A279A9CB04DDFCDDD5468AF07597561DFF7`。
- 在仅用于验收的 Android 16（API 36）x86_64 模拟器上干净安装并清除应用数据；实看欢迎页、课表首页、设置、导入菜单、AI 说明、本机 AI 配置六处截图，并核对 UI 树。确认设置只列出本地导入、JSON 备份/导出/恢复、教务解析和 AI 配置；AI 说明及配置页明确显示课表 HTML 只在用户确认后直发用户填写的 HTTPS 服务商，不经过晚风后端。证据在项目根 `docs/evidence/local-only-20261218/android/`。
- 真实验证边界：本轮没有学校教务账号、真实 AI 服务商密钥或真实用户课表，因此没有在学校教务网页登录、抓取真实课表并点击解析，也没有实际保存密钥或收到模型响应。QZ/青果/GUAT 的正确性证据来自匿名化夹具单元测试；AI 协议/端点校验来自单元测试，模拟器只验证到配置与披露界面，且未保存输入。真实学校的动态页面、模型质量与各兼容服务商差异仍需后续有凭据时验收。
