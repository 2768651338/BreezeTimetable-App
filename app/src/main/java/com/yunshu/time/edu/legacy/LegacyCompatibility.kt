package com.yunshu.time.edu.legacy

/**
 * Explicit capability notes for the bundled upstream catalogue audit on
 * 2026-12-20. These are warnings about the upstream scripts, not permission
 * to mutate the timetable: the host preview confirmation remains the only
 * commit gate.
 */
internal object LegacyCompatibility {
    /**
     * 11 of the 149 bundled adapter entries emit `isCustomTime=true` on at
     * least one branch (including QZTC_01, but not the separate QZTC_02).
     */
    val knownCustomTimeAdapterIds: Set<String> = setOf(
        "GXXD_01",
        "QDGC_01",
        "QZTC_01",
        "SCEMI_AI_01",
        "SLEEPDOWN_AI_5bcbff7cccdc4cf9b356561437c1bc92",
        "XAUAT_AI_01",
        "SLEEPDOWN_AI_6791dc375e714907afaa3a0d87f42715",
        "XMOC_01",
        "SLEEPDOWN_AI_1b2eeff4bce2410faac755df8cb0eaf3",
        "ZJXU_01",
        "ZZU_01",
    )

    const val CUSTOM_TIME_LIMIT: String =
        "按课程单独设置上课时间（isCustomTime）不在当前版本支持范围内。若本次提取出现此字段，会明确提示“不支持”并整次拒绝，不会写入部分课程。"

    const val DURATION_LIMIT: String =
        "当前版本不保存 defaultClassDuration / defaultBreakDuration（每节课/课间的默认分钟数）。若脚本提交，这两个偏好会被忽略，不会改动已有作息模板或上课时间。请以节次模板与上课时间为准。"

    fun mayEmitCustomTime(adapter: LegacyAdapter): Boolean =
        adapter.adapterId in knownCustomTimeAdapterIds
}
