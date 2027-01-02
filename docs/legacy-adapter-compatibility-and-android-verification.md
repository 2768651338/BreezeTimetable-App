# 上游教务适配器兼容性与 Android 验证记录

> **历史阶段记录（已被取代）。** 以下“19:02 最终”指当时中间包；它仍把主库脚本写作按需下载且未回填设备证据。真正的最终 Android 调试包构建于 20:05:12，大小 18,289,285 字节，SHA-256 `1807B3D14A140F2F40EF38EF8123DB5D01C5DC8D02250F27D5460ED65C253AA0`：主库脚本随包固定提供，兼容项同意后才联网下载，并已在 API 36 模拟器实测搜索、两来源详情和两个授权弹窗（止于授权前）。最终口径见根目录 [最终交付与验收](../../docs/教务导入全校适配最终交付与验收-20261220.md)。

日期：2026-12-20。范围：Android 教务目录接入、兼容性兜底及当前两套随包目录的合并；不含 iOS/鸿蒙。文中区分“本轮最终（19:02 构建）”与“上一阶段（17:02 构建）”，旧设备证据不冒充新包验证。

## 当前结论（本轮最终）

- Android 调试包编译成功；完整 JVM 单测 **40/40 通过**（失败 0、错误 0、跳过 0）。其中 `LegacyImportParserTest` 11/11、`LegacyCatalogueMergeTest` 2/2 通过。
- 当前 APK 随包合并 **248 所主目录（273 个适配器）**与 **147 所次级目录（149 个适配器）**，运行期去重后为 **367 所学校 / 411 个全局唯一适配器 ID**。每份随包索引先独立校验适配器 ID 唯一；合并时以主库优先，名称合并与二次新增规则见下。
- 主库 6 个无固定入口的通用工具（`GENERAL_TOOL_01`、`GENERAL_TOOL_02`、`zhengfang_01`、`chaoxing`、`qingguo_01`、`urp_01`）仍保留为可检索的目录信息，但入口为空时不下载、不执行、不加载 WebView；界面说明“未提供固定教务入口 · 需在本校教务网页内使用”。旧 v1 索引不允许空白入口。
- **端侧验证状态**：上一阶段 17:02 的旧包已在 Android API 36 模拟器实测加载随包 v1 目录（147/149）并打开 GXXD 确认页；**本轮 19:02 新包的双目录合并界面/空入口交互尚未回填设备证据，由主流程安装 latest APK 后复测**。自动测试不能替代端侧 E2E。
- **未完成真实脚本执行、教务登录、页面提取、预览确认、数据库写入或修改后的端侧兼容验证。** 现有证据只到确认页与 JVM 单测；没有网络兼容性或真实学校导入成功率的承诺。
- **已知兼容性缺口没有消失，只是明确暴露**：11 个适配器条目存在 `isCustomTime` 风险；`isCustomTime=true` 会整次拒绝；合法范围的每课/课间默认分钟数仍被解析但不持久化，UI 明确标为“已忽略/不保存”。不能宣称 411 个适配器全部支持或全部可用。
- 历史时长提示位于适配器确认页、授权弹窗与预览处；旧端侧观察中适配器卡片未显示该提示，最终以确认页警告为准。上游 `Alert` 对话框正文已明确是“上游提示，不代表课程已保存”。

## 本轮最终变更（两套随包目录）

- **主目录**：`app/src/main/assets/edu_shiguang/school_index.json`，协议 2，版本 `TIME_20261008145522_344`，248 所学校 / 273 个适配器；SHA-256 `80e4f236962b6b93865c89a8eaf5a8f8b6f196b2de3fc733bba2a1a5b16f64c5`。入口 HTTP 72、HTTPS 195、空白 6；空白均为 `category=1` 的通用工具。
- **次级目录**：`app/src/main/assets/edu_ai_dock/school_index.json`，协议 1，版本 `2026-12-20T06:09:52Z`，147 所学校 / 149 个适配器；SHA-256 `cc8451a9571bf1ddf63b2040eee60893a1c4c3b632ae783617462bdb9b1a1547`。入口 HTTP 43、HTTPS 106、无空白。
- **解析与合并（`LegacyModels.kt`、`LegacyCatalogueRepository.kt`）**：每份目录独立要求协议版本合法、学校和适配器 ID 唯一。仅协议 2 且 `category=1` 允许空白 `import_url`，解析为 `""`；其他空白入口格式错误；非空 URL 仍经 `validateSchoolUrl` 规范化。合并保持主库学校顺序；同 ID 的适配器以主库为准；学校名称经规范化完全一致时把次级目录中未冲突的适配器并入主库对应学校；次级目录中 ID 已与任一主库适配器冲突的条目不加入（避免全局歧义）；学校名未匹配时作为新学校追加，但若其中没有可加入适配器则不留下空学校。最终 rehydrate 仍校验适配器 ID 全局唯一。
- **空入口防线（`LegacyModels.kt`、`LegacyCatalogueRepository.kt`、`LegacyImportScreen.kt`、`EduImportPickerScreen.kt`）**：`fetchScript(adapter)` 在读取缓存/下载前即对空入口抛出 `LegacyUnsupportedException(LEGACY_GENERAL_TOOL_ENTRY_MESSAGE)`；界面禁止打开、下载或加载空入口，提示用户先进入本校教务网页使用；列表显示“未提供固定教务入口”。入口卡片定制为“多学校教务导入 / 从随包学校目录选择适配器，登录本校教务网页后预览并确认课程。”
- **网络边界**：`network_security_config.xml` 默认禁明文；当前共 **134 条 domain 规则**（105 条 exact + 29 条 `includeSubdomains=true`，另有既有 HTTPS `jw.gxstnu.edu.cn`），随包两套目录的全部顶层 HTTP 主机（109 个）及入口参数解码后全部 HTTP 主机（118 个）均被覆盖。此结果由本轮静态脚本核对，不等于逐域可达性测试；本轮没有为新增目录改动该文件。

## 上一阶段已修问题与兼容兜底（保留为历史）

- `LegacyImportScreen.kt`：初始 `catalogueLoading` 曾为 `true`，而 `loadInitial()` 在 `catalogueLoading || snapshot != null` 时提前返回，导致首次加载永远显示“正在读取附带的上游目录…”。上一阶段 E2E 实际发现后改为初始 `false`，重编安装并确认旧 v1 目录加载成功；本轮未回退该修复。
- `LegacyCompatibility.kt` 维护 11 个已知风险条目清单及提示；`LegacyModels/ImportParser/BridgeController` 对 `isCustomTime=true` 抛出专用 `LegacyUnsupportedException` 并在失败事件中带 `unsupported=true`；`LegacyImportConfig` 记录 `hasIgnoredDurationPreferences`；确认页/授权/预览/失败页都有相应说明。旧 v1 的 149 项不是当前目录总数，而是次级目录的数量。

## 本轮最终自动验证（真输出）

### 命令与结果

- 工作目录 `BreezeTimetable-App`；为本机测试 JVM 清理进程 PATH 中畸形引号（规避 worker 启动问题，不涉及应用逻辑）后执行：
  `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --no-daemon --console=plain`
- 结果：**`GRADLE_EXIT=0`**（19:02 完成）；最终 JUnit XML 合计 **40 tests / 0 failures / 0 errors / 0 skipped**：
  `AppConfigPolicyTest` 1、`AppApiRoutePolicyTest` 2、`CampusPackParserTest` 12、`EduAiEndpointTest` 4、`LegacyCatalogueMergeTest` 2、`LegacyImportParserTest` 11、`LocalEduTableParserTest` 8。
- 新增/修订的覆盖：主目录可解析且汇总为 248/273；两套随包目录合并为 367/411 且所有适配器 ID 全局唯一；同 ID 主库适配器优先、同名学校合并且仅追加未冲突项、新学校无可用适配器时不留空校；仅协议 2 的 `category=1` 允许空白入口，旧 v1/其他类别空白拒绝，随包 6 个空入口工具均为 `category=1`，旧目录无空白入口。

### 上一阶段历史自动验证

- 17:02 构建时完整 JVM 单测 32/32 通过（失败 0、错误 0、跳过 0），其中 `LegacyImportParserTest` 5/5；主代理于 17:10 独立复跑仍为 32/32。该结果对应合并前旧包，仅作历史记录，不替代本轮 40/40。

## 设备/模拟器证据（上一阶段旧包）

- AVD：`YunshuCampusWalkApi36`，Package：`com.yunshu.timetable`，Launcher：`com.yunshu.time.MainActivity`，屏幕 1080×1920；API 36 AVD（Android 16，版本字符串显示为 16）。
- 流程：`adb install -r app-debug.apk` → 首页 → 设置 → 导入课表 → 教务导入 → 学校导入 → 上游教务适配器（实验）。旧包页面显示本地目录与 149 适配器；搜索 `GXXD` 可打开广西现代职业技术学院适配器，确认页出现：
  “已知兼容性限制 · 按课程单独设置上课时间（isCustomTime）不在当前版本支持范围内。若本次提取出现此字段，会明确提示‘不支持’并整次拒绝，不会写入部分课程。”
- 证据：`docs/evidence/legacy-catalogue-loaded.png`、`legacy-search-gxxd.png`、`legacy-confirm-gxxd.png`。期间系统性能弹窗“检测到界面卡顿”通过“暂不切换”关闭；模拟器无硬件加速时明显掉帧，属于 UI/设备性能限制。
- 旧包未执行真实登录、下载脚本、运行 WebView 适配器或点击合并/覆盖导入；`LegacyUnsupportedException` 端上弹层及“不改动既有课表”的端上证据仍未验证。本轮新包待主流程设备复测，不能把旧截图归到新包。

## 当前产物（本轮最终 19:02）

- Debug APK：`app/build/outputs/apk/debug/app-debug.apk`，**18,289,236 字节**，修改时间 **2026-12-20 19:02:46**，SHA-256 `ba190299af0fa945f0502b2857d6d9d527ef1a67a3b3e895a39a0cf957182623`。这是调试安装测试包，不是 release 签名交付包。上一阶段 17:02 的 16,833,021 字节 / `3477F80D...` 已被覆盖，不再代表当前产物。
- 本轮最终源码 SHA-256：`LegacyModels.kt` `febdaa4a11a31e7e4b01db22e23999dec1390e19d0523c2102b681be952141c2`；`LegacyCatalogueRepository.kt` `dcbc97fd3051643fb639d7c00c5eb8e37efa79bfedc83658eb7b2fa814b19dea`；`LegacyImportScreen.kt` `76181922f6cba528704077e7c009c3fd75417411688b3f8cda871071ffbf6504`；`EduImportPickerScreen.kt` `b30cc9ad763c95370538560b29fdf48e1687c1283375d0b8521dbde883cf2005`；`network_security_config.xml` `6655e22a60a6870e253b7143ee5bad075bf93553578eed22c75fc025245ff927`。
- 兼容兜底未改文件：`LegacyCompatibility.kt` `786152dbb6346a30fb0b788831f0efb533933d5c44db518010ae2b2759b73228`。
- 本轮测试源码 SHA-256：`LegacyImportParserTest.kt` `bf1de8dff0b1bc9cbd5c9cdc952cb0473b21e9112d494fd457d0735c16d222d5`；`LegacyCatalogueMergeTest.kt` `565f030137c2aa66d0edf79bbf29869b5f194e7fa2367dbc0a587ff12b802438`。
- 截图证据保存在 `docs/evidence/`；未把构建日志复制入仓库。

## 未覆盖 / 交接项

1. 11 个明确 `isCustomTime` 风险条目仍只是静态清单，其他动态或未触发字段须真实运行确认；6 个空入口工具的不下载/不打开目前为代码路径与 JVM 单测证据，最新包的端侧表现待复测。
2. 134 条 domain 白名单规则是随包索引静态生成的，未逐域做 HTTP 可达性测试；目录刷新失败时的提示来自应用其它目录通道，不应归因于本清单。新版 Android 实机/模拟器验证未覆盖真实登录、脚本获取、适配器执行、预览及落库。
3. Release 打包/签名、真机、渐进式兼容提示（确认页之外的卡片提示、端上拒绝弹层）未验证。
