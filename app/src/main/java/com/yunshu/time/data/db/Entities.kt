package com.yunshu.time.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "courses")
data class CourseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val location: String,
    val teacher: String,
    val remark: String,
    val dayIndex: Int,
    val startSection: Int,
    val endSection: Int,
    val weeksText: String,   // "1-4,7" 压缩区间
    val colorIndex: Int,
    val sortOrder: Long,     // 写入顺序（同格展示次序）
    val updatedAt: Long
)

@Entity(tableName = "exams")
data class ExamEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val source: String,      // local | edu
    val courseName: String,
    val examType: String,
    val examDate: String,    // YYYY-MM-DD
    val startTime: String,
    val endTime: String,
    val room: String,
    val remark: String
)

@Entity(tableName = "schedule_templates")
data class ScheduleTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val isDefault: Boolean = false,
    val timesJson: String    // [{"index":1,"start":"08:20","end":"09:00"},...]
)
