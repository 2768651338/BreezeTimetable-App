package com.yunshu.time.ui.export

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import com.yunshu.time.core.domain.CourseOps
import com.yunshu.time.core.domain.MacaronPalette
import com.yunshu.time.core.domain.WeekCalculator
import com.yunshu.time.data.datastore.TimetableSettings
import com.yunshu.time.data.model.Course
import com.yunshu.time.data.model.ScheduleTemplate
import com.yunshu.time.data.repo.appConfig
import androidx.compose.ui.graphics.toArgb
import java.io.OutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * 课表图片导出：Canvas 直接绘制当前周课表（顶栏 + 表头 + 网格 + 课程卡），保存到相册。
 */
object TimetableImageRenderer {

    data class Result(val success: Boolean, val savedTo: String?, val albumName: String = "")

    private data class Slot(val course: Course, val lane: Int, val lanes: Int)
    private data class Card(val slot: Slot, val left: Float, val right: Float, val padding: Float, val layout: StaticLayout)

    fun render(
        context: Context,
        courses: List<Course>,
        template: ScheduleTemplate?,
        settings: TimetableSettings,
        week: Int
    ): Result {
        val config = context.appConfig
        val start = settings.startDateOrNull() ?: return Result(false, "未设置开学日期")
        val times = template?.times ?: emptyList()
        val sectionCount = maxOf(template?.sectionCount ?: 6, 6)
        val weekDates = WeekCalculator.weekDates(start, week, settings.weekStartsOnSunday)

        // 先在统一逻辑坐标内测量、排版，再整体缩放，避免输出分辨率改变换行和对齐。
        val scale = 1f
        val axisW = 88f * scale
        val margin = 40f * scale
        val topArea = 220f * scale
        val colW = (1080f * scale - margin * 2 - axisW) / 7f
        val inset = 5f * scale
        val cards = arrange(courses.filter {
            CourseOps.attends(it, week) && it.dayIndex in 0..6 && it.startSection in 1..sectionCount && it.endSection in it.startSection..sectionCount
        }).map { slot ->
            val laneWidth = (colW - inset * 2) / slot.lanes
            val gap = if (slot.lanes > 1) 2f else 0f
            val left = margin + axisW + colW * slot.course.dayIndex + inset + laneWidth * slot.lane + gap / 2
            val right = left + laneWidth - gap
            val pad = minOf(12f, laneWidth * 0.12f)
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = MacaronPalette.pair(slot.course.colorIndex, false).text.toArgb()
                textSize = 22f * (1f / slot.lanes).coerceAtLeast(0.3f)
            }
            val text = SpannableStringBuilder(slot.course.name).apply {
                setSpan(RelativeSizeSpan(28f / 22f), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (settings.cardDisplay.showLocation && slot.course.location.isNotBlank()) append("\n@${slot.course.location}")
                if (settings.cardDisplay.showTeacher && slot.course.teacher.isNotBlank()) append("\n${slot.course.teacher}")
                if (settings.cardDisplay.showRemark && slot.course.remark.isNotBlank()) append("\n${slot.course.remark}")
            }
            Card(slot, left, right, pad, newLayout(paint, text, (right - left - pad * 2).toInt(), 12))
        }
        val rowH = maxOf(108f, cards.maxOfOrNull {
            (it.layout.height + it.padding * 2 + inset * 2) / (it.slot.course.endSection - it.slot.course.startSection + 1)
        } ?: 108f)
        val gridH = rowH * sectionCount
        val width = (1080f * scale).toInt()
        val height = (topArea + 120f * scale + gridH + margin).toInt()

        val pixelBudget = minOf(16_000_000L, Runtime.getRuntime().maxMemory() / 16).coerceAtLeast(2_000_000L)
        val outputScale = minOf(2.4f, sqrt(pixelBudget.toDouble() / (width.toDouble() * height)).toFloat(), 16_000f / height)
        val bitmap = Bitmap.createBitmap(ceil(width * outputScale).toInt(), ceil(height * outputScale).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(0xFFE7F0FA.toInt())
        canvas.scale(outputScale, outputScale)
        val dark = false

        // 背景
        val bgPaint = Paint().apply {
            shader = android.graphics.LinearGradient(
                0f, 0f, 0f, height.toFloat(),
                intArrayOf(0xFFF4F8FE.toInt(), 0xFFE7F0FA.toInt()),
                floatArrayOf(0f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        // 顶栏
        val titlePaint = TextPaint().apply {
            color = 0xFF17233B.toInt(); textSize = 54f * scale; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); isAntiAlias = true
        }
        val title = TextUtils.ellipsize(config.name, titlePaint, width - margin * 2, TextUtils.TruncateAt.END)
        canvas.drawText(title.toString(), margin, 110f * scale, titlePaint)
        val weekPaint = TextPaint().apply {
            color = 0xFF6B7A94.toInt(); textSize = 40f * scale; isAntiAlias = true
        }
        canvas.drawText("第${week}周 · ${weekDates.first().format(DateTimeFormatter.ofPattern("M月d日"))} - ${weekDates[6].format(DateTimeFormatter.ofPattern("M月d日"))}", margin, 175f * scale, weekPaint)

        // 表头
        val headerTop = topArea
        val dayNames = listOf("一", "二", "三", "四", "五", "六", "日")
        val today = LocalDate.now()
        val todayCol = weekDates.indexOfFirst { it == today }
        for (i in 0..6) {
            val cx = margin + axisW + colW * i + colW / 2
            val namePaint = TextPaint().apply {
                color = if (i == todayCol) 0xFF3C77BA.toInt() else 0xFF6B7A94.toInt()
                textSize = 34f * scale; isAntiAlias = true; textAlign = Paint.Align.CENTER
            }
            canvas.drawText(dayNames[weekDates[i].dayOfWeek.value - 1], cx, headerTop + 60f * scale, namePaint)
            if (i == todayCol) {
                val pill = Paint().apply { color = 0xFF222222.toInt(); isAntiAlias = true }
                canvas.drawRoundRect(
                    RectF(cx - 44f * scale, headerTop + 76f * scale, cx + 44f * scale, headerTop + 120f * scale),
                    20f * scale, 20f * scale, pill
                )
            }
            val datePaint = TextPaint().apply {
                color = if (i == todayCol) 0xFFFFFFFF.toInt() else 0xFF17233B.toInt()
                textSize = 34f * scale; isAntiAlias = true; textAlign = Paint.Align.CENTER
            }
            canvas.drawText("${weekDates[i].dayOfMonth}", cx, headerTop + 108f * scale, datePaint)
        }

        // 网格
        val gridTop = headerTop + 130f * scale
        val linePaint = Paint().apply { color = 0x14000000; strokeWidth = 1.5f * scale; isAntiAlias = true }
        // 节次轴
        val axisPaint = TextPaint().apply {
            color = 0xFF6B7A94.toInt(); textSize = 26f * scale; textAlign = Paint.Align.CENTER; isAntiAlias = true
        }
        val timePaint = TextPaint().apply {
            color = 0xFF9AA7BC.toInt(); textSize = 20f * scale; textAlign = Paint.Align.CENTER; isAntiAlias = true
        }
        val fmt = DateTimeFormatter.ofPattern("HH:mm")
        for (r in 0 until sectionCount) {
            val cy = gridTop + rowH * r + rowH / 2
            canvas.drawText("${r + 1}", margin + axisW / 2, cy - 8f * scale, axisPaint)
            val t = times.getOrNull(r)
            if (t != null) {
                canvas.drawText("${t.start.format(fmt)}", margin + axisW / 2, cy + 26f * scale, timePaint)
            }
            canvas.drawLine(margin, gridTop + rowH * (r + 1), width - margin, gridTop + rowH * (r + 1), linePaint)
        }
        for (i in 0..7) {
            val x = margin + axisW + colW * i
            canvas.drawLine(x, gridTop, x, gridTop + gridH, linePaint)
        }
        canvas.drawLine(margin, gridTop, width - margin, gridTop, linePaint)
        // 课程卡
        for (card in cards) {
            val course = card.slot.course
            val left = card.left
            val top = gridTop + rowH * (course.startSection - 1) + inset
            val right = card.right
            val bottom = gridTop + rowH * course.endSection - inset
            val pair = MacaronPalette.pair(course.colorIndex, dark)
            val cardPaint = Paint().apply { color = pair.background.toArgb(); isAntiAlias = true }
            canvas.drawRoundRect(RectF(left, top, right, bottom), 24f * scale, 24f * scale, cardPaint)

            val checkpoint = canvas.save()
            try {
                canvas.clipRect(left + card.padding, top + card.padding, right - card.padding, bottom - card.padding)
                canvas.withTranslate(left + card.padding, top + card.padding) { card.layout.draw(this) }
            } finally { canvas.restoreToCount(checkpoint) }
        }

        return try { save(context, bitmap, config.albumName) } finally { bitmap.recycle() }
    }

    private fun newLayout(paint: TextPaint, text: CharSequence, widthPx: Int, maxLines: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, widthPx.coerceAtLeast(10))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.1f)
            .setIncludePad(false)
            .setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_BALANCED)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()

    /** 同日相交课程并排绘制，避免后一张卡覆盖前一门课。 */
    private fun arrange(courses: List<Course>): List<Slot> = buildList {
        for (day in 0..6) {
            val group = mutableListOf<Course>()
            var groupEnd = 0
            fun flushGroup() {
                if (group.isEmpty()) return
                val ends = mutableListOf<Int>()
                val assigned = group.map { course ->
                    val available = ends.indexOfFirst { it < course.startSection }
                    val lane = if (available < 0) ends.size.also { ends.add(course.endSection) }
                        else available.also { ends[it] = course.endSection }
                    course to lane
                }
                assigned.forEach { (course, lane) -> add(Slot(course, lane, ends.size)) }
                group.clear()
            }
            courses.filter { it.dayIndex == day }.sortedWith(compareBy<Course> { it.startSection }.thenBy { it.endSection }.thenBy { it.id }).forEach { course ->
                if (group.isNotEmpty() && course.startSection > groupEnd) flushGroup()
                if (group.isEmpty()) groupEnd = course.endSection else groupEnd = maxOf(groupEnd, course.endSection)
                group.add(course)
            }
            flushGroup()
        }
    }

    private inline fun Canvas.withTranslate(x: Float, y: Float, block: Canvas.() -> Unit) {
        val checkpoint = save()
        translate(x, y)
        try { block() } finally { restoreToCount(checkpoint) }
    }

    private fun save(context: Context, bitmap: Bitmap, albumName: String): Result {
        var insertedUri: Uri? = null
        var legacyFile: java.io.File? = null
        return runCatching {
            val name = "yunshu_timetable_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(8)}.png"
            val modernStorage = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q
            if (!modernStorage) {
                check(context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    "未获得存储权限"
                }
                @Suppress("DEPRECATION")
                val directory = java.io.File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), albumName)
                check(directory.isDirectory || directory.mkdirs()) { "无法创建相册目录" }
                legacyFile = java.io.File(directory, name)
            }
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.WIDTH, bitmap.width)
                put(MediaStore.Images.Media.HEIGHT, bitmap.height)
                if (modernStorage) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + albumName)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                } else {
                    @Suppress("DEPRECATION")
                    put(MediaStore.Images.Media.DATA, requireNotNull(legacyFile).absolutePath)
                }
            }
            val resolver = context.contentResolver
            val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)) { "系统未创建图片文件" }
            insertedUri = uri
            requireNotNull(resolver.openOutputStream(uri, "w")) { "无法写入图片文件" }.use { it.writeBitmap(bitmap) }
            if (modernStorage) {
                check(resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) == 1) { "无法完成相册图片保存" }
            } else {
                val file = requireNotNull(legacyFile)
                check(file.isFile && file.length() > 0) { "图片文件未完整写入" }
                android.media.MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/png"), null)
            }
            Result(true, name, albumName)
        }.getOrElse { error ->
            insertedUri?.let { uri -> runCatching { context.contentResolver.delete(uri, null, null) } }
            legacyFile?.let { file -> runCatching { file.delete() } }
            Result(false, error.message)
        }
    }

    private fun OutputStream.writeBitmap(bitmap: Bitmap) {
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, this)) { "图片编码失败" }
        flush()
    }
}
