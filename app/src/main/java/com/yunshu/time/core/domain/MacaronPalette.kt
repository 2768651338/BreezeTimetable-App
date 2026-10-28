package com.yunshu.time.core.domain

import androidx.compose.ui.graphics.Color

/**
 * 马卡龙课程色板（10 色），按课程名出现顺序自动分配，同名同色。
 * 与参考实现 macaronPalette 数值一致；浅色为 bg 45% 透明度 + 深文字，
 * 深色模式 bg 降低不透明度、文字换成提亮色。
 */
object MacaronPalette {

    private val BASE = intArrayOf(
        0xFFC8AAE6.toInt(), 0xFF96C3F0.toInt(), 0xFF96DCD2.toInt(), 0xFFF0D7A0.toInt(),
        0xFFF0B4BE.toInt(), 0xFFF5C396.toInt(), 0xFFB4E1AF.toInt(), 0xFFAAE1DC.toInt(),
        0xFFDCBEDC.toInt(), 0xFFC8D2F0.toInt()
    )

    private val LIGHT_TEXT = intArrayOf(
        0xFF5A3D7A.toInt(), 0xFF2D5A8A.toInt(), 0xFF2A6B63.toInt(), 0xFF7A6320.toInt(),
        0xFF8A3050.toInt(), 0xFF8A5020.toInt(), 0xFF3A6A35.toInt(), 0xFF2A5A57.toInt(),
        0xFF6A4A6A.toInt(), 0xFF3A4A7A.toInt()
    )

    private val DARK_TEXT = intArrayOf(
        0xFFDCC8F0.toInt(), 0xFFC4DDF6.toInt(), 0xFFBFE9E3.toInt(), 0xFFEDDCA8.toInt(),
        0xFFF2C3CE.toInt(), 0xFFF0CFA8.toInt(), 0xFFCBE8C6.toInt(), 0xFFC2E8E4.toInt(),
        0xFFE8D2E8.toInt(), 0xFFCBD4F0.toInt()
    )

    const val SIZE = 10

    data class Pair(val background: Color, val text: Color)

    fun pair(index: Int, darkMode: Boolean): Pair {
        val i = ((index % SIZE) + SIZE) % SIZE
        val base = BASE[i]
        val alphaByte = if (darkMode) 0x4D else 0x73 // 0.30 / 0.45
        return if (darkMode) {
            Pair(Color((alphaByte shl 24) or (base and 0xFFFFFF)), Color(DARK_TEXT[i]))
        } else {
            Pair(Color((alphaByte shl 24) or (base and 0xFFFFFF)), Color(LIGHT_TEXT[i]))
        }
    }

    fun backgroundArgb(index: Int, darkMode: Boolean): Int {
        val i = ((index % SIZE) + SIZE) % SIZE
        val base = BASE[i]
        val alpha = if (darkMode) 0x4D else 0x73 // 0.30 / 0.45
        return (alpha shl 24) or (base and 0xFFFFFF)
    }

    fun textColorArgb(index: Int, darkMode: Boolean): Int =
        if (darkMode) DARK_TEXT[((index % SIZE) + SIZE) % SIZE] else LIGHT_TEXT[((index % SIZE) + SIZE) % SIZE]
}
