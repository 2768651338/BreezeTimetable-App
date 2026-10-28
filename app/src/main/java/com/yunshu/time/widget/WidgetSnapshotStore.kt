package com.yunshu.time.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.net.Uri
import com.yunshu.time.data.datastore.SettingsStore
import com.yunshu.time.data.db.AppDatabase
import com.yunshu.time.data.repo.TimetableRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetDataEntryPoint {
    fun timetableRepository(): TimetableRepository
    fun settingsStore(): SettingsStore
    fun database(): AppDatabase
}

/** 每个实例独立落盘；列表服务重建时不需要渲染器或全局内存先初始化。 */
internal object WidgetSnapshotStore {
    private val json = Json { ignoreUnknownKeys = true }

    private fun key(widgetId: Int): String = "${WidgetSync.KEY_DATA}_$widgetId"

    fun intentUri(context: Context, widgetId: Int, operation: String): Uri = Uri.Builder()
        .scheme("yunshu-widget")
        .authority(context.packageName)
        .appendPath(widgetId.toString())
        .appendPath(operation)
        .build()

    /** 先同步提交全部实例，之后才能通知 launcher 重新读取列表。调用方运行在 IO。 */
    fun write(context: Context, payload: JsonObject?, smallIds: IntArray, mediumIds: IntArray) {
        val prefs = context.getSharedPreferences(WidgetSync.PREFS, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        if (payload == null) editor.remove(WidgetSync.KEY_DATA)
        else editor.putString(WidgetSync.KEY_DATA, payload.toString())
        val display = payload?.get("display") as? JsonObject
        val smallLimit = (display?.get("maxCourses") as? JsonPrimitive)?.content?.toIntOrNull()?.coerceIn(1, 6) ?: 3
        for ((ids, limit) in listOf(smallIds to smallLimit, mediumIds to 6)) {
            for (id in ids) {
                if (payload == null) {
                    editor.remove(key(id))
                } else {
                    val instance = buildJsonObject {
                        payload.forEach { (name, value) -> put(name, value) }
                        put("widgetId", id)
                        put("listLimit", limit)
                    }
                    editor.putString(key(id), instance.toString())
                }
            }
        }
        check(editor.commit()) { "Unable to persist widget snapshots" }
    }

    fun read(context: Context, widgetId: Int): JsonObject? {
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return null
        val raw = context.getSharedPreferences(WidgetSync.PREFS, Context.MODE_PRIVATE)
            .getString(key(widgetId), null) ?: return null
        return runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
    }

    fun readItems(context: Context, widgetId: Int): List<JsonObject> {
        val payload = read(context, widgetId) ?: return emptyList()
        val preTerm = (payload["preTerm"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() == true
        val postTerm = (payload["postTerm"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() == true
        if (preTerm || postTerm) return emptyList()
        val limit = (payload["listLimit"] as? JsonPrimitive)?.content?.toIntOrNull()?.coerceIn(1, 6) ?: 3
        return (payload["courses"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.take(limit)
    }

    fun remove(context: Context, widgetIds: IntArray) {
        val editor = context.getSharedPreferences(WidgetSync.PREFS, Context.MODE_PRIVATE).edit()
        widgetIds.forEach { editor.remove(key(it)) }
        editor.apply()
    }
}
