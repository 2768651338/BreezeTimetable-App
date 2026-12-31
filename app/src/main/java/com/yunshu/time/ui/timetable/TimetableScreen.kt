package com.yunshu.time.ui.timetable

import com.haooz.softglass.backdrop.backdrops.emptyBackdrop
import com.haooz.softglass.backdrop.backdrops.layerBackdrop
import com.haooz.softglass.backdrop.backdrops.rememberCombinedBackdrop
import com.haooz.softglass.backdrop.backdrops.rememberLayerBackdrop
import com.yunshu.time.ui.theme.LocalPerformanceMode
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.yunshu.time.NativePageActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.yunshu.time.core.domain.CourseOps
import com.yunshu.time.core.domain.WeekCalculator
import com.yunshu.time.data.model.Course
import com.yunshu.time.ui.components.GlassButton
import com.yunshu.time.ui.components.GlassOutlinedButton
import com.yunshu.time.ui.components.GlassSegmented
import com.yunshu.time.ui.editor.CourseEditorSheet
import com.yunshu.time.ui.edu.EduLoginRequiredDialog
import com.yunshu.time.ui.exams.ExamGridPage
import com.yunshu.time.ui.exams.ExamManagerSheet
import com.yunshu.time.ui.info.CourseInfoSheet
import com.yunshu.time.ui.settings.SettingsPage
import com.yunshu.time.ui.share.ShareCodeDialog
import com.yunshu.time.ui.share.ShareOptionsSheet
import com.yunshu.time.ui.share.OwnedSharesSheet
import com.yunshu.time.ui.share.ShareImportSheet
import com.yunshu.time.ui.share.ImportConfirmDialog
import com.yunshu.time.ui.theme.AppIcons
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.GlassAuroraBackground
import com.yunshu.time.ui.theme.LocalGlassBackdrop
import com.yunshu.time.ui.theme.LocalGlassContentBackdrop
import com.yunshu.time.ui.theme.rememberGlassLayerBackdrop
import com.yunshu.time.ui.theme.glassBackdropSource
import com.yunshu.time.ui.theme.liquidGlass
import com.yunshu.time.ui.theme.photoReadableSurface
import com.yunshu.time.ui.theme.LocalReduceMotion
import com.yunshu.time.ui.theme.flowLightBand
import com.yunshu.time.ui.theme.rememberAuroraPhase
import com.yunshu.time.ui.theme.rememberFlowPhase
import com.yunshu.time.ui.theme.GlassColors
import com.yunshu.time.ui.theme.fineNoise
import com.yunshu.time.ui.theme.glassEdgeHighlight
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import coil.compose.AsyncImage
import java.io.File

/** 编辑目标：空格新建 or 编辑既有课程。 */
@Serializable
data class EditorTarget(
    val dayIndex: Int,
    val section: Int,
    val existing: Course? = null
)

private val EditorTargetSaver = Saver<EditorTarget?, String>(
    save = { target -> target?.let { Json.encodeToString(it) }.orEmpty() },
    restore = { value ->
        value.takeIf { it.isNotEmpty() }?.let {
            runCatching { Json.decodeFromString<EditorTarget>(it) }.getOrNull()
        }
    }
)

@Composable
fun TimetableScreen(
    onNavigateClock: () -> Unit,
    onNavigateLogin: () -> Unit,
    onNavigateEduImport: () -> Unit,
    vm: TimetableViewModel = hiltViewModel()
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val pendingConflict by vm.pendingConflict.collectAsState()
    val importBusy by vm.importBusy.collectAsState()
    val fileImportBusy by vm.fileImportBusy.collectAsState()
    val importError by vm.importError.collectAsState()
    val shareImportState by vm.shareImportState.collectAsState()
    val courseSaving by vm.courseSaving.collectAsState()
    val courseSaveError by vm.courseSaveError.collectAsState()
    val eduExamSyncing by vm.eduExamSyncing.collectAsState()

    // ---- 弹窗状态 ----
    var showWeekPicker by remember { mutableStateOf(false) }
    var editorTarget by rememberSaveable(stateSaver = EditorTargetSaver) { mutableStateOf<EditorTarget?>(null) }
    var infoTarget by remember { mutableStateOf<Pair<Course, List<Course>>?>(null) }
    var showExamManager by rememberSaveable { mutableStateOf(false) }
    var showShareOptions by remember { mutableStateOf(false) }
    var showOwnedShares by remember(state.auth) { mutableStateOf(false) }
    var showShareImport by remember { mutableStateOf(false) }
    var shareResult by remember { mutableStateOf<Pair<String, String>?>(null) }
    var importConfirm by remember { mutableStateOf<com.yunshu.time.data.repo.CloudPayload.ParsedSnapshot?>(null) }
    var showPlusMenu by remember { mutableStateOf(false) }
    // 教务导入需要登录：未登录时在当前点击处拦截，登录成功后自动续接导入。
    var showEduLoginPrompt by remember { mutableStateOf(false) }
    var eduImportResumeOnLogin by remember { mutableStateOf(false) }

    LaunchedEffect(editorTarget) { vm.clearCourseSaveError() }

    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val backupFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.previewBackupFile(uri)
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var openingSettings by rememberSaveable { mutableStateOf(false) }
    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        openingSettings = false
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            when (result.data?.getStringExtra(NativePageActivity.EXTRA_ACTION)) {
                NativePageActivity.ACTION_SHARE_OPTIONS -> showShareOptions = true
                NativePageActivity.ACTION_SHARE_IMPORT -> showShareImport = true
            }
        }
    }
    fun requestEduImport() {
        if (state.isLoggedIn) {
            eduImportResumeOnLogin = false
            onNavigateEduImport()
        } else {
            showPlusMenu = false
            eduImportResumeOnLogin = true
            showEduLoginPrompt = true
        }
    }
    // 登录页登录成功后直接 finish 回到这里；登录态一旦就位，就续上被拦下的教务导入。
    LaunchedEffect(state.isLoggedIn, eduImportResumeOnLogin) {
        if (state.isLoggedIn && eduImportResumeOnLogin) {
            eduImportResumeOnLogin = false
            showEduLoginPrompt = false
            onNavigateEduImport()
        }
    }
    fun openSettingsPage(
        requestCloudRestore: Boolean = false,
        page: SettingsPage? = null
    ) {
        if (!openingSettings) {
            openingSettings = true
            scope.launch {
                var pageIntent: android.content.Intent? = null
                var launched = false
                try {
                    pageIntent = when {
                        requestCloudRestore -> NativePageActivity.createCloudRestoreIntent(context, state.displayedWeek)
                        page != null -> NativePageActivity.createSettingsIntent(context, page, state)
                        else -> NativePageActivity.createSettingsMenuIntent(context, state)
                    }
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        settingsLauncher.launch(pageIntent)
                        launched = true
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e
                } catch (_: Exception) {
                    android.widget.Toast.makeText(context, "页面打开失败，请重试", android.widget.Toast.LENGTH_LONG).show()
                } finally {
                    if (!launched) {
                        pageIntent?.let { NativePageActivity.discardSnapshot(context, it) }
                        openingSettings = false
                    }
                }
            }
        }
    }

    // ---- 事件 ----
    LaunchedEffect(Unit) {
        vm.events.collect { event ->
            when (event) {
                is TimetableViewModel.Event.Toast -> android.widget.Toast.makeText(
                    context, event.message, android.widget.Toast.LENGTH_SHORT
                ).show()
                TimetableViewModel.Event.CourseSaved -> {
                    val target = editorTarget
                    editorTarget = null
                    if (target != null && target.existing == null) vm.setEditMode(false)
                }
                is TimetableViewModel.Event.ShareReady -> shareResult = event.code to event.link
                is TimetableViewModel.Event.ImportConfirm -> {
                    if (event.source != "share") {
                        importConfirm = event.snapshot
                    } else if (showShareImport && event.snapshot.courses.isNotEmpty() &&
                        event.requestId != null && vm.acceptShareImportResult(event.requestId)) {
                        showShareImport = false
                        importConfirm = event.snapshot
                    }
                }
                TimetableViewModel.Event.ImportApplied -> importConfirm = null
            }
        }
    }

    // ---- 当前节次 / 当前课程（30 秒刷新） ----
    var now by remember { mutableStateOf(LocalTime.now().withSecond(0)) }
    DisposableEffect(lifecycle, vm) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.refreshCurrentDate()
                now = LocalTime.now().withSecond(0)
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) vm.refreshCurrentDate()
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now = LocalTime.now().withSecond(0)
                kotlinx.coroutines.delay(30_000)
            }
        }
    }

    val template = state.activeTemplate
    val today = state.today
    val startDate = state.settings.startDateOrNull()
    val weekDates = remember(state.displayedWeek, state.settings.weekStartsOnSunday, startDate, today) {
        if (startDate != null) {
            WeekCalculator.weekDates(startDate, state.displayedWeek, state.settings.weekStartsOnSunday)
        } else {
            // 未设置开学日期：以「今天所在周」为第 1 周回退推算
            val anchor = WeekCalculator.weekStartOf(today, state.settings.weekStartsOnSunday)
                .plusWeeks((state.displayedWeek - 1).toLong())
            (0..6).map { anchor.plusDays(it.toLong()) }
        }
    }
    val todayCol = WeekCalculator.todayColumn(today, state.settings.weekStartsOnSunday)
    val isTodayInWeek = remember(weekDates, today) { weekDates.any { it == today } }
    val times = template?.times ?: emptyList()
    val (nowCourse, _) = CourseOps.nowAndNext(
        state.effectiveCourses, state.displayedWeek, todayCol, times, now
    )

    val pagerState = rememberPagerState(
        initialPage = (state.displayedWeek - 1).coerceAtLeast(0),
        pageCount = { state.settings.maxWeek }
    )
    var pagerInitialized by remember { mutableStateOf(false) }
    LaunchedEffect(state.loading) {
        if (!state.loading && !pagerInitialized) {
            pagerState.scrollToPage((state.displayedWeek - 1).coerceIn(0, state.settings.maxWeek - 1))
            pagerInitialized = true
        }
    }
    LaunchedEffect(pagerState.settledPage, pagerInitialized) {
        if (pagerInitialized) vm.setDisplayedWeek(pagerState.settledPage + 1)
    }
    LaunchedEffect(state.displayedWeek, pagerInitialized) {
        val target = state.displayedWeek - 1
        if (pagerInitialized && pagerState.currentPage != target && !pagerState.isScrollInProgress) {
            pagerState.scrollToPage(target.coerceIn(0, state.settings.maxWeek - 1))
        }
    }

    // ---- 液体玻璃底衬：内容层记录、悬浮 chrome 折射 ----
    val auroraPhase = rememberAuroraPhase()
    // 流光相位与「减少动态效果」偏好：整页共用一条光带，避免逐卡动画。
    val reduceMotion = LocalReduceMotion.current
    val flowPhase = rememberFlowPhase(reduceMotion)
    val backgroundBackdrop = rememberGlassLayerBackdrop()
    // 底部「上课 / 考试」切换栏：自动收起状态与槽位高度共用一份实例。
    val homeTabBarState = rememberHomeTabBarState()
    // 底栏 SoftGlass 采样源：真实课表内容单独录制，与极光背景合成后作为页面底衬。
    val dockContentBackdrop = rememberLayerBackdrop()
    val dockBackdrop = rememberCombinedBackdrop(backgroundBackdrop ?: emptyBackdrop(), dockContentBackdrop)
    val dockGlassActive = !LocalPerformanceMode.current && backgroundBackdrop != null

    CompositionLocalProvider(
        LocalGlassBackdrop provides backgroundBackdrop,
        LocalGlassContentBackdrop provides backgroundBackdrop
    ) {
    Box(Modifier.fillMaxSize()) {
        // 背景（极光/照片）录进实时底衬：只含光影纹理、不含文字节点，悬浮玻璃对它做模糊与折射。
        GlassAuroraBackground(phase = auroraPhase,
            modifier = Modifier.matchParentSize().glassBackdropSource(backgroundBackdrop)) {
            val backgroundPath = state.settings.customBgImage
            if (backgroundPath.isNotBlank()) {
                // 图片和课表共用取样层，悬浮玻璃也能映出所选背景；简洁模式仍显示图片。
                AsyncImage(
                    model = remember(backgroundPath) { File(backgroundPath) },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = if (com.yunshu.time.ui.theme.LocalGlassDark.current) 0.4f else 0.6f,
                    modifier = Modifier.matchParentSize()
                )
            }
        }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    // 课表内容录制给底栏的 SoftGlass drawBackdrop 采样；底栏绘制在本层之外，避免自采样。
                    .then(
                        if (dockGlassActive) Modifier.layerBackdrop(dockContentBackdrop, alwaysRecord = true)
                        else Modifier
                    )
                    .statusBarsPadding()
                    // 页面滚动信号：向下滚（看更靠后的内容）收起切换栏，向上滑回恢复。
                    .nestedScroll(homeTabBarState.nestedScrollConnection)
            ) {
                // 顶栏占位：悬浮玻璃顶栏覆盖于此
                Spacer(modifier = Modifier.height(58.dp))

                // ---- 伙伴横幅 ----
                val partner = state.partner
                if (state.partnerView && partner != null) {
                    PartnerBanner(
                        label = partner.customLabel.ifBlank {
                            when (partner.relationType) {
                                "couple" -> "恋人"
                                "brother" -> "兄弟"
                                "bestie" -> "闺蜜"
                                else -> "伙伴"
                            }
                        },
                        onClose = { vm.togglePartnerView(false) }
                    )
                }

                // ---- 考试提示 ----
                if (state.settings.viewMode == "exam") {
                    val upcoming = state.exams.count {
                        runCatching { java.time.LocalDate.parse(it.examDate) }.getOrNull()?.let { d ->
                            !d.isBefore(today) && !d.isAfter(today.plusDays(30))
                        } == true
                    }
                    if (upcoming > 0) {
                        Text(
                            "未来 30 天还有 $upcoming 场考试，点击管理查看全部",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showExamManager = true }
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                }

                // ---- 星期日期表头 ----
                DayHeaderRow(
                    weekDates = weekDates,
                    todayColumn = if (isTodayInWeek) todayCol else -1,
                    photoBackground = state.settings.customBgImage.isNotBlank(),
                    week = state.displayedWeek,
                    showOtherWeek = state.settings.cardDisplay.showOtherWeek,
                    flowPhase = flowPhase
                )

                // ---- 网格区 ----
                // 断点（按宽度判定，表格见 TimetableBreakpoint）：轴宽/留白/字号/行高下限都由它派生。
                val screenWidth = LocalConfiguration.current.screenWidthDp.dp
                val breakpoint = TimetableBreakpoint.of(screenWidth)
                val gridPadding = TimetableMetrics.horizontalPadding(breakpoint)
                val minRowHeight = if (breakpoint == TimetableBreakpoint.COMPACT) 40.dp else 45.dp
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = gridPadding)
                        .padding(vertical = 2.dp)
                ) {
                val areaHeight = maxHeight
                val baseSections = maxOf(8, state.sectionCount)
                val rowHeight = maxOf(minRowHeight, (areaHeight - 12.dp) / baseSections)
                val spacing = (state.settings.gridSpacing * 0.8f).dp
                val gridHeight = rowHeight * state.sectionCount + spacing * (state.sectionCount - 1)
                // 流光：铺在整块网格之下（背景格与课程卡之上不会覆盖文字，也不参与点击）。
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .flowLightBand({ flowPhase.value }, intensity = if (reduceMotion) 0.75f else 1f)
                )

                if (state.settings.viewMode == "exam") {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 84.dp)
                    ) {
                        Box(modifier = Modifier.height(gridHeight)) {
                            ExamGridPage(
                                week = state.displayedWeek,
                                weekDates = weekDates,
                                exams = state.exams,
                                sectionTimes = times,
                                sectionCount = state.sectionCount,
                                settings = state.settings,
                                rowHeight = rowHeight,
                                onManage = { showExamManager = true }
                            )
                        }
                    }
                } else if (state.loading) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("加载中…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize()
                    ) { page ->
                        val week = page + 1
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = 84.dp)
                        ) {
                            Box(modifier = Modifier.height(gridHeight)) {
                                WeekGridPage(
                                    week = week,
                                    breakpoint = breakpoint,
                                    weekDates = weekDates,
                                    courses = state.effectiveCourses,
                                    sectionTimes = times,
                                    sectionCount = state.sectionCount,
                                    settings = state.settings,
                                    rowHeight = rowHeight,
                                    editMode = state.editMode,
                                    nowCourseId = nowCourse?.id,
                                    onCellTap = { day, section ->
                                        editorTarget = EditorTarget(day, section)
                                    },
                                    onCourseTap = { course, cellCourses ->
                                        if (state.editMode) {
                                            editorTarget = EditorTarget(course.dayIndex, course.startSection, course)
                                        } else {
                                            infoTarget = course to cellCourses
                                        }
                                    },
                                    onCourseMove = { id, day, start -> vm.moveCourse(id, day, start) },
                                    onGhostTap = { course ->
                                        android.widget.Toast.makeText(
                                            context, vm.ghostCourseTip(course), android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                )
                            }
                        }
                    }
                }

                // 编辑模式角标
                if (state.editMode && state.settings.viewMode != "exam") {
                    Text(
                        "编辑中 · 点击格子添加，长按课程拖动换位",
                        fontSize = 11.sp,
                        color = androidx.compose.ui.graphics.Color.White,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 64.dp)
                            .clip(AppShapes.pill)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.9f))
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }
            }

            // ---- 悬浮玻璃顶栏 ----
            Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
                TimetableTopBar(
                    state = state,
                    isCurrentWeek = state.displayedWeek == state.currentWeek,
                    onMenu = { openSettingsPage() },
                    onWeekTitle = { showWeekPicker = true },
                    onBackToCurrent = { vm.backToCurrentWeek(); scope.launch { pagerState.scrollToPage((state.currentWeek - 1).coerceAtLeast(0)) } },
                    onPartner = { vm.togglePartnerView(!state.partnerView) },
                    onPlus = { showPlusMenu = true },
                    plusMenuExpanded = showPlusMenu,
                    onPlusDismiss = { showPlusMenu = false },
                    onEduImport = { requestEduImport() },
                    onShareImport = { showShareImport = true },
                    onFileImport = { backupFilePicker.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                    fileImportBusy = fileImportBusy || importBusy,
                    onCloudRestore = { openSettingsPage(requestCloudRestore = true) },
                    onManualAdd = {
                        if (state.editMode) {
                            vm.setEditMode(false)
                        } else {
                            vm.setEditMode(true)
                            editorTarget = EditorTarget(todayCol, 1)
                        }
                    }
                )
            }

            // ---- 悬浮底部分段（玻璃折射滚过的课程卡）----
            // 自动收起（随页面滚动，临时）与手动收起（下拖落库，持久）共用同一套动效。
            HomeTabBarSlot(
                state = homeTabBarState,
                visible = state.settings.homeTabBarVisible,
                onRequestHide = { vm.setHomeTabBarVisible(false) },
                onOpenSettings = { openSettingsPage(page = SettingsPage.DISPLAY) },
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                GlassSegmented(
                    options = listOf("上课", "考试"),
                    selectedIndex = if (state.settings.viewMode == "exam") 1 else 0,
                    showPressFeedback = false,
                    onSelect = { vm.setViewMode(if (it == 1) "exam" else "class") },
                    backdrop = dockBackdrop
                )
            }
            }
    }

    // ---- 新手引导 ----
    if (!state.settings.guideSeen && !state.loading) {
        GuideOverlay(onStart = { vm.markGuideSeen() })
    }

    // ---- 弹窗 ----
    if (showWeekPicker) {
        WeekPickerSheet(
            currentWeek = state.displayedWeek,
            currentTermWeek = state.currentWeek,
            maxWeek = state.settings.maxWeek,
            weekDates = weekDates,
            preTerm = state.preTerm,
            postTerm = state.postTerm,
            onSelect = { week ->
                showWeekPicker = false
                vm.setDisplayedWeek(week)
                scope.launch { pagerState.scrollToPage((week - 1).coerceIn(0, state.settings.maxWeek - 1)) }
            },
            onDismiss = { showWeekPicker = false }
        )
    }

    editorTarget?.let { target ->
        CourseEditorSheet(
            target = target,
            sectionCount = state.activeTemplate?.sectionCount ?: state.sectionCount,
            sectionTimes = times,
            maxWeek = state.settings.maxWeek,
            currentWeek = state.displayedWeek,
            editMode = state.editMode,
            saving = courseSaving,
            saveError = courseSaveError,
            onSave = vm::saveCourses,
            onDeleteExisting = { id ->
                editorTarget = null
                vm.deleteCourse(id)
            },
            onDismiss = { if (!courseSaving) editorTarget = null }
        )
    }

    infoTarget?.let { (course, cell) ->
        CourseInfoSheet(
            course = course,
            cellCourses = cell,
            sectionTimes = times,
            week = state.displayedWeek,
            startDate = state.settings.startDate,
            weekStartsOnSunday = state.settings.weekStartsOnSunday,
            classmatesEnabled = state.isLoggedIn,
            onQueryClassmates = { name, label, teacher, cb -> vm.classmatesCount(name, label, teacher, cb) },
            onEdit = { selected ->
                infoTarget = null
                editorTarget = EditorTarget(selected.dayIndex, selected.startSection, selected)
            },
            onDismiss = { infoTarget = null }
        )
    }

    if (showExamManager) {
        ExamManagerSheet(
            exams = state.exams,
            sectionTimes = times,
            syncingEdu = eduExamSyncing,
            onAdd = { /* sheet 内部处理 */ },
            onAddExam = { exam -> vm.addLocalExam(exam) },
            onDeleteExam = { vm.deleteExam(it) },
            onFetchEdu = { vm.fetchEduExams() },
            onDismiss = { showExamManager = false }
        )
    }

    if (showShareOptions) {
        ShareOptionsSheet(
            onManage = if (state.auth.isLoggedIn) ({ showShareOptions = false; showOwnedShares = true }) else null,
            onExport = { onlyWeek, hideRemark ->
                showShareOptions = false
                vm.exportShareCode(onlyWeek, hideRemark)
            },
            onDismiss = { showShareOptions = false }
        )
    }

    if (showOwnedShares) {
        OwnedSharesSheet(vm::listShares, vm::revokeShare) { showOwnedShares = false }
    }

    shareResult?.let { (code, link) ->
        ShareCodeDialog(
            code = code,
            link = link,
            onDismiss = { shareResult = null }
        )
    }

    if (showShareImport) {
        DisposableEffect(vm) {
            onDispose { vm.cancelShareImport() }
        }
        ShareImportSheet(
            code = shareImportState.code,
            loading = shareImportState.loading,
            error = shareImportState.error,
            onCodeChange = vm::updateShareImportCode,
            onImport = vm::importShareCode,
            onDismiss = {
                vm.cancelShareImport()
                showShareImport = false
            }
        )
    }

    importConfirm?.let { snap ->
        ImportConfirmDialog(
            courseCount = snap.courses.size,
            maxWeek = snap.maxWeek,
            startDate = snap.startDate,
            loading = importBusy,
            error = importError,
            onReplace = {
                vm.applyImportedSnapshot(snap, replace = true)
            },
            onMerge = {
                vm.applyImportedSnapshot(snap, replace = false)
            },
            onDismiss = { if (!importBusy) importConfirm = null }
        )
    }

    pendingConflict?.let { pc ->
        ConflictDialog(
            conflict = pc,
            onKeepBoth = { vm.resolveConflict(true) },
            onCancel = { vm.resolveConflict(false) }
        )
    }

    if (showEduLoginPrompt) {
        EduLoginRequiredDialog(
            onDismiss = {
                showEduLoginPrompt = false
                eduImportResumeOnLogin = false
            },
            onGoLogin = {
                showEduLoginPrompt = false
                onNavigateLogin()
            }
        )
    }
}

@Composable
private fun TimetableTopBar(
    state: TimetableUiState,
    isCurrentWeek: Boolean,
    onMenu: () -> Unit,
    onWeekTitle: () -> Unit,
    onBackToCurrent: () -> Unit,
    onPartner: () -> Unit,
    onPlus: () -> Unit,
    plusMenuExpanded: Boolean,
    onPlusDismiss: () -> Unit,
    onEduImport: () -> Unit,
    onShareImport: () -> Unit,
    onFileImport: () -> Unit,
    fileImportBusy: Boolean,
    onCloudRestore: () -> Unit,
    onManualAdd: () -> Unit
) {
    val dark = com.yunshu.time.ui.theme.LocalGlassDark.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .liquidGlass(
                shape = AppShapes.card,
                tint = androidx.compose.ui.graphics.Color.White.copy(alpha = if (dark) 0.10f else 0.30f),
                blurRadius = 18.dp
            )
            .height(52.dp)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onMenu) {
            Icon(AppIcons.menu, contentDescription = "设置", tint = MaterialTheme.colorScheme.onSurface)
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .clip(AppShapes.pill)
                .clickable(onClick = onWeekTitle)
                .padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Text(
                    "第${state.displayedWeek}周",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (state.preTerm || state.postTerm) {
                    Text(
                        if (state.preTerm) " 未开学" else " 已结课",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(start = 4.dp)
                            .clip(AppShapes.pill)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    )
                }
                Icon(
                    AppIcons.calendar,
                    contentDescription = "选择周",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp).size(15.dp)
                )
            }
        }
        if (state.partner != null) {
            IconButton(onClick = onPartner) {
                Icon(
                    AppIcons.heart,
                    contentDescription = "伙伴课表",
                    tint = if (state.partnerView) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (!isCurrentWeek) {
            IconButton(onClick = onBackToCurrent) {
                Icon(AppIcons.redo, contentDescription = "回到本周", tint = MaterialTheme.colorScheme.primary)
            }
        }
        Box {
            IconButton(onClick = onPlus) {
                Icon(AppIcons.plus, contentDescription = "更多", tint = MaterialTheme.colorScheme.onSurface)
            }
            DropdownMenu(
                expanded = plusMenuExpanded,
                onDismissRequest = onPlusDismiss,
                modifier = Modifier.liquidGlass(tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.68f)),
                shape = AppShapes.card,
                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp
            ) {
                DropdownMenuItem(
                    text = { Text("教务导入", fontSize = 14.sp) },
                    leadingIcon = { Icon(AppIcons.upload, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = { onPlusDismiss(); onEduImport() }
                )
                DropdownMenuItem(
                    text = { Text("口令导入", fontSize = 14.sp) },
                    leadingIcon = { Icon(AppIcons.qr, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = { onPlusDismiss(); onShareImport() }
                )
                DropdownMenuItem(
                    text = { Text(if (fileImportBusy) "正在处理备份…" else "从文件导入", fontSize = 14.sp) },
                    enabled = !fileImportBusy,
                    leadingIcon = { Icon(AppIcons.download, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = { onPlusDismiss(); onFileImport() }
                )
                DropdownMenuItem(
                    text = { Text("云端恢复", fontSize = 14.sp,
                        fontWeight = FontWeight(if (com.yunshu.time.ui.theme.LocalGlassDark.current) 360 else 400)) },
                    leadingIcon = { Icon(AppIcons.download, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = { onPlusDismiss(); onCloudRestore() }
                )
                DropdownMenuItem(
                    text = { Text(if (state.editMode) "退出编辑" else "手动添加", fontSize = 14.sp) },
                    leadingIcon = { Icon(AppIcons.pencil, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = { onPlusDismiss(); onManualAdd() }
                )
            }
        }
    }
}

@Composable
private fun PartnerBanner(label: String, onClose: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .clip(AppShapes.chip)
            .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(androidx.compose.ui.graphics.Color(0xFFE65100), androidx.compose.ui.graphics.Color(0xFFF59E0B))))
            .clickable(onClick = onClose)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(AppIcons.person, contentDescription = null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(16.dp))
        Text(
            "他人课表 · $label（点击退出）",
            fontSize = 12.sp,
            color = androidx.compose.ui.graphics.Color.White,
            modifier = Modifier.padding(start = 6.dp).weight(1f)
        )
    }
}

@Composable
private fun DayHeaderRow(
    weekDates: List<LocalDate>,
    todayColumn: Int,
    photoBackground: Boolean,
    week: Int,
    showOtherWeek: Boolean,
    flowPhase: androidx.compose.runtime.State<Float>
) {
    val month = weekDates.firstOrNull()?.monthValue ?: LocalDate.now().monthValue
    val dayNames = listOf("一", "二", "三", "四", "五", "六", "日")
    val dark = com.yunshu.time.ui.theme.LocalGlassDark.current
    // 星期/月份后缀是表头的正文，不能沿用次级灰（浅底实测 3.2:1，够不到 AA）。
    val labelColor = if (photoBackground) {
        MaterialTheme.colorScheme.onSurface
    } else if (dark) {
        com.yunshu.time.ui.theme.GlassColors.axisTextDark
    } else {
        com.yunshu.time.ui.theme.GlassColors.axisTextLight
    }
    // 表头用与网格完全相同的左留白与轴宽，列才和下方课程块对齐。
    val breakpoint = TimetableBreakpoint.of(LocalConfiguration.current.screenWidthDp.dp)
    val axisWidth = TimetableMetrics.axisWidth(breakpoint)
    val horizontal = TimetableMetrics.horizontalPadding(breakpoint)
    val dayNameSize = when (breakpoint) {
        TimetableBreakpoint.COMPACT -> 11.sp
        TimetableBreakpoint.REGULAR -> 12.sp
        TimetableBreakpoint.WIDE -> 13.sp
        TimetableBreakpoint.EXPANDED -> 14.sp
    }
    val dateSize = when (breakpoint) {
        TimetableBreakpoint.COMPACT -> 11.sp
        TimetableBreakpoint.REGULAR -> 12.sp
        else -> 13.sp
    }
    val pillSize = if (breakpoint == TimetableBreakpoint.COMPACT) 22.dp else 26.dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontal, vertical = 4.dp)
            .photoReadableSurface(photoBackground)
            // 静态玻璃高光 + 细噪点：不遮挡文字，纯底层绘制。
            .fineNoise(seed = 41, dark = dark, alpha = 0.035f, count = 70)
            .glassEdgeHighlight(AppShapes.cardSmall, dark, intensity = 0.7f),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.width(axisWidth), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "$month",
                    fontSize = if (breakpoint == TimetableBreakpoint.COMPACT) 15.sp else 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text("月", fontSize = 9.sp, color = labelColor)
            }
        }
        for (i in 0..6) {
            val date = weekDates.getOrNull(i) ?: continue
            val isToday = i == todayColumn
            val pillColor = when {
                isToday -> com.yunshu.time.ui.theme.GlassColors.todayPill
                else -> androidx.compose.ui.graphics.Color.Transparent
            }
            val textColor = if (isToday) androidx.compose.ui.graphics.Color.White else labelColor
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    dayNames[date.dayOfWeek.value - 1],
                    fontSize = dayNameSize,
                    color = if (isToday && !photoBackground) MaterialTheme.colorScheme.primary else labelColor,
                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal
                )
                Box(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(pillSize)
                        .clip(AppShapes.chip)
                        .background(pillColor),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "${date.dayOfMonth}",
                        fontSize = dateSize,
                        fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Medium,
                        // 日期是这一行的主信息，不能沿用次级灰（浅底实测只有 3.06:1）。
                        color = if (isToday) textColor else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun GuideOverlay(onStart: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.35f))
            .clickable(onClick = onStart),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .padding(32.dp)
                .liquidGlass(tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f))
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("欢迎使用${com.yunshu.time.ui.components.LocalAppConfig.current.name}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                "点击右上角「+」导入教务课表、口令导入或手动添加课程。\n左右滑动切换周次，顶栏可查看任意一周。",
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                "开始使用",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = androidx.compose.ui.graphics.Color.White,
                modifier = Modifier
                    .clip(AppShapes.pill)
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable(onClick = onStart)
                    .padding(horizontal = 28.dp, vertical = 8.dp)
            )
        }
    }
}
