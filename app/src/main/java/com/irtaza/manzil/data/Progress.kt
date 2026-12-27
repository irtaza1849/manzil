package com.irtaza.manzil.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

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
)

/** Which screen was open, so the app reopens exactly where the user left. */
@Entity(tableName = "app_state")
data class AppStateEntity(
    @PrimaryKey val id: Int = 0,
    val screen: String,
    val courseId: String?,
    val lessonId: String?,
)

@Dao
interface ProgressDao {
    @Upsert suspend fun upsert(p: ProgressEntity)
    @Query("SELECT * FROM progress") suspend fun all(): List<ProgressEntity>
    @Upsert suspend fun upsertState(s: AppStateEntity)
    @Query("SELECT * FROM app_state WHERE id = 0") suspend fun state(): AppStateEntity?
}

@Database(entities = [ProgressEntity::class, AppStateEntity::class], version = 1, exportSchema = true)
abstract class ManzilDb : RoomDatabase() {
    abstract fun dao(): ProgressDao
}

data class Snapshot(val state: AppStateEntity?, val progress: Map<Pair<String, String>, ProgressEntity>)

class Repository(private val context: Context) {
    private val db = Room.databaseBuilder(context, ManzilDb::class.java, "manzil.db").build()
    private val dao = db.dao()

    // One writer thread: saves happen in the same order as taps, and outlive any screen.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val writer = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    val course: Course by lazy { ContentLoader.course(context, "c150") }
    private val lessons = HashMap<String, Lesson>()

    fun lesson(id: String): Lesson = synchronized(lessons) { lessons.getOrPut(id) { ContentLoader.lesson(context, id) } }

    /** Small and fast: read once at start so the first screen is already filled in (no loading screen). */
    fun loadSnapshot(): Snapshot = runBlocking(Dispatchers.IO) {
        Snapshot(dao.state(), dao.all().associateBy { it.courseId to it.lessonId })
    }

    fun save(p: ProgressEntity) {
        writer.launch { dao.upsert(p) }
    }

    fun saveState(s: AppStateEntity) {
        writer.launch { dao.upsertState(s) }
    }
}
