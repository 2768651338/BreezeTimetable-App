package com.yunshu.time.ui.timetable

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yunshu.time.core.domain.WeekCalculator
import com.yunshu.time.core.domain.WeekText
import com.yunshu.time.data.datastore.SettingsStore
import com.yunshu.time.data.datastore.TimetableSettings
import com.yunshu.time.data.model.Course
import com.yunshu.time.data.model.Exam
import com.yunshu.time.data.model.PartnerRelation
import com.yunshu.time.data.model.ScheduleTemplate
import com.yunshu.time.data.remote.AuthStore
import com.yunshu.time.data.remote.AuthState
import com.yunshu.time.data.repo.CloudPayload.ParsedSnapshot
import com.yunshu.time.data.repo.CloudRepository
import com.yunshu.time.data.repo.TimetableRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject

data class TimetableUiState(
    val loading: Boolean = true,
    val courses: List<Course> = emptyList(),
    val exams: List<Exam> = emptyList(),
    val templates: List<ScheduleTemplate> = emptyList(),
    val settings: TimetableSettings = TimetableSettings(),
    val activeTemplate: ScheduleTemplate? = null,
    val sectionCount: Int = 6,
    val today: LocalDate = LocalDate.now(),
    val currentWeek: Int = 1,
    val preTerm: Boolean = false,
    val postTerm: Boolean = false,
    val displayedWeek: Int = 1,
    val editMode: Boolean = false,
    val auth: AuthState = AuthState(),
    val partner: PartnerRelation? = null,
    val partnerView: Boolean = false,
    val partnerCourses: List<Course> = emptyList(),
    val partnerLoading: Boolean = false
) {
    val effectiveCourses: List<Course> get() = if (partnerView) partnerCourses else courses
    val isLoggedIn: Boolean get() = auth.isLoggedIn
}

/** 编辑草稿冲突（同格重叠，参考实现「同时保留」契约）。 */
sealed class PendingConflict {
    data class DraftBlocks(val blocks: List<Course>, val conflicts: List<Course>) : PendingConflict()
    data class EduImport(val courses: List<Course>, val conflicts: List<Course>) : PendingConflict()
}

@HiltViewModel
class TimetableViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val timetableRepo: TimetableRepository,
    private val cloudRepo: CloudRepository,
    private val settingsStore: SettingsStore,
    private val authStore: AuthStore,
    private val cloudPayload: com.yunshu.time.data.repo.CloudPayload
) : ViewModel() {

    sealed class Event {
        data class Toast(val message: String) : Event()
        data object CourseSaved : Event()
        data class ShareReady(val code: String, val link: String) : Event()
        data class ImportConfirm(val snapshot: ParsedSnapshot, val source: String, val requestId: Long? = null) : Event()
        data object ImportApplied : Event()
    }

    val events = MutableSharedFlow<Event>(extraBufferCapacity = 8)

    private val displayedWeek = MutableStateFlow<Int?>(null)
    private val editMode = MutableStateFlow(false)
    private val partnerRelation = MutableStateFlow<PartnerRelation?>(null)
    private val partnerView = MutableStateFlow(false)
    private val partnerCourses = MutableStateFlow<List<Course>>(emptyList())
    private val partnerLoading = MutableStateFlow(false)

    val pendingConflict = MutableStateFlow<PendingConflict?>(null)
    val courseSaving = MutableStateFlow(false)
    val courseSaveError = MutableStateFlow<String?>(null)
    val eduExamSyncing = MutableStateFlow(false)
    val templateBusy = MutableStateFlow(false)
    val templateError = MutableStateFlow<String?>(null)
    val backgroundSaving = MutableStateFlow(false)
    val syncStatus = cloudRepo.syncStatus
    val cloudBusy = MutableStateFlow(false)
    val importBusy = MutableStateFlow(false)
    val importError = MutableStateFlow<String?>(null)

    data class ShareImportState(val code: String = "", val loading: Boolean = false, val error: String? = null)
    val shareImportState = MutableStateFlow(ShareImportState())
    private var shareImportRequestId = 0L
    private var shareImportJob: kotlinx.coroutines.Job? = null

    private val dateRefreshRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    // 只有 uiState 被订阅时才注册；分钟信号只采样日期，同一天不向业务状态继续发射。
    private val currentDate = merge(
        callbackFlow<Unit> {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    trySend(Unit)
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_DATE_CHANGED)
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
            ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            trySend(Unit)
            awaitClose { appContext.unregisterReceiver(receiver) }
        },
        dateRefreshRequests
    ).map { LocalDate.now() }.distinctUntilChanged()

    private data class CoreState(
        val courses: List<Course>,
        val exams: List<Exam>,
        val templates: List<ScheduleTemplate>,
        val settings: TimetableSettings,
        val loaded: Boolean = true
    )

    private val coreState: StateFlow<CoreState> = combine(
        timetableRepo.observeCourses(),
        timetableRepo.observeExams(),
        timetableRepo.observeTemplates(),
        settingsStore.settings
    ) { courses, exams, templates, settings ->
        CoreState(courses, exams, templates, settings)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CoreState(emptyList(), emptyList(), emptyList(), TimetableSettings(), loaded = false))

    private data class Flags(
        val displayedWeek: Int?,
        val editMode: Boolean,
        val auth: AuthState,
        val partner: PartnerRelation?,
        val partnerView: Boolean,
        val partnerCourses: List<Course>,
        val partnerLoading: Boolean
    )

    private data class PartnerState(
        val relation: PartnerRelation?,
        val show: Boolean,
        val courses: List<Course>,
        val loading: Boolean
    )

    private val partnerState = combine(partnerRelation, partnerView, partnerCourses, partnerLoading) { relation, show, courses, loading ->
        PartnerState(relation, show, courses, loading)
    }

    private val flags: StateFlow<Flags> = combine(
        displayedWeek, editMode, authStore.authState, partnerState
    ) { week, edit, auth, partner ->
        Flags(week, edit, auth, partner.relation, partner.show, partner.courses, partner.loading)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Flags(null, false, AuthState(), null, false, emptyList(), false))

    val uiState: StateFlow<TimetableUiState> = combine(coreState, flags, currentDate) { core, fl, today ->
        val template = core.templates.firstOrNull { it.id == core.settings.activeScheduleId }
            ?: core.templates.firstOrNull { it.isDefault }
            ?: core.templates.firstOrNull()
        val startDate = core.settings.startDateOrNull()
        val weekInfo = if (startDate != null) {
            WeekCalculator.computeCurrentWeek(startDate, core.settings.maxWeek, today, core.settings.weekStartsOnSunday)
        } else {
            WeekCalculator.WeekInfo(1, true, false)
        }
        TimetableUiState(
            loading = !core.loaded,
            courses = core.courses,
            exams = core.exams,
            templates = core.templates,
            settings = core.settings,
            activeTemplate = template,
            sectionCount = template?.sectionCount?.coerceAtLeast(6) ?: 6,
            today = today,
            currentWeek = weekInfo.week,
            preTerm = weekInfo.preTerm,
            postTerm = weekInfo.postTerm,
            displayedWeek = (fl.displayedWeek ?: weekInfo.week).coerceIn(1, core.settings.maxWeek),
            editMode = fl.editMode,
            auth = fl.auth,
            partner = fl.partner,
            partnerView = fl.partnerView && fl.partner != null && fl.partnerCourses.isNotEmpty(),
            partnerCourses = fl.partnerCourses,
            partnerLoading = fl.partnerLoading
        )
    }.onEach { state ->
        if (!state.loading) {
            if (displayedWeek.value?.let { it !in 1..state.settings.maxWeek } == true) {
                displayedWeek.value = state.displayedWeek
            }
            if (state.settings.startDateOrNull() != null && state.settings.currentWeek != state.currentWeek) {
                try {
                    settingsStore.update { current ->
                        val start = current.startDateOrNull()
                        if (start == null) current else current.copy(currentWeek = WeekCalculator.computeCurrentWeek(
                            start, current.maxWeek, LocalDate.now(), current.weekStartsOnSunday
                        ).week)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    events.emit(Event.Toast("当前周次保存失败，请稍后重试"))
                }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(0), TimetableUiState())

    init {
        viewModelScope.launch { timetableRepo.ensureDefaultTemplate() }
        loadPartner()
    }

    // ---------- 周次 / 模式 ----------

    fun refreshCurrentDate() {
        dateRefreshRequests.tryEmit(Unit)
    }

    fun setDisplayedWeek(week: Int) {
        val max = uiState.value.settings.maxWeek
        if (week in 1..max) displayedWeek.value = week
    }

    fun backToCurrentWeek() {
        displayedWeek.value = uiState.value.currentWeek
    }

    fun setEditMode(on: Boolean) {
        editMode.value = on
    }

    fun toggleEditMode() {
        editMode.value = !editMode.value
    }

    fun setViewMode(mode: String) {
        viewModelScope.launch { settingsStore.update { it.copy(viewMode = mode) } }
    }

    /**
     * 首页底部「上课 / 考试」切换栏的显示开关。
     *
     * 只由用户显式操作写入：页面滚动触发的收起是临时的视图状态，不经过这里，
     * 因此不会污染设置，也不会被云端快照带走。
     */
    fun setHomeTabBarVisible(visible: Boolean) {
        android.util.Log.i("TimetableViewModel", "底部切换栏显示切换：$visible")
        viewModelScope.launch { settingsStore.update { it.copy(homeTabBarVisible = visible) } }
    }

    fun markGuideSeen() {
        viewModelScope.launch { settingsStore.update { it.copy(guideSeen = true) } }
    }

    // ---------- 课程 ----------

    /** 批量保存（节次多选拆分为多块）；有冲突先挂起确认。 */
    fun saveCourses(blocks: List<Course>) {
        if (courseSaving.value || pendingConflict.value != null) return
        courseSaving.value = true
        courseSaveError.value = null
        viewModelScope.launch {
            try {
                timetableRepo.validateCourseDrafts(blocks)
                val editedIds = blocks.mapNotNull { it.id.takeIf { id -> id != 0L } }.toSet()
                val existing = timetableRepo.coursesSnapshot().filterNot { it.id in editedIds }
                val conflicts = blocks.firstNotNullOfOrNull { block ->
                    timetableRepo.conflictsFor(block, existing).takeIf { it.isNotEmpty() }
                }
                if (conflicts != null) {
                    pendingConflict.value = PendingConflict.DraftBlocks(blocks, conflicts)
                } else {
                    writeBlocks(blocks)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportCourseSaveFailure(e)
            } finally {
                if (pendingConflict.value !is PendingConflict.DraftBlocks) courseSaving.value = false
            }
        }
    }

    fun clearCourseSaveError() {
        courseSaveError.value = null
    }

    private fun reportCourseSaveFailure(error: Exception) {
        courseSaveError.value = if (error is IllegalArgumentException) {
            error.message ?: "课程内容无效，请检查后重试"
        } else {
            "保存失败，草稿已保留，请重试"
        }
    }

    fun resolveConflict(keepBoth: Boolean) {
        val draftConflict = pendingConflict.value as? PendingConflict.DraftBlocks
        if (draftConflict != null) {
            pendingConflict.value = null
            if (!keepBoth) {
                courseSaving.value = false
                return
            }
            viewModelScope.launch {
                try {
                    writeBlocks(draftConflict.blocks)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    reportCourseSaveFailure(e)
                } finally {
                    courseSaving.value = false
                }
            }
            return
        }
        when (val pc = pendingConflict.value) {
            null -> return
            is PendingConflict.DraftBlocks -> return
            is PendingConflict.EduImport -> if (keepBoth) viewModelScope.launch {
                val count = timetableRepo.importCourses(pc.courses)
                events.emit(Event.Toast("共导入 ${pc.courses.size} 门课程，覆盖 $count 个写入块"))
            }
        }
        pendingConflict.value = null
    }

    private suspend fun writeBlocks(blocks: List<Course>) {
        timetableRepo.saveCourses(blocks)
        events.emit(Event.CourseSaved)
        events.emit(Event.Toast(if (blocks.size > 1) "已保存 ${blocks.size} 节课块" else "已保存"))
    }

    fun deleteCourse(id: Long) {
        viewModelScope.launch { timetableRepo.deleteCourse(id) }
    }

    fun moveCourse(id: Long, newDay: Int, newStart: Int) {
        viewModelScope.launch {
            try {
                timetableRepo.moveCourse(id, newDay, newStart)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val message = if (error is IllegalArgumentException) error.message ?: "移动失败，请重试" else "移动失败，请刷新课表后重试"
                events.emit(Event.Toast(message))
            }
        }
    }

    fun ghostCourseTip(course: Course): String {
        val weeks = WeekText.format(course.weeks)
        return "该课程在 $weeks 上课"
    }

    // ---------- 考试 ----------

    fun addLocalExam(exam: Exam) {
        viewModelScope.launch {
            val ok = timetableRepo.addLocalExam(exam)
            if (!ok) events.emit(Event.Toast("本地考试已达上限（100 条）"))
        }
    }

    fun deleteExam(id: Long) {
        viewModelScope.launch { timetableRepo.deleteExam(id) }
    }

    fun fetchEduExams() {
        if (!eduExamSyncing.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val submittedAuth = authStore.snapshot()
                check(submittedAuth.isLoggedIn) { "请先登录后同步教务考试" }
                val exams = cloudRepo.fetchEduExams().getOrThrow()
                val currentAuth = authStore.snapshot()
                check(currentAuth.uid == submittedAuth.uid && currentAuth.token == submittedAuth.token) {
                    "登录状态已变化，考试未更新，请重试"
                }
                timetableRepo.replaceEduExams(exams)
                events.emit(Event.Toast("已同步 ${exams.size} 场教务考试"))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                events.emit(Event.Toast(error.message ?: "教务考试拉取失败，原有考试未更新"))
            } finally {
                eduExamSyncing.value = false
            }
        }
    }

    // ---------- 设置 ----------

    fun updateSettings(transform: (TimetableSettings) -> TimetableSettings) {
        viewModelScope.launch { settingsStore.update(transform) }
    }

    fun saveSemesterYear(year: String, onResult: (Result<Unit>) -> Unit) {
        viewModelScope.launch {
            val result = try {
                val normalized = year.trim()
                require(TimetableSettings.isValidSemesterYear(normalized)) { "请输入连续两个年份，例如2026-2027" }
                settingsStore.update { it.copy(semesterYear = normalized) }
                Result.success(Unit)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
            onResult(result)
        }
    }

    fun setWeekStartsOnSunday(enabled: Boolean) {
        viewModelScope.launch {
            try {
                timetableRepo.setWeekStartsOnSunday(enabled)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                events.emit(Event.Toast("切换周起始日失败，请重试"))
            }
        }
    }

    fun saveTemplate(template: ScheduleTemplate, setActive: Boolean = false, onDone: (Boolean) -> Unit = {}) {
        if (templateBusy.value) return
        templateBusy.value = true
        templateError.value = null
        viewModelScope.launch {
            try {
                timetableRepo.saveTemplate(template, setActive)
                onDone(true)
            } catch (e: CancellationException) { throw e
            } catch (error: Exception) {
                reportTemplateFailure(error, "保存失败，请重试")
                onDone(false)
            } finally {
                templateBusy.value = false
            }
        }
    }

    fun deleteTemplate(id: Long, onDone: (Boolean) -> Unit = {}) {
        if (templateBusy.value) return
        templateBusy.value = true
        templateError.value = null
        viewModelScope.launch {
            try {
                timetableRepo.deleteTemplate(id)
                onDone(true)
            } catch (e: CancellationException) { throw e
            } catch (error: Exception) {
                reportTemplateFailure(error, "删除失败，请重试")
                onDone(false)
            } finally {
                templateBusy.value = false
            }
        }
    }

    fun setActiveTemplate(id: Long) {
        if (templateBusy.value) return
        templateBusy.value = true
        templateError.value = null
        viewModelScope.launch {
            try {
                timetableRepo.setActiveTemplate(id)
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                reportTemplateFailure(error, "启用模板失败，请重试")
            } finally {
                templateBusy.value = false
            }
        }
    }

    private suspend fun reportTemplateFailure(error: Exception, fallback: String) {
        val message = if (error is IllegalArgumentException) error.message ?: fallback else fallback
        templateError.value = message
        events.emit(Event.Toast(message))
    }

    // ---------- 登录 / 伙伴 ----------

    private fun loadPartner() {
        viewModelScope.launch {
            authStore.authState.collect { state ->
                if (!state.isLoggedIn) {
                    partnerRelation.value = null
                    partnerView.value = false
                    partnerCourses.value = emptyList()
                } else {
                    cloudRepo.fetchPartnerRelation().onSuccess { relation ->
                        partnerRelation.value = relation
                        if (relation == null) {
                            partnerView.value = false
                            partnerCourses.value = emptyList()
                        }
                    }
                }
            }
        }
    }

    fun togglePartnerView(show: Boolean) {
        val relation = partnerRelation.value
        if (show) {
            if (relation == null) {
                viewModelScope.launch { events.emit(Event.Toast("暂未绑定伙伴关系")) }
                return
            }
            if (!relation.shareTimetable) {
                viewModelScope.launch { events.emit(Event.Toast("对方未开启课表共享")) }
                return
            }
        }
        partnerView.value = show
        if (show && partnerCourses.value.isEmpty()) {
            viewModelScope.launch {
                partnerLoading.value = true
                cloudRepo.fetchPartnerTimetable()
                    .onSuccess { snap -> partnerCourses.value = snap.courses }
                    .onFailure {
                        partnerView.value = false
                        events.emit(Event.Toast(it.message ?: "加载失败"))
                    }
                partnerLoading.value = false
            }
        }
    }

    // ---------- 云同步 / 口令 ----------

    private var loggingOut = false
    fun logout(allDevices: Boolean = false, expectedToken: String? = null) {
        if (loggingOut) return
        loggingOut = true
        viewModelScope.launch {
            try {
                cloudRepo.logout(allDevices, expectedToken).onFailure {
                    events.emit(Event.Toast(it.message ?: "退出未完成，请检查网络后重试"))
                }
            } finally { loggingOut = false }
        }
    }

    fun syncNow() {
        if (cloudBusy.value) return
        cloudBusy.value = true
        viewModelScope.launch {
            try { cloudRepo.backupNow() } finally { cloudBusy.value = false }
        }
    }

    fun overwriteCloud(expectedVersion: Long) {
        if (cloudBusy.value || expectedVersion <= 0) return
        cloudBusy.value = true
        viewModelScope.launch {
            try {
                cloudRepo.backupNow(expectedVersion)
            } finally { cloudBusy.value = false }
        }
    }

    suspend fun listCloudHistory() = cloudRepo.listCloudHistory()

    fun exportAccount(uri: android.net.Uri, expectedToken: String) {
        if (cloudBusy.value) return
        cloudBusy.value = true
        viewModelScope.launch {
            try {
                val data = cloudRepo.exportAccount(expectedToken).getOrThrow()
                withContext(Dispatchers.IO) {
                    val output = requireNotNull(appContext.contentResolver.openOutputStream(uri, "wt")) { "无法写入导出文件" }
                    output.bufferedWriter(Charsets.UTF_8).use { it.write(data.toString()) }
                }
                events.emit(Event.Toast("账号数据已保存"))
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                events.emit(Event.Toast(error.message ?: "账号数据导出失败"))
            } finally {
                cloudBusy.value = false
            }
        }
    }

    fun restoreLocalRecovery() {
        if (cloudBusy.value) return
        cloudBusy.value = true
        viewModelScope.launch {
            try {
                val count = timetableRepo.restoreLocalRecovery()
                events.emit(Event.Toast("已恢复替换前的 $count 门课程"))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                events.emit(Event.Toast(error.message ?: "恢复本机备份失败"))
            } finally { cloudBusy.value = false }
        }
    }

    fun restoreFromCloud(version: Long? = null, expectedAccount: AuthState? = null) {
        if (cloudBusy.value) return
        cloudBusy.value = true
        viewModelScope.launch {
            try {
                cloudRepo.restoreFromCloud(version, expectedAccount)
                    .onSuccess { events.emit(Event.Toast("已从云端恢复 $it 门课程")) }
                    .onFailure { events.emit(Event.Toast(it.message ?: "恢复失败")) }
            } finally { cloudBusy.value = false }
        }
    }

    suspend fun listShares() = cloudRepo.listShares()

    suspend fun revokeShare(code: String) = cloudRepo.revokeShare(code)

    fun exportShareCode(onlyCurrentWeek: Boolean, hideRemarks: Boolean) {
        viewModelScope.launch {
            cloudRepo.exportShareCode(onlyCurrentWeek, hideRemarks, uiState.value.displayedWeek)
                .onSuccess { (code, link) -> events.emit(Event.ShareReady(code, link)) }
                .onFailure { events.emit(Event.Toast(it.message ?: "口令生成失败")) }
        }
    }

    fun updateShareImportCode(code: String) {
        val current = shareImportState.value
        if (current.loading) return
        if (current.code != code) cancelShareImport()
        shareImportState.value = current.copy(code = code, error = null)
    }

    /** 关闭输入页即使缓冲中的成功事件失效，草稿仍保留供再次打开。 */
    fun cancelShareImport() {
        shareImportRequestId++
        shareImportJob?.cancel()
        shareImportJob = null
        shareImportState.value = shareImportState.value.copy(loading = false)
    }

    fun acceptShareImportResult(requestId: Long): Boolean {
        if (requestId != shareImportRequestId) return false
        cancelShareImport()
        return true
    }

    private val mutableFileImportBusy = MutableStateFlow(false)
    val fileImportBusy: kotlinx.coroutines.flow.StateFlow<Boolean> = mutableFileImportBusy

    fun previewBackupFile(uri: android.net.Uri) {
        if (importBusy.value || !mutableFileImportBusy.compareAndSet(false, true)) return
        viewModelScope.launch {
            val snapshot = try {
                withContext(Dispatchers.IO) {
                    val limit = 5 * 1024 * 1024
                    val bytes = appContext.contentResolver.openInputStream(uri)?.use { stream ->
                        val output = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val count = stream.read(buffer)
                            if (count == -1) break
                            if (output.size() + count > limit) {
                                throw IllegalArgumentException("备份文件超过 5 MiB")
                            }
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    } ?: throw java.io.IOException("无法打开文件")
                    cloudPayload.parseSnapshot(bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF"))
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: java.nio.charset.CharacterCodingException) {
                events.emit(Event.Toast("备份文件编码无效，请选择 UTF-8 JSON 文件"))
                return@launch
            } catch (_: java.io.IOException) {
                events.emit(Event.Toast("无法读取备份文件，请重新选择"))
                return@launch
            } catch (_: SecurityException) {
                events.emit(Event.Toast("无法访问备份文件，请重新选择"))
                return@launch
            } catch (_: IllegalArgumentException) {
                events.emit(Event.Toast("请选择 5 MiB 以内的晚风课表 JSON 备份"))
                return@launch
            } catch (_: java.time.DateTimeException) {
                events.emit(Event.Toast("备份文件中的日期无效"))
                return@launch
            } finally {
                mutableFileImportBusy.value = false
            }
            importError.value = null
            events.emit(Event.ImportConfirm(snapshot, source = "file"))
        }
    }

    fun importShareCode(code: String) {
        val previous = shareImportState.value
        if (previous.loading || !shareImportState.compareAndSet(previous, previous.copy(code = code, loading = true, error = null))) return
        val requestId = ++shareImportRequestId
        shareImportJob = viewModelScope.launch {
            try {
                val snapshot = cloudRepo.importShareCode(code).getOrThrow()
                ensureActive()
                if (requestId != shareImportRequestId) return@launch
                if (snapshot.courses.isEmpty()) {
                    shareImportState.value = shareImportState.value.copy(error = "口令对应的课表为空，请检查口令后重试")
                    return@launch
                }
                importError.value = null
                events.emit(Event.ImportConfirm(snapshot, "share", requestId))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (requestId == shareImportRequestId) {
                    shareImportState.value = shareImportState.value.copy(
                        error = error.message?.takeIf { it.isNotBlank() } ?: "口令无效或已过期，请检查后重试"
                    )
                }
            } finally {
                if (requestId == shareImportRequestId) {
                    shareImportState.value = shareImportState.value.copy(loading = false)
                    shareImportJob = null
                }
            }
        }
    }

    fun applyImportedSnapshot(snapshot: ParsedSnapshot, replace: Boolean) {
        if (importBusy.value || fileImportBusy.value) return
        importBusy.value = true
        importError.value = null
        viewModelScope.launch {
            try {
                val count = timetableRepo.applySnapshot(snapshot, replace)
                events.emit(Event.Toast("已导入 $count 门课程"))
                events.emit(Event.ImportApplied)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                importError.value = error.message ?: "导入失败，原有课表已保留"
            } finally { importBusy.value = false }
        }
    }

    // ---------- 教务导入 ----------

    fun parseEduHtmlCompat(
        html: String,
        ai: Boolean,
        schoolId: String?,
        onResult: (List<Course>, String, List<String>) -> Unit
    ) {
        viewModelScope.launch {
            // 本机时间模板决定了可接受的周数与节次；必须随请求下发，否则服务端放行、
            // 客户端校验与保存环节仍会失败（解析成功却存不进去）。
            val state = uiState.value
            val maxWeek = state.settings.maxWeek
            val sectionCount = state.sectionCount
            (when {
                ai -> cloudRepo.parseEduHtmlWithAi(html, maxWeek, sectionCount, schoolId)
                schoolId == "guat" -> cloudRepo.parseCollectedEduCourses(html).map { CloudRepository.EduAiResult(it, emptyList()) }
                else -> cloudRepo.parseEduHtml(html, schoolId.orEmpty()).map { CloudRepository.EduAiResult(it, emptyList()) }
            })
                .onSuccess { result ->
                    onResult(
                        result.courses,
                        if (result.courses.isEmpty()) "未解析到有效课程，请打开有课的学期理论课表后重试" else "解析成功：${result.courses.size} 门课程",
                        result.notices
                    )
                }
                .onFailure {
                    val message = if (ai && it is java.net.SocketTimeoutException) {
                        "AI 解析超时，请重试；已适配学校建议使用方式一"
                    } else it.message ?: "解析失败，请重试"
                    onResult(emptyList(), message, emptyList())
                }
        }
    }

    suspend fun resumeEduAi() = cloudRepo.resumeEduAi()

    suspend fun eduImportSessionToken(): String = authStore.snapshot().token

    fun importEduCourses(courses: List<Course>, replace: Boolean, expectedToken: String?, onResult: (Result<Int>) -> Unit) {
        viewModelScope.launch {
            val result = try {
                check(expectedToken == null || expectedToken == eduImportSessionToken()) {
                    "登录状态已变化，请重新解析后确认"
                }
                Result.success(timetableRepo.importCourses(courses, replace))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
            ensureActive()
            onResult(result)
        }
    }

    // ---------- 共同上课 ----------

    fun classmatesCount(courseName: String, sectionLabel: String, teacher: String, onResult: (String) -> Unit) {
        viewModelScope.launch {
            onResult(cloudRepo.classmatesCount(courseName, sectionLabel, teacher).getOrDefault(""))
        }
    }

    // ---------- 导出 / 换肤 ----------

    val exportBusy = MutableStateFlow(false)

    /** 导出当前周课表图片到相册。 */
    fun exportCurrentWeekImage(coursesOverride: List<Course>? = null) {
        if (!exportBusy.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val s = uiState.value
                val result = withContext(Dispatchers.IO) {
                    com.yunshu.time.ui.export.TimetableImageRenderer.render(
                        context = appContext,
                        courses = coursesOverride ?: s.effectiveCourses,
                        template = s.activeTemplate,
                        settings = s.settings,
                        week = s.displayedWeek
                    )
                }
                events.emit(Event.Toast(
                    if (result.success) "已保存到相册「${result.albumName}」"
                    else "导出失败：${result.savedTo ?: "未知错误"}"
                ))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                events.emit(Event.Toast("图片导出失败：${error.message ?: "请重试"}"))
            } finally {
                exportBusy.value = false
            }
        }
    }

    /** 返回实际同步条数；批次异常必须返回失败，不能把失败当成零条成功。 */
    fun exportCalendar(onlyCurrentWeek: Boolean, coursesOverride: List<Course>? = null, onDone: (Boolean, Int) -> Unit) {
        if (!exportBusy.compareAndSet(false, true)) return
        viewModelScope.launch {
            val result = try {
                val s = uiState.value
                val scope = if (onlyCurrentWeek) s.displayedWeek..s.displayedWeek else null
                val sourceKey = if (coursesOverride != null || s.partnerView) "partner" else "local"
                withContext(Dispatchers.IO) {
                    runCatching {
                        com.yunshu.time.calendar.CalendarExporter.export(
                            appContext, coursesOverride ?: s.effectiveCourses, s.activeTemplate, s.settings, scope, sourceKey
                        )
                    }
                }
            } finally {
                // 先释放，再回调：失败回调可能立即启动 ICS 导出。
                exportBusy.value = false
            }
            result.fold(
                onSuccess = { onDone(true, it) },
                onFailure = {
                    if (it is CancellationException) throw it
                    android.util.Log.e("TimetableExport", "Calendar provider batch failed", it)
                    onDone(false, -1)
                }
            )
        }
    }

    /** 先保留用户选择的数据快照，再交给系统文件选择器；进程重建后也能继续保存。 */
    fun prepareIcsExport(onlyCurrentWeek: Boolean = false, coursesOverride: List<Course>? = null, onReady: (String?) -> Unit) {
        if (!exportBusy.compareAndSet(false, true)) {
            onReady(null)
            return
        }
        viewModelScope.launch {
            val result = try {
                val s = uiState.value
                val courses = coursesOverride ?: s.effectiveCourses
                val scope = if (onlyCurrentWeek) s.displayedWeek..s.displayedWeek else null
                val sourceKey = if (coursesOverride != null || s.partnerView) "partner" else "local"
                withContext(Dispatchers.IO) {
                    runCatching {
                        val ics = com.yunshu.time.calendar.IcsWriter.build(courses, s.activeTemplate, s.settings, scope, sourceKey)
                        if (ics.isEmpty()) null else {
                            val dir = java.io.File(appContext.cacheDir, "ics_exports")
                            check(dir.isDirectory || dir.mkdirs()) { "无法创建日历导出目录" }
                            val file = java.io.File(dir, "${java.util.UUID.randomUUID()}.ics")
                            try {
                                file.writeText(ics, Charsets.UTF_8)
                                check(file.length() > 0) { "日历文件为空" }
                                file.name
                            } catch (error: Exception) {
                                file.delete()
                                throw error
                            }
                        }
                    }
                }
            } finally {
                exportBusy.value = false
            }
            result.fold(
                onSuccess = { fileName ->
                    if (fileName == null) events.emit(Event.Toast("所选范围没有可导出的未来课程"))
                    onReady(fileName)
                },
                onFailure = {
                    if (it is CancellationException) throw it
                    events.emit(Event.Toast("生成日历文件失败：${it.message ?: "请重试"}"))
                    onReady(null)
                }
            )
        }
    }

    fun finishIcsExport(fileName: String, uri: android.net.Uri?) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = java.io.File(appContext.cacheDir, "ics_exports").canonicalFile
                    val file = java.io.File(dir, fileName).canonicalFile
                    require(file.parentFile == dir) { "无效的导出文件" }
                    try {
                        if (uri != null) {
                            require(file.isFile && file.length() > 0) { "导出内容已失效，请重新导出" }
                            val output = requireNotNull(appContext.contentResolver.openOutputStream(uri, "wt"))
                            output.use { out -> file.inputStream().use { it.copyTo(out) } }
                        }
                    } finally {
                        file.delete()
                    }
                }
            }
            if (uri != null) {
                events.emit(Event.Toast(if (result.isSuccess) "已保存日历文件（可导入日历应用）" else "保存失败，请重新导出"))
            }
        }
    }

    /** 个性换肤：复制所选图片到应用私有目录。 */
    fun setCustomBackground(uri: android.net.Uri) {
        changeBackground("背景已更新") {
            val path = withContext(Dispatchers.IO) {
                val dir = java.io.File(appContext.filesDir, "skins")
                check(dir.isDirectory || dir.mkdirs()) { "无法保存背景图片，请检查存储空间" }
                val file = java.io.File(dir, "bg_${java.util.UUID.randomUUID()}.jpg")
                try {
                    val input = requireNotNull(appContext.contentResolver.openInputStream(uri)) { "无法读取图片" }
                    input.use { source -> file.outputStream().use { output -> source.copyTo(output) } }
                    ensureActive()
                    requireReadableBackground(file)
                    file.absolutePath
                } catch (error: Exception) {
                    file.delete()
                    throw error
                }
            }
            settingsStore.update {
                it.copy(
                    customBgImage = path,
                    backgroundHistory = (listOf(path) + it.backgroundHistory).distinct().take(10)
                )
            }
        }
    }

    fun useCustomBackground(path: String) {
        changeBackground("背景已更新") {
            withContext(Dispatchers.IO) { requireReadableBackground(java.io.File(path)) }
            settingsStore.update { it.copy(customBgImage = path) }
        }
    }

    fun clearCustomBackground() {
        changeBackground("已恢复默认背景") {
            settingsStore.update { it.copy(customBgImage = "") }
        }
    }

    private fun requireReadableBackground(file: java.io.File) {
        require(file.isFile && file.canRead() && file.length() > 0) { "背景图片已失效，请重新选择图片" }
        val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(file.absolutePath, options)
        require(options.outWidth > 0 && options.outHeight > 0) { "图片无法解析，请选择有效的图片" }
    }

    private fun changeBackground(successMessage: String, action: suspend () -> Unit) {
        if (!backgroundSaving.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                action()
                events.emit(Event.Toast(successMessage))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                events.emit(Event.Toast("换肤失败：${error.message ?: "无法读取图片，请重新选择"}"))
            } finally {
                backgroundSaving.value = false
            }
        }
    }

    fun setClockStyle(style: String) {
        viewModelScope.launch { settingsStore.update { it.copy(clockStyle = style) } }
    }

    fun setClockShowSeconds(show: Boolean) {
        viewModelScope.launch { settingsStore.update { it.copy(clockShowSeconds = show) } }
    }
}
