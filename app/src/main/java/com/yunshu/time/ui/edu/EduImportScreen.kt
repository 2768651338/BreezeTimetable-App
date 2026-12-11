package com.yunshu.time.ui.edu

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.http.SslError
import android.util.Log
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.CookieManager
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.yunshu.time.ui.components.GlassButton as Button
import com.yunshu.time.ui.components.GlassAlertDialog as AlertDialog
import com.yunshu.time.ui.components.GlassOutlinedButton as OutlinedButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import com.yunshu.time.data.model.Course
import com.yunshu.time.data.repo.CloudRepository
import com.yunshu.time.ui.theme.AppIcons
import com.yunshu.time.ui.theme.PageBackground
import com.yunshu.time.ui.theme.liquidGlass
import com.yunshu.time.ui.timetable.TimetableViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import java.util.Base64
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 教务导入：桌面 UA 加载教务课表页，通过 DOM 采集课表并分片传输。
 * 适配方式交后端确定性解析，通用方式交 AI 解析；页面标题不参与传输。
 */
private const val EDU_CHUNK_SIZE = 16_384
// 每个 UTF-16 字符最多占 3 个 UTF-8 字节，Base64 上限因此为 HTML 字符上限的 4 倍。
private const val EDU_MAX_BASE64_LENGTH = CloudRepository.MAX_IMPORT_JSON * 4
private const val EDU_MAX_CHUNKS = (EDU_MAX_BASE64_LENGTH + EDU_CHUNK_SIZE - 1) / EDU_CHUNK_SIZE
private const val EDU_PAGE_TIMEOUT_MS = 45_000L
private const val EDU_JS_TIMEOUT_MS = 10_000L
private const val EDU_SESSION_TIMEOUT_MS = 10_000L
private const val EDU_COLLECT_TIMEOUT_MS = 60_000L
private const val EDU_PARSE_TIMEOUT_MS = 60_000L
private const val EDU_AI_PARSE_TIMEOUT_MS = 150_000L
// AI 输入按 UTF-8 字节计；默认值与服务端 ai.maxInputBytes 一致，运行时以 eduAiInfo 下发值为准。
private const val EDU_AI_MAX_INPUT_BYTES = 256 * 1024
private const val EDU_IMPORT_TIMEOUT_MS = 30_000L
private const val EDU_READY_STATUS = "登录教务系统后进入课表查询页面，再点击「解析课表」"
private const val EDU_NAVIGATION_CANCELLED = "页面已跳转，导入等待已取消，请在课表页重新解析"

private enum class EduImportPhase { IDLE, COLLECTING, PARSING, IMPORTING }

private fun collectEduJs(attempt: Long, ai: Boolean, guatCollector: String?, linkCollector: String): String = """
    (function() {
        try {
            delete window.__yunshuChunks;
            var documents = [];
            var inaccessibleFrame = false;
            function isElementVisible(element) {
                if (!element || !element.isConnected || element.getClientRects().length === 0) return false;
                var box = element.getBoundingClientRect();
                if (box.width <= 0 || box.height <= 0) return false;
                var ownerWindow = element.ownerDocument.defaultView;
                if (!ownerWindow) return false;
                for (var current = element; current; current = current.parentElement) {
                    var style = ownerWindow.getComputedStyle(current);
                    if (current.hidden || style.display === 'none' || style.visibility === 'hidden' ||
                        style.visibility === 'collapse' || Number(style.opacity) === 0 ||
                        style.getPropertyValue('content-visibility') === 'hidden') return false;
                }
                return true;
            }
            function isDocumentVisible(doc) {
                for (var current = doc; current !== document;) {
                    var frame = current.defaultView && current.defaultView.frameElement;
                    if (!frame || !isElementVisible(frame)) return false;
                    current = frame.ownerDocument;
                }
                return true;
            }
            function isTableVisible(table) {
                return isElementVisible(table) && isDocumentVisible(table.ownerDocument);
            }
            function visitDocument(doc, depth) {
                if (!doc || depth > 8 || documents.length >= 64 || documents.indexOf(doc) >= 0 || !isDocumentVisible(doc)) return;
                documents.push(doc);
                var frames = doc.querySelectorAll('iframe, frame');
                for (var i = 0; i < frames.length; i++) {
                    if (!isElementVisible(frames[i])) continue;
                    try {
                        var child = frames[i].contentDocument;
                        if (child) visitDocument(child, depth + 1);
                        else inaccessibleFrame = true;
                    } catch (error) {
                        inaccessibleFrame = true;
                    }
                }
            }
            visitDocument(document, 0);

            function documentPriority(doc) {
                var priority = doc === document ? 0 : 10;
                var path = new URL(doc.URL, document.baseURI).pathname;
                if (/学期.*课表|个人课表信息/.test(doc.title || '') || path.indexOf('/xskb/') >= 0) priority += 100;
                return priority;
            }
            documents.sort(function(a, b) { return documentPriority(b) - documentPriority(a); });

            ${guatCollector.orEmpty()}
            $linkCollector
            var html;
            if (${guatCollector != null}) {
                var guat = collectGuatTimetable(documents, isTableVisible);
                if (guat.error) return guat.error;
                html = JSON.stringify(guat);
            } else {

            function findKnownTable(doc, selector) {
                var matches = doc.querySelectorAll(selector);
                for (var j = 0; j < matches.length; j++) {
                    if (isTableVisible(matches[j]) && matches[j].rows.length > 0 && !matches[j].querySelector('input[type="password"]')) return matches[j];
                }
                return null;
            }

            function isTimetable(candidate) {
                if (!isTableVisible(candidate) || candidate.rows.length < 3 || candidate.querySelector('input[type="password"]')) return false;
                var weekdays = new Set();
                var sectionHeading = false;
                var sectionRows = 0;
                for (var r = 0; r < candidate.rows.length; r++) {
                    var cells = candidate.rows[r].cells;
                    var isSection = false;
                    for (var c = 0; c < cells.length; c++) {
                        var text = (cells[c].textContent || '').replace(/\s+/g, '');
                        if (r < 4) {
                            var day = text.match(/^(?:星期|周)([一二三四五六日天])/);
                            if (day) weekdays.add(day[1] === '天' ? '日' : day[1]);
                            if (/^(?:节次|节数|时间段)$/.test(text)) sectionHeading = true;
                        }
                        if (c < 2 && cells.length >= 6) {
                            if (/^(?:第)?[0-9一二三四五六七八九十]+(?:[-~～—、][0-9一二三四五六七八九十]+)?(?:[大小]?节|节次)$/.test(text)) isSection = true;
                            if (sectionHeading && /^[0-9]+(?:[-~～—、][0-9]+)?$/.test(text)) isSection = true;
                        }
                    }
                    if (isSection) sectionRows++;
                }
                var courseCells = candidate.querySelectorAll('.kbcontent');
                var hasCourseCells = false;
                for (var k = 0; k < courseCells.length; k++) {
                    if (courseCells[k].closest('table') === candidate) hasCourseCells = true;
                }
                return weekdays.size >= 5 && (sectionRows >= 2 || hasCourseCells);
            }

            // 优先可见的学期课表文档；隐藏主页及其表格不能作为后备候选。
            var table = null;
            for (var d = 0; d < documents.length; d++) {
                table = findKnownTable(documents[d], 'table.qz-weeklyTable') || findKnownTable(documents[d], 'table#kbtable');
                if (!table) {
                    var tables = documents[d].querySelectorAll('table');
                    for (var t = 0; t < tables.length; t++) {
                        if (isTimetable(tables[t]) && (!table || tables[t].rows.length > table.rows.length)) table = tables[t];
                    }
                }
                if (table) break;
            }
            if ($ai && documents.some(function(doc) {
                return Array.from(doc.querySelectorAll('input[type="password"]')).some(isElementVisible);
            })) return 'LOGIN_PAGE';
            var clone;
            if (table) {
                if (!isTableVisible(table)) return 'NONE';
                clone = table.cloneNode(true);
                if ($ai) {
                    // 悬浮详情与隐藏课程不能送入 AI；按原页面的真实样式判断，保留表格结构和换行。
                    var originalElements = table.querySelectorAll('*');
                    var clonedElements = clone.querySelectorAll('*');
                    for (var e = 0; e < originalElements.length; e++) {
                        var original = originalElements[e];
                        var style = original.ownerDocument.defaultView.getComputedStyle(original);
                        if (original.hidden || style.display === 'none' || style.visibility === 'hidden' ||
                            style.visibility === 'collapse' || Number(style.opacity) === 0 ||
                            style.getPropertyValue('content-visibility') === 'hidden') {
                            var hiddenClone = clonedElements[e];
                            if (hiddenClone.parentNode) hiddenClone.parentNode.removeChild(hiddenClone);
                        }
                    }
                }
            } else if ($ai) {
                if (typeof findTimetableLinks === 'function') {
                    var links = findTimetableLinks(documents, isElementVisible);
                    if (links.length) return 'LINKS:' + JSON.stringify(links);
                }
                var readable = documents.filter(function(doc) { return doc.body && doc.body.innerText.trim(); });
                readable.sort(function(a, b) { return b.body.innerText.length - a.body.innerText.length; });
                if (!readable.length) return 'NONE';
                clone = document.createElement('pre');
                clone.textContent = readable[0].body.innerText;
            } else return inaccessibleFrame ? 'FRAME_TABLE_UNAVAILABLE' : 'NONE';
            var scripts = clone.querySelectorAll('script, input, textarea, select, style, iframe, frame, object, embed, img');
            for (var j = 0; j < scripts.length; j++) scripts[j].parentNode.removeChild(scripts[j]);
            if ($ai) {
                Array.from(clone.querySelectorAll('*')).concat([clone]).forEach(function(element) {
                    Array.from(element.attributes).forEach(function(attribute) {
                        if (['rowspan', 'colspan', 'class'].indexOf(attribute.name) < 0) element.removeAttribute(attribute.name);
                    });
                });
            }
            html = clone.outerHTML;
            }
            // 与服务端同一口径：按 UTF-8 字节判断上限，避免中文字符数放行后被服务端拒绝。
            if ($ai) {
                var bytes = 0;
                try { bytes = new TextEncoder().encode(html).length; }
                catch (e) { bytes = unescape(encodeURIComponent(html)).length; }
                if (bytes > $EDU_AI_MAX_INPUT_BYTES) return 'AI_TOO_LARGE';
            }
            if (html.length > ${CloudRepository.MAX_IMPORT_JSON}) return 'TOO_LARGE';
            var b64 = btoa(unescape(encodeURIComponent(html)));
            if (b64.length > $EDU_MAX_BASE64_LENGTH) return 'TOO_LARGE';
            var size = $EDU_CHUNK_SIZE;
            var n = Math.ceil(b64.length / size);
            var pieces = [];
            for (var k = 0; k < n; k++) pieces.push(b64.substring(k * size, (k + 1) * size));
            window.__yunshuChunks = { id: '$attempt', pieces: pieces };
            return 'YUNSHU_EDU_READY:' + n;
        } catch (error) {
            delete window.__yunshuChunks;
            return 'YUNSHU_EDU_ERROR';
        }
    })();
""".trimIndent()

private suspend fun WebView.evaluateEduString(script: String): String = withTimeout(EDU_JS_TIMEOUT_MS) {
    suspendCancellableCoroutine { continuation ->
        try {
            evaluateJavascript(script) { result ->
                if (!continuation.isActive) return@evaluateJavascript
                continuation.resumeWith(runCatching {
                    check(result != null && result.length <= EDU_CHUNK_SIZE * 6 + 2) {
                        "网页返回的采集数据异常，请重新解析"
                    }
                    try {
                        Json.decodeFromString<String>(result)
                    } catch (error: SerializationException) {
                        throw IllegalStateException("网页返回的采集数据无效，请重新解析", error)
                    }
                })
            }
        } catch (error: Exception) {
            if (continuation.isActive) continuation.resumeWithException(error)
        }
    }
}

private data class EduPageLink(val url: String, val label: String, val host: String)

private sealed interface EduCapture {
    data class Page(val content: String, val notices: List<String>) : EduCapture
    data class Links(val items: List<EduPageLink>) : EduCapture
}

private fun readTimetableLinks(payload: String): List<EduPageLink> {
    val entries = Json.parseToJsonElement(payload) as? JsonArray ?: return emptyList()
    return entries.take(8).mapNotNull { entry ->
        val fields = entry as? JsonObject ?: return@mapNotNull null
        val target = (fields["url"] as? JsonPrimitive)?.contentOrNull
            ?.takeIf { it.length <= 2048 } ?: return@mapNotNull null
        val uri = runCatching { URI(target) }.getOrNull() ?: return@mapNotNull null
        val host = uri.host ?: return@mapNotNull null
        if (uri.scheme != "https" || uri.rawUserInfo != null) return@mapNotNull null
        val label = (fields["label"] as? JsonPrimitive)?.contentOrNull
            ?.take(80)?.ifBlank { "课表页面" } ?: "课表页面"
        EduPageLink(target, label, host)
    }.distinctBy { it.url }
}

/** 一次解析的完整结果：课程 + 状态文案 + 需要用户注意的提示。 */
private data class EduParseOutcome(val courses: List<Course>, val message: String, val notices: List<String>)

private suspend fun collectEduHtml(
    view: WebView,
    attempt: Long,
    ai: Boolean,
    guatCollector: String?,
    linkCollector: String,
    onProgress: (received: Int, total: Int) -> Unit
): EduCapture {
    val ready = view.evaluateEduString(collectEduJs(attempt, ai, guatCollector, linkCollector))
    if (ai && ready.startsWith("LINKS:")) {
        val links = readTimetableLinks(ready.removePrefix("LINKS:")).filter { it.url != view.url }
        check(links.isNotEmpty()) { "未找到可打开的课表链接，请进入当前学期课表后重试" }
        return EduCapture.Links(links)
    }
    when (ready) {
        "LOGIN_PAGE" -> error("请先登录教务系统，进入当前学期课表后再解析")
        "AI_TOO_LARGE" -> error("课表内容超过 AI 解析上限，请仅打开当前学期课表后重试")
        "NONE" -> error(if (guatCollector != null) "请登录后打开「教学安排 → 个人课表」，选择学期并切换到「二维表」后重试" else if (ai) "当前页面没有可读取的课表内容，请登录后进入当前学期课表" else "未找到可见的学期课表，请打开「学期理论课表」后重试")
        "GUAT_AMBIGUOUS" -> error("检测到多张课表，请仅保留需要导入的学期二维表后重试")
        "GUAT_INVALID" -> error("课表中有无法完整识别的课程，本批未导入，请重新打开个人课表二维表")
        "GUAT_EMPTY" -> error("当前学期没有已排定时间的课程，本批未导入")
        "FRAME_TABLE_UNAVAILABLE" -> error("未找到可读取的课表，请打开「学期理论课表」后重试")
        "TOO_LARGE" -> error("教务页面内容异常过大，请缩小课表范围后重试")
        "YUNSHU_EDU_ERROR" -> error("网页采集失败，请刷新课表页后重试")
    }
    check(ready.startsWith("YUNSHU_EDU_READY:")) { "网页未返回有效采集结果，请重新解析" }
    val count = ready.substringAfter("YUNSHU_EDU_READY:").toIntOrNull()
    check(count != null && count in 1..EDU_MAX_CHUNKS) { "课表分片数量异常，请重新解析" }
    val chunks = ArrayList<String>(count)
    var encodedLength = 0
    onProgress(0, count)
    repeat(count) { index ->
        val piece = view.evaluateEduString(
            """
                (function() {
                    var data = window.__yunshuChunks;
                    return data && data.id === '$attempt' ? data.pieces[$index] : null;
                })();
            """.trimIndent()
        )
        check(piece.isNotEmpty() && piece.length <= EDU_CHUNK_SIZE && (index == count - 1 || piece.length == EDU_CHUNK_SIZE)) {
            "课表分片缺失或异常，请重新解析"
        }
        check(encodedLength <= EDU_MAX_BASE64_LENGTH - piece.length) { "教务页面内容异常过大，请缩小课表范围后重试" }
        encodedLength += piece.length
        chunks.add(piece)
        onProgress(index + 1, count)
    }
    return withContext(Dispatchers.Default) {
        val html = try {
            Base64.getDecoder().decode(chunks.joinToString("")).decodeToString(throwOnInvalidSequence = true)
        } catch (error: Exception) {
            throw IllegalStateException("课表采集数据损坏，请重新解析", error)
        }
        check(html.isNotBlank()) { "课表内容为空，请确认已进入课表查询页" }
        check(html.length <= CloudRepository.MAX_IMPORT_JSON) { "教务页面内容异常过大，请缩小课表范围后重试" }
        val notices = if (guatCollector != null) {
            val payload = Json.parseToJsonElement(html) as? JsonObject ?: error("课表采集结果格式异常")
            (payload["notices"] as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty()
        } else emptyList()
        EduCapture.Page(html, notices)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun EduBrowserScreen(
    method: EduImportMethod,
    entryUrl: String,
    school: EduSchools.School?,
    onExit: () -> Unit,
    onImported: (List<Course>) -> Unit,
    vm: TimetableViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ai = method == EduImportMethod.AI
    val timetableUrl = if (ai) null else school?.timetableUrl
    val readyStatus = if (ai) "用学校账号登录教务系统，打开当前学期课表后再点击「AI 解析课表」"
        else if (timetableUrl != null) "手动进入学期课表，再点「直达课表页」"
        else if (school?.id == "guat") "登录后进入「教学安排 → 个人课表 → 二维表」，再解析"
        else EDU_READY_STATUS
    val timetableState by vm.uiState.collectAsState()

    var phase by remember { mutableStateOf(EduImportPhase.IDLE) }
    var status by remember { mutableStateOf("正在加载教务网页…") }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var screenActive by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(true) }
    var pageFailed by remember { mutableStateOf(false) }
    var initializationFailed by remember { mutableStateOf(false) }
    var rendererGone by remember { mutableStateOf(false) }
    var operationId by remember { mutableStateOf(0L) }
    var operationJob by remember { mutableStateOf<Job?>(null) }
    var total by remember { mutableStateOf(0) }
    var received by remember { mutableStateOf(0) }
    var resettingSession by remember { mutableStateOf(false) }
    var pendingCourses by remember { mutableStateOf<List<Course>?>(null) }
    var pendingNotices by remember { mutableStateOf<List<String>>(emptyList()) }
    var pendingImportError by remember { mutableStateOf<String?>(null) }
    var pendingLinks by remember { mutableStateOf<List<EduPageLink>>(emptyList()) }
    var linkSourceUrl by remember { mutableStateOf<String?>(null) }
    var skipLinkSearch by remember { mutableStateOf(false) }
    // 等待超时不会取消 VM 中已经提交的保存；真实结果返回前禁止再次提交。
    var importRequestId by remember { mutableStateOf<Long?>(null) }

    fun cancelOperation(message: String? = null) {
        operationId++
        operationJob?.cancel()
        operationJob = null
        phase = EduImportPhase.IDLE
        total = 0
        received = 0
        resettingSession = false
        if (screenActive && message != null) status = message
    }

    fun failPage(message: String) {
        if (!screenActive) return
        val importing = phase == EduImportPhase.IMPORTING
        if (!importing) cancelOperation()
        loading = false
        pageFailed = true
        pendingLinks = emptyList()
        linkSourceUrl = null
        if (!importing) status = message
    }

    fun openTimetableLink(link: EduPageLink) {
        val view = webView ?: return
        if (!screenActive || loading || phase != EduImportPhase.IDLE || linkSourceUrl != view.url) return
        pendingLinks = emptyList()
        linkSourceUrl = null
        loading = true
        status = "正在打开课表页面…"
        try {
            view.loadUrl(link.url)
            Log.i("EduImportWeb", "Opened selected timetable link")
        } catch (_: Exception) {
            Log.w("EduImportWeb", "Unable to open selected timetable link")
            failPage("无法打开课表页面，请返回教务入口后重试")
        }
    }

    fun openSchoolTimetable() {
        val target = timetableUrl ?: return
        val view = webView ?: return
        if (!screenActive || loading || pageFailed || resettingSession || pendingCourses != null ||
            phase != EduImportPhase.IDLE || importRequestId != null) return
        loading = true
        status = "正在打开课表页面…"
        try {
            view.loadUrl(target)
            Log.i("EduImportWeb", "Requested direct timetable page for ${school?.id}")
        } catch (_: Exception) {
            Log.w("EduImportWeb", "Unable to open direct timetable page for ${school?.id}")
            failPage("无法打开课表页面，请重新加载后重试")
        }
    }

    fun dismissTimetableLinks() {
        pendingLinks = emptyList()
        linkSourceUrl = null
        status = readyStatus
    }

    fun releaseBrowser(view: WebView) {
        if (webView === view) {
            if (phase != EduImportPhase.IMPORTING) cancelOperation()
            webView = null
        }
        if (!rendererGone) {
            runCatching { view.webViewClient = WebViewClient() }
            runCatching { view.stopLoading() }
        }
        runCatching { view.destroy() }
    }

    fun failInitialization(view: WebView?) {
        if (view != null) {
            runCatching { (view.parent as? ViewGroup)?.removeView(view) }
            releaseBrowser(view)
        }
        webView = null
        initializationFailed = true
        rendererGone = false
        resettingSession = false
        failPage("无可用 WebView，请安装或更新系统 WebView 组件")
    }

    fun exitScreen() {
        cancelOperation()
        onExit()
    }

    fun dismissPendingImport() {
        if (phase == EduImportPhase.IMPORTING) return
        cancelOperation()
        pendingCourses = null
        pendingImportError = null
        status = if (importRequestId != null) "已停止等待，请检查课表导入结果" else "已取消导入确认"
    }

    var previewSessionToken by remember { mutableStateOf<String?>(null) }

    fun confirmImport(replace: Boolean) {
        if (phase != EduImportPhase.IDLE || importRequestId != null || timetableState.loading) return
        val courses = pendingCourses?.takeIf { it.isNotEmpty() } ?: return
        val expectedToken = previewSessionToken
        operationId++
        val attempt = operationId
        phase = EduImportPhase.IMPORTING
        pendingImportError = null
        status = if (replace) "正在覆盖课程…" else "正在合并课程…"
        operationJob = scope.launch {
            try {
                if (expectedToken != null && expectedToken != vm.eduImportSessionToken()) {
                    pendingCourses = null
                    status = "登录状态已变化，请重新解析后确认"
                    return@launch
                }
                val result = withTimeout(EDU_IMPORT_TIMEOUT_MS) {
                    suspendCancellableCoroutine<Result<Int>> { continuation ->
                        importRequestId = attempt
                        try {
                            vm.importEduCourses(courses, replace = replace, expectedToken = expectedToken, onResult = { result ->
                                if (screenActive && importRequestId == attempt) importRequestId = null
                                if (continuation.isActive) continuation.resume(result)
                            })
                        } catch (error: Exception) {
                            if (importRequestId == attempt) importRequestId = null
                            if (continuation.isActive) continuation.resume(Result.failure(error))
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                val count = result.getOrThrow()
                check(count >= 0 && (!replace || count > 0)) { "导入未保存有效课程，请重试" }
                val message = if (count == 0) "课程已存在，无需重复导入" else "导入成功：$count 门课程"
                Toast.makeText(context.applicationContext, message, Toast.LENGTH_LONG).show()
                pendingCourses = null
                pendingImportError = null
                status = message
                onImported(courses)
            } catch (error: TimeoutCancellationException) {
                if (screenActive && operationId == attempt) {
                    val message = "导入等待超时，请先检查课表后再重试"
                    pendingImportError = message
                    status = message
                }
            } catch (error: CancellationException) {
                if (screenActive && operationId == attempt) {
                    val message = "导入已取消，请检查课表后再重试"
                    pendingImportError = message
                    status = message
                }
                throw error
            } catch (error: Exception) {
                if (screenActive && operationId == attempt) {
                    val message = error.message?.takeIf { it.isNotBlank() } ?: "导入失败，请重试"
                    pendingImportError = message
                    status = message
                }
            } finally {
                if (screenActive && operationId == attempt) {
                    phase = EduImportPhase.IDLE
                    operationJob = null
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            screenActive = false
            operationId++
            operationJob?.cancel()
        }
    }

    LaunchedEffect(webView, loading) {
        val view = webView
        if (view != null && loading) {
            delay(EDU_PAGE_TIMEOUT_MS)
            if (screenActive && webView === view && loading) {
                failPage("教务网页加载超时，请重新加载")
                view.stopLoading()
            }
        }
    }

    LaunchedEffect(resettingSession) {
        if (resettingSession) {
            delay(EDU_SESSION_TIMEOUT_MS)
            if (screenActive && resettingSession) failPage("重新登录超时，请重新加载后重试")
        }
    }

    BackHandler {
        if (pendingCourses != null) {
            dismissPendingImport()
            return@BackHandler
        }
        cancelOperation()
        val view = webView
        if (!rendererGone && view != null && view.canGoBack()) view.goBack() else onExit()
    }

    PageBackground(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).liquidGlass().height(52.dp).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = ::exitScreen) {
                    Icon(AppIcons.arrowBack, contentDescription = "返回", tint = MaterialTheme.colorScheme.onSurface)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(if (ai) "AI 智能解析" else "适配导入 · ${school?.name.orEmpty()}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                    Text(
                        status,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (phase == EduImportPhase.COLLECTING && total > 0) {
                        Text("采集中 $received/$total…", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Button(
                    onClick = {
                        if (pendingCourses != null || importRequestId != null) return@Button
                        if (phase != EduImportPhase.IDLE) {
                            cancelOperation(
                                if (phase == EduImportPhase.IMPORTING) "已停止等待，请检查课表导入结果"
                                else "已取消采集或解析，可重新解析课表"
                            )
                            return@Button
                        }
                        if (pageFailed) {
                            loading = true
                            pageFailed = false
                            if (initializationFailed || rendererGone || webView == null) {
                                initializationFailed = false
                                rendererGone = false
                                status = "正在初始化教务浏览器…"
                            } else {
                                status = "正在重新加载教务网页…"
                                try {
                                    webView?.reload()
                                } catch (_: Exception) {
                                    failPage("教务网页重新加载失败，请返回后重试")
                                } catch (_: LinkageError) {
                                    failInitialization(webView)
                                }
                            }
                            return@Button
                        }
                        val view = webView ?: return@Button
                        val searchLinks = ai && !skipLinkSearch
                        skipLinkSearch = false
                        val sourceUrl = view.url
                        operationId++
                        val attempt = operationId
                        phase = EduImportPhase.COLLECTING
                        received = 0
                        total = 0
                        status = "正在抓取课表表格…"
                        operationJob = scope.launch {
                            try {
                                val collected = withTimeout(EDU_COLLECT_TIMEOUT_MS) {
                                    val guatCollector = if (!ai && school?.id == "guat") {
                                        withContext(Dispatchers.IO) {
                                            context.assets.open("edu/guat.js").bufferedReader().use { it.readText() }
                                        }
                                    } else null
                                    val linkCollector = if (searchLinks) {
                                        withContext(Dispatchers.IO) {
                                            context.assets.open("edu/timetable-links.js").bufferedReader().use { it.readText() }
                                        }
                                    } else ""
                                    collectEduHtml(view, attempt, ai, guatCollector, linkCollector) { countReceived, countTotal ->
                                        if (screenActive && operationId == attempt) {
                                            received = countReceived
                                            total = countTotal
                                        }
                                    }
                                }
                                currentCoroutineContext().ensureActive()
                                check(view.url == sourceUrl) { "页面已跳转，请在课表查询页重新解析" }
                                if (collected is EduCapture.Links) {
                                    linkSourceUrl = sourceUrl
                                    pendingLinks = collected.items
                                    status = "请选择要打开的课表页面"
                                    Log.i("EduImportWeb", "Found ${collected.items.size} timetable links")
                                    return@launch
                                }
                                check(collected is EduCapture.Page)
                                phase = EduImportPhase.PARSING
                                status = if (ai) "AI 正在解析课表…" else "正在解析课表…"
                                val sessionToken = if (ai || school?.id != "guat") vm.eduImportSessionToken() else null
                                val parsed = withTimeout(if (ai) EDU_AI_PARSE_TIMEOUT_MS else EDU_PARSE_TIMEOUT_MS) {
                                    suspendCancellableCoroutine<EduParseOutcome> { continuation ->
                                        vm.parseEduHtmlCompat(collected.content, ai, school?.id) { courses, message, notices ->
                                            if (continuation.isActive) {
                                                continuation.resume(EduParseOutcome(courses, message, notices))
                                            }
                                        }
                                    }
                                }
                                check(view.url == sourceUrl) { "页面已跳转，请在课表查询页重新解析" }
                                check(sessionToken == null || sessionToken == vm.eduImportSessionToken()) { "登录状态已变化，请重新解析" }
                                val courses = parsed.courses
                                val message = parsed.message
                                status = message.ifBlank { "未解析到课程，请确认当前页面包含课表" }
                                if (courses.isEmpty()) {
                                    if (message.isBlank() || message.startsWith("解析成功")) {
                                        status = "未解析到有效课程，请打开有课的学期理论课表后重试"
                                    }
                                    return@launch
                                }
                                currentCoroutineContext().ensureActive()
                                pendingCourses = courses.toList()
                                previewSessionToken = sessionToken
                                // 采集阶段与解析阶段的提示合并展示，任一都不能静默丢弃。
                                pendingNotices = (collected.notices + parsed.notices).distinct()
                                pendingImportError = null
                                status = "已解析 ${courses.size} 门课程，请确认导入方式"
                            } catch (error: TimeoutCancellationException) {
                                if (screenActive && operationId == attempt) {
                                    status = when (phase) {
                                        EduImportPhase.PARSING -> "课表解析超时，请重新解析课表"
                                        else -> "采集超时，请重新解析课表"
                                    }
                                }
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                if (screenActive && operationId == attempt) {
                                    status = error.message ?: "教务导入失败，请重试"
                                }
                            } finally {
                                if (screenActive && webView === view && !rendererGone) {
                                    runCatching {
                                        view.evaluateJavascript(
                                            "if (window.__yunshuChunks && window.__yunshuChunks.id === '$attempt') delete window.__yunshuChunks;",
                                            null
                                        )
                                    }
                                }
                                if (screenActive && operationId == attempt) {
                                    phase = EduImportPhase.IDLE
                                    operationJob = null
                                }
                            }
                        }
                    },
                    enabled = !loading && !resettingSession && pendingCourses == null && importRequestId == null && (webView != null || pageFailed),
                    modifier = Modifier.padding(end = 10.dp)
                ) {
                    if (phase != EduImportPhase.IDLE) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        Text(if (phase == EduImportPhase.IMPORTING) "停止等待" else "取消", fontSize = 13.sp)
                    } else {
                        Text(if (initializationFailed) "重试初始化" else if (pageFailed) "重新加载" else if (ai) "AI 解析课表" else "解析课表", fontSize = 13.sp)
                    }
                }
            }

            if (ai && pendingCourses == null) {
                OutlinedButton(
                    onClick = {
                        phase = EduImportPhase.PARSING
                        status = "正在查看上次 AI 解析…"
                        val attempt = ++operationId
                        operationJob = scope.launch {
                            try {
                                val sessionToken = vm.eduImportSessionToken()
                                val result = vm.resumeEduAi()
                                if (screenActive && operationId == attempt) {
                                    if (sessionToken != vm.eduImportSessionToken()) {
                                        status = "登录状态已变化，请重新解析"
                                        return@launch
                                    }
                                    result.onSuccess {
                                        if (it.courses.isNotEmpty()) {
                                            pendingCourses = it.courses
                                            previewSessionToken = sessionToken
                                            pendingNotices = it.notices
                                            pendingImportError = null
                                        }
                                        status = if (it.courses.isEmpty()) "上次解析没有有效课程" else "请确认导入方式"
                                    }.onFailure { status = it.message ?: "无法查看上次解析，请重试" }
                                }
                            } finally {
                                if (screenActive && operationId == attempt) {
                                    phase = EduImportPhase.IDLE
                                    operationJob = null
                                }
                            }
                        }
                    },
                    enabled = phase == EduImportPhase.IDLE && !resettingSession && importRequestId == null,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) { Text("查看上次 AI 解析", fontSize = 13.sp) }
            }

            if (timetableUrl != null && !initializationFailed && !rendererGone && pendingCourses == null) {
                OutlinedButton(
                    onClick = ::openSchoolTimetable,
                    enabled = webView != null && !loading && !pageFailed && !resettingSession &&
                        phase == EduImportPhase.IDLE && importRequestId == null,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) { Text("直达课表页", fontSize = 13.sp) }
            }
            if (pageFailed && !initializationFailed && !rendererGone && webView != null) {
                androidx.compose.material3.TextButton(
                    enabled = !loading && !resettingSession,
                    onClick = {
                        val view = webView ?: return@TextButton
                        cancelOperation()
                        val attempt = operationId
                        resettingSession = true
                        try {
                            CookieManager.getInstance().removeAllCookies {
                                if (screenActive && operationId == attempt && webView === view && !initializationFailed && !rendererGone) {
                                    resettingSession = false
                                    pageFailed = false
                                    loading = true
                                    status = "正在重新登录教务系统…"
                                    try {
                                        view.clearHistory()
                                        view.loadUrl(entryUrl)
                                    } catch (_: Exception) {
                                        failPage("重新登录失败，请返回后重新打开教务导入")
                                    } catch (_: LinkageError) {
                                        failInitialization(view)
                                    }
                                }
                            }
                        } catch (_: Exception) {
                            failPage("重新登录失败，请返回后重新打开教务导入")
                        } catch (_: LinkageError) {
                            failInitialization(view)
                        }
                    }
                ) { Text("重新登录教务") }
            }
            if (initializationFailed) {
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("无可用 WebView", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        "请安装、启用或更新系统 WebView 组件，再点击「重试初始化」。",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (rendererGone) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("网页已停止，请点击上方「重新加载」", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else AndroidView(
                factory = { ctx ->
                    // 容器只承载成功创建的真实 WebView；构造和配置异常都转为原生错误界面。
                    val container = FrameLayout(ctx)
                    var candidate: WebView? = null
                    try {
                        val loginLayout = ctx.assets.open("edu/qz-login-layout.js").bufferedReader().use { it.readText() }
                        val view = WebView(ctx)
                        candidate = view
                        view.apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                userAgentString = EduSchools.DESKTOP_UA
                                // Keep wide desktop layouts and fit them on first load, without disabling pinch zoom.
                                useWideViewPort = true
                                loadWithOverviewMode = true
                                setSupportZoom(true)
                                builtInZoomControls = true
                                displayZoomControls = false
                                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            }
                            webViewClient = object : WebViewClient() {
                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    if (!screenActive || view !== webView) return
                                    val importing = phase == EduImportPhase.IMPORTING
                                    val interrupted = phase == EduImportPhase.COLLECTING || phase == EduImportPhase.PARSING
                                    if (!importing) cancelOperation()
                                    pendingLinks = emptyList()
                                    linkSourceUrl = null
                                    skipLinkSearch = false
                                    loading = true
                                    pageFailed = false
                                    if (!importing && pendingCourses == null) {
                                        status = if (interrupted) EDU_NAVIGATION_CANCELLED else "正在加载教务网页…"
                                    }
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    if (!screenActive || view == null || view !== webView || url != view.url) return
                                    if (!pageFailed) view.evaluateJavascript(loginLayout, null)
                                    loading = false
                                    if (!pageFailed && pendingCourses == null && phase == EduImportPhase.IDLE && status != EDU_NAVIGATION_CANCELLED) {
                                        status = if (timetableUrl != null && url == timetableUrl) "课表显示后，点击「解析课表」" else readyStatus
                                    }
                                }

                                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                                    if (view === webView && request?.isForMainFrame == true) {
                                        failPage("教务网页加载失败。若学校限制校外访问，请按学校指引连接校园网或 WebVPN，然后重试。")
                                    }
                                }

                                override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, errorResponse: WebResourceResponse?) {
                                    if (view === webView && request?.isForMainFrame == true) {
                                        failPage("教务网页加载失败（HTTP ${errorResponse?.statusCode ?: 0}），请重新加载")
                                    }
                                }

                                override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                                    handler?.cancel()
                                    if (view === webView && error?.url == view?.url) {
                                        failPage("教务网页证书验证失败，请确认网络后重新加载")
                                    }
                                }

                                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                                    if (screenActive && view === webView) {
                                        rendererGone = true
                                        failPage("教务网页进程已退出，请重新加载")
                                    }
                                    return true
                                }
                            }
                        }
                        container.addView(view)
                        webView = view
                        Log.i("EduImportWeb", "Desktop viewport and pinch zoom configured")
                        view.loadUrl(entryUrl)
                    } catch (_: Exception) {
                        failInitialization(candidate)
                    } catch (_: LinkageError) {
                        failInitialization(candidate)
                    }
                    container
                },
                modifier = Modifier.fillMaxSize(),
                onRelease = { container ->
                    val view = container.getChildAt(0) as? WebView
                    container.removeAllViews()
                    if (view != null) releaseBrowser(view)
                }
            )
        }
    }

    if (pendingLinks.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = ::dismissTimetableLinks,
            title = { Text("打开课表页面") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("选择当前学期的课表页面，打开后再点击「AI 解析课表」。")
                    pendingLinks.forEach { link ->
                        androidx.compose.material3.TextButton(
                            onClick = { openTimetableLink(link) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(link.label, maxLines = 2)
                                Text(link.host, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    dismissTimetableLinks()
                    skipLinkSearch = true
                    status = "可再次点击「AI 解析课表」识别当前页"
                }) { Text("识别当前页") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = ::dismissTimetableLinks) { Text("取消") }
            }
        )
    }

    pendingCourses?.let { courses ->
        val localCourses = timetableState.courses
        val (removed, overlapping) = remember(localCourses, courses) {
            fun arrangement(course: Course) = course.copy(id = 0, name = course.name.trim(),
                location = course.location.trim(), teacher = course.teacher.trim(), remark = course.remark.trim(),
                weeks = course.weeks.distinct().sorted(), colorIndex = 0, updatedAt = 0)
            val incomingCounts = courses.groupingBy(::arrangement).eachCount().toMutableMap()
            val removedCourses = localCourses.filter { course ->
                val key = arrangement(course)
                val count = incomingCounts[key] ?: 0
                if (count > 0) incomingCounts[key] = count - 1
                count == 0
            }
            val overlaps = courses.count { incoming ->
                localCourses.any { local ->
                    arrangement(local) != arrangement(incoming) && local.dayIndex == incoming.dayIndex &&
                        local.startSection <= incoming.endSection && incoming.startSection <= local.endSection &&
                        local.weeks.any { it in incoming.weeks }
                }
            }
            removedCourses to overlaps
        }
        val saving = phase == EduImportPhase.IMPORTING
        val canImport = phase == EduImportPhase.IDLE && importRequestId == null && !timetableState.loading
        AlertDialog(
            onDismissRequest = ::dismissPendingImport,
            text = {
                // 操作与说明共用弹窗滚动区，小屏和大字号下仍能到达所有确认按钮。
                Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("确认导入教务课程", style = MaterialTheme.typography.titleLarge)
                    Text("已解析 ${courses.size} 门有效课程，当前本地有 ${timetableState.courses.size} 门课程。")
                    if (pendingNotices.isNotEmpty()) {
                        Text("以下安排未注明具体星期和节次，未纳入本次导入，请按学校通知单独安排：", color = MaterialTheme.colorScheme.error)
                        pendingNotices.forEach { Text(it) }
                    }
                    if (ai) {
                        Text("AI 识别可能有误，请逐项核对课程信息后再保存。", color = MaterialTheme.colorScheme.error)
                        courses.forEach { course ->
                            Text("${course.name} · 周${"一二三四五六日"[course.dayIndex]} · ${course.startSection}–${course.endSection}节\n${course.weeks.joinToString("、")}周 · ${course.location} · ${course.teacher}")
                        }
                    }
                    Text("本地学期：${timetableState.settings.semesterYear.ifBlank { "未设置学年" }} 第${timetableState.settings.semesterTerm}学期")
                    Text("开学日期：${timetableState.settings.startDate.ifBlank { "未设置" }}；教学周数：${timetableState.settings.maxWeek}周")
                    Text("活动模板：${timetableState.activeTemplate?.name ?: "未设置"}（${timetableState.sectionCount}节）")
                    Text("本地学期设置和活动模板将保留，请确认它们适用于本次导入的课程。")
                    Text("覆盖课程：替换全部本地课程。\n合并课程：保留已有课程，合并重复课程的周次，跳过完全重复的课程。")
                    if (overlapping > 0) Text("有 $overlapping 项导入安排与本机课程时间重叠，请核对周次与节次。")
                    if (removed.isNotEmpty()) {
                        Text("选择覆盖后，以下 ${removed.size} 项本机安排将移除或改动。", color = MaterialTheme.colorScheme.error)
                        removed.forEach { course ->
                            Text("${course.name} · 第${course.startSection}–${course.endSection}节 · ${course.weeks.joinToString("、")}周")
                        }
                    }
                    pendingImportError?.let { message -> Text(message, color = MaterialTheme.colorScheme.error) }
                    if (saving) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text("正在保存课程，请稍候…")
                        }
                    } else if (importRequestId != null) {
                        Text("请先检查课表，等待本次导入完成后再重试。")
                    } else if (timetableState.loading) {
                        Text("正在读取本地学期和模板…")
                    }
                    Button(onClick = { confirmImport(replace = false) }, enabled = canImport, modifier = Modifier.fillMaxWidth()) {
                        Text("合并课程")
                    }
                    OutlinedButton(onClick = { confirmImport(replace = true) }, enabled = canImport, modifier = Modifier.fillMaxWidth()) {
                        Text("覆盖课程")
                    }
                    androidx.compose.material3.TextButton(
                        onClick = ::dismissPendingImport,
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("取消") }
                }
            },
            confirmButton = {}
        )
    }
}
