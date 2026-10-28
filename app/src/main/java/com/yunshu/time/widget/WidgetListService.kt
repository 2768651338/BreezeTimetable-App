package com.yunshu.time.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.yunshu.time.R
import kotlinx.serialization.json.JsonObject

/** 小组件列表数据源（今日课程）。 */
class WidgetListService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = Factory(
        applicationContext,
        intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
    )

    class Factory(private val context: Context, private val widgetId: Int) : RemoteViewsFactory {
        @Volatile
        private var items: List<JsonObject> = emptyList()

        override fun onCreate() {
            reload()
        }

        override fun onDataSetChanged() {
            reload()
        }

        private fun reload() {
            items = WidgetSnapshotStore.readItems(context, widgetId)
        }

        override fun onDestroy() {
            items = emptyList()
        }
        override fun getCount(): Int = items.size

        override fun getViewAt(position: Int): RemoteViews? {
            val item = items.getOrNull(position) ?: return null
            val views = RemoteViews(context.packageName, R.layout.widget_course_item)
            fun str(k: String) = (item[k] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: ""
            val current = (item["current"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull() == true
            views.setTextViewText(R.id.item_name, str("name"))
            views.setTextViewText(R.id.item_meta, listOf(str("time"), str("location")).filter { it.isNotBlank() }.joinToString("  "))
            views.setTextColor(R.id.item_name, android.graphics.Color.argb(255, 23, 35, 59))
            views.setViewVisibility(R.id.item_dot, android.view.View.VISIBLE)
            views.setInt(R.id.item_dot, "setBackgroundResource", if (current) R.drawable.dot_active else R.drawable.dot_idle)
            views.setOnClickFillInIntent(
                R.id.item_name,
                Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            )
            views.setOnClickFillInIntent(
                R.id.item_meta,
                Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            )
            return views
        }

        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount(): Int = 1
        override fun getItemId(position: Int): Long = position.toLong()
        override fun hasStableIds(): Boolean = false
    }
}
