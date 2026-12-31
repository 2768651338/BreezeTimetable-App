package com.yunshu.time.data.datastore

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = "yunshu_time_settings")

enum class AppThemeMode(val title: String) {
    SYSTEM("跟随系统"), LIGHT("浅色模式"), DARK("深色模式");

    companion object {
        fun fromStored(value: String?): AppThemeMode = entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

/** 界面风格：默认沿用流光玻璃，可切换为 Nexio 极简软表面。 */
enum class AppUiStyle(val title: String) {
    FLOW("流光玻璃"), NEXIO("Nexio 极简");

    companion object {
        fun fromStored(value: String?): AppUiStyle = entries.firstOrNull { it.name == value } ?: FLOW
    }
}

/** 表格维度的用户设置（对应参考实现 customTimetable_settings 等本地存储）。 */
data class TimetableSettings(
    val currentWeek: Int = 1,
    val maxWeek: Int = 20,
    val startDate: String = "",          // YYYY-MM-DD
    val semesterYear: String = "",       // "2025-2026"
    val semesterTerm: Int = 1,
    val weekStartsOnSunday: Boolean = false,
    val viewMode: String = "class",      // class | exam
    val activeScheduleId: Long = 0,
    val showTimeInfo: Boolean = true,
    val performanceMode: Boolean = false,
    val startupPerformanceCheckEnabled: Boolean = true,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val uiStyle: AppUiStyle = AppUiStyle.FLOW,
    val cardDisplay: CardDisplay = CardDisplay(),
    val gridSpacing: Int = 6,            // 0..20
    val customBgImage: String = "",
    val backgroundHistory: List<String> = emptyList(),
    val guideSeen: Boolean = false,
    // 同步
    val autoSyncEnabled: Boolean = false,
    val cloudUpdatedAt: Long = 0,
    val conflictPref: String = "",       // cloud | local | ""
    // 提醒
    val reminder: Reminder = Reminder(),
    // 小组件
    val widgetDisplay: WidgetDisplay = WidgetDisplay(),
    // 时钟
    val clockStyle: String = "digital",  // digital | flip | analog
    val clockShowSeconds: Boolean = true,
    // 首页底部「上课 / 考试」切换栏是否显示：仅手动收起会写入，用户可在设置中恢复。
    val homeTabBarVisible: Boolean = true
) {
    companion object {
        fun isValidSemesterYear(value: String): Boolean {
            val normalized = value.trim()
            if (normalized.isEmpty()) return true
            val match = Regex("([0-9]{4})-([0-9]{4})").matchEntire(normalized) ?: return false
            val first = match.groupValues[1].toInt()
            return first in 1..9998 && match.groupValues[2].toInt() == first + 1
        }
    }

    data class CardDisplay(
        val showLocation: Boolean = true,
        val showTeacher: Boolean = true,
        val showRemark: Boolean = true,
        val showOtherWeek: Boolean = false
    )

    data class Reminder(
        val enabled: Boolean = false,
        val minutes: Int = 15,
        val tomorrowEnabled: Boolean = false,
        val nextDaySummaryEnabled: Boolean = false
    )

    data class WidgetDisplay(
        val smallMode: String = "next",  // next | list
        val maxCourses: Int = 3
    )

    fun startDateOrNull(): LocalDate? = runCatching { LocalDate.parse(startDate) }.getOrNull()
}

data class PerformancePreferences(
    val performanceMode: Boolean,
    val startupCheckEnabled: Boolean
)

@Singleton
class SettingsStore @Inject constructor(@ApplicationContext private val context: Context) {

    private object K {
        val currentWeek = intPreferencesKey("currentWeek")
        val maxWeek = intPreferencesKey("maxWeek")
        val startDate = stringPreferencesKey("startDate")
        val semesterYear = stringPreferencesKey("semesterYear")
        val semesterTerm = intPreferencesKey("semesterTerm")
        val weekStartsOnSunday = booleanPreferencesKey("weekStartsOnSunday")
        val viewMode = stringPreferencesKey("viewMode")
        val activeScheduleId = longPreferencesKey("activeScheduleId")
        val showTimeInfo = booleanPreferencesKey("showTimeInfo")
        val performanceMode = booleanPreferencesKey("performanceMode")
        val startupPerformanceCheckEnabled = booleanPreferencesKey("startupPerformanceCheckEnabled")
        val cdLocation = booleanPreferencesKey("cdLocation")
        val cdTeacher = booleanPreferencesKey("cdTeacher")
        val cdRemark = booleanPreferencesKey("cdRemark")
        val cdOtherWeek = booleanPreferencesKey("cdOtherWeek")
        val gridSpacing = intPreferencesKey("gridSpacing")
        val customBgImage = stringPreferencesKey("customBgImage")
        val backgroundHistory = stringPreferencesKey("backgroundHistory")
        val guideSeen = booleanPreferencesKey("guideSeen")
        val autoSyncEnabled = booleanPreferencesKey("autoSyncEnabled")
        val cloudUpdatedAt = longPreferencesKey("cloudUpdatedAt")
        val conflictPref = stringPreferencesKey("conflictPref")
        val remEnabled = booleanPreferencesKey("remEnabled")
        val remMinutes = intPreferencesKey("remMinutes")
        val remTomorrow = booleanPreferencesKey("remTomorrow")
        val remNextDay = booleanPreferencesKey("remNextDay")
        val widgetSmallMode = stringPreferencesKey("widgetSmallMode")
        val widgetMaxCourses = intPreferencesKey("widgetMaxCourses")
        val clockStyle = stringPreferencesKey("clockStyle")
        val clockShowSeconds = booleanPreferencesKey("clockShowSeconds")
        val themeMode = stringPreferencesKey("themeMode")
        val uiStyle = stringPreferencesKey("uiStyle")
        val homeTabBarVisible = booleanPreferencesKey("homeTabBarVisible")
    }

    val performanceMode: Flow<Boolean> = context.dataStore.data
        .map { it[K.performanceMode] ?: false }
        .distinctUntilChanged()

    val themeMode: Flow<AppThemeMode> = context.dataStore.data
        .map { AppThemeMode.fromStored(it[K.themeMode]) }
        .distinctUntilChanged()

    val uiStyle: Flow<AppUiStyle> = context.dataStore.data
        .map { AppUiStyle.fromStored(it[K.uiStyle]) }
        .distinctUntilChanged()

    val performancePreferences: Flow<PerformancePreferences> = context.dataStore.data.map {
        PerformancePreferences(
            performanceMode = it[K.performanceMode] ?: false,
            startupCheckEnabled = it[K.startupPerformanceCheckEnabled] ?: true
        )
    }.distinctUntilChanged()

    val settings: Flow<TimetableSettings> = context.dataStore.data.map { p ->
        TimetableSettings(
            currentWeek = p[K.currentWeek] ?: 1,
            maxWeek = p[K.maxWeek] ?: 20,
            startDate = p[K.startDate] ?: "",
            semesterYear = p[K.semesterYear] ?: "",
            semesterTerm = p[K.semesterTerm] ?: 1,
            weekStartsOnSunday = p[K.weekStartsOnSunday] ?: false,
            viewMode = p[K.viewMode] ?: "class",
            activeScheduleId = p[K.activeScheduleId] ?: 0L,
            showTimeInfo = p[K.showTimeInfo] ?: true,
            performanceMode = p[K.performanceMode] ?: false,
            startupPerformanceCheckEnabled = p[K.startupPerformanceCheckEnabled] ?: true,
            themeMode = AppThemeMode.fromStored(p[K.themeMode]),
            uiStyle = AppUiStyle.fromStored(p[K.uiStyle]),
            cardDisplay = TimetableSettings.CardDisplay(
                showLocation = p[K.cdLocation] ?: true,
                showTeacher = p[K.cdTeacher] ?: true,
                showRemark = p[K.cdRemark] ?: true,
                showOtherWeek = p[K.cdOtherWeek] ?: false
            ),
            gridSpacing = p[K.gridSpacing] ?: 6,
            customBgImage = p[K.customBgImage] ?: "",
            backgroundHistory = (p[K.backgroundHistory] ?: "").split("\n").filter { it.isNotBlank() },
            guideSeen = p[K.guideSeen] ?: false,
            autoSyncEnabled = p[K.autoSyncEnabled] ?: false,
            cloudUpdatedAt = p[K.cloudUpdatedAt] ?: 0L,
            conflictPref = p[K.conflictPref] ?: "",
            reminder = TimetableSettings.Reminder(
                enabled = p[K.remEnabled] ?: false,
                minutes = p[K.remMinutes] ?: 15,
                tomorrowEnabled = p[K.remTomorrow] ?: false,
                nextDaySummaryEnabled = p[K.remNextDay] ?: false
            ),
            widgetDisplay = TimetableSettings.WidgetDisplay(
                smallMode = p[K.widgetSmallMode] ?: "next",
                maxCourses = p[K.widgetMaxCourses] ?: 3
            ),
            clockStyle = p[K.clockStyle] ?: "digital",
            clockShowSeconds = p[K.clockShowSeconds] ?: true,
            homeTabBarVisible = p[K.homeTabBarVisible] ?: true
        )
    }

    suspend fun snapshot(): TimetableSettings = settings.first()

    private val recoveryKey = stringPreferencesKey("before_timetable_replace")

    suspend fun saveRecovery(payload: String) {
        context.dataStore.edit { it[recoveryKey] = payload }
    }

    suspend fun recoveryPayload(): String? = context.dataStore.data.first()[recoveryKey]

    suspend fun update(transform: (TimetableSettings) -> TimetableSettings) {
        context.dataStore.edit { p ->
            val cur = TimetableSettings(
                currentWeek = p[K.currentWeek] ?: 1,
                maxWeek = p[K.maxWeek] ?: 20,
                startDate = p[K.startDate] ?: "",
                semesterYear = p[K.semesterYear] ?: "",
                semesterTerm = p[K.semesterTerm] ?: 1,
                weekStartsOnSunday = p[K.weekStartsOnSunday] ?: false,
                viewMode = p[K.viewMode] ?: "class",
                activeScheduleId = p[K.activeScheduleId] ?: 0L,
                showTimeInfo = p[K.showTimeInfo] ?: true,
                performanceMode = p[K.performanceMode] ?: false,
                startupPerformanceCheckEnabled = p[K.startupPerformanceCheckEnabled] ?: true,
                themeMode = AppThemeMode.fromStored(p[K.themeMode]),
                uiStyle = AppUiStyle.fromStored(p[K.uiStyle]),
                cardDisplay = TimetableSettings.CardDisplay(
                    showLocation = p[K.cdLocation] ?: true,
                    showTeacher = p[K.cdTeacher] ?: true,
                    showRemark = p[K.cdRemark] ?: true,
                    showOtherWeek = p[K.cdOtherWeek] ?: false
                ),
                gridSpacing = p[K.gridSpacing] ?: 6,
                customBgImage = p[K.customBgImage] ?: "",
                backgroundHistory = (p[K.backgroundHistory] ?: "").split("\n").filter { it.isNotBlank() },
                guideSeen = p[K.guideSeen] ?: false,
                autoSyncEnabled = p[K.autoSyncEnabled] ?: false,
                cloudUpdatedAt = p[K.cloudUpdatedAt] ?: 0L,
                conflictPref = p[K.conflictPref] ?: "",
                reminder = TimetableSettings.Reminder(
                    enabled = p[K.remEnabled] ?: false,
                    minutes = p[K.remMinutes] ?: 15,
                    tomorrowEnabled = p[K.remTomorrow] ?: false,
                    nextDaySummaryEnabled = p[K.remNextDay] ?: false
                ),
                widgetDisplay = TimetableSettings.WidgetDisplay(
                    smallMode = p[K.widgetSmallMode] ?: "next",
                    maxCourses = p[K.widgetMaxCourses] ?: 3
                ),
                clockStyle = p[K.clockStyle] ?: "digital",
                clockShowSeconds = p[K.clockShowSeconds] ?: true,
                homeTabBarVisible = p[K.homeTabBarVisible] ?: true
            )
            val next = transform(cur)
            p[K.currentWeek] = next.currentWeek
            p[K.maxWeek] = next.maxWeek
            p[K.startDate] = next.startDate
            p[K.semesterYear] = next.semesterYear
            p[K.semesterTerm] = next.semesterTerm
            p[K.weekStartsOnSunday] = next.weekStartsOnSunday
            p[K.viewMode] = next.viewMode
            p[K.activeScheduleId] = next.activeScheduleId
            p[K.showTimeInfo] = next.showTimeInfo
            p[K.performanceMode] = next.performanceMode
            p[K.startupPerformanceCheckEnabled] = next.startupPerformanceCheckEnabled
            p[K.cdLocation] = next.cardDisplay.showLocation
            p[K.cdTeacher] = next.cardDisplay.showTeacher
            p[K.cdRemark] = next.cardDisplay.showRemark
            p[K.cdOtherWeek] = next.cardDisplay.showOtherWeek
            p[K.gridSpacing] = next.gridSpacing
            p[K.customBgImage] = next.customBgImage
            p[K.backgroundHistory] = next.backgroundHistory.joinToString("\n")
            p[K.guideSeen] = next.guideSeen
            p[K.autoSyncEnabled] = next.autoSyncEnabled
            p[K.cloudUpdatedAt] = next.cloudUpdatedAt
            p[K.conflictPref] = next.conflictPref
            p[K.remEnabled] = next.reminder.enabled
            p[K.remMinutes] = next.reminder.minutes
            p[K.remTomorrow] = next.reminder.tomorrowEnabled
            p[K.remNextDay] = next.reminder.nextDaySummaryEnabled
            p[K.widgetSmallMode] = next.widgetDisplay.smallMode
            p[K.widgetMaxCourses] = next.widgetDisplay.maxCourses
            p[K.clockStyle] = next.clockStyle
            p[K.clockShowSeconds] = next.clockShowSeconds
            p[K.themeMode] = next.themeMode.name
            p[K.uiStyle] = next.uiStyle.name
            p[K.homeTabBarVisible] = next.homeTabBarVisible
        }
    }
}
