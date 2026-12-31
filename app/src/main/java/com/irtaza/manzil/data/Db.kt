package com.irtaza.manzil.data

import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Insert
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert

/**
 * Progress is saved per courseId + lessonId (see plan, section 4).
 * [stateJson] keeps answers and activity choices, keyed by step, so resume is exact.
 */
@Entity(tableName = "progress", primaryKeys = ["courseId", "lessonId"])
data class ProgressEntity(
    val courseId: String,
    val lessonId: String,
    val stepIndex: Int,
    val questionIndex: Int,
    val stateJson: String,
    val completed: Boolean,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "") val moduleId: String = "",
    /** Scroll position inside the open step, so resume is exact. */
    @ColumnInfo(defaultValue = "0") val scrollOffset: Int = 0,
)

/** Which screen was open, so the app reopens exactly where the user left. */
@Entity(tableName = "app_state")
data class AppStateEntity(
    @PrimaryKey val id: Int = 0,
    val screen: String,
    val courseId: String?,
    val lessonId: String?,
    /** Section shown on the home screen (css or navy). */
    @ColumnInfo(defaultValue = "css") val section: String = "css",
)

/** A course the user has started. Several can run at once. */
@Entity(tableName = "enrollment")
data class EnrollmentEntity(@PrimaryKey val courseId: String, val startedAt: Long, val active: Boolean = true)

/** A missed quiz question, brought back after 1, 3, 7, 16 and 35 days. */
@Entity(tableName = "review_item", primaryKeys = ["lessonId", "qIndex"])
data class ReviewEntity(
    val lessonId: String,
    val qIndex: Int,
    val stage: Int,
    val dueDay: Long,
    val misses: Int,
    val updatedAt: Long,
    /** SM-2 style ease x100 (see Scheduler). */
    @ColumnInfo(defaultValue = "250") val ease: Int = 250,
)

/** "My Mistakes": every wrong answer, append-only. Never edited or deleted by updates. */
@Entity(tableName = "mistake_log")
data class MistakeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long,
    val courseId: String,
    val lessonId: String,
    val question: String,
    val chosen: String,
    val correct: String,
    val why: String,
)

/** Personal notes: kind is "keypoints", "mistakes" or "highlights". Never overwritten by updates. */
@Entity(tableName = "note", primaryKeys = ["lessonId", "kind"])
data class NoteEntity(val lessonId: String, val kind: String, val text: String, val updatedAt: Long)

@Entity(tableName = "game_stat")
data class GameStatEntity(@PrimaryKey val gameId: String, val level: Int, val best: Int, val plays: Int, val lastPlayed: Long)

@Entity(tableName = "test_result")
data class TestResultEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String,
    val takenAt: Long,
    val score: Int,
    val total: Int,
    val seconds: Int,
    val weakJson: String,
)

/** One handwritten page in the checking queue. */
@Entity(tableName = "hw_job")
data class HwJobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long,
    val prompt: String,
    val imagePath: String,
    /** queued_ocr, ocr_ready, queued_mark, done, needs_key, failed */
    val status: String,
    val ocrText: String = "",
    val correctedText: String = "",
    val resultJson: String = "",
    val error: String = "",
    val updatedAt: Long,
)

/** Which days of a course the user marked as having done revision/games/news (optional parts). */
@Entity(tableName = "day_part", primaryKeys = ["courseId", "day", "part"])
data class DayPartEntity(val courseId: String, val day: Int, val part: String, val doneAt: Long)

@Dao
interface ManzilDao {
    @Upsert suspend fun upsert(p: ProgressEntity)
    @Query("SELECT * FROM progress") suspend fun allProgress(): List<ProgressEntity>

    @Upsert suspend fun upsertState(s: AppStateEntity)
    @Query("SELECT * FROM app_state WHERE id = 0") suspend fun state(): AppStateEntity?

    @Upsert suspend fun upsertEnrollment(e: EnrollmentEntity)
    @Query("SELECT * FROM enrollment ORDER BY startedAt") suspend fun enrollments(): List<EnrollmentEntity>

    @Upsert suspend fun upsertReview(r: ReviewEntity)
    @Query("DELETE FROM review_item WHERE lessonId = :lessonId AND qIndex = :qIndex") suspend fun deleteReview(lessonId: String, qIndex: Int)
    @Query("SELECT * FROM review_item") suspend fun reviews(): List<ReviewEntity>

    @Upsert suspend fun upsertNote(n: NoteEntity)
    @Query("SELECT * FROM note") suspend fun notes(): List<NoteEntity>

    @Upsert suspend fun upsertGame(g: GameStatEntity)
    @Query("SELECT * FROM game_stat") suspend fun games(): List<GameStatEntity>

    @Upsert suspend fun upsertTest(t: TestResultEntity): Long
    @Query("SELECT * FROM test_result ORDER BY takenAt DESC") suspend fun tests(): List<TestResultEntity>

    @Upsert suspend fun upsertJob(j: HwJobEntity): Long
    @Query("SELECT * FROM hw_job ORDER BY createdAt DESC") suspend fun jobs(): List<HwJobEntity>
    @Query("SELECT * FROM hw_job WHERE id = :id") suspend fun job(id: Long): HwJobEntity?
    @Query("SELECT * FROM hw_job WHERE status IN ('queued_ocr','queued_mark','needs_key')") suspend fun pendingJobs(): List<HwJobEntity>
    @Query("DELETE FROM hw_job WHERE id = :id") suspend fun deleteJob(id: Long)

    @Insert suspend fun addMistake(m: MistakeEntity): Long
    @Query("SELECT * FROM mistake_log ORDER BY at DESC") suspend fun mistakes(): List<MistakeEntity>

    @Upsert suspend fun upsertDayPart(d: DayPartEntity)
    @Query("SELECT * FROM day_part") suspend fun dayParts(): List<DayPartEntity>
}

@Database(
    entities = [
        ProgressEntity::class, AppStateEntity::class, EnrollmentEntity::class, ReviewEntity::class,
        NoteEntity::class, GameStatEntity::class, TestResultEntity::class, HwJobEntity::class, DayPartEntity::class,
        MistakeEntity::class,
    ],
    version = 3,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
abstract class ManzilDb : RoomDatabase() {
    abstract fun dao(): ManzilDao
}
