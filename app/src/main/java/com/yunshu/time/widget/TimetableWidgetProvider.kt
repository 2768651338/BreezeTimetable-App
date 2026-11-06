package com.yunshu.time.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.yunshu.time.MainActivity
import com.yunshu.time.R
import com.yunshu.time.data.repo.appConfig
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 小组件 Provider 公共逻辑。 */
abstract class BaseTimetableWidgetProvider : AppWidgetProvider() {

    abstract fun layoutId(): Int

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        WidgetSync.refresh(context, goAsync())
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        WidgetSnapshotStore.remove(context, ids)
        WidgetSync.refresh(context, goAsync())
    }

    override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) {
        // AppWidgetProvider 随后会调用 onUpdate，为新的系统 ID 重建持久快照及 Intent。
        WidgetSnapshotStore.remove(context, oldWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            WidgetSync.ACTION_REFRESH, WidgetSync.ACTION_SECTION_TICK,
            WidgetPinner.ACTION_PINNED,
            Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> {
                WidgetSync.refresh(context, goAsync())
            }
        }
    }
}

class TimetableWidgetSmall : BaseTimetableWidgetProvider() {
    override fun layoutId(): Int = R.layout.widget_small_2x2
}

class TimetableWidgetMedium : BaseTimetableWidgetProvider() {
    override fun layoutId(): Int = R.layout.widget_medium_2x4
}

/** RemoteViews 渲染器：2x2 下一节/今日列表，2x4 今日列表。 */
object TimetableWidgetRenderer {

    fun renderAll(context: Context, manager: AppWidgetManager, component: ComponentName, ids: IntArray) {
        val isMedium = component == ComponentName(context, TimetableWidgetMedium::class.java)
        for (id in ids) {
            manager.updateAppWidget(id, render(context, WidgetSnapshotStore.read(context, id), isMedium, id))
        }
        // updateAppWidget 不会使已有 RemoteViewsFactory 重读数据，必须在快照落盘后显式通知。
        manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
    }

    fun render(context: Context, payload: JsonObject?, isMedium: Boolean, widgetId: Int): RemoteViews {
        val views = RemoteViews(context.packageName, if (isMedium) R.layout.widget_medium_2x4 else R.layout.widget_small_2x2)
        views.setContentDescription(R.id.widget_header, context.appConfig.name)

        // 主体与头部均通过中转页回到课表首页。
        val openApp = PendingIntent.getActivity(
            context, widgetId,
            Intent(context, WidgetTrampolineActivity::class.java)
                .setData(WidgetSnapshotStore.intentUri(context, widgetId, "open"))
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_header, openApp)
        views.setOnClickPendingIntent(R.id.widget_body, openApp)

        // 刷新按钮
        val refresh = PendingIntent.getBroadcast(
            context, widgetId,
            Intent(context, if (isMedium) TimetableWidgetMedium::class.java else TimetableWidgetSmall::class.java)
                .setAction(WidgetSync.ACTION_REFRESH)
                .setData(WidgetSnapshotStore.intentUri(context, widgetId, "refresh"))
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_refresh, refresh)

        if (payload == null) {
            views.setTextViewText(R.id.widget_week, context.appConfig.name)
            views.setTextViewText(R.id.widget_empty, "打开应用同步课表")
            views.setViewVisibility(R.id.widget_empty, android.view.View.VISIBLE)
            views.setViewVisibility(R.id.widget_next, android.view.View.GONE)
            views.setViewVisibility(R.id.widget_list, android.view.View.GONE)
            return views
        }

        val week = (payload["currentWeek"] as? JsonPrimitive)?.content ?: "1"
        val preTerm = (payload["preTerm"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false
        val postTerm = (payload["postTerm"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false
        val todayLabel = (payload["todayLabel"] as? JsonPrimitive)?.content ?: ""
        views.setTextViewText(
            R.id.widget_week,
            when {
                preTerm -> "未开学"
                postTerm -> "已结课"
                else -> "第${week}周 · $todayLabel"
            }
        )

        val courses = if (preTerm || postTerm) emptyList() else
            (payload["courses"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val display = payload["display"] as? JsonObject
        val smallMode = (display?.get("smallMode") as? JsonPrimitive)?.content
            ?.takeIf { it == "next" || it == "list" } ?: "next"
        val next = courses.firstOrNull { (it["current"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() == true }
            ?: courses.firstOrNull { (it["past"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() != true }
        val nextName = (next?.get("name") as? JsonPrimitive)?.content ?: ""
        val nextTime = (next?.get("time") as? JsonPrimitive)?.content ?: ""
        val nextRoom = (next?.get("location") as? JsonPrimitive)?.content ?: ""

        if (courses.isEmpty()) {
            views.setViewVisibility(R.id.widget_next, android.view.View.GONE)
            views.setViewVisibility(R.id.widget_list, android.view.View.GONE)
            views.setViewVisibility(R.id.widget_empty, android.view.View.VISIBLE)
            views.setTextViewText(R.id.widget_empty, when {
                preTerm -> "未开学，暂无课程"
                postTerm -> "已结课，暂无课程"
                else -> "今天没有课程"
            })
        } else if (!isMedium && smallMode == "next" && next == null) {
            views.setViewVisibility(R.id.widget_next, android.view.View.GONE)
            views.setViewVisibility(R.id.widget_list, android.view.View.GONE)
            views.setViewVisibility(R.id.widget_empty, android.view.View.VISIBLE)
            views.setTextViewText(R.id.widget_empty, "今天的课程已结束")
        } else if (!isMedium && smallMode == "next" && next != null) {
            // 2x2 下一节课布局
            views.setViewVisibility(R.id.widget_empty, android.view.View.GONE)
            views.setViewVisibility(R.id.widget_list, android.view.View.GONE)
            views.setViewVisibility(R.id.widget_next, android.view.View.VISIBLE)
            views.setTextViewText(R.id.widget_next_label, if ((next["current"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() == true) "正在上课" else "下一节")
            views.setTextViewText(R.id.widget_next_name, nextName)
            views.setTextViewText(R.id.widget_next_time, "$nextTime  ${nextRoom.ifBlank { "未填教室" }}")
        } else {
            // 列表布局（2x4 或 2x2 list 模式）
            views.setViewVisibility(R.id.widget_empty, android.view.View.GONE)
            views.setViewVisibility(R.id.widget_next, android.view.View.GONE)
            views.setViewVisibility(R.id.widget_list, android.view.View.VISIBLE)
            val intent = Intent(context, WidgetListService::class.java)
                .setData(WidgetSnapshotStore.intentUri(context, widgetId, "courses"))
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            views.setRemoteAdapter(R.id.widget_list, intent)
            views.setEmptyView(R.id.widget_list, R.id.widget_empty)
            val openListItem = PendingIntent.getActivity(
                context, widgetId,
                Intent(context, WidgetTrampolineActivity::class.java)
                    .setData(WidgetSnapshotStore.intentUri(context, widgetId, "open-course"))
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            views.setPendingIntentTemplate(R.id.widget_list, openListItem)
        }
        return views
    }
}

/** 下一节次边界自刷新接收器。 */
class SectionTickReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        WidgetSync.refresh(context, goAsync())
    }
}

/** 小组件点击回访：透明中转 → 主界面。 */
class WidgetTrampolineActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra(WidgetSync.EXTRA_TARGET, WidgetSync.TARGET_TIMETABLE)
            putExtra("from_widget", true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        startActivity(intent)
        finish()
        @Suppress("ReplaceToNonAssertion")
        overridePendingTransition(0, 0)
    }
}

/** 支持请求固定到桌面（API 26+）。 */
object WidgetPinner {
    const val ACTION_PINNED = "com.yunshu.timetable.widget.PINNED"

    enum class Result { REQUESTED, UNSUPPORTED, FAILED }

    fun pin(context: Context, medium: Boolean): Result {
        return try {
            val manager = AppWidgetManager.getInstance(context)
            if (!manager.isRequestPinAppWidgetSupported) return Result.UNSUPPORTED
            val providerClass = if (medium) TimetableWidgetMedium::class.java else TimetableWidgetSmall::class.java
            val provider = ComponentName(context, providerClass)
            val preview = RemoteViews(context.packageName,
                if (medium) R.layout.widget_medium_2x4 else R.layout.widget_small_2x2)
            val extras = android.os.Bundle().apply {
                putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, preview)
            }
            // 显式、不可变的回调仅用于刷新；界面仍按系统实际绑定的组件 ID 判断是否成功。
            val callback = PendingIntent.getBroadcast(
                context, if (medium) 1 else 0,
                Intent(context, providerClass).setAction(ACTION_PINNED),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            if (manager.requestPinAppWidget(provider, extras, callback)) Result.REQUESTED else Result.FAILED
        } catch (error: Exception) {
            android.util.Log.w("WidgetPinner", "Launcher did not accept widget pin request", error)
            Result.FAILED
        }
    }

    fun isPinned(context: Context, medium: Boolean): Boolean {
        val manager = AppWidgetManager.getInstance(context)
        val provider = ComponentName(context, if (medium) TimetableWidgetMedium::class.java else TimetableWidgetSmall::class.java)
        return manager.getAppWidgetIds(provider).isNotEmpty()
    }
}
