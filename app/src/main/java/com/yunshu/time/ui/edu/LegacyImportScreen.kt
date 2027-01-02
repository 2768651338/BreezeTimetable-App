package com.yunshu.time.ui.edu

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.http.SslError
import android.util.Log
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import com.yunshu.time.data.model.Course
import com.yunshu.time.edu.legacy.LegacyAdapter
import com.yunshu.time.edu.legacy.LegacyAdapterSource
import com.yunshu.time.edu.legacy.LegacyBridgeController
import com.yunshu.time.edu.legacy.LegacyBridgeEvent
import com.yunshu.time.edu.legacy.LegacyCatalogueOrigin
import com.yunshu.time.edu.legacy.LegacyCatalogueRepository
import com.yunshu.time.edu.legacy.LegacyCatalogueSnapshot
import com.yunshu.time.edu.legacy.LegacyCompatibility
import com.yunshu.time.edu.legacy.LegacyCourseDraft
import com.yunshu.time.edu.legacy.LegacyDialogRequest
import com.yunshu.time.edu.legacy.LEGACY_GENERAL_TOOL_ENTRY_MESSAGE
import com.yunshu.time.edu.legacy.LegacyImportBundle
import com.yunshu.time.edu.legacy.LegacyProtocol
import com.yunshu.time.edu.legacy.LegacySchool
import com.yunshu.time.edu.legacy.LegacyScript
import com.yunshu.time.ui.components.GlassAlertDialog
import com.yunshu.time.ui.components.GlassButton
import com.yunshu.time.ui.components.GlassOutlinedButton
import com.yunshu.time.ui.components.GlassTextField
import com.yunshu.time.ui.theme.AppIcons
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.PageBackground
import com.yunshu.time.ui.theme.liquidGlass
import com.yunshu.time.ui.timetable.TimetableViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.net.URI
import java.util.Locale

/**
 * User-driven front end for the experimental upstream-adapter catalogue.
 *
 * Scripts are loaded only after consent; non-bundled compatibility scripts are
 * fetched only after consent. They run inside an isolated WebView, and
 * produce an in-memory preview. The bridge cannot write the timetable by itself:
 * the user explicitly chooses merge or replace in the preview dialog below.
 * When opened from the unified picker, [initialSchoolId] and [initialAdapterId]
 * select the adapter directly and Back returns to that picker instead of the
 * legacy school catalogue.
 */
@Composable
internal fun LegacyImportScreen(
    onExit: () -> Unit,
    onImported: (List<Course>) -> Unit,
    initialSchoolId: String? = null,
    initialAdapterId: String? = null,
    vm: TimetableViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember(context) { LegacyCatalogueRepository(context.applicationContext) }

    var snapshot by remember { mutableStateOf<LegacyCatalogueSnapshot?>(null) }
    // False until loadInitial starts: the loader is guarded against concurrent
    // attempts, so initializing it to true would make the first (and only) load a no-op.
    var catalogueLoading by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var schoolId by rememberSaveable { mutableStateOf(initialSchoolId) }
    var adapterId by rememberSaveable { mutableStateOf(initialAdapterId) }
    var script by remember { mutableStateOf<LegacyScript?>(null) }
    var showConsent by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var completedBundle by remember { mutableStateOf<LegacyImportBundle?>(null) }
    var committing by remember { mutableStateOf(false) }
    var commitError by remember { mutableStateOf<String?>(null) }
    var reloadSignal by remember { mutableStateOf(0) }

    fun loadInitial() {
        if (catalogueLoading || snapshot != null) return
        scope.launch {
            catalogueLoading = true
            notice = null
            runCatching { repository.initialSnapshot() }
                .onSuccess { snapshot = it }
                .onFailure { notice = it.message ?: "无法读取上游教务目录" }
            catalogueLoading = false
        }
    }

    LaunchedEffect(repository) { loadInitial() }

    val schools = snapshot?.index?.schools.orEmpty()
    val school = schoolId?.let { id -> schools.firstOrNull { it.id == id } }
    val adapter = adapterId?.let { id -> school?.adapters?.firstOrNull { it.adapterId == id } }
    val selected = if (school != null && adapter != null) {
        com.yunshu.time.edu.legacy.LegacySelection(school, adapter)
    } else {
        null
    }
    val openedFromPicker = initialSchoolId != null || initialAdapterId != null

    fun returnToUnifiedPicker() {
        if (downloading || committing) return
        schoolId = null
        adapterId = null
        notice = null
        onExit()
    }

    fun refreshCatalogue() {
        if (refreshing) return
        scope.launch {
            refreshing = true
            notice = null
            runCatching { repository.refresh() }
                .onSuccess { refreshed ->
                    snapshot = refreshed
                    schoolId = refreshed.index.schools.firstOrNull { it.id == schoolId }?.id
                    adapterId = schoolId?.let { id ->
                        refreshed.index.schools.firstOrNull { it.id == id }
                            ?.adapters?.firstOrNull { it.adapterId == adapterId }?.adapterId
                    }
                }
                .onFailure { notice = it.message ?: "目录刷新失败，已保留上次可用目录" }
            refreshing = false
        }
    }

    fun openConsent() {
        val current = selected ?: return
        notice = null
        if (current.adapter.importUrl.isBlank()) {
            notice = LEGACY_GENERAL_TOOL_ENTRY_MESSAGE
            return
        }
        val validation = runCatching { LegacyProtocol.validateSchoolUrl(current.adapter.importUrl) }
        validation.onSuccess { showConsent = true }
            .onFailure { notice = it.message ?: "该适配器的教务地址无效" }
    }

    fun downloadAndRun() {
        val current = selected ?: return
        if (downloading) return
        if (current.adapter.importUrl.isBlank()) {
            showConsent = false
            notice = LEGACY_GENERAL_TOOL_ENTRY_MESSAGE
            return
        }
        showConsent = false
        downloading = true
        notice = null
        scope.launch {
            runCatching { repository.fetchScript(current.adapter) }
                .onSuccess { fetched -> script = fetched }
                .onFailure { notice = it.message ?: "适配脚本下载失败，请重试" }
            downloading = false
        }
    }

    fun cancelPreviewAndReload() {
        if (committing) return
        completedBundle = null
        commitError = null
        reloadSignal += 1
    }

    fun commitBundle(replace: Boolean) {
        val bundle = completedBundle ?: return
        val current = selected ?: return
        if (committing) return
        committing = true
        commitError = null
        val templateName = if (bundle.slots.isNotEmpty()) {
            "${current.school.name} · 教务时间模板"
        } else {
            "默认"
        }
        vm.importLegacyBundle(bundle, replace, templateName) { result ->
            committing = false
            result.onSuccess { count ->
                completedBundle = null
                commitError = null
                onImported(bundle.courses.map(::legacyDraftAsCourse))
            }.onFailure { error ->
                commitError = error.message ?: "保存课表失败，未修改现有课表"
            }
        }
    }

    BackHandler(enabled = script == null) {
        when {
            showConsent -> if (!downloading) showConsent = false
            downloading -> Unit
            selected != null -> {
                if (openedFromPicker) {
                    returnToUnifiedPicker()
                } else {
                    adapterId = null
                    notice = null
                }
            }
            school != null -> {
                if (openedFromPicker) {
                    returnToUnifiedPicker()
                } else {
                    schoolId = null
                    adapterId = null
                    notice = null
                }
            }
            else -> onExit()
        }
    }

    PageBackground(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .testTag("legacy-import-screen"),
        ) {
            when {
                script != null && selected != null && selected.adapter.importUrl.isNotBlank() -> {
                    key("legacy-browser", reloadSignal, selected.key) {
                        LegacyBrowserStage(
                            selection = selected,
                            script = script!!,
                            onBack = {
                                script = null
                                notice = null
                            },
                            onCompleted = { bundle ->
                                completedBundle = bundle
                                commitError = null
                            },
                        )
                    }
                }
                selected != null -> {
                    LegacyAdapterConfirmStage(
                        selection = selected,
                        downloading = downloading,
                        notice = notice,
                        onBack = {
                            if (!downloading) {
                                if (openedFromPicker) {
                                    returnToUnifiedPicker()
                                } else {
                                    adapterId = null
                                    notice = null
                                }
                            }
                        },
                        onConsent = ::openConsent,
                    )
                }
                school != null -> {
                    LegacyAdapterListStage(
                        school = school,
                        onBack = {
                            schoolId = null
                            adapterId = null
                            notice = null
                        },
                        onSelect = { chosen ->
                            adapterId = chosen.adapterId
                            notice = if (chosen.importUrl.isBlank()) LEGACY_GENERAL_TOOL_ENTRY_MESSAGE else null
                        },
                    )
                }
                else -> {
                    LegacyCatalogueStage(
                        snapshot = snapshot,
                        loading = catalogueLoading,
                        refreshing = refreshing,
                        notice = notice,
                        query = query,
                        onQuery = { query = it },
                        onBack = onExit,
                        onRefresh = ::refreshCatalogue,
                        onRetryInitial = ::loadInitial,
                        onSelectSchool = { chosen ->
                            schoolId = chosen.id
                            adapterId = null
                            notice = null
                        },
                    )
                }
            }
        }
    }

    if (showConsent && selected != null) {
        LegacyConsentDialog(
            selection = selected,
            onDismiss = { if (!downloading) showConsent = false },
            onConfirm = ::downloadAndRun,
        )
    }

    completedBundle?.let { bundle ->
        val currentSchool = school
        LegacyPreviewDialog(
            bundle = bundle,
            schoolName = currentSchool?.name ?: "",
            committing = committing,
            error = commitError,
            onMerge = { commitBundle(false) },
            onReplace = { commitBundle(true) },
            onDismiss = ::cancelPreviewAndReload,
        )
    }
}

@Composable
private fun LegacyHeader(
    title: String,
    subtitle: String?,
    onBack: (() -> Unit)?,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (onBack != null) {
            GlassOutlinedButton(onClick = onBack, shape = CircleShape) {
                Icon(AppIcons.arrowBack, contentDescription = "返回", modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(2.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                fontSize = 23.sp,
                lineHeight = 29.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
private fun LegacyNotice(message: String?, modifier: Modifier = Modifier) {
    if (message.isNullOrBlank()) return
    Surface(
        modifier = modifier.fillMaxWidth().testTag("legacy-notice"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.78f),
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Text(
            message,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )
    }
}

@Composable
private fun ColumnScope.LegacyCatalogueStage(
    snapshot: LegacyCatalogueSnapshot?,
    loading: Boolean,
    refreshing: Boolean,
    notice: String?,
    query: String,
    onQuery: (String) -> Unit,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onRetryInitial: () -> Unit,
    onSelectSchool: (LegacySchool) -> Unit,
) {
    LegacyHeader(
        title = "多学校教务导入",
        subtitle = "随包学校目录 · 选择学校与适配器，登录后预览确认",
        onBack = onBack,
    )
    if (snapshot == null) {
        if (loading) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text("正在读取随包学校目录…", fontSize = 14.sp)
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("暂未读到目录", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                LegacyNotice(notice ?: "目录不可用")
                GlassButton(onClick = onRetryInitial) { Text("重试读取") }
            }
        }
        return
    }

    val schools = snapshot.index.schools
    val adaptersTotal = schools.sumOf { it.adapters.size }
    val filtered = remember(schools, query) {
        val needle = query.trim()
        if (needle.isEmpty()) {
            schools
        } else {
            schools.filter { school ->
                school.name.contains(needle, ignoreCase = true) ||
                    school.id.contains(needle, ignoreCase = true) ||
                    school.adapters.any {
                        it.adapterName.contains(needle, ignoreCase = true) ||
                            it.importUrl.contains(needle, ignoreCase = true)
                    }
            }
        }
    }
    val originLabel = when (snapshot.origin) {
        LegacyCatalogueOrigin.NETWORK -> "已刷新在线目录"
        LegacyCatalogueOrigin.CACHE -> "本机缓存目录"
        LegacyCatalogueOrigin.BUNDLED -> "随安装包附带的目录"
    }.let { "$it · 版本 ${snapshot.index.versionId.take(16)}" }

    Text(
        "这里运行的是上游社区整理的教务适配说明与脚本：主目录来自 shiguang_warehouse（星河欲转，MIT），并保留 edu-ai-dock 兼容项；并非学校官方接口。未适配的教务系统可能受登录、验证码、页面改版或网络限制影响。抓取结果必须经你预览确认，才会写入晚风课表。",
        fontSize = 12.sp,
        lineHeight = 18.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "$originLabel · ${schools.size} 所学校 / $adaptersTotal 个适配器",
            modifier = Modifier.weight(1f),
            fontSize = 11.sp,
            lineHeight = 16.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onRefresh, enabled = !refreshing) {
            if (refreshing) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(6.dp))
                Text("刷新中…", fontSize = 12.sp)
            } else {
                Icon(AppIcons.refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("刷新目录", fontSize = 12.sp)
            }
        }
    }
    LegacyNotice(notice)
    if (notice != null) Spacer(Modifier.height(8.dp))
    GlassTextField(
        value = query,
        onValueChange = onQuery,
        label = { Text("搜索学校或适配器") },
        supportingText = { Text("例：教务、青果、正方，或直接输入学校名称") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    if (filtered.isEmpty()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("没有匹配的学校", fontWeight = FontWeight.SemiBold)
            Text("试试学校名称或教务系统简称，或清空搜索。", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { onQuery("") }) { Text("清空搜索") }
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(filtered, key = { it.id }) { school ->
                Surface(
                    onClick = { onSelectSchool(school) },
                    modifier = Modifier.fillMaxWidth().testTag("legacy-school-${school.id}").liquidGlass(AppShapes.card),
                    shape = AppShapes.card,
                    color = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier.size(42.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                school.initial.ifBlank { school.name.take(1) }.take(1),
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                school.name,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp,
                                lineHeight = 22.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val names = school.adapters.joinToString(" / ") { it.adapterName }.take(90)
                            Text(
                                if (school.adapters.isEmpty()) "暂无适配器"
                                else "${school.adapters.size} 个适配器 · ${names.ifBlank { "查看说明" }}",
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            AppIcons.chevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(14.dp)) }
        }
    }
}

@Composable
private fun ColumnScope.LegacyAdapterListStage(
    school: LegacySchool,
    onBack: () -> Unit,
    onSelect: (LegacyAdapter) -> Unit,
) {
    LegacyHeader(title = school.name, subtitle = "${school.adapters.size} 个上游适配器", onBack = onBack)
    if (school.adapters.isEmpty()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("这所学校暂时没有适配器", fontWeight = FontWeight.SemiBold)
            Text("可以返回选择其他学校，或使用 AI 导入。", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxWidth().weight(1f),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        item {
            Text(
                "适配器是学校同学或社区维护的页面操作脚本。不同维护者的适配器可能对应不同教务入口；先看描述再选择。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(school.adapters, key = { it.adapterId }) { adapter ->
            Surface(
                onClick = { onSelect(adapter) },
                modifier = Modifier.fillMaxWidth().testTag("legacy-adapter-${adapter.adapterId}").liquidGlass(AppShapes.card),
                shape = AppShapes.card,
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            adapter.adapterName.ifBlank { "教务适配器" },
                            modifier = Modifier.weight(1f),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 17.sp,
                            lineHeight = 23.sp,
                        )
                        Icon(AppIcons.chevronRight, contentDescription = null, modifier = Modifier.size(21.dp))
                    }
                    Text(
                        adapter.description.ifBlank { "未提供适配器说明，请谨慎运行。" },
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (adapter.maintainer.isNotBlank()) {
                        Text(
                            "维护者：${adapter.maintainer}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        adapter.importUrl.ifBlank { "未提供固定教务入口 · 需在本校教务网页内使用" },
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = if (adapter.importUrl.isBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        item { Spacer(Modifier.height(14.dp)) }
    }
}

@Composable
private fun ColumnScope.LegacyAdapterConfirmStage(
    selection: com.yunshu.time.edu.legacy.LegacySelection,
    downloading: Boolean,
    notice: String?,
    onBack: () -> Unit,
    onConsent: () -> Unit,
) {
    val adapter = selection.adapter
    LegacyHeader(
        title = adapter.adapterName.ifBlank { "教务适配器" },
        subtitle = "${selection.school.name} · 运行前确认",
        onBack = onBack,
    )
    Column(
        modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().liquidGlass(AppShapes.card),
            shape = AppShapes.card,
            color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (adapter.importUrl.isBlank()) "未提供固定教务入口" else "即将连接的教务入口",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    adapter.importUrl.ifBlank { LEGACY_GENERAL_TOOL_ENTRY_MESSAGE },
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (adapter.importUrl.isBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
                    if (adapter.description.isNotBlank()) {
                        Text(adapter.description, fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (LegacyCompatibility.mayEmitCustomTime(adapter)) {
                        Text(
                            "已知兼容性限制 · ${LegacyCompatibility.CUSTOM_TIME_LIMIT}",
                            modifier = Modifier.testTag("legacy-compat-${adapter.adapterId}"),
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (adapter.maintainer.isNotBlank()) {
                    Text("适配器维护者：${adapter.maintainer}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("脚本来源标识：${adapter.assetJsPath}", fontSize = 11.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text("运行后会发生什么", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        LegionStep("1", "打开上面的教务网页。你需要在该网页中自行登录，并进入当前学期的课表页面；晚风课表不会索取或保存你的教务密码。")
        LegionStep("2", "适配器读取页面并暂存课程、可能提交学期配置或作息时间。遇到需要选择的对话框时，由你在晚风课表里决定。")
        LegionStep("3", "抓取结束后先显示预览。只有你再次点击「合并导入」或「覆盖导入」，课程才会保存到本机课表。")
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Text(
                "隐私与限制：适配器由上游社区维护，本应用无法保证每个学校的页面兼容性或后续更新。脚本及其请求遵循上游仓库的实现；同意前不会加载或执行适配代码，只有未随包的兼容脚本会按需下载。教务页面若为 HTTP，本机只为附带目录中的已知教务域名放行明文访问。",
                modifier = Modifier.padding(14.dp),
                fontSize = 12.sp,
                lineHeight = 18.sp,
            )
        }
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth().testTag("legacy-adapter-limits"),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("当前版本的已知限制（运行前必读）", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text(
                    LegacyCompatibility.DURATION_LIMIT,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
                if (LegacyCompatibility.mayEmitCustomTime(adapter)) {
                    Text(
                        "上游适配器风险：${LegacyCompatibility.CUSTOM_TIME_LIMIT}",
                        modifier = Modifier.testTag("legacy-customtime-warning"),
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        LegacyNotice(notice)
        Spacer(Modifier.height(2.dp))
        GlassButton(
            onClick = onConsent,
            enabled = !downloading && adapter.importUrl.isNotBlank(),
            modifier = Modifier.fillMaxWidth().testTag("legacy-open-consent"),
        ) {
            if (downloading) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(if (adapter.source == LegacyAdapterSource.SHIGUANG) "正在加载随包适配脚本…" else "正在下载适配脚本…")
            } else {
                Text(
                    if (adapter.source == LegacyAdapterSource.SHIGUANG) "查看运行确认（脚本随安装包提供）"
                    else "查看运行确认（同意后下载脚本）",
                )
            }
        }
        if (downloading) {
            Text("完成后会自动进入运行确认，请勿离开本页。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun LegionStep(number: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)) {
            Text(
                number,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                color = MaterialTheme.colorScheme.primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(text, modifier = Modifier.weight(1f), fontSize = 13.sp, lineHeight = 20.sp)
    }
}

@Composable
private fun LegacyConsentDialog(
    selection: com.yunshu.time.edu.legacy.LegacySelection,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val adapter = selection.adapter
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("运行上游适配器脚本？") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("学校：${selection.school.name}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("适配器：${adapter.adapterName}", fontSize = 14.sp)
                Text(
                    if (adapter.source == LegacyAdapterSource.SHIGUANG) {
                        "点击同意后，晚风课表会在本机隔离的 WebView 中加载随安装包提供的 shiguang_warehouse 适配脚本，打开教务网页，并在你登录、进入课表页后执行页面操作。脚本可以暂存抓取结果、显示提示或请求选择；单独的它不能直接改写你的课表。"
                    } else {
                        "点击同意后，晚风课表会从 edu-ai-dock 的 GitHub 仓库或其 Gitee 镜像下载这一个适配脚本（需要联网），在本机隔离的 WebView 中打开教务网页，并在你登录、进入课表页后执行页面操作。脚本可以暂存抓取结果、显示提示或请求选择；单独的它不能直接改写你的课表。"
                    },
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                )
                Text(
                    "该脚本由社区维护，不是学校官方程序。若页面不兼容、登录失败或脚本请求不支持的能力，会停止本次写入。你可以随时返回，不同意不会加载、下载或执行任何适配代码。",
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "已知限制：${LegacyCompatibility.DURATION_LIMIT}" +
                        if (LegacyCompatibility.mayEmitCustomTime(adapter)) "\n${LegacyCompatibility.CUSTOM_TIME_LIMIT}" else "",
                    fontSize = 12.sp,
                    lineHeight = 19.sp,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        confirmButton = {
            GlassButton(onClick = onConfirm, modifier = Modifier.testTag("legacy-consent-confirm")) {
                Text(if (adapter.source == LegacyAdapterSource.SHIGUANG) "同意，加载并运行" else "同意并下载运行")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("暂不运行") }
        },
    )
}

private fun legacyDraftAsCourse(draft: LegacyCourseDraft): Course = Course(
    name = draft.name,
    location = draft.position,
    teacher = draft.teacher,
    remark = draft.remark,
    dayIndex = draft.day - 1,
    startSection = draft.startSection,
    endSection = draft.endSection,
    weeks = draft.weeks,
)

private val weekdayNames = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

private fun weekSummary(weeks: List<Int>): String {
    if (weeks.isEmpty()) return "无教学周"
    return weeks.sorted().joinToString("、") { it.toString() }.let { "第 $it 周" }
}

@Composable
private fun LegacyPreviewDialog(
    bundle: LegacyImportBundle,
    schoolName: String,
    committing: Boolean,
    error: String?,
    onMerge: () -> Unit,
    onReplace: () -> Unit,
    onDismiss: () -> Unit,
) {
    val config = bundle.config
    val configLines = buildList {
        config.semesterStartDate?.let { add("开学日期：$it") }
        config.semesterTotalWeeks?.let { add("学期周数：$it 周") }
        config.firstDayOfWeek?.let { add("每周起始列：${if (it == 7) "周日" else "周一"}") }
    }
    val ignoredDurations = config.hasIgnoredDurationPreferences ||
        config.classDurationMinutes != null || config.breakDurationMinutes != null
    val slots = bundle.slots
    GlassAlertDialog(
        onDismissRequest = { if (!committing) onDismiss() },
        wide = true,
        title = { Text("导入预览 · 先确认再写入") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Text(
                    "${schoolName.ifBlank { "当前学校" }} · 适配器已暂存 ${bundle.courses.size} 门课程",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 21.sp,
                )
                Text(
                    if (configLines.isEmpty()) "学期配置：适配器未提交，沿用当前设置。"
                    else "学期配置：${configLines.joinToString("；")}",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
                if (ignoredDurations) {
                    Text(
                        "不保存的配置偏好（已忽略）：" +
                            (config.classDurationMinutes?.let { "每节课 $it 分钟" } ?: "每节课分钟数") +
                            "；" +
                            (config.breakDurationMinutes?.let { "课间 $it 分钟" } ?: "课间分钟数") +
                            "。晚风当前不持久化 defaultClassDuration / defaultBreakDuration，它们不会应用到模板，也不会改变已有作息。请核对下方节次时间后再确认是否导入。",
                        modifier = Modifier.testTag("legacy-duration-warning"),
                        fontSize = 12.sp,
                        lineHeight = 19.sp,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    if (slots.isEmpty()) "作息模板：适配器未提交，沿用当前作息。"
                    else "作息模板：将使用/新建 ${slots.size} 节（${slots.first().start}–${slots.last().end}）。",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
                Text("课程预览（最多显示前 12 条）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                bundle.courses.take(12).forEachIndexed { index, course ->
                    Surface(
                        shape = AppShapes.chip,
                        color = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth().liquidGlass(AppShapes.chip),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
                            Text(
                                "${index + 1}. ${course.name}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                lineHeight = 18.sp,
                            )
                            Text(
                                "${weekdayNames.getOrElse(course.day - 1) { "周?" }} 第 ${course.startSection}–${course.endSection} 节 · ${weekSummary(course.weeks)}" +
                                    if (course.position.isNotBlank()) " · ${course.position}" else "",
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (bundle.courses.size > 12) {
                    Text("其余 ${bundle.courses.size - 12} 门课程也会一并导入。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    "合并导入会保留现有手动课程，跳过完全相同的课程；若现有课程使用不同的学期起点、周数、周起始列或作息模板，会拒绝导入以免错位。覆盖导入会替换现有课程并重新保存恢复点。两种方式都只在本机处理。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!error.isNullOrBlank()) {
                    Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, lineHeight = 19.sp)
                }
            }
        },
        confirmButton = {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                GlassButton(
                    onClick = onMerge,
                    enabled = !committing,
                    modifier = Modifier.fillMaxWidth().testTag("legacy-preview-merge"),
                ) {
                    if (committing) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    if (committing) Spacer(Modifier.width(6.dp))
                    Text(if (committing) "正在保存…" else "合并导入（保留现有课程）")
                }
                GlassOutlinedButton(
                    onClick = onReplace,
                    enabled = !committing,
                    modifier = Modifier.fillMaxWidth().testTag("legacy-preview-replace"),
                ) {
                    Text("覆盖导入（替换现有课程）")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !committing) { Text("取消并重新提取") }
        },
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ColumnScope.LegacyBrowserStage(
    selection: com.yunshu.time.edu.legacy.LegacySelection,
    script: LegacyScript,
    onBack: () -> Unit,
    onCompleted: (LegacyImportBundle) -> Unit,
) {
    val context = LocalContext.current
    var retryGeneration by remember { mutableStateOf(0) }
    val generation = retryGeneration
    var pageStatus by remember { mutableStateOf("正在加载教务页面…") }
    var pageReady by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(LegacyBridgeEvent.Progress(0, false, 0)) }
    var activeDialog by remember { mutableStateOf<LegacyDialogRequest?>(null) }
    var promptValue by remember { mutableStateOf("") }
    var toast by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var failureUnsupported by remember { mutableStateOf(false) }
    var browserError by remember { mutableStateOf<String?>(null) }
    var currentWebView by remember { mutableStateOf<WebView?>(null) }

    val controller = remember(generation) {
        LegacyBridgeController { event ->
            when (event) {
                is LegacyBridgeEvent.Progress -> {
                    progress = event
                    if (pageReady) pageStatus = "适配器正在读取页面…"
                }
                is LegacyBridgeEvent.Dialog -> activeDialog = event.request
                is LegacyBridgeEvent.DismissDialog -> {
                    if ((activeDialog as? LegacyDialogRequest.Alert)?.id == event.id ||
                        (activeDialog as? LegacyDialogRequest.SingleChoice)?.id == event.id ||
                        (activeDialog as? LegacyDialogRequest.Prompt)?.id == event.id
                    ) {
                        activeDialog = null
                    }
                }
                is LegacyBridgeEvent.Toast -> toast = System.nanoTime() to event.message
                is LegacyBridgeEvent.Completed -> {
                    activeDialog = null
                    failure = null
                    failureUnsupported = false
                    pageStatus = "读取完成 · 等待你确认"
                    onCompleted(event.bundle)
                }
                is LegacyBridgeEvent.Failed -> {
                    activeDialog = null
                    failure = event.message
                    failureUnsupported = event.unsupported
                    pageStatus = "适配器已停止"
                }
                LegacyBridgeEvent.Reset -> {
                    activeDialog = null
                    failure = null
                    failureUnsupported = false
                    progress = LegacyBridgeEvent.Progress(0, false, 0)
                }
            }
        }
    }

    LaunchedEffect(activeDialog?.id) {
        promptValue = (activeDialog as? LegacyDialogRequest.Prompt)?.defaultValue.orEmpty()
    }

    BackHandler {
        val web = currentWebView
        if (web != null && web.canGoBack()) web.goBack() else onBack()
    }
    LaunchedEffect(toast?.first) {
        if (toast != null) {
            delay(3200)
            toast = null
        }
    }
    DisposableEffect(controller) { onDispose { controller.detach() } }

    LegacyHeader(
        title = selection.adapter.adapterName.ifBlank { "教务适配器" },
        subtitle = "${selection.school.name} · ${when {
            selection.adapter.source == LegacyAdapterSource.SHIGUANG -> "已加载随包适配脚本"
            script.fromCache -> "使用已缓存的脚本"
            else -> "已下载适配脚本"
        }}",
        onBack = {
            val web = currentWebView
            if (web != null && web.canGoBack()) web.goBack() else onBack()
        },
    )

    Surface(
        shape = AppShapes.chip,
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().liquidGlass(AppShapes.chip),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(
                if (failure != null || browserError != null) MaterialTheme.colorScheme.error
                else if (pageReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            ))
            Text(
                pageStatus,
                modifier = Modifier.weight(1f),
                fontSize = 12.sp,
                lineHeight = 17.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (progress.courseCount > 0 || progress.hasConfig || progress.slotCount > 0) {
                Text(
                    "${progress.courseCount} 门暂存",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
    if (!pageReady && browserError == null) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp))
    }
    Spacer(Modifier.height(8.dp))

    Box(
        modifier = Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(18.dp))
            .background(Color.White),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { webContext ->
                WebView(webContext).apply {
                    setBackgroundColor(Color.White.hashCode())
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        userAgentString = EduSchools.DESKTOP_UA
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        builtInZoomControls = false
                        displayZoomControls = false
                        allowFileAccess = false
                        allowContentAccess = false
                        setSupportMultipleWindows(false)
                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    }
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    controller.attach(this)
                    // The interface stays inert until onPageFinished activates a target-origin session.
                    addJavascriptInterface(controller, LEGACY_BRIDGE_NAME)
                    webViewClient = object : WebViewClient() {
                        private var pageFailed = false

                        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                            pageFailed = false
                            controller.invalidatePage()
                            pageReady = false
                            pageStatus = "正在加载教务页面…"
                            browserError = null
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (view == null || view !== currentWebView || pageFailed) return
                            val finishedUrl = view.url ?: url.orEmpty()
                            if (!sameLegacyHost(finishedUrl, selection.adapter.importUrl)) {
                                pageStatus = "请在该教务网页完成登录并进入课表页"
                                pageReady = false
                                return
                            }
                            pageReady = true
                            pageStatus = "页面已加载 · 正在运行适配器…"
                            controller.injectShim(view)
                            controller.beginSession(view)
                            controller.injectAdapterCode(view, script.code)
                        }

                        override fun onReceivedError(
                            view: WebView, request: WebResourceRequest, error: WebResourceError,
                        ) {
                            if (!request.isForMainFrame) return
                            pageFailed = true
                            pageReady = false
                            browserError = "教务页面加载失败：${error.description ?: "网络错误"}"
                        }

                        override fun onReceivedHttpError(
                            view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse,
                        ) {
                            if (!request.isForMainFrame) return
                            if (errorResponse.statusCode >= 400) {
                                browserError = "教务页面返回 HTTP ${errorResponse.statusCode}，请重试或检查入口地址。"
                            }
                        }

                        override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                            pageFailed = true
                            pageReady = false
                            handler?.cancel()
                            browserError = "教务网站证书校验失败，已阻止访问。"
                        }

                        override fun onRenderProcessGone(
                            view: WebView?, detail: RenderProcessGoneDetail?,
                        ): Boolean {
                            pageFailed = true
                            pageReady = false
                            controller.invalidatePage()
                            browserError = "教务页面渲染进程异常退出。请点击重新加载后再试。"
                            return true
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(message: android.webkit.ConsoleMessage?): Boolean {
                            if (message != null) {
                                Log.d("LegacyImportWeb", "${message.message()} (${message.lineNumber()})")
                            }
                            return true
                        }
                    }
                    currentWebView = this
                    selection.adapter.importUrl.takeIf { it.isNotBlank() }?.let(::loadUrl)
                }
            },
            onRelease = { web ->
                if (currentWebView === web) currentWebView = null
                controller.detach()
                web.stopLoading()
                web.removeJavascriptInterface(LEGACY_BRIDGE_NAME)
                web.webViewClient = WebViewClient()
                web.webChromeClient = null
                web.destroy()
            },
            update = { web -> if (currentWebView !== web) currentWebView = web },
        )

        browserError?.let { message ->
            LegacyBrowserErrorOverlay(
                message = message,
                onRetry = {
                    browserError = null
                    failure = null
                    pageReady = false
                    pageStatus = "正在重新加载…"
                    currentWebView?.stopLoading()
                    retryGeneration += 1
                },
                onBack = onBack,
            )
        }

        failure?.let { message ->
            LegacyAdapterFailureOverlay(
                message = message,
                unsupported = failureUnsupported,
                onReload = {
                    failure = null
                    failureUnsupported = false
                    pageReady = false
                    pageStatus = "正在重新加载以重试…"
                    currentWebView?.reload()
                },
                onBack = onBack,
            )
        }

        if (!pageReady && browserError == null && failure == null) {
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).padding(14.dp).liquidGlass(AppShapes.cardSmall),
                shape = AppShapes.cardSmall,
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("正在打开教务网页；如长时间空白，可返回重试", fontSize = 12.sp, lineHeight = 17.sp)
                }
            }
        }

        if (toast != null && pageReady && pageStatus != "读取完成 · 等待你确认") {
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                shadowElevation = 4.dp,
            ) {
                Text(
                    toast?.second.orEmpty(),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                )
            }
        }
    }

    Spacer(Modifier.height(7.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "全程由你在教务网页中登录；读取完成后会弹出导入预览。",
            modifier = Modifier.weight(1f),
            fontSize = 11.sp,
            lineHeight = 16.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(
            onClick = {
                if (currentWebView != null) {
                    pageReady = false
                    failure = null
                    browserError = null
                    pageStatus = "正在重新执行适配器…"
                    currentWebView?.reload()
                }
            },
            enabled = currentWebView != null,
        ) {
            Icon(AppIcons.refresh, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(3.dp))
            Text("重新加载", fontSize = 12.sp)
        }
    }

    activeDialog?.let { request ->
        when (request) {
            is LegacyDialogRequest.Alert -> GlassAlertDialog(
                onDismissRequest = { controller.cancelAlert(request.id) },
                title = { Text("上游提示 · ${request.title.ifBlank { "适配器消息" }}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "这是适配器发出的提示，可能涉及错误或流程完成；不代表课程已保存。只有随后导入预览里的合并/覆盖确认才会写入晚风课表。",
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(request.message, fontSize = 14.sp, lineHeight = 21.sp)
                    }
                },
                dismissButton = {
                    GlassOutlinedButton(onClick = { controller.cancelAlert(request.id) }) {
                        Text("取消")
                    }
                },
                confirmButton = {
                    GlassButton(onClick = { controller.confirmAlert(request.id) }) {
                        Text(request.button.ifBlank { "知道了" })
                    }
                },
            )
            is LegacyDialogRequest.SingleChoice -> GlassAlertDialog(
                onDismissRequest = { controller.chooseOption(request.id, null) },
                title = { Text(request.title.ifBlank { "请选择" }) },
                text = {
                    Column(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        request.options.forEachIndexed { index, option ->
                            Surface(
                                onClick = { controller.chooseOption(request.id, index) },
                                shape = AppShapes.cardSmall,
                                color = Color.Transparent,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.fillMaxWidth().liquidGlass(AppShapes.cardSmall),
                            ) {
                                Text(
                                    option,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    fontSize = 14.sp,
                                    lineHeight = 20.sp,
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    GlassButton(onClick = { controller.chooseOption(request.id, null) }) { Text("取消") }
                },
            )
            is LegacyDialogRequest.Prompt -> GlassAlertDialog(
                onDismissRequest = { controller.cancelPrompt(request.id) },
                title = { Text(request.title.ifBlank { "请输入" }) },
                text = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            "教务脚本需要你补充一项信息；输入会先经过脚本自带的校验，未通过不会写入学号或课表。",
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (request.message.isNotBlank()) {
                            Text(request.message, fontSize = 14.sp, lineHeight = 21.sp)
                        }
                        GlassTextField(
                            value = promptValue,
                            onValueChange = { if (it.length <= 512) promptValue = it },
                            label = { Text("输入内容") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            modifier = Modifier.fillMaxWidth().testTag("legacy-prompt-input"),
                        )
                    }
                },
                dismissButton = {
                    GlassOutlinedButton(onClick = { controller.cancelPrompt(request.id) }) {
                        Text("取消")
                    }
                },
                confirmButton = {
                    GlassButton(onClick = { controller.confirmPrompt(request.id, promptValue) }) {
                        Text("提交")
                    }
                },
            )
        }
    }
}

private const val LEGACY_BRIDGE_NAME = "NexioLegacyNative"

private fun sameLegacyHost(candidateUrl: String, targetUrl: String): Boolean {
    fun host(value: String): String? = runCatching {
        val parsed = URI(value)
        val scheme = parsed.scheme?.lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https") return@runCatching null
        parsed.host?.lowercase(Locale.ROOT)?.removePrefix("www.")
    }.getOrNull()
    val candidate = host(candidateUrl) ?: return false
    val target = host(targetUrl) ?: return false
    return candidate == target
}

@Composable
private fun LegacyBrowserErrorOverlay(message: String, onRetry: () -> Unit, onBack: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.93f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("教务页面暂时打不开", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(message, textAlign = TextAlign.Center, fontSize = 13.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "可以检查网络或学校入口地址；如果是校内网络或 HTTP 地址，校外网络可能无法访问。这里不会忽略证书错误。",
                textAlign = TextAlign.Center,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton(onClick = onRetry) { Text("重新加载") }
                GlassOutlinedButton(onClick = onBack) { Text("返回确认") }
            }
        }
    }
}

@Composable
private fun LegacyAdapterFailureOverlay(
    message: String,
    unsupported: Boolean,
    onReload: () -> Unit,
    onBack: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.93f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (unsupported) "当前版本不支持此适配器输出" else "本次适配器未完成导入",
                modifier = Modifier.testTag("legacy-failure-title"),
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
            )
            Text(message.ifBlank { "适配器停止运行，没有写入任何课程。" }, textAlign = TextAlign.Center, fontSize = 13.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                if (unsupported) {
                    "这是明确的兼容性限制，不是网络故障或 JSON 解析错误。为避免丢失或错排，晚风已拒绝整次暂存；尚未写入或覆盖任何课程。你仍可返回选择其他适配器。"
                } else {
                    "可能是页面还没有进入课表、学期未开始、学校页面已改版，或脚本请求了不支持的能力。没有任何课程被写入现有课表。"
                },
                textAlign = TextAlign.Center,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton(onClick = onReload) { Text("重新执行适配器") }
                GlassOutlinedButton(onClick = onBack) { Text("返回确认") }
            }
        }
    }
}
