package com.yunshu.time.data.repo

import androidx.room.withTransaction
import com.yunshu.time.core.domain.CourseOps
import com.yunshu.time.core.domain.WeekText
import com.yunshu.time.data.datastore.SettingsStore
import com.yunshu.time.data.datastore.TimetableSettings
import com.yunshu.time.data.db.AppDatabase
import com.yunshu.time.data.db.CourseEntity
import com.yunshu.time.data.db.ExamEntity
import com.yunshu.time.data.db.ScheduleTemplateEntity
import com.yunshu.time.data.model.Course
import com.yunshu.time.data.model.DefaultSchedule
import com.yunshu.time.data.model.Exam
import com.yunshu.time.data.model.ScheduleTemplate
import com.yunshu.time.data.model.SectionTime
import com.yunshu.time.edu.legacy.LegacyImportBundle
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton
import java.time.LocalDate
import java.time.LocalTime

@Serializable
data class SectionTimeDto(val index: Int, val start: String, val end: String)

/**
 * 课表仓库：实体映射、CRUD、变更通知（驱动云同步防抖 / 小组件重灌 / 提醒重排）。
 */
@Singleton
class TimetableRepository @Inject constructor(
    private val db: AppDatabase,
    private val settingsStore: SettingsStore,
    private val json: Json,
    private val cloudPayload: CloudPayload
) {

    /** 每次数据变更发出时间戳；消费方各自防抖。 */
    val changes = MutableSharedFlow<Long>(extraBufferCapacity = 8)

    private val maxSortOrder = MutableStateFlow(0L)
    private val weekStartMutex = Mutex()

    // ---------- 映射 ----------

    private fun CourseEntity.toDomain(): Course = Course(
        id = id, name = name, location = location, teacher = teacher, remark = remark,
        dayIndex = dayIndex, startSection = startSection, endSection = endSection,
        weeks = WeekText.expand(weeksText).sorted(), colorIndex = colorIndex,
        updatedAt = updatedAt
    )

    private fun Course.toEntity(sortOrder: Long): CourseEntity = CourseEntity(
        id = id, name = name.trim(), location = location.trim(), teacher = teacher.trim(),
        remark = remark.trim(), dayIndex = dayIndex, startSection = startSection,
        endSection = endSection, weeksText = WeekText.compress(weeks),
        colorIndex = colorIndex, sortOrder = sortOrder, updatedAt = System.currentTimeMillis()
    )

    private fun ScheduleTemplateEntity.toDomain(): ScheduleTemplate = ScheduleTemplate(
        id = id, name = name, isDefault = isDefault,
        times = runCatching {
            json.decodeFromString(ListSerializer(SectionTimeDto.serializer()), timesJson)
        }.getOrDefault(emptyList()).map {
            SectionTime(it.index, java.time.LocalTime.parse(it.start), java.time.LocalTime.parse(it.end))
        }.sortedBy { it.index }
    )

    private fun ScheduleTemplate.toEntity(): ScheduleTemplateEntity = ScheduleTemplateEntity(
        id = id, name = name, isDefault = isDefault,
        timesJson = json.encodeToString(
            ListSerializer(SectionTimeDto.serializer()),
            times.map { SectionTimeDto(it.index, it.start.toString(), it.end.toString()) }
        )
    )

    private fun ExamEntity.toDomain(): Exam = Exam(
        id = id, source = source, courseName = courseName, examType = examType,
        examDate = examDate, startTime = startTime, endTime = endTime, room = room, remark = remark
    )

    private fun Exam.toEntity(): ExamEntity = ExamEntity(
        id = id, source = source, courseName = courseName, examType = examType,
        examDate = examDate, startTime = startTime, endTime = endTime, room = room, remark = remark
    )

    // ---------- 观察 ----------

    fun observeCourses(): Flow<List<Course>> = db.courseDao().observeAll().map { list -> list.map { it.toDomain() } }
    fun observeExams(): Flow<List<Exam>> = db.examDao().observeAll().map { list -> list.map { it.toDomain() } }
    fun observeTemplates(): Flow<List<ScheduleTemplate>> =
        db.scheduleTemplateDao().observeAll().map { list -> list.map { it.toDomain() } }

    suspend fun coursesSnapshot(): List<Course> = db.courseDao().getAll().map { it.toDomain() }
    suspend fun templatesSnapshot(): List<ScheduleTemplate> = db.scheduleTemplateDao().getAll().map { it.toDomain() }

    // ---------- 课程 CRUD ----------

    /** 表单预检和实际提交共用校验；整批校验通过前不写入任何课程。 */
    suspend fun validateCourseDrafts(drafts: List<Course>) {
        require(drafts.isNotEmpty()) { "请至少选择一个上课节次" }
        val settings = settingsStore.snapshot()
        val templates = templatesSnapshot()
        val template = templates.firstOrNull { it.id == settings.activeScheduleId }
            ?: templates.firstOrNull { it.isDefault }
            ?: templates.firstOrNull()
        val sectionCount = template?.times?.size ?: 0
        val maxWeek = settings.maxWeek
        require(maxWeek in 1..52) { "学期周数无效，请先检查学期设置" }
        require(sectionCount > 0) { "请先设置上课时间" }
        val editedIds = drafts.filter { it.id != 0L }.map { it.id }
        require(editedIds.distinct().size == editedIds.size) { "同一课程不能重复写入，请重新打开编辑页" }
        for (draft in drafts) {
            require(draft.id >= 0L) { "课程编号无效，请重新打开编辑页" }
            require(draft.name.isNotBlank()) { "请填写课程名" }
            require(draft.dayIndex in 0..6) { "上课星期无效，请重新选择课程位置" }
            require(draft.weeks.isNotEmpty()) { "请至少选择一个上课周次" }
            require(draft.weeks.all { it in 1..maxWeek }) { "上课周次须在第1至${maxWeek}周之间" }
            require(draft.startSection in 1..sectionCount && draft.endSection in draft.startSection..sectionCount) {
                "上课节次须在第1至${sectionCount}节之间，且结束节次不能早于开始节次"
            }
        }
    }

    /** 一份草稿拆分出的所有课程块必须一起提交；失败或取消时由 Room 撤销整批写入。 */
    suspend fun saveCourses(drafts: List<Course>): List<Long> {
        val ids = db.withTransaction {
            validateCourseDrafts(drafts)
            val existing = coursesSnapshot().toMutableList()
            drafts.map { draft ->
                val original = existing.firstOrNull { it.id == draft.id }
                require(draft.id == 0L || original != null) { "原课程已不存在，草稿已保留，请重新添加" }
                val name = draft.name.trim()
                val colorIndex = original?.colorIndex
                    ?: existing.firstOrNull { it.name == name }?.colorIndex
                    ?: CourseOps.colorIndexFor(name, existing)
                val saved = draft.copy(name = name, colorIndex = colorIndex, updatedAt = System.currentTimeMillis())
                val entity = saved.toEntity(original?.updatedAt ?: saved.updatedAt)
                val id = if (draft.id == 0L) {
                    db.courseDao().insert(entity)
                } else {
                    check(db.courseDao().update(entity) == 1) { "原课程已变更，请重试" }
                    draft.id
                }
                existing.removeAll { it.id == id }
                existing.add(saved.copy(id = id))
                id
            }
        }
        notifyChange()
        return ids
    }

    /** 切换列顺序时平移所有课程，保持它们实际对应的星期不变。 */
    suspend fun setWeekStartsOnSunday(enabled: Boolean) = withContext(NonCancellable) {
        weekStartMutex.withLock {
            var previous: Boolean? = null
            val changed = try {
                db.withTransaction {
                    val current = settingsStore.snapshot().weekStartsOnSunday
                    if (current == enabled) {
                        false
                    } else {
                        previous = current
                        db.courseDao().shiftDayIndices(if (enabled) 1 else 6)
                        settingsStore.update { it.copy(weekStartsOnSunday = enabled) }
                        true
                    }
                }
            } catch (error: Exception) {
                previous?.let { original ->
                    settingsStore.update { it.copy(weekStartsOnSunday = original) }
                }
                throw error
            }
            if (changed) notifyChange()
        }
    }

    suspend fun deleteCourse(id: Long) {
        db.courseDao().deleteById(id)
        notifyChange()
    }

    /** 拖拽换位：同跨度移动到新日/新起始节。 */
    suspend fun moveCourse(id: Long, newDayIndex: Int, newStartSection: Int) {
        val changed = weekStartMutex.withLock {
            db.withTransaction {
                require(id > 0L) { "课程编号无效，请重新打开课表" }
                require(newDayIndex in 0..6) { "上课星期无效，请重新拖动" }
                val course = requireNotNull(db.courseDao().getAll().firstOrNull { it.id == id }) {
                    "课程已不存在，请刷新课表后重试"
                }
                require(course.dayIndex in 0..6 && course.startSection >= 1 && course.endSection >= course.startSection) {
                    "原课程星期或节次无效，请先编辑修复"
                }
                val settings = settingsStore.snapshot()
                val template = requireNotNull(resolveTemplate(templatesSnapshot(), settings.activeScheduleId)) {
                    "请先设置上课时间模板"
                }
                requireValidTemplate(template)
                val span = course.endSection.toLong() - course.startSection.toLong() + 1L
                val sectionCount = template.times.size
                require(span in 1L..sectionCount.toLong()) { "课程跨度超出当前模板，请先补齐模板小节或编辑课程" }
                val maxStart = sectionCount - span.toInt() + 1
                require(newStartSection in 1..maxStart) {
                    "该课程占${span}节，起始节次须在第1至${maxStart}节之间"
                }
                val newEndSection = newStartSection + span.toInt() - 1
                if (course.dayIndex == newDayIndex && course.startSection == newStartSection && course.endSection == newEndSection) {
                    false
                } else {
                    check(db.courseDao().update(course.copy(
                        dayIndex = newDayIndex,
                        startSection = newStartSection,
                        endSection = newEndSection,
                        updatedAt = System.currentTimeMillis()
                    )) == 1) { "课程移动失败，请刷新课表后重试" }
                    true
                }
            }
        }
        if (changed) notifyChange()
    }

    suspend fun clearCourses() {
        db.courseDao().clear()
        notifyChange()
    }

    private data class CourseMerge(val courses: List<Course>, val imported: Int)

    /** 每个课程内容、星期、跨度、周次的重叠份数取双方最大值，保留真实重复且重复导入不累加。 */
    private fun mergeImportedCourses(existing: List<Course>, incomingCourses: List<Course>): CourseMerge {
        fun key(course: Course) = course.copy(id = 0, name = course.name.trim(), location = course.location.trim(),
            teacher = course.teacher.trim(), remark = course.remark.trim(), weeks = emptyList(), colorIndex = 0, updatedAt = 0)
        val localGroups = existing.groupBy(::key)
        val incomingGroups = incomingCourses.groupBy(::key)
        val keys = linkedSetOf<Course>().apply { addAll(localGroups.keys); addAll(incomingGroups.keys) }
        val merged = mutableListOf<Course>()
        var imported = 0
        keys.forEach { courseKey ->
            val local = localGroups[courseKey].orEmpty()
            val incoming = incomingGroups[courseKey].orEmpty()
            val localCounts = local.flatMap { it.weeks.distinct() }.groupingBy { it }.eachCount()
            val incomingCounts = incoming.flatMap { it.weeks.distinct() }.groupingBy { it }.eachCount()
            val weeks = (localCounts.keys + incomingCounts.keys).sorted()
            val layers = weeks.maxOfOrNull { maxOf(localCounts[it] ?: 0, incomingCounts[it] ?: 0) } ?: 0
            repeat(layers) { layer ->
                val attended = weeks.filter { maxOf(localCounts[it] ?: 0, incomingCounts[it] ?: 0) > layer }
                val retained = local.getOrNull(layer)
                val base = retained ?: incoming.getOrNull(layer) ?: incoming.firstOrNull() ?: local.first()
                merged.add(base.copy(id = retained?.id ?: 0, weeks = attended))
                if (attended.any { (localCounts[it] ?: 0) <= layer }) imported++
            }
        }
        return CourseMerge(merged, imported)
    }

    /** 只导入课程，不改变模板或学期设置；返回本次新增/补充周次的课程块数，完全重复时为0。 */
    suspend fun importCourses(courses: List<Course>, replace: Boolean = false): Int {
        require(courses.isNotEmpty()) { "未解析到课程，请重新进入课表页面解析" }
        val incoming = courses.map {
            it.copy(id = 0, name = it.name.trim(), location = it.location.trim(), teacher = it.teacher.trim(),
                remark = it.remark.trim(), weeks = it.weeks.distinct().sorted(), colorIndex = 0, updatedAt = 0)
        }
        val result = db.withTransaction {
            val settings = settingsStore.snapshot()
            val template = requireNotNull(resolveTemplate(templatesSnapshot(), settings.activeScheduleId)) {
                "请先设置上课时间模板后再导入"
            }
            requireValidTemplate(template)
            validateCourseDrafts(incoming)
            val existing = coursesSnapshot()
            if (!replace && existing.isNotEmpty()) {
                try {
                    validateCourseDrafts(existing)
                } catch (error: IllegalArgumentException) {
                    throw IllegalArgumentException("本地课程与当前学期或时间模板不兼容，请先调整设置，或选择覆盖导入", error)
                }
            }
            val merged = mergeImportedCourses(if (replace) emptyList() else existing, incoming)
            if (!replace && merged.imported == 0) return@withTransaction merged
            if (replace) saveRecovery(existing, templatesSnapshot(), settings)
            val colorByName = linkedMapOf<String, Int>()
            if (!replace) existing.forEach { colorByName.putIfAbsent(it.name, it.colorIndex) }
            db.courseDao().clear()
            merged.courses.forEachIndexed { index, course ->
                val name = course.name.trim()
                val color = colorByName.getOrPut(name) { colorByName.size }
                db.courseDao().insert(course.copy(name = name, colorIndex = color).toEntity(System.currentTimeMillis() + index))
            }
            merged
        }
        if (replace || result.imported > 0) notifyChange()
        return result.imported
    }

    /**
     * Applies one validated legacy adapter bundle as a unit: optional preset
     * timetable, optional semester values, and courses. Replacement keeps a
     * local recovery snapshot. A merge never silently changes the semester or
     * the time template under existing courses; the user must choose overwrite.
     */
    internal suspend fun importLegacyBundle(
        bundle: LegacyImportBundle,
        replace: Boolean,
        importedTemplateName: String,
    ): Int = withContext(NonCancellable) {
        weekStartMutex.withLock {
            var previousSettings: TimetableSettings? = null
            var appliedSettings: TimetableSettings? = null
            try {
                val imported = db.withTransaction {
                    val previous = settingsStore.snapshot()
                    previousSettings = previous
                    val originalTemplates = templatesSnapshot()
                    val existing = coursesSnapshot()
                    val requestedSunday = when (bundle.config.firstDayOfWeek) {
                        null -> previous.weekStartsOnSunday
                        1 -> false
                        7 -> true
                        else -> throw IllegalArgumentException("适配器要求的每周起始日不受支持")
                    }
                    val desiredMaxWeek = bundle.config.semesterTotalWeeks ?: previous.maxWeek
                    val desiredStartDate = bundle.config.semesterStartDate ?: previous.startDate
                    val oldTemplate = resolveTemplate(originalTemplates, previous.activeScheduleId)
                    val requestedTemplate = if (bundle.slots.isEmpty()) null else ScheduleTemplate(
                        id = 0,
                        name = importedTemplateName.trim().take(40).ifBlank { "教务导入时间" },
                        isDefault = false,
                        times = bundle.slots.map { SectionTime(it.number, it.start, it.end) },
                    )
                    val existingTemplate = if (requestedTemplate == null) null else {
                        originalTemplates.firstOrNull { it.times == requestedTemplate.times }
                    }
                    val targetTemplate = requestedTemplate?.let { existingTemplate ?: it }
                        ?: oldTemplate
                        ?: ScheduleTemplate(name = "默认时间", isDefault = true, times = DefaultSchedule.TIMES)
                    requireValidTemplate(targetTemplate)
                    if (!replace && existing.isNotEmpty()) {
                        require(requestedSunday == previous.weekStartsOnSunday) {
                            "适配器要求的每周起始日与本地不同，请选择「覆盖课程」或先调整设置"
                        }
                        bundle.config.semesterStartDate?.let { incoming ->
                            require(incoming == previous.startDate) {
                                "适配器提供的开学日期与本地不同，请选择「覆盖课程」或先核对学期"
                            }
                        }
                        bundle.config.semesterTotalWeeks?.let { incoming ->
                            require(incoming == previous.maxWeek) {
                                "适配器提供的教学周数与本地不同，请选择「覆盖课程」或先核对教学周设置"
                            }
                        }
                        if (requestedTemplate != null && oldTemplate != null) {
                            val needed = existing.flatMap { course ->
                                (course.startSection..course.endSection).toList()
                            }.distinct()
                            require(needed.all { section ->
                                oldTemplate.times.getOrNull(section - 1) == targetTemplate.times.getOrNull(section - 1)
                            }) {
                                "适配器提供的作息时间与本地现有课程使用的时间不同，请选择「覆盖课程」或先核对作息"
                            }
                        }
                        require(existing.all { it.weeks.isNotEmpty() && it.weeks.all { week -> week in 1..desiredMaxWeek } }) {
                            "本地课程的周次与适配器教学周不兼容，请选择「覆盖课程」或先调整学期设置"
                        }
                        require(existing.all { it.endSection <= targetTemplate.sectionCount }) {
                            "本地课程节次超出适配器作息，请选择「覆盖课程」或先调整作息"
                        }
                    }
                    val offset = if (requestedSunday) 1 else 0
                    val incoming = bundle.courses.map { draft ->
                        val course = Course(
                            name = draft.name.trim(),
                            location = draft.position.trim(),
                            teacher = draft.teacher.trim(),
                            remark = draft.remark.trim(),
                            dayIndex = (draft.day - 1 + offset) % 7,
                            startSection = draft.startSection,
                            endSection = draft.endSection,
                            weeks = draft.weeks.distinct().sorted(),
                            colorIndex = 0,
                            updatedAt = 0,
                        )
                        require(course.weeks.all { it in 1..desiredMaxWeek }) {
                            "课程「${course.name}」的周次超出当前教学周数 $desiredMaxWeek，未导入"
                        }
                        require(course.endSection <= targetTemplate.sectionCount) {
                            "课程「${course.name}」需要第${course.endSection}节，当前作息仅有${targetTemplate.sectionCount}节，未导入"
                        }
                        course
                    }
                    if (replace) saveRecovery(existing, originalTemplates, previous)
                    val activeId: Long
                    if (requestedTemplate != null && existingTemplate == null) {
                        activeId = db.scheduleTemplateDao().insert(targetTemplate.toEntity().copy(id = 0))
                    } else {
                        activeId = targetTemplate.id.takeIf { it > 0L }
                            ?: originalTemplates.firstOrNull()?.id ?: 0L
                    }
                    require(activeId > 0L) { "请先设置上课时间模板" }
                    val merge = mergeImportedCourses(if (replace) emptyList() else existing, incoming)
                    val colorByName = linkedMapOf<String, Int>()
                    if (!replace) existing.forEach { colorByName.putIfAbsent(it.name, it.colorIndex) }
                    db.courseDao().clear()
                    merge.courses.forEachIndexed { index, course ->
                        val name = course.name.trim()
                        val color = colorByName.getOrPut(name) { colorByName.size }
                        db.courseDao().insert(course.copy(name = name, colorIndex = color).toEntity(System.currentTimeMillis() + index))
                    }
                    settingsStore.update { current ->
                        val updated = current.copy(
                            maxWeek = desiredMaxWeek,
                            startDate = desiredStartDate,
                            weekStartsOnSunday = requestedSunday,
                            activeScheduleId = activeId,
                        )
                        appliedSettings = updated
                        updated
                    }
                    merge.imported
                }
                notifyChange()
                imported
            } catch (error: Exception) {
                val before = previousSettings
                val applied = appliedSettings
                if (before != null && applied != null) {
                    settingsStore.update { current ->
                        if (current == applied) before else current
                    }
                }
                throw error
            }
        }
    }

    /** 整体替换（云恢复 / 口令导入覆盖）。 */
    suspend fun replaceCourses(courses: List<Course>): Int {
        val count = db.withTransaction {
            db.courseDao().clear()
            db.courseDao().insertAll(courses.map { it.copy(id = 0).toEntity(System.currentTimeMillis()) }).size
        }
        notifyChange()
        return count
    }

    /** 课程与模板整批提交；合并保留本地学期，跨学期输入须由用户选择覆盖。 */
    private suspend fun saveRecovery(courses: List<Course>, templates: List<ScheduleTemplate>, settings: TimetableSettings) {
        settingsStore.saveRecovery(cloudPayload.build(courses, templates, settings.activeScheduleId,
            settings, settings.currentWeek.coerceIn(1, settings.maxWeek)))
    }

    suspend fun restoreLocalRecovery(): Int {
        val payload = settingsStore.recoveryPayload() ?: error("暂无替换前的本机备份")
        return applySnapshot(cloudPayload.parseSnapshot(payload), replace = true, localRecovery = true)
    }

    suspend fun applySnapshot(snapshot: CloudPayload.ParsedSnapshot, replace: Boolean, localRecovery: Boolean = false): Int = withContext(NonCancellable) {
        weekStartMutex.withLock {
            var beforeSettingsWrite: TimetableSettings? = null
            var appliedSettings: TimetableSettings? = null
            try {
                val count = db.withTransaction {
                    require(snapshot.maxWeek in 1..52) { "备份总周数须在1至52周之间" }
                    val previous = settingsStore.snapshot()
                    val existing = coursesSnapshot()
                    val adoptSettings = replace
                    if (!replace) {
                        require(existing.all { it.weeks.isNotEmpty() && it.dayIndex in 0..6 && it.startSection > 0 && it.endSection >= it.startSection }) {
                            "本地存在无效课程，合并未修改原课表，请先修复数据或选择覆盖导入"
                        }
                        require(previous.startDate == snapshot.startDate) {
                            "课表开学日期不同，请选择覆盖导入，或先统一学期设置"
                        }
                        require(previous.semesterYear == snapshot.semesterYear && previous.semesterTerm == snapshot.semesterTerm) {
                            "课表学年或学期不同，请选择覆盖导入，或先统一学期设置"
                        }
                        require(previous.weekStartsOnSunday == snapshot.weekStartsOnSunday) {
                            "课表周起始日不同，请先统一设置，或选择覆盖导入"
                        }
                        require(snapshot.courses.all { course -> course.weeks.all { it <= previous.maxWeek } }) {
                            "导入周次超出本地总周数，请先调整总周数，或选择覆盖导入"
                        }
                    }
                    snapshot.courses.forEach { course ->
                        require(course.name.isNotBlank() && course.dayIndex in 0..6) { "备份课程名称或星期无效" }
                        require(course.startSection >= 1 && course.endSection >= course.startSection) { "备份课程节次无效" }
                        require(course.weeks.isNotEmpty() && course.weeks.all { it in 1..snapshot.maxWeek }) { "备份课程周次无效" }
                    }
                    snapshot.templates.forEach { template ->
                        require(template.times.isNotEmpty() && template.times.map { it.index } == (1..template.times.size).toList()) {
                            "备份时间模板须包含连续节次"
                        }
                        require(template.times.all { it.start < it.end }) { "备份时间模板的结束时间须晚于开始时间" }
                    }
                    val originalTemplates = templatesSnapshot()
                    val sourceTemplate = snapshot.templates.firstOrNull { it.id == snapshot.activeScheduleId }
                        ?: snapshot.templates.firstOrNull { it.isDefault } ?: snapshot.templates.firstOrNull()
                    val localTemplate = originalTemplates.firstOrNull { it.id == previous.activeScheduleId }
                        ?: originalTemplates.firstOrNull { it.isDefault } ?: originalTemplates.firstOrNull()
                    val targetTimes = (if (replace) sourceTemplate ?: localTemplate else localTemplate)?.times ?: DefaultSchedule.TIMES
                    val sourceTimes = sourceTemplate?.times ?: DefaultSchedule.TIMES
                    require(snapshot.courses.all { it.endSection <= targetTimes.size }) {
                        "导入课程超出当前上课时间模板，请先调整模板，或选择覆盖导入"
                    }
                    if (!replace) require(snapshot.courses.all { course ->
                        (course.startSection..course.endSection).all { section ->
                            sourceTimes.getOrNull(section - 1) == targetTimes.getOrNull(section - 1)
                        }
                    }) { "课表上课时间不同，请先统一模板，或选择覆盖导入" }
                    val resetTemplates = adoptSettings && snapshot.templates.isNotEmpty()
                    if (replace) saveRecovery(existing, originalTemplates, previous)
                    if (resetTemplates) db.scheduleTemplateDao().clear()
                    val available = templatesSnapshot().toMutableList()
                    val mappedIds = mutableMapOf<Long, Long>()
                    snapshot.templates.forEachIndexed { index, template ->
                        val matching = if (resetTemplates) null else available.firstOrNull {
                            it.name == template.name && it.times == template.times
                        }
                        val id = matching?.id ?: db.scheduleTemplateDao().insert(
                            template.copy(id = 0, isDefault = resetTemplates &&
                                (if (snapshot.templates.any { it.isDefault }) template.isDefault else index == 0)).toEntity()
                        ).also { inserted -> available.add(template.copy(id = inserted)) }
                        mappedIds[template.id] = id
                    }
                    if (available.isEmpty()) {
                        val fallback = ScheduleTemplate(name = "默认时间", isDefault = true, times = DefaultSchedule.TIMES)
                        val id = db.scheduleTemplateDao().insert(fallback.toEntity())
                        available.add(fallback.copy(id = id))
                    }
                    val activeId = if (adoptSettings && snapshot.templates.isNotEmpty()) {
                        mappedIds[snapshot.activeScheduleId] ?: available.firstOrNull { it.isDefault }?.id ?: available.first().id
                    } else previous.activeScheduleId.takeIf { id -> available.any { it.id == id } }
                        ?: available.firstOrNull { it.isDefault }?.id ?: available.first().id
                    val merge = mergeImportedCourses(if (replace) emptyList() else existing, snapshot.courses)
                    val merged = merge.courses
                    val imported = merge.imported
                    val colorByName = linkedMapOf<String, Int>()
                    if (!replace) existing.forEach { colorByName.putIfAbsent(it.name, it.colorIndex) }
                    db.courseDao().clear()
                    merged.forEachIndexed { index, course ->
                        val name = course.name.trim()
                        val color = colorByName.getOrPut(name) { colorByName.size }
                        db.courseDao().insert(course.copy(name = name, colorIndex = color).toEntity(System.currentTimeMillis() + index))
                    }
                    settingsStore.update { current ->
                        beforeSettingsWrite = current
                        (if (adoptSettings) current.copy(
                            maxWeek = snapshot.maxWeek,
                            currentWeek = snapshot.currentWeek.coerceIn(1, snapshot.maxWeek),
                            startDate = snapshot.startDate,
                            semesterYear = snapshot.semesterYear,
                            semesterTerm = snapshot.semesterTerm.coerceIn(1, 2),
                            weekStartsOnSunday = snapshot.weekStartsOnSunday,
                            activeScheduleId = activeId,
                            cloudUpdatedAt = snapshot.cloudUpdatedAt.takeIf { it > 0 } ?: current.cloudUpdatedAt,
                            autoSyncEnabled = current.autoSyncEnabled && !localRecovery,
                            showTimeInfo = snapshot.showTimeInfo ?: current.showTimeInfo,
                            cardDisplay = snapshot.cardDisplay ?: current.cardDisplay
                        ) else current.copy(activeScheduleId = activeId)).also { appliedSettings = it }
                    }
                    imported
                }
                notifyChange()
                count
            } catch (error: Exception) {
                val before = beforeSettingsWrite
                val applied = appliedSettings
                if (before != null && applied != null) settingsStore.update { current -> current.copy(
                    maxWeek = if (current.maxWeek == applied.maxWeek) before.maxWeek else current.maxWeek,
                    currentWeek = if (current.currentWeek == applied.currentWeek) before.currentWeek else current.currentWeek,
                    startDate = if (current.startDate == applied.startDate) before.startDate else current.startDate,
                    semesterYear = if (current.semesterYear == applied.semesterYear) before.semesterYear else current.semesterYear,
                    semesterTerm = if (current.semesterTerm == applied.semesterTerm) before.semesterTerm else current.semesterTerm,
                    weekStartsOnSunday = if (current.weekStartsOnSunday == applied.weekStartsOnSunday) before.weekStartsOnSunday else current.weekStartsOnSunday,
                    activeScheduleId = if (current.activeScheduleId == applied.activeScheduleId) before.activeScheduleId else current.activeScheduleId,
                    cloudUpdatedAt = if (current.cloudUpdatedAt == applied.cloudUpdatedAt) before.cloudUpdatedAt else current.cloudUpdatedAt,
                    autoSyncEnabled = if (current.autoSyncEnabled == applied.autoSyncEnabled) before.autoSyncEnabled else current.autoSyncEnabled,
                    showTimeInfo = if (current.showTimeInfo == applied.showTimeInfo) before.showTimeInfo else current.showTimeInfo,
                    cardDisplay = if (current.cardDisplay == applied.cardDisplay) before.cardDisplay else current.cardDisplay
                ) }
                throw error
            }
        }
    }

    // ---------- 考试 ----------

    suspend fun addLocalExam(exam: Exam): Boolean {
        if (db.examDao().localCount() >= Exam.LOCAL_LIMIT) return false
        db.examDao().insert(exam.copy(source = Exam.SOURCE_LOCAL).toEntity())
        notifyChange()
        return true
    }

    suspend fun deleteExam(id: Long) {
        db.examDao().deleteById(id)
        notifyChange()
    }

    suspend fun replaceEduExams(exams: List<Exam>) {
        val incoming = exams.mapIndexed { index, exam ->
            val label = "第${index + 1}条教务考试"
            require(exam.courseName.isNotBlank()) { "$label 缺少课程名，原有考试未更新" }
            val date = runCatching { LocalDate.parse(exam.examDate.trim()) }.getOrNull()
            val start = runCatching { LocalTime.parse(exam.startTime.trim()) }.getOrNull()
            val end = runCatching { LocalTime.parse(exam.endTime.trim()) }.getOrNull()
            require(date != null && start != null && end != null && end.isAfter(start)) {
                "$label 日期或时间无效，原有考试未更新"
            }
            exam.copy(
                id = 0L, source = Exam.SOURCE_EDU, courseName = exam.courseName.trim(),
                examDate = exam.examDate.trim(), startTime = exam.startTime.trim(), endTime = exam.endTime.trim()
            ).toEntity()
        }
        db.withTransaction {
            db.examDao().clearEdu()
            db.examDao().insertAll(incoming)
        }
        notifyChange()
    }

    // ---------- 时间模板 ----------

    suspend fun ensureDefaultTemplate(): ScheduleTemplate {
        val all = templatesSnapshot()
        all.firstOrNull { it.isDefault }?.let { return it }
        if (all.isNotEmpty()) return all.first()
        val entity = ScheduleTemplate(name = "默认时间", isDefault = true, times = DefaultSchedule.TIMES).toEntity()
        val id = db.scheduleTemplateDao().insert(entity.copy(id = 0))
        notifyChange()
        return ScheduleTemplate(id = id, name = "默认时间", isDefault = true, times = DefaultSchedule.TIMES)
    }

    private fun resolveTemplate(templates: List<ScheduleTemplate>, activeId: Long): ScheduleTemplate? =
        templates.firstOrNull { activeId > 0L && it.id == activeId }
            ?: templates.firstOrNull { it.isDefault }
            ?: templates.firstOrNull()

    private fun requireValidTemplate(template: ScheduleTemplate) {
        require(template.times.isNotEmpty()) { "时间模板至少需要一个小节" }
        require(template.times.map { it.index } == (1..template.times.size).toList()) { "时间模板小节须从第1节连续排列" }
        require(template.times.all { it.start < it.end }) { "每个小节的结束时间须晚于开始时间" }
    }

    private fun requireTemplateFitsCourses(template: ScheduleTemplate, courses: List<Course>) {
        requireValidTemplate(template)
        val required = courses.maxOfOrNull { it.endSection } ?: 0
        require(template.times.size >= required) {
            "现有课程需要第${required}节，该模板只有${template.times.size}节。请先补齐模板小节，或调整课程节次"
        }
    }

    /** 模板校验、写入与启用一起提交；仅在设置确已写入但事务失败时补偿本次活动模板选择。 */
    private suspend fun <T> mutateTemplates(block: suspend (TimetableSettings) -> Pair<T, Long?>): T = withContext(NonCancellable) {
        weekStartMutex.withLock {
            var previousActiveId: Long? = null
            var appliedActiveId: Long? = null
            val result = try {
                db.withTransaction {
                    val (value, activeId) = block(settingsStore.snapshot())
                    if (activeId != null) {
                        settingsStore.update { current ->
                            previousActiveId = current.activeScheduleId
                            current.copy(activeScheduleId = activeId)
                        }
                        appliedActiveId = activeId
                    }
                    value
                }
            } catch (error: Exception) {
                val previous = previousActiveId
                val applied = appliedActiveId
                if (previous != null && applied != null) settingsStore.update { current ->
                    if (current.activeScheduleId == applied) current.copy(activeScheduleId = previous) else current
                }
                throw error
            }
            notifyChange()
            result
        }
    }

    suspend fun saveTemplate(template: ScheduleTemplate, setActive: Boolean = false): Long = mutateTemplates { settings ->
        require(template.id >= 0L) { "模板编号无效，请重新打开编辑页" }
        requireValidTemplate(template)
        val all = templatesSnapshot()
        require(template.id == 0L || all.any { it.id == template.id }) { "模板已不存在，请返回重新选择" }
        val previousActive = resolveTemplate(all, settings.activeScheduleId)
        val proposed = if (template.id == 0L) all + template else all.map { if (it.id == template.id) template else it }
        val nextActive = if (setActive) template else requireNotNull(resolveTemplate(proposed, settings.activeScheduleId)) {
            "请先设置上课时间"
        }
        if (setActive || previousActive == null || previousActive.id == template.id || previousActive.id != nextActive.id) {
            requireTemplateFitsCourses(nextActive, coursesSnapshot())
        }
        val id = if (template.id == 0L) {
            db.scheduleTemplateDao().insert(template.toEntity().copy(id = 0))
        } else {
            db.scheduleTemplateDao().update(template.toEntity())
            template.id
        }
        id to id.takeIf { setActive }
    }

    suspend fun deleteTemplate(id: Long): Unit = mutateTemplates { settings ->
        val all = templatesSnapshot()
        require(all.any { it.id == id }) { "模板已不存在，请返回重新选择" }
        require(all.size > 1) { "至少保留一套时间模板" }
        val nextActive = requireNotNull(resolveTemplate(all.filterNot { it.id == id }, settings.activeScheduleId)) {
            "至少保留一套时间模板"
        }
        requireTemplateFitsCourses(nextActive, coursesSnapshot())
        db.scheduleTemplateDao().deleteById(id)
        Unit to nextActive.id
    }

    suspend fun setActiveTemplate(id: Long): Unit = mutateTemplates {
        val target = requireNotNull(templatesSnapshot().firstOrNull { it.id == id }) { "模板已不存在，请返回重新选择" }
        requireTemplateFitsCourses(target, coursesSnapshot())
        Unit to target.id
    }

    // ---------- 变更通知 ----------

    private suspend fun notifyChange() {
        val ts = System.currentTimeMillis()
        maxSortOrder.value = ts
        changes.emit(ts)
    }

    // ---------- 冲突预检 ----------

    fun conflictsFor(
        draft: Course,
        existing: List<Course>
    ): List<Course> = CourseOps.findConflicts(
        dayIndex = draft.dayIndex,
        startSection = draft.startSection,
        endSection = draft.endSection,
        weeks = draft.weeks.toSet(),
        existing = existing,
        excludeId = draft.id.takeIf { it != 0L }
    )
}
