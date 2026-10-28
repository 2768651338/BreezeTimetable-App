package com.yunshu.time.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CourseDao {
    @Query("SELECT * FROM courses ORDER BY sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses ORDER BY sortOrder ASC, id ASC")
    suspend fun getAll(): List<CourseEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(courses: List<CourseEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(course: CourseEntity): Long

    @Update
    suspend fun update(course: CourseEntity): Int

    @Delete
    suspend fun delete(course: CourseEntity)

    @Query("DELETE FROM courses WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM courses")
    suspend fun clear()

    @Query("UPDATE courses SET dayIndex = (dayIndex + :offset) % 7")
    suspend fun shiftDayIndices(offset: Int)
}

@Dao
interface ExamDao {
    @Query("SELECT * FROM exams ORDER BY examDate ASC, startTime ASC")
    fun observeAll(): Flow<List<ExamEntity>>

    @Query("SELECT * FROM exams ORDER BY examDate ASC, startTime ASC")
    suspend fun getAll(): List<ExamEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(exam: ExamEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(exams: List<ExamEntity>): List<Long>

    @Query("DELETE FROM exams WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM exams WHERE source = 'edu'")
    suspend fun clearEdu()

    @Query("SELECT COUNT(*) FROM exams WHERE source = 'local'")
    suspend fun localCount(): Int

    @Query("DELETE FROM exams")
    suspend fun clear()
}

@Dao
interface ScheduleTemplateDao {
    @Query("DELETE FROM schedule_templates")
    suspend fun clear()

    @Query("SELECT * FROM schedule_templates ORDER BY id ASC")
    fun observeAll(): Flow<List<ScheduleTemplateEntity>>

    @Query("SELECT * FROM schedule_templates ORDER BY id ASC")
    suspend fun getAll(): List<ScheduleTemplateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(template: ScheduleTemplateEntity): Long

    @Update
    suspend fun update(template: ScheduleTemplateEntity)

    @Query("DELETE FROM schedule_templates WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT COUNT(*) FROM schedule_templates")
    suspend fun count(): Int
}
