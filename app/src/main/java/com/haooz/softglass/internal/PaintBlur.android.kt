package com.haooz.softglass.internal

import android.graphics.BlurMaskFilter
import androidx.compose.ui.graphics.Paint

// Compose 1.10 起 Paint.nativePaint 不再公开；AndroidPaint 仍以 asFrameworkPaint() 暴露底层 android.graphics.Paint。
internal fun Paint.blur(radius: Float) {
    val native = javaClass.getMethod("asFrameworkPaint").invoke(this) as android.graphics.Paint
    native.maskFilter =
        if (radius > 0f) BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL) else null
}
