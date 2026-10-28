package com.yunshu.time.navigation

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

enum class BackAnimationMode(val title: String, val description: String) {
    AUTO("自动适配", "支持手势进度的小米、Redmi、POCO 使用兼容动画，其它设备使用系统动画"),
    SYSTEM("系统动画", "由设备系统显示页面返回动画"),
    COMPATIBLE("兼容动画", "跟随系统返回手势，显示整页缩放、圆角和上一页预览")
}

/** 本机动画偏好独立保存，不加入云同步，也不触发提醒或小组件重排。 */
object BackAnimationPreferences {
    private const val PREFS = "back_navigation"
    private const val KEY_MODE = "animation_mode"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun mode(context: Context): BackAnimationMode =
        BackAnimationMode.entries.firstOrNull { it.name == prefs(context).getString(KEY_MODE, null) }
            ?: BackAnimationMode.AUTO

    fun setMode(context: Context, mode: BackAnimationMode) {
        prefs(context).edit().putString(KEY_MODE, mode.name).apply()
    }

    fun useCompatibility(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 34) return false
        return when (mode(context)) {
            BackAnimationMode.SYSTEM -> false
            BackAnimationMode.COMPATIBLE -> true
            BackAnimationMode.AUTO -> {
                val family = setOf("xiaomi", "redmi", "poco")
                Build.MANUFACTURER.lowercase(Locale.ROOT) in family || Build.BRAND.lowercase(Locale.ROOT) in family
            }
        }
    }

    @Composable
    fun rememberMode(): BackAnimationMode {
        val context = LocalContext.current.applicationContext
        var selected by remember(context) { mutableStateOf(mode(context)) }
        DisposableEffect(context) {
            val preferences = prefs(context)
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == KEY_MODE) selected = mode(context)
            }
            preferences.registerOnSharedPreferenceChangeListener(listener)
            selected = mode(context)
            onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
        }
        return selected
    }
}
