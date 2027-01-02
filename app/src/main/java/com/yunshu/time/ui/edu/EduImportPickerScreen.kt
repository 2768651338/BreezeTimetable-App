package com.yunshu.time.ui.edu

import android.icu.text.Transliterator
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.yunshu.time.data.model.Course
import com.yunshu.time.edu.campus.CampusFieldKind
import com.yunshu.time.edu.campus.CampusPackEndpointPolicy
import com.yunshu.time.edu.campus.CampusPack
import com.yunshu.time.edu.campus.CampusPackField
import com.yunshu.time.edu.campus.CampusPackRepository
import com.yunshu.time.edu.campus.CampusPackRuntime
import com.yunshu.time.edu.campus.CampusPackSummary
import com.yunshu.time.edu.legacy.LEGACY_GENERAL_TOOL_ENTRY_MESSAGE
import com.yunshu.time.edu.legacy.LegacyAdapter
import com.yunshu.time.edu.legacy.LegacyAdapterSource
import com.yunshu.time.edu.legacy.LegacyCatalogueRepository
import com.yunshu.time.edu.legacy.LegacyCatalogueSnapshot
import com.yunshu.time.edu.legacy.LegacyProtocol
import com.yunshu.time.edu.legacy.LegacySchool
import com.yunshu.time.edu.legacy.LegacySelection
import com.yunshu.time.ui.components.GlassAlertDialog
import com.yunshu.time.ui.components.GlassButton
import com.yunshu.time.ui.components.GlassOutlinedButton
import com.yunshu.time.ui.components.GlassTextField
import com.yunshu.time.ui.components.glassPress
import com.yunshu.time.ui.theme.AppIcons
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.LocalGlassDark
import com.yunshu.time.ui.theme.PageBackground
import com.yunshu.time.ui.theme.nexioSurface
import com.yunshu.time.ui.timetable.TimetableViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal enum class ImportPickerTab { SCHOOLS, TOOLS }

internal sealed interface ImportPickerEntry {
    val key: String
    val name: String
    val letter: String
    val sortKey: String
    val searchText: String
    val badge: String?
    val subtitle: String? get() = null
    val available: Boolean get() = true
}

private data class AdaptedPickerEntry(val school: EduSchools.School) : ImportPickerEntry {
    override val key: String = "adapted-${school.id}"
    override val name: String = school.name
    override val sortKey: String = importPickerSortKey(school.name)
    override val letter: String = importPickerLetter(school.name, sortKey)
    override val searchText: String = "${school.name} ${school.id} ${school.loginHint} ${school.eduUrl} $sortKey"
    override val badge: String = "已适配"
    override val subtitle: String = "已适配教务网站，登录后解析当前课表"
}

private data class PackPickerEntry(val summary: CampusPackSummary, val schoolPack: Boolean) : ImportPickerEntry {
    private val displayName: String = summary.name.resolve()
    override val key: String = "pack-${summary.id}"
    override val name: String = displayName
    override val sortKey: String = importPickerSortKey(displayName)
    override val letter: String = importPickerLetter(displayName, sortKey)
    override val searchText: String = "$displayName ${summary.description.resolve()} ${summary.id} ${summary.version} $sortKey"
    override val badge: String = "已内置"
    override val subtitle: String? = summary.description.resolve().takeIf { it.isNotBlank() }
}

/**
 * A shipped or refreshable legacy adapter presented in the same picker as the
 * local and campus-pack adapters. Availability reflects the catalogue facts;
 * it never turns a missing script or blank entry URL into a usable action.
 */
internal data class LegacyPickerEntry(
    val school: LegacySchool,
    val adapter: LegacyAdapter,
    override val sortKey: String,
) : ImportPickerEntry {
    val selection: LegacySelection get() = LegacySelection(school, adapter)
    override val key: String = selection.key
    override val name: String = adapter.adapterName
    override val letter: String = importPickerLetter(school.name, sortKey)
    override val subtitle: String = "${school.name} · ${
        adapter.description.ifBlank { "社区适配脚本，登录后按脚本提示导入" }
    }"
    override val searchText: String = listOf(
        school.name, school.id, school.initial, adapter.adapterName, adapter.adapterId,
        adapter.description, adapter.maintainer, adapter.category, adapter.source.name,
        sortKey,
    ).joinToString(" ").lowercase()
    override val available: Boolean = adapter.scriptAvailable && adapter.importUrl.isNotBlank()
    override val badge: String = when {
        !adapter.scriptAvailable -> "缺少脚本"
        adapter.importUrl.isBlank() -> "未绑定入口"
        adapter.source == LegacyAdapterSource.SHIGUANG -> "拾光主库"
        else -> "AI 旧版"
    }
}

private data class ImportPickerSection(val letter: String, val entries: List<ImportPickerEntry>)

private sealed interface ImportPickerRow {
    data object AiCard : ImportPickerRow
    data class Notice(val message: String) : ImportPickerRow
    data object Loading : ImportPickerRow
    data class Header(val letter: String) : ImportPickerRow
    data class Entry(val entry: ImportPickerEntry) : ImportPickerRow
    data class Empty(val tab: ImportPickerTab) : ImportPickerRow
}

private val hanLatin: Transliterator? by lazy {
    runCatching { Transliterator.getInstance("Han-Latin; Latin-ASCII") }.getOrNull()
}

/** Pinyin-friendly ordering with a deterministic original-name fallback on devices without a transliterator. */
internal fun importPickerSortKey(name: String): String {
    val romanized = hanLatin?.transliterate(name).orEmpty()
    return (if (romanized.isNotBlank()) romanized else name).lowercase().filter { it.isLetterOrDigit() }.ifBlank { name.lowercase() }
}

internal fun importPickerLetter(name: String, sortKey: String = importPickerSortKey(name)): String =
    sortKey.firstOrNull { it in 'a'..'z' }?.uppercase() ?: name.firstOrNull { it in 'a'..'z' || it in 'A'..'Z' }?.uppercase() ?: "#"

/**
 * Keeps category-1 legacy general tools with common tools and every school
 * adapter with school imports. [sortKeyOf] is injectable so plain JVM tests can
 * exercise the exact catalogue without Android's ICU transliterator.
 */
internal fun legacyPickerEntries(
    snapshot: LegacyCatalogueSnapshot?,
    tab: ImportPickerTab,
    sortKeyOf: (String) -> String = ::importPickerSortKey,
): List<LegacyPickerEntry> = snapshot?.index?.schools.orEmpty().flatMap { school ->
    val sortKey = sortKeyOf(school.name)
    school.adapters.mapNotNull { adapter ->
        val isGeneralTool = adapter.category == 1
        if ((tab == ImportPickerTab.TOOLS) != isGeneralTool) {
            null
        } else {
            LegacyPickerEntry(school, adapter, sortKey)
        }
    }
}.sortedWith(compareBy<LegacyPickerEntry> { it.sortKey }.thenBy { it.name }.thenBy { it.key })

private fun pickerSections(entries: List<ImportPickerEntry>): List<ImportPickerSection> =
    entries.sortedWith(compareBy<ImportPickerEntry> { it.sortKey }.thenBy { it.name })
        .groupBy { it.letter }
        .map { (letter, grouped) -> ImportPickerSection(letter, grouped) }
        .sortedBy { if (it.letter == "#") "ZZZZ" else it.letter }

/**
 * Entry picker for campus-system imports. It combines the locally adapted
 * browsers with verified bundled/remote school packs and the bundled/refreshable
 * legacy adapter catalogue. AI is only a navigation entry here: its
 * configuration, consent and privacy gates remain in
 * EduImportScreen / EduBrowserScreen.
 */
@Composable
internal fun EduImportPickerScreen(
    onExit: () -> Unit,
    onImported: (List<Course>) -> Unit,
    onUseAi: () -> Unit,
    onUseLegacy: (LegacySelection) -> Unit,
    onUseSchool: (EduSchools.School) -> Unit,
    vm: TimetableViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dark = LocalGlassDark.current
    val repository = remember { CampusPackRepository(context.applicationContext) }
    val legacyRepository = remember { LegacyCatalogueRepository(context.applicationContext) }
    val runtime = remember { CampusPackRuntime() }
    val timetableState by vm.uiState.collectAsState()

    var tab by remember { mutableStateOf(ImportPickerTab.SCHOOLS) }
    var query by remember { mutableStateOf("") }
    var catalogue by remember { mutableStateOf<List<CampusPackSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<CampusPackSummary?>(null) }
    var pack by remember { mutableStateOf<CampusPack?>(null) }
    var bundledIssue by remember { mutableStateOf<String?>(null) }
    var values by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var pendingCourses by remember { mutableStateOf<List<Course>?>(null) }
    var pendingTerm by remember { mutableStateOf("") }
    var pendingWeeks by remember { mutableStateOf(0) }
    var saveBusy by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var operation by remember { mutableStateOf<Job?>(null) }
    var screenActive by remember { mutableStateOf(true) }
    var operationGeneration by remember { mutableStateOf(0L) }
    var catalogueGeneration by remember { mutableStateOf(0L) }
    var legacySnapshot by remember { mutableStateOf<LegacyCatalogueSnapshot?>(null) }
    var legacyLoading by remember { mutableStateOf(true) }
    var legacyError by remember { mutableStateOf<String?>(null) }
    var legacyGeneration by remember { mutableStateOf(0L) }

    suspend fun loadCatalogue(refresh: Boolean = false) {
        val generation = catalogueGeneration + 1
        catalogueGeneration = generation
        if (!refresh) {
            val local = repository.localCatalogue()?.packs.orEmpty()
                .filter { it.capabilities.any { capability -> capability.equals("timetable", true) } }
            catalogue = local
            error = if (local.isEmpty()) "安装包未包含可用的课表学校或工具" else null
            loading = false
            return
        }
        loading = true
        error = null
        runCatching { repository.refreshCatalogue() }
            .onSuccess { result ->
                if (!screenActive || generation != catalogueGeneration) return@onSuccess
                catalogue = result.packs.filter { it.capabilities.any { capability -> capability.equals("timetable", true) } }
                if (catalogue.isEmpty()) error = "目录中暂时没有可用的课表学校或工具"
            }
            .onFailure { failure ->
                if (failure is CancellationException) throw failure
                if (!screenActive || generation != catalogueGeneration) return@onFailure
                val local = repository.localCatalogue()?.packs.orEmpty()
                    .filter { it.capabilities.any { capability -> capability.equals("timetable", true) } }
                if (local.isNotEmpty()) {
                    catalogue = local
                    error = null
                    Toast.makeText(context, "目录更新失败，继续使用安装包内置内容", Toast.LENGTH_LONG).show()
                } else error = CampusPackEndpointPolicy.userMessage(
                    failure,
                    "在线功能包目录暂时不可用，请检查网络后重试",
                )
            }
        if (screenActive && generation == catalogueGeneration) loading = false
    }

    suspend fun loadLegacyCatalogue(refresh: Boolean = false) {
        if (refresh && legacyLoading) return
        val generation = legacyGeneration + 1
        legacyGeneration = generation
        legacyLoading = true
        if (refresh) legacyError = null
        runCatching {
            if (refresh) legacyRepository.refresh() else legacyRepository.initialSnapshot()
        }.onSuccess { result ->
            if (!screenActive || generation != legacyGeneration) return@onSuccess
            legacySnapshot = result
            legacyError = null
        }.onFailure { failure ->
            if (failure is CancellationException) throw failure
            if (!screenActive || generation != legacyGeneration) return@onFailure
            if (legacySnapshot != null) {
                Toast.makeText(context, "学校适配目录更新失败，继续使用上次可用目录", Toast.LENGTH_LONG).show()
            } else {
                legacyError = failure.message ?: "无法读取安装包内置的学校适配目录"
            }
        }
        if (screenActive && generation == legacyGeneration) legacyLoading = false
    }

    fun cancelWork() {
        operationGeneration += 1
        operation?.cancel()
        operation = null
        busy = false
        saveBusy = false
        values = emptyMap()
        pendingCourses = null
    }

    fun closePack() {
        cancelWork()
        pack = null
        bundledIssue = null
        selected = null
        error = null
    }

    fun selectSummary(summary: CampusPackSummary) {
        if (busy || saveBusy) return
        operation?.cancel()
        operationGeneration += 1
        val generation = operationGeneration
        busy = true
        error = null
        selected = summary
        pack = null
        bundledIssue = null
        values = emptyMap()
        if (repository.hasBundledPack(summary)) {
            val loadedPack = repository.bundledPack(summary)
            pack = loadedPack
            if (loadedPack == null) {
                bundledIssue = "此功能包数据已随安装包内置，无需下载；但当前 Android 执行引擎尚不兼容该版本的脚本语法，暂时不能登录教务或读取课表。"
            } else {
                values = loadedPack.fields.associate { field -> field.key to field.defaultValue }
            }
            busy = false
            return
        }
        operation = scope.launch {
            runCatching { repository.ensurePack(summary) }
                .onSuccess { loadedPack ->
                    if (!screenActive || generation != operationGeneration) return@onSuccess
                    pack = loadedPack
                    values = loadedPack.fields.associate { field -> field.key to field.defaultValue }
                }
                .onFailure { failure ->
                    if (failure is CancellationException) throw failure
                    if (!screenActive || generation != operationGeneration) return@onFailure
                    selected = null
                    error = CampusPackEndpointPolicy.userMessage(
                        failure,
                        "在线功能包暂时无法下载，请检查网络后重试",
                    )
                }
            if (screenActive && generation == operationGeneration) {
                busy = false
                operation = null
            }
        }
    }

    fun importPack() {
        val currentPack = pack ?: return
        val missing = currentPack.fields.firstOrNull { it.required && values[it.key].orEmpty().isBlank() }
        if (missing != null) {
            error = "请填写${missing.label.resolve()}"
            return
        }
        busy = true
        error = null
        val credentials = values.toMutableMap()
        // Never retain account/password values in Compose state while the request
        // or the preview is alive. A failed run asks the user to enter them again.
        values = emptyMap()
        val generation = operationGeneration
        operation = scope.launch {
            try {
                val result = runtime.importTimetable(currentPack, credentials)
                if (!screenActive || generation != operationGeneration) return@launch
                if (result.courses.isEmpty()) {
                    error = "课表包没有返回可保存的课程"
                } else {
                    pack = null
                    selected = null
                    values = emptyMap()
                    pendingCourses = result.courses
                    pendingTerm = result.term
                    pendingWeeks = result.totalWeeks
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                if (screenActive && generation == operationGeneration) {
                    error = failure.message ?: "课表导入失败"
                    pack = null
                    selected = null
                    values = emptyMap()
                }
            } finally {
                credentials.clear()
                if (screenActive && generation == operationGeneration) {
                    busy = false
                    operation = null
                }
            }
        }
    }

    fun confirmImport(replace: Boolean) {
        val courses = pendingCourses?.takeIf { it.isNotEmpty() } ?: return
        if (saveBusy || timetableState.loading) return
        saveBusy = true
        saveError = null
        val generation = operationGeneration
        vm.importEduCourses(courses, replace = replace, expectedToken = null) { result ->
            scope.launch {
                if (!screenActive || generation != operationGeneration) return@launch
                result.onSuccess { count ->
                    val message = if (count == 0) "课程已存在，无需重复导入" else "导入成功：$count 门课程"
                    Toast.makeText(context.applicationContext, message, Toast.LENGTH_LONG).show()
                    pendingCourses = null
                    onImported(courses)
                }.onFailure { failure ->
                    saveError = failure.message ?: "保存课程失败"
                }
                saveBusy = false
            }
        }
    }

    LaunchedEffect(Unit) { loadCatalogue() }
    LaunchedEffect(legacyRepository) { loadLegacyCatalogue() }

    DisposableEffect(Unit) {
        onDispose {
            screenActive = false
            operationGeneration += 1
            catalogueGeneration += 1
            legacyGeneration += 1
            operation?.cancel()
            operation = null
            values = emptyMap()
            pendingCourses = null
        }
    }

    val interactive = !busy && !saveBusy
    BackHandler {
        when {
            saveBusy -> Unit
            pendingCourses != null -> pendingCourses = null
            busy || selected != null || pack != null -> closePack()
            else -> {
                cancelWork()
                onExit()
            }
        }
    }

    val adaptedEntries = remember { EduSchools.SUPPORTED.map(::AdaptedPickerEntry) }
    val schoolPacks = remember(catalogue) {
        catalogue.filter { it.category.equals("school", true) }.map { PackPickerEntry(it, schoolPack = true) }
    }
    val toolPacks = remember(catalogue) {
        catalogue.filterNot { it.category.equals("school", true) }.map { PackPickerEntry(it, schoolPack = false) }
    }
    val legacySchoolEntries = remember(legacySnapshot) {
        legacyPickerEntries(legacySnapshot, ImportPickerTab.SCHOOLS)
    }
    val legacyToolEntries = remember(legacySnapshot) {
        legacyPickerEntries(legacySnapshot, ImportPickerTab.TOOLS)
    }
    val tabEntries: List<ImportPickerEntry> = if (tab == ImportPickerTab.SCHOOLS) {
        adaptedEntries + schoolPacks + legacySchoolEntries
    } else {
        toolPacks + legacyToolEntries
    }
    val filteredEntries = remember(tabEntries, query) {
        val needle = query.trim()
        if (needle.isEmpty()) tabEntries else tabEntries.filter { it.searchText.contains(needle, ignoreCase = true) }
    }
    val sections = remember(filteredEntries) { pickerSections(filteredEntries) }
    val rows = buildList {
        if (tab == ImportPickerTab.SCHOOLS && query.isBlank()) {
            add(ImportPickerRow.AiCard)
        }
        error?.let { add(ImportPickerRow.Notice(it)) }
        legacyError?.let { add(ImportPickerRow.Notice("学校适配目录不可用：$it")) }
        if ((loading && catalogue.isEmpty()) || (legacyLoading && legacySnapshot == null)) add(ImportPickerRow.Loading)
        sections.forEach { section ->
            add(ImportPickerRow.Header(section.letter))
            section.entries.forEach { add(ImportPickerRow.Entry(it)) }
        }
        if (sections.isEmpty() && !loading && !legacyLoading && error == null && legacyError == null) {
            add(ImportPickerRow.Empty(tab))
        }
    }
    val letterTargets = rows.mapIndexedNotNull { index, row -> (row as? ImportPickerRow.Header)?.let { it.letter to index } }.toMap()
    val listState = rememberLazyListState()
    LaunchedEffect(tab, query) { listState.scrollToItem(0) }

    PageBackground(Modifier.fillMaxSize()) {
        val activeSelection = selected
        if (activeSelection != null) {
            Column(
                modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                    .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (!saveBusy) closePack() }, enabled = !saveBusy) {
                        Icon(AppIcons.arrowBack, contentDescription = "返回学校列表", tint = MaterialTheme.colorScheme.onSurface)
                    }
                    Text(
                        activeSelection.name.resolve(),
                        modifier = Modifier.weight(1f).padding(start = 4.dp, end = 8.dp),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                val currentPack = pack
                val localIssue = bundledIssue
                if (currentPack == null && localIssue != null) {
                    Text(activeSelection.description.resolve(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("安装包内置 · 无需下载", fontWeight = FontWeight.SemiBold)
                    Text(localIssue, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { if (interactive) closePack() }, enabled = interactive, modifier = Modifier.fillMaxWidth()) {
                        Text("返回选择其他学校或工具")
                    }
                } else if (currentPack == null) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(top = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator()
                        Text("正在读取并校验功能包…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (error != null) Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    Text(currentPack.description.resolve(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    currentPack.fields.forEach { field ->
                        CampusPackFieldInput(field, values[field.key].orEmpty()) { value ->
                            values = values + (field.key to value)
                            error = null
                        }
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Text("请求从设备直连学校地址，不经过 Breeze API。账号值只在本次导入内存中使用。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    GlassButton(
                        onClick = ::importPack,
                        enabled = interactive && currentPack.fields.all { !it.required || values[it.key].orEmpty().isNotBlank() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (busy) "正在导入…" else "登录并读取课表")
                    }
                    TextButton(onClick = { if (interactive) closePack() }, enabled = interactive, modifier = Modifier.fillMaxWidth()) {
                        Text("返回选择其他学校或工具")
                    }
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { cancelWork(); onExit() },
                        enabled = interactive,
                        modifier = Modifier.testTag("edu-picker-back"),
                    ) {
                        Icon(AppIcons.arrowBack, contentDescription = "返回", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = {
                            if (!loading && !legacyLoading && interactive) {
                                scope.launch { loadCatalogue(refresh = true) }
                                scope.launch { loadLegacyCatalogue(refresh = true) }
                            }
                        },
                        enabled = !loading && !legacyLoading && interactive,
                        modifier = Modifier.testTag("edu-picker-refresh"),
                    ) {
                        if (loading || legacyLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(AppIcons.refresh, contentDescription = "刷新学校与适配器目录", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(26.dp))
                        }
                    }
                }
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                    Text(
                        "选择学校",
                        modifier = Modifier.testTag("edu-picker-title").semantics { heading() },
                        fontSize = 34.sp,
                        lineHeight = 44.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(12.dp))
                    PickerSearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = if (tab == ImportPickerTab.SCHOOLS) "搜索学校或适配器" else "搜索通用工具",
                        modifier = Modifier.testTag("edu-picker-search"),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        ImportPickerTab.entries.forEach { item ->
                            val selectedTab = tab == item
                            val pressSource = remember { MutableInteractionSource() }
                            Box(
                                modifier = Modifier
                                    .testTag(if (item == ImportPickerTab.SCHOOLS) "edu-picker-schools-tab" else "edu-picker-tools-tab")
                                    .glassPress(pressSource)
                                    .nexioSurface(
                                        shape = AppShapes.pill,
                                        tint = if (selectedTab) MaterialTheme.colorScheme.primary else Color.Unspecified,
                                        elevation = if (selectedTab) 2.dp else 1.dp
                                    )
                                    .clickable(
                                        interactionSource = pressSource,
                                        indication = LocalIndication.current,
                                        enabled = interactive,
                                        role = Role.Button
                                    ) {
                                        if (interactive && tab != item) {
                                            tab = item
                                            query = ""
                                        }
                                    }
                                    .height(42.dp).padding(horizontal = 20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    if (item == ImportPickerTab.SCHOOLS) "学校导入" else "通用工具",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selectedTab) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 20.dp, end = 38.dp, top = 4.dp, bottom = 28.dp),
                    ) {
                        items(
                            items = rows,
                            key = { row ->
                                when (row) {
                                    ImportPickerRow.AiCard -> "ai-card"
                                    is ImportPickerRow.Notice -> "notice"
                                    ImportPickerRow.Loading -> "loading"
                                    is ImportPickerRow.Header -> "header-${tab.name}-${row.letter}"
                                    is ImportPickerRow.Entry -> row.entry.key
                                    is ImportPickerRow.Empty -> "empty-${row.tab.name}"
                                }
                            },
                        ) { row ->
                            when (row) {
                                ImportPickerRow.AiCard -> {
                                    PickerAiCard(enabled = interactive, dark = dark, onClick = onUseAi)
                                    Spacer(Modifier.height(6.dp))
                                }
                                is ImportPickerRow.Notice -> Text(
                                    row.message,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                                    color = MaterialTheme.colorScheme.error,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                )
                                ImportPickerRow.Loading -> Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Text("正在读取学校和功能包目录…", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                                }
                                is ImportPickerRow.Header -> Text(
                                    row.letter,
                                    modifier = Modifier.fillMaxWidth().padding(start = 2.dp, top = 16.dp, bottom = 4.dp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                is ImportPickerRow.Entry -> PickerEntryRow(
                                    entry = row.entry,
                                    enabled = interactive,
                                    dark = dark,
                                    onClick = {
                                        when (val entry = row.entry) {
                                            is AdaptedPickerEntry -> onUseSchool(entry.school)
                                            is PackPickerEntry -> selectSummary(entry.summary)
                                            is LegacyPickerEntry -> {
                                                val adapter = entry.adapter
                                                if (!adapter.scriptAvailable) {
                                                    error = "${adapter.adapterName} 暂未提供可执行脚本，当前不能导入。"
                                                } else if (adapter.importUrl.isBlank()) {
                                                    error = LEGACY_GENERAL_TOOL_ENTRY_MESSAGE
                                                } else {
                                                    runCatching { LegacyProtocol.validateSchoolUrl(adapter.importUrl) }
                                                        .onSuccess { onUseLegacy(entry.selection) }
                                                        .onFailure { error = it.message ?: "该适配器的教务地址无效" }
                                                }
                                            }
                                        }
                                    },
                                )
                                is ImportPickerRow.Empty -> PickerEmptyState(
                                    searching = query.isNotBlank(),
                                    tab = row.tab,
                                    onClearSearch = { query = "" },
                                )
                            }
                        }
                    }
                    // Compact alphabetical index; letters without a real section are subdued and inert.
                    Column(
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ('A'..'Z').forEach { character ->
                            val letter = character.toString()
                            val target = letterTargets[letter]
                            Text(
                                letter,
                                modifier = Modifier.width(24.dp).height(17.dp)
                                    .clickable(enabled = target != null && interactive, role = Role.Button) {
                                        if (target != null) scope.launch {
                                            val visibleItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
                                            if (visibleItem == null) {
                                                listState.animateScrollToItem(target)
                                            } else {
                                                val delta = visibleItem.offset - listState.layoutInfo.viewportStartOffset
                                                if (delta != 0) listState.animateScrollBy(delta.toFloat())
                                            }
                                        }
                                    }
                                    .semantics { contentDescription = if (target != null) "跳到 $letter 开头" else "$letter 组暂无学校或工具" },
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (target != null) 0.95f else 0.34f),
                                fontSize = 10.sp,
                                lineHeight = 15.sp,
                                fontWeight = if (target != null) FontWeight.Medium else FontWeight.Normal,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }

        pendingCourses?.let { courses ->
            GlassAlertDialog(
                onDismissRequest = { if (!saveBusy) pendingCourses = null },
                title = { Text("确认导入功能包课表") },
                text = {
                    Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("已解析 ${courses.size} 门课程，教学周数：${pendingWeeks.coerceAtLeast(1)}${if (pendingTerm.isBlank()) "" else "，学期：$pendingTerm"}。")
                        Text("请先核对课程名称、星期、节次、周次和教室。保存会沿用现有课表的合并或覆盖流程。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        courses.take(80).forEach { course ->
                            Text("${course.name} · 周${"一二三四五六日".getOrElse(course.dayIndex) { '?' }} · ${course.startSection}–${course.endSection}节\n${course.weeks.joinToString("、")}周 · ${course.location} · ${course.teacher}")
                        }
                        if (courses.size > 80) Text("其余课程已折叠显示。")
                        saveError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        if (saveBusy) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator()
                                Text("正在保存课程…")
                            }
                        }
                        GlassButton(onClick = { confirmImport(false) }, enabled = !saveBusy && !timetableState.loading, modifier = Modifier.fillMaxWidth()) { Text("合并课程") }
                        GlassOutlinedButton(onClick = { confirmImport(true) }, enabled = !saveBusy && !timetableState.loading, modifier = Modifier.fillMaxWidth()) { Text("覆盖课程") }
                        TextButton(onClick = { pendingCourses = null }, enabled = !saveBusy, modifier = Modifier.fillMaxWidth()) { Text("取消") }
                    }
                },
                confirmButton = {},
            )
        }
    }
}

@Composable
private fun PickerAiCard(enabled: Boolean, dark: Boolean, onClick: () -> Unit) {
    val ink = if (dark) Color(0xFFB8D3FF) else Color(0xFF2864AE)
    val pressSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier.fillMaxWidth().testTag("edu-picker-ai")
            .glassPress(pressSource)
            .nexioSurface(AppShapes.card, elevation = 2.dp)
            .clickable(
                interactionSource = pressSource,
                indication = LocalIndication.current,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("AI 教务导入", color = ink, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "使用已配置的自有 AI 服务识别课表，发送前需你确认。",
                    color = ink.copy(alpha = if (dark) 0.78f else 0.82f),
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            }
            Icon(AppIcons.chevronRight, contentDescription = null, tint = ink, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun PickerSearchField(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val tint = MaterialTheme.colorScheme.surface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Normal),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        modifier = modifier.fillMaxWidth().height(48.dp),
        decorationBox = { innerTextField ->
            Row(
                modifier = Modifier.fillMaxSize()
                    .nexioSurface(AppShapes.pill, tint = tint.copy(alpha = 0.36f), elevation = 1.dp, rimAlpha = 0.55f)
                    .padding(start = 15.dp, end = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(AppIcons.search, contentDescription = null, tint = muted, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(9.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(placeholder, color = muted, fontSize = 16.sp, maxLines = 1)
                    innerTextField()
                }
                if (value.isNotEmpty()) {
                    IconButton(onClick = { onValueChange("") }, modifier = Modifier.size(42.dp)) {
                        Icon(AppIcons.close, contentDescription = "清空搜索", tint = muted, modifier = Modifier.size(19.dp))
                    }
                }
            }
        },
    )
}

@Composable
private fun PickerEntryRow(entry: ImportPickerEntry, enabled: Boolean, dark: Boolean, onClick: () -> Unit) {
    val badgeInk = if (entry.available) {
        if (dark) Color(0xFFA9CAFF) else Color(0xFF2D6DB8)
    } else {
        MaterialTheme.colorScheme.error
    }
    Row(
        modifier = Modifier.fillMaxWidth().testTag("edu-picker-entry-${entry.key}")
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                entry.name,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.55f),
                fontSize = 17.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            entry.subtitle?.let { subtitle ->
                Text(
                    subtitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        entry.badge?.let { badge ->
            Text(
                badge,
                modifier = Modifier.background(badgeInk.copy(alpha = if (dark) 0.18f else 0.10f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 4.dp),
                color = badgeInk,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PickerEmptyState(searching: Boolean, tab: ImportPickerTab, onClearSearch: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 42.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            if (searching) "没有找到匹配的${if (tab == ImportPickerTab.SCHOOLS) "学校、适配器或功能包" else "通用工具"}" else if (tab == ImportPickerTab.SCHOOLS) "暂时没有可用的学校导入项" else "暂时没有可用的通用工具",
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
        )
        Text(
            if (searching) "试试学校全称、适配器或功能包名称、编号或拼音。" else "可以刷新目录，或返回后使用其他导入方式。",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
        )
        if (searching) TextButton(onClick = onClearSearch) { Text("清空搜索") }
    }
}

@Composable
private fun CampusPackFieldInput(field: CampusPackField, value: String, onValueChange: (String) -> Unit) {
    GlassTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(if (field.required) "${field.label.resolve()} *" else field.label.resolve()) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        visualTransformation = if (field.kind == CampusFieldKind.SECRET) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
    )
}
