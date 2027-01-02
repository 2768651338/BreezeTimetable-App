package com.yunshu.time.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * 应用内图标库。
 *
 * 统一的 24×24 视框：实心面 + 编号一致的 2.05 描边，端点与拐角都是圆头，
 * 这样 19dp、22dp 的混排不会出现"有的粗有的细"。
 *
 * 之所以自绘而不是继续用 Material Icons：Material 的 Rounded 系列在 19dp 下
 * 笔画明显偏细，且同一套里实心与描边风格混杂（比如 CalendarMonth 是实心、
 * Tune 是描边），放进 34dp 的圆角底色块后视觉重量对不齐。
 *
 * 着色仍交给 `Icon(tint = ...)`：这里只画 `Color.Black`，由调用方决定最终颜色，
 * 因此深色、浅色、选中态都不需要额外变量。
 */
object AppIcons {

    // ---- 设置与分类 -------------------------------------------------------
    val bell: ImageVector by lazy {
        appIcon(
            name = "bell",
            fills = listOf(
                "M12 2.3a6.55 6.55 0 0 0-6.55 6.55v4.6l-1.72 1.86A1.35 1.35 0 0 0 4.72 17.5h14.56a1.35 1.35 0 0 0 1-2.19l-1.73-1.86v-4.6A6.55 6.55 0 0 0 12 2.3Z",
                "M9.55 18.7h4.9a2.55 2.55 0 0 1-4.9 0Z"
            )
        )
    }

    val calendar: ImageVector by lazy {
        appIcon(
            name = "calendar",
            fills = listOf(
                "M6.4 4.55h11.2A3.4 3.4 0 0 1 21 7.95v8.9a3.4 3.4 0 0 1-3.4 3.4H6.4A3.4 3.4 0 0 1 3 16.85v-8.9a3.4 3.4 0 0 1 3.4-3.4Zm.45 4.9a1 1 0 0 0 0 2h10.3a1 1 0 0 0 0-2Zm0 4.1a1 1 0 0 0 0 2h6.3a1 1 0 0 0 0-2Z",
                "M6.35 2.4h2.2a1.1 1.1 0 0 1 0 0v3.2h-2.2Z",
                "M15.45 2.4h2.2v3.2h-2.2Z"
            )
        )
    }

    val clock: ImageVector by lazy {
        appIcon(
            name = "clock",
            fills = listOf(
                "M12 3.2a8.8 8.8 0 1 1 0 17.6 8.8 8.8 0 0 1 0-17.6Zm-.9 3.9a1 1 0 0 1 2 0v4.02l3.16 1.83a1 1 0 0 1-1 1.73l-3.66-2.11a1 1 0 0 1-.5-.87Z"
            )
        )
    }

    val cloud: ImageVector by lazy {
        appIcon(
            name = "cloud",
            fills = listOf(
                "M12 4.2a5.75 5.75 0 0 1 5.6 4.15 4.85 4.85 0 0 1-1.1 9.6H7.5a4.9 4.9 0 0 1-1-9.7A5.75 5.75 0 0 1 12 4.2Zm0 2.85-3.15 3.15h2.1v4.9a1.05 1.05 0 0 0 2.1 0v-4.9h2.1Z"
            )
        )
    }

    val info: ImageVector by lazy {
        appIcon(
            name = "info",
            fills = listOf(
                "M12 2.6a9.4 9.4 0 1 1 0 18.8 9.4 9.4 0 0 1 0-18.8Zm0 4.1a1.4 1.4 0 1 0 0 2.8 1.4 1.4 0 0 0 0-2.8Zm-1.35 4.35a1 1 0 0 0 0 2h.45v2.15h-.45a1 1 0 0 0 0 2h2.9a1 1 0 0 0 0-2h-.45v-4.15Z"
            )
        )
    }

    val menu: ImageVector by lazy {
        appIcon(
            name = "menu",
            fills = listOf(
                "M4.4 6.3h15.2a1.4 1.4 0 0 1 0 2.8H4.4a1.4 1.4 0 0 1 0-2.8Z",
                "M4.4 10.65h15.2a1.4 1.4 0 0 1 0 2.8H4.4a1.4 1.4 0 0 1 0-2.8Z",
                "M4.4 15h15.2a1.4 1.4 0 0 1 0 2.8H4.4a1.4 1.4 0 0 1 0-2.8Z"
            )
        )
    }

    val palette: ImageVector by lazy {
        appIcon(
            name = "palette",
            fills = listOf(
                "M12 2.4a9.6 9.6 0 0 0 0 19.2h1.05c2.2 0 3.3-2.2 2.2-4.35-.65-1.3.05-2.25 1.35-2.25h2.05c2.85 0 4.35-2 4.35-4.55A9.6 9.6 0 0 0 12 2.4Zm-4.2 8.9a1.6 1.6 0 1 0 0-3.2 1.6 1.6 0 0 0 0 3.2Zm3.9-3.6a1.6 1.6 0 1 0 0-3.2 1.6 1.6 0 0 0 0 3.2Zm4.7 2.4a1.6 1.6 0 1 0 0-3.2 1.6 1.6 0 0 0 0 3.2Zm-7.6 4.7a1.6 1.6 0 1 0 0-3.2 1.6 1.6 0 0 0 0 3.2Z"
            )
        )
    }

    val person: ImageVector by lazy {
        appIcon(
            name = "person",
            fills = listOf(
                "M12 2.6a4.9 4.9 0 1 1 0 9.8 4.9 4.9 0 0 1 0-9.8Z",
                "M12 14.2c4.62 0 8.4 2.28 8.4 5.35V21a1.2 1.2 0 0 1-1.2 1.2H4.8A1.2 1.2 0 0 1 3.6 21v-1.45c0-3.07 3.78-5.35 8.4-5.35Z"
            )
        )
    }

    val gear: ImageVector by lazy {
        appIcon(
            name = "gear",
            fills = listOf(
                "M10.05 2.3h3.9a1.35 1.35 0 0 1 1.33 1.11l.32 1.75c.4.17.79.37 1.15.6l1.66-.64a1.35 1.35 0 0 1 1.6.53l1.95 3.38a1.35 1.35 0 0 1-.25 1.68l-1.33 1.17a8.3 8.3 0 0 1 0 1.24l1.33 1.17a1.35 1.35 0 0 1 .25 1.68l-1.95 3.38a1.35 1.35 0 0 1-1.6.53l-1.66-.64c-.36.23-.75.43-1.15.6l-.32 1.75a1.35 1.35 0 0 1-1.33 1.11h-3.9a1.35 1.35 0 0 1-1.33-1.11l-.32-1.75c-.4-.17-.79-.37-1.15-.6l-1.66.64a1.35 1.35 0 0 1-1.6-.53L1.85 15.9a1.35 1.35 0 0 1 .25-1.68l1.33-1.17a8.3 8.3 0 0 1 0-1.24L2.1 10.64a1.35 1.35 0 0 1-.25-1.68L3.8 5.58a1.35 1.35 0 0 1 1.6-.53l1.66.64c.36-.23.75-.43 1.15-.6l.32-1.75A1.35 1.35 0 0 1 10.05 2.3ZM12 8.75a3.25 3.25 0 1 0 0 6.5 3.25 3.25 0 0 0 0-6.5Z"
            )
        )
    }

    val share: ImageVector by lazy {
        appIcon(
            name = "share",
            fills = listOf(
                "M3 12a3 3 0 1 1 6 0 3 3 0 0 1-6 0Z",
                "M15.2 5.2a3 3 0 1 1 6 0 3 3 0 0 1-6 0Z",
                "M15.2 18.8a3 3 0 1 1 6 0 3 3 0 0 1-6 0Z",
                "M9.66 11.28 15.66 7.93a1.15 1.15 0 0 1-1.12-2.01l-6 3.35a1.15 1.15 0 0 1 1.12 2.01Z",
                "M8.54 14.73 14.54 18.08a1.15 1.15 0 0 1 1.12-2.01l-6-3.35a1.15 1.15 0 0 1-1.12 2.01Z"
            )
        )
    }

    val eye: ImageVector by lazy {
        appIcon(
            name = "eye",
            fills = listOf(
                "M12 5.2c4.05 0 7.55 2.35 9.15 6.15.18.43.18.87 0 1.3C19.55 16.45 16.05 18.8 12 18.8S4.45 16.45 2.85 12.65c-.18-.43-.18-.87 0-1.3C4.45 7.55 7.95 5.2 12 5.2Zm0 2.3a4.5 4.5 0 1 0 0 9 4.5 4.5 0 0 0 0-9Z",
                "M12 9.55a2.45 2.45 0 1 1 0 4.9 2.45 2.45 0 0 1 0-4.9Z"
            )
        )
    }

    val image: ImageVector by lazy {
        appIcon(
            name = "image",
            fills = listOf(
                "M9 7.8a1.9 1.9 0 1 1 0 3.8 1.9 1.9 0 0 1 0-3.8Z",
                "M4.85 17.1l3.8-4.55a1.35 1.35 0 0 1 2.05 0l2.35 2.8 1.85-2.2a1.35 1.35 0 0 1 2.05 0l2.2 2.6a1.4 1.4 0 0 1-1.07 2.35H5.9a1.4 1.4 0 0 1-1.05-2.3Z"
            ),
            strokes = listOf(
                "M6.2 4.4h11.6a2.6 2.6 0 0 1 2.6 2.6v10a2.6 2.6 0 0 1-2.6 2.6H6.2a2.6 2.6 0 0 1-2.6-2.6V7a2.6 2.6 0 0 1 2.6-2.6Z"
            )
        )
    }

    val globe: ImageVector by lazy {
        appIcon(
            name = "globe",
            strokes = listOf(
                "M12 3.4a8.6 8.6 0 1 0 0 17.2 8.6 8.6 0 0 0 0-17.2Z",
                "M3.6 12h16.8",
                "M12 3.4c3.1 2.5 3.1 14.7 0 17.2",
                "M12 3.4c-3.1 2.5-3.1 14.7 0 17.2"
            )
        )
    }

    val mail: ImageVector by lazy {
        appIcon(
            name = "mail",
            fills = listOf(
                "M5.4 5.1h13.2a2.9 2.9 0 0 1 2.9 2.9v8a2.9 2.9 0 0 1-2.9 2.9H5.4a2.9 2.9 0 0 1-2.9-2.9V8a2.9 2.9 0 0 1 2.9-2.9Zm.5 2.75L12 12.6l6.1-4.75Z"
            )
        )
    }

    val copy: ImageVector by lazy {
        appIcon(
            name = "copy",
            fills = listOf(
                "M8.9 2.8h7.8a3.5 3.5 0 0 1 3.5 3.5v7.8a1.15 1.15 0 0 1-2.3 0V6.3a1.2 1.2 0 0 0-1.2-1.2H8.9a1.15 1.15 0 0 1 0-2.3Z",
                "M5.9 6.9h9a3.4 3.4 0 0 1 3.4 3.4v7.3a3.4 3.4 0 0 1-3.4 3.4h-9a3.4 3.4 0 0 1-3.4-3.4v-7.3a3.4 3.4 0 0 1 3.4-3.4Zm.6 2.3v8.9a.8.8 0 0 0 .8.8h7.9a.8.8 0 0 0 .8-.8v-8.9Z"
            )
        )
    }

    val heart: ImageVector by lazy {
        appIcon(
            name = "heart",
            fills = listOf(
                "M12 20.35a1.6 1.6 0 0 1-1.09-.43C6.32 15.94 3 12.97 3 9.42A5.3 5.3 0 0 1 12 5.86a5.3 5.3 0 0 1 9 3.56c0 3.55-3.32 6.52-7.91 10.5a1.6 1.6 0 0 1-1.09.43Z"
            )
        )
    }

    val tune: ImageVector by lazy {
        appIcon(
            name = "tune",
            // 三条横轨用实心圆角条、不用描边：19dp 下 1.1px 的线会被抗锯齿摊成
            // 半透明，实测对比度只有 2.4:1，实心条才能保住重量。
            fills = listOf(
                "M4.2 6.35h15.6a1.05 1.05 0 0 1 0 2.1H4.2a1.05 1.05 0 0 1 0-2.1Z",
                "M4.2 10.95h15.6a1.05 1.05 0 0 1 0 2.1H4.2a1.05 1.05 0 0 1 0-2.1Z",
                "M4.2 15.55h15.6a1.05 1.05 0 0 1 0 2.1H4.2a1.05 1.05 0 0 1 0-2.1Z",
                "M9.35 5.15a2.25 2.25 0 1 1 0 4.5 2.25 2.25 0 0 1 0-4.5Z",
                "M15.1 9.75a2.25 2.25 0 1 1 0 4.5 2.25 2.25 0 0 1 0-4.5Z",
                "M8.1 14.35a2.25 2.25 0 1 1 0 4.5 2.25 2.25 0 0 1 0-4.5Z"
            )
        )
    }

    val qr: ImageVector by lazy {
        appIcon(
            name = "qr",
            fills = listOf(
                "M3.6 4.9A1.3 1.3 0 0 1 4.9 3.6h4.2a1.3 1.3 0 0 1 1.3 1.3v4.2a1.3 1.3 0 0 1-1.3 1.3H4.9a1.3 1.3 0 0 1-1.3-1.3Zm2.3 1.1v2.4h2.4V6Z",
                "M13.6 4.9a1.3 1.3 0 0 1 1.3-1.3h4.2a1.3 1.3 0 0 1 1.3 1.3v4.2a1.3 1.3 0 0 1-1.3 1.3h-4.2a1.3 1.3 0 0 1-1.3-1.3Zm2.3 1.1v2.4h2.4V6Z",
                "M3.6 15.1a1.3 1.3 0 0 1 1.3-1.3h4.2a1.3 1.3 0 0 1 1.3 1.3v4.2a1.3 1.3 0 0 1-1.3 1.3H4.9a1.3 1.3 0 0 1-1.3-1.3Zm2.3 1.1v2.4h2.4v-2.4Z",
                "M13.6 13.8h2.4v2.4h-2.4Zm6 0h1.4v1.4h-1.4Zm-6 6v-1.4h1.4v1.4Zm3.6 0v-1.4h1.4v1.4Zm1.4-1.4v-1.4h1.4v1.4Z",
                "M14.9 16.2h1.4v1.4h-1.4Z"
            )
        )
    }

    val help: ImageVector by lazy {
        appIcon(
            name = "help",
            fills = listOf(
                "M12 16.55a1.25 1.25 0 1 1 0 2.5 1.25 1.25 0 0 1 0-2.5Z"
            ),
            strokes = listOf(
                "M12 3.4a8.6 8.6 0 1 0 0 17.2 8.6 8.6 0 0 0 0-17.2Z",
                "M8.95 9.35a3.05 3.05 0 1 1 4.35 2.78c-.95.44-1.3 1.02-1.3 1.92v.55"
            )
        )
    }

    val refresh: ImageVector by lazy {
        appIcon(
            name = "refresh",
            strokes = listOf(
                "M19.9 9.5A8.2 8.2 0 1 0 20.2 14",
                "M20.6 4.4v5.1h-5.1"
            )
        )
    }

    val logout: ImageVector by lazy {
        appIcon(
            name = "logout",
            fills = listOf(
                "M4.3 3.1h7.2a1.6 1.6 0 0 1 1.6 1.6v1.4a1.15 1.15 0 0 1-2.3 0V5.4H5.9v13.2h4.9v-.7a1.15 1.15 0 0 1 2.3 0v1.4a1.6 1.6 0 0 1-1.6 1.6H4.3a1.6 1.6 0 0 1-1.6-1.6V4.7a1.6 1.6 0 0 1 1.6-1.6Z"
            ),
            strokes = listOf(
                "M13.2 12h8",
                "M17.6 8.6 21 12l-3.4 3.4"
            )
        )
    }

    // ---- 课表与考试 -------------------------------------------------------
    val event: ImageVector by lazy {
        appIcon(
            name = "event",
            fills = listOf(
                "M6.4 4.55h11.2A3.4 3.4 0 0 1 21 7.95v8.9a3.4 3.4 0 0 1-3.4 3.4H6.4A3.4 3.4 0 0 1 3 16.85v-8.9a3.4 3.4 0 0 1 3.4-3.4Zm.45 4.9a1 1 0 0 0 0 2h10.3a1 1 0 0 0 0-2Zm3.9 4.05a1.4 1.4 0 1 0 0 2.8 1.4 1.4 0 0 0 0-2.8Z",
                "M6.35 2.4h2.2v3.2h-2.2Z",
                "M15.45 2.4h2.2v3.2h-2.2Z"
            )
        )
    }

    val database: ImageVector by lazy {
        appIcon(
            name = "database",
            fills = listOf(
                "M12 2.4c4.6 0 8.3 1.5 8.3 3.35v12.5c0 1.85-3.7 3.35-8.3 3.35S3.7 20.1 3.7 18.25V5.75C3.7 3.9 7.4 2.4 12 2.4Zm6.1 6.1c-1.55.85-3.8 1.25-6.1 1.25s-4.55-.4-6.1-1.25v2.9c1.55.85 3.8 1.25 6.1 1.25s4.55-.4 6.1-1.25Zm0 5.1c-1.55.85-3.8 1.25-6.1 1.25s-4.55-.4-6.1-1.25v2.9c1.55.85 3.8 1.25 6.1 1.25s4.55-.4 6.1-1.25Z"
            )
        )
    }

    // ---- 操作 -------------------------------------------------------------
    val upload: ImageVector by lazy {
        appIcon(
            name = "upload",
            fills = listOf(
                "M5.4 13.9a1.15 1.15 0 0 1 1.15 1.15v1.75c0 .64.51 1.15 1.15 1.15h8.6c.64 0 1.15-.51 1.15-1.15v-1.75a1.15 1.15 0 0 1 2.3 0v1.75A3.45 3.45 0 0 1 16.3 20.25H7.7a3.45 3.45 0 0 1-3.45-3.45v-1.75c0-.63.52-1.15 1.15-1.15Z"
            ),
            strokes = listOf(
                "M12 15.2V3.9",
                "M8.1 7.8 12 3.9l3.9 3.9"
            )
        )
    }

    val download: ImageVector by lazy {
        appIcon(
            name = "download",
            fills = listOf(
                "M5.4 13.9a1.15 1.15 0 0 1 1.15 1.15v1.75c0 .64.51 1.15 1.15 1.15h8.6c.64 0 1.15-.51 1.15-1.15v-1.75a1.15 1.15 0 0 1 2.3 0v1.75A3.45 3.45 0 0 1 16.3 20.25H7.7a3.45 3.45 0 0 1-3.45-3.45v-1.75c0-.63.52-1.15 1.15-1.15Z"
            ),
            strokes = listOf(
                "M12 3.9v11.3",
                "M8.1 11.3 12 15.2l3.9-3.9"
            )
        )
    }

    val trash: ImageVector by lazy {
        appIcon(
            name = "trash",
            fills = listOf(
                "M9.75 2.6h4.5a1.5 1.5 0 0 1 1.5 1.5v.55h3.15a1.1 1.1 0 0 1 0 2.2H5.1a1.1 1.1 0 0 1 0-2.2h3.15v-.55a1.5 1.5 0 0 1 1.5-1.5Z",
                "M5.9 8.2h12.2l-.66 9.85A3.15 3.15 0 0 1 14.29 21.1H9.71a3.15 3.15 0 0 1-3.15-3.05Zm3.85 2.7h1.5v7.1h-1.5Zm3 0h1.5v7.1h-1.5Z"
            )
        )
    }

    val pencil: ImageVector by lazy {
        appIcon(
            name = "pencil",
            fills = listOf(
                "M16.85 2.75a2.4 2.4 0 0 1 3.4 0l1 1a2.4 2.4 0 0 1 0 3.4l-9.6 9.6-4.85.72a1.15 1.15 0 0 1-1.3-1.3l.72-4.85 9.6-9.6Z",
                "M14.35 6.4l3.25 3.25 1.4-1.4-3.25-3.25Z"
            )
        )
    }

    val lock: ImageVector by lazy {
        appIcon(
            name = "lock",
            fills = listOf(
                "M4.7 9.9h14.6a1.7 1.7 0 0 1 1.7 1.7v7.2a1.7 1.7 0 0 1-1.7 1.7H4.7A1.7 1.7 0 0 1 3 18.8v-7.2a1.7 1.7 0 0 1 1.7-1.7Zm7.3 2.7a1.75 1.75 0 0 1 .95 3.22v1.28h-1.9v-1.28A1.75 1.75 0 0 1 12 12.6Z"
            ),
            strokes = listOf("M8 9.4V7.3a4 4 0 0 1 8 0v2.1")
        )
    }

    val lockOpen: ImageVector by lazy {
        appIcon(
            name = "lockOpen",
            fills = listOf(
                "M4.7 9.9h14.6a1.7 1.7 0 0 1 1.7 1.7v7.2a1.7 1.7 0 0 1-1.7 1.7H4.7A1.7 1.7 0 0 1 3 18.8v-7.2a1.7 1.7 0 0 1 1.7-1.7Zm7.3 2.7a1.75 1.75 0 0 1 .95 3.22v1.28h-1.9v-1.28A1.75 1.75 0 0 1 12 12.6Z"
            ),
            strokes = listOf("M8 9.4V7.3a4 4 0 0 1 7.75-1.4")
        )
    }

    // ---- 主题 -------------------------------------------------------------
    val moon: ImageVector by lazy {
        appIcon(
            name = "moon",
            fills = listOf(
                "M12.9 2.55a9.15 9.15 0 1 0 8.5 12.05 7.15 7.15 0 0 1-8.5-12.05Z"
            )
        )
    }

    val sun: ImageVector by lazy {
        appIcon(
            name = "sun",
            fills = listOf(
                "M12 7.3a4.7 4.7 0 1 1 0 9.4 4.7 4.7 0 0 1 0-9.4Z"
            ),
            strokes = listOf(
                "M12 2.4v2.5",
                "M12 19.1v2.5",
                "M2.4 12h2.5",
                "M19.1 12h2.5",
                "M5.2 5.2l1.8 1.8",
                "M17 17l1.8 1.8",
                "M18.8 5.2 17 7",
                "M7 17l-1.8 1.8"
            )
        )
    }

    val auto: ImageVector by lazy {
        appIcon(
            name = "auto",
            fills = listOf(
                "M12 5.4v13.2a6.6 6.6 0 0 0 0-13.2Z"
            ),
            strokes = listOf(
                "M12 3.4a8.6 8.6 0 1 0 0 17.2 8.6 8.6 0 0 0 0-17.2Z"
            )
        )
    }

    // ---- 基础符号 ---------------------------------------------------------
    val plus: ImageVector by lazy {
        appIcon(name = "plus", strokes = listOf("M12 4.6v14.8", "M4.6 12h14.8"))
    }

    val close: ImageVector by lazy {
        appIcon(name = "close", strokes = listOf("M5.6 5.6 18.4 18.4", "M18.4 5.6 5.6 18.4"))
    }

    val search: ImageVector by lazy {
        appIcon(name = "search", strokes = listOf("M10.7 4.1a6.6 6.6 0 1 0 0 13.2 6.6 6.6 0 0 0 0-13.2Z", "M15.6 15.6 20 20"))
    }

    val chevronRight: ImageVector by lazy {
        appIcon(name = "chevronRight", strokes = listOf("M9.4 5.4 16 12l-6.6 6.6"))
    }

    val chevronLeft: ImageVector by lazy {
        appIcon(name = "chevronLeft", strokes = listOf("M14.6 5.4 8 12l6.6 6.6"))
    }

    val arrowBack: ImageVector by lazy {
        appIcon(name = "arrowBack", strokes = listOf("M20 12H4.2", "M10.2 5.8 4 12l6.2 6.2"))
    }

    val redo: ImageVector by lazy {
        appIcon(name = "redo", strokes = listOf("M4.1 9.5A8.2 8.2 0 1 1 3.8 14", "M3.4 4.4v5.1h5.1"))
    }

    val check: ImageVector by lazy {
        appIcon(name = "check", strokes = listOf("M4.8 12.4 9.6 17.2 19.2 6.9"))
    }

    /** 桌面小组件：2×2 的方块阵列，比「眼睛」更像一个能被摆到桌面上的东西。 */
    val widget: ImageVector by lazy {
        appIcon(
            name = "widget",
            fills = listOf(
                "M4.55 3.4h5.3A1.15 1.15 0 0 1 11 4.55v5.3a1.15 1.15 0 0 1-1.15 1.15h-5.3A1.15 1.15 0 0 1 3.4 9.85v-5.3A1.15 1.15 0 0 1 4.55 3.4Zm9.6 0h5.3a1.15 1.15 0 0 1 1.15 1.15v5.3a1.15 1.15 0 0 1-1.15 1.15h-5.3A1.15 1.15 0 0 1 13 9.85v-5.3a1.15 1.15 0 0 1 1.15-1.15Zm-9.6 9.6h5.3A1.15 1.15 0 0 1 11 14.15v5.3A1.15 1.15 0 0 1 9.85 20.6h-5.3A1.15 1.15 0 0 1 3.4 19.45v-5.3A1.15 1.15 0 0 1 4.55 13Zm9.6 0h5.3a1.15 1.15 0 0 1 1.15 1.15v5.3a1.15 1.15 0 0 1-1.15 1.15h-5.3A1.15 1.15 0 0 1 13 19.45v-5.3A1.15 1.15 0 0 1 14.15 13Z"
            )
        )
    }

    /** 开学日期：日历本体 + 右上角的加号，区分于普通的「日历/星期」图标。 */
    val calendarPlus: ImageVector by lazy {
        appIcon(
            name = "calendarPlus",
            fills = listOf(
                "M5.4 4.6h8.05a2.05 2.05 0 0 1 2.05 2.05v8.3a2.05 2.05 0 0 1-2.05 2.05H5.4A2.05 2.05 0 0 1 3.35 14.95v-8.3A2.05 2.05 0 0 1 5.4 4.6Zm.15 3.85a1 1 0 0 0 0 2h7.75a1 1 0 0 0 0-2Z",
                "M7.15 2.7a1.1 1.1 0 0 1 1.1 1.1v2.5a1.1 1.1 0 0 1-2.2 0V3.8a1.1 1.1 0 0 1 1.1-1.1Zm4.5 0a1.1 1.1 0 0 1 1.1 1.1v2.5a1.1 1.1 0 0 1-2.2 0V3.8a1.1 1.1 0 0 1 1.1-1.1Zm5.55 8.35a1.1 1.1 0 0 1 1.1 1.1V14.35h2.2a1.1 1.1 0 0 1 0 2.2h-2.2v2.2a1.1 1.1 0 0 1-2.2 0v-2.2h-2.2a1.1 1.1 0 0 1 0-2.2h2.2v-2.2a1.1 1.1 0 0 1 1.1-1.1Z"
            )
        )
    }

    /** 次日汇总：铃身里嵌一颗星，和「课前提醒」的普通铃区分开。 */
    val bellSummary: ImageVector by lazy {
        appIcon(
            name = "bellSummary",
            fills = listOf(
                "M12 2.3a6.55 6.55 0 0 0-6.55 6.55v4.6l-1.72 1.86A1.35 1.35 0 0 0 4.72 17.5h14.56a1.35 1.35 0 0 0 1-2.19l-1.73-1.86v-4.6A6.55 6.55 0 0 0 12 2.3Zm-2.45 16.4h4.9a2.55 2.55 0 0 1-4.9 0Z",
                "M12 6.55l.62 1.36 1.48.2-1.08 1.05.27 1.49-1.29-.72-1.29.72.27-1.49-1.08-1.05 1.48-.2Z"
            )
        )
    }

    // ---- 底栏 -------------------------------------------------------------
    val tabCourse: ImageVector by lazy {
        appIcon(
            name = "tabCourse",
            fills = listOf(
                "M5.05 4.3h13.9A2.05 2.05 0 0 1 21 6.35v11.3a2.05 2.05 0 0 1-2.05 2.05H5.05A2.05 2.05 0 0 1 3 17.65V6.35A2.05 2.05 0 0 1 5.05 4.3Zm.8 3.15a1 1 0 0 0 0 2h3.1a1 1 0 0 0 0-2Zm5.25 0a1 1 0 0 0 0 2h5a1 1 0 0 0 0-2Zm-5.25 4.15a1 1 0 0 0 0 2h5a1 1 0 0 0 0-2Zm7.15 0a1 1 0 0 0 0 2h3.1a1 1 0 0 0 0-2Z"
            )
        )
    }

    val tabExam: ImageVector by lazy {
        appIcon(
            name = "tabExam",
            fills = listOf(
                "M9.15 1.7h5.7a1.95 1.95 0 0 1 1.95 1.95V5h1.15A2.05 2.05 0 0 1 20 7.05v11.6A2.05 2.05 0 0 1 17.95 20.7H6.05A2.05 2.05 0 0 1 4 18.65V7.05A2.05 2.05 0 0 1 6.05 5h1.15V3.65A1.95 1.95 0 0 1 9.15 1.7Zm.9 2.3v2.1h3.9V4Zm-1.05 7.85a1.1 1.1 0 0 0 0 1.56l2.6 2.6a1.1 1.1 0 0 0 1.56 0l4.4-4.4a1.1 1.1 0 0 0-1.56-1.56l-3.62 3.62-1.82-1.82a1.1 1.1 0 0 0-1.56 0Z"
            )
        )
    }
}

/**
 * 把一组 SVG 路径串装成 [ImageVector]。
 *
 * 实心面用 EvenOdd 填充，镂空靠子路径的反向绕行实现（和 SVG 里的
 * `fill-rule="evenodd"` 一致）；描边统一 2.05 宽、圆头圆角，保证
 * 19dp 与 22dp 两种尺寸下的笔画面板一致。
 */
private fun appIcon(
    name: String,
    fills: List<String> = emptyList(),
    strokes: List<String> = emptyList()
): ImageVector {
    val builder = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    )
    fills.forEach { path ->
        builder.addPath(
            pathData = PathParser().parsePathString(path).toNodes(),
            pathFillType = PathFillType.EvenOdd,
            fill = SolidColor(Color.Black)
        )
    }
    strokes.forEach { path ->
        builder.addPath(
            pathData = PathParser().parsePathString(path).toNodes(),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2.05f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        )
    }
    return builder.build()
}
