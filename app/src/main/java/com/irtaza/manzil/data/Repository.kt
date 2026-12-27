package com.irtaza.manzil.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.TimeZone

/** Today as a day number, in the phone's time zone. */
fun todayNumber(now: Long = System.currentTimeMillis()): Long = (now + TimeZone.getDefault().getOffset(now)) / 86_400_000L

/**
 * All app data. Screens read the in-memory copies (Compose state, so they redraw);
 * every change is written to Room at once on one writer thread, in tap order.
 */
class Repository(private val context: Context) {
    val settings = Settings(context)
    val db: ManzilDb = Room.databaseBuilder(context, ManzilDb::class.java, "manzil.db").build()
    private val dao = db.dao()

    @OptIn(ExperimentalCoroutinesApi::class)
    val writer = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    // ---------- Content ----------
    var index by mutableStateOf(ContentLoader.index(context))
        private set
    private val courseCache = HashMap<String, Course>()
    private val lessonCache = HashMap<String, Lesson>()
    val vocab: List<VocabWord> by lazy { ContentLoader.vocab(context) }

    val courses: List<Course> get() = index.courses.mapNotNull { course(it) }.sortedBy { it.order }
    fun course(id: String): Course? = synchronized(courseCache) {
        courseCache[id] ?: runCatching { ContentLoader.course(context, id) }.getOrNull()?.also { courseCache[id] = it }
    }

    fun lesson(id: String): Lesson? = synchronized(lessonCache) {
        lessonCache[id] ?: runCatching { ContentLoader.lesson(context, id) }.getOrNull()?.also { lessonCache[id] = it }
    }

    fun lessonInfo(id: String): LessonInfo? = index.lessons.firstOrNull { it.id == id }

    /** Re-read content after a download. */
    fun reloadContent() {
        synchronized(courseCache) { courseCache.clear() }
        synchronized(lessonCache) { lessonCache.clear() }
        index = ContentLoader.index(context)
    }

    /** Courses share one ordered syllabus; each course takes [Course.lessonsPerDay] lessons per day. */
    fun lessonsForDay(course: Course, day: Int): List<String> =
        index.syllabus.drop((day - 1) * course.lessonsPerDay).take(course.lessonsPerDay).filter { lessonInfo(it) != null }

    fun isWritingDay(course: Course, day: Int) = course.writingEvery > 0 && day % course.writingEvery == 0

    // ---------- State ----------
    val progress = mutableStateMapOf<Pair<String, String>, ProgressEntity>()
    val enrollments = mutableStateListOf<EnrollmentEntity>()
    val reviews = mutableStateMapOf<Pair<String, Int>, ReviewEntity>()
    val notes = mutableStateMapOf<Pair<String, String>, NoteEntity>()
    val games = mutableStateMapOf<String, GameStatEntity>()
    val tests = mutableStateListOf<TestResultEntity>()
    val jobs = mutableStateListOf<HwJobEntity>()
    val dayParts = mutableStateMapOf<Triple<String, Int, String>, DayPartEntity>()
    var savedState: AppStateEntity? = null
        private set

    private class Loaded(
        val state: AppStateEntity?, val p: List<ProgressEntity>, val e: List<EnrollmentEntity>, val r: List<ReviewEntity>,
        val n: List<NoteEntity>, val g: List<GameStatEntity>, val t: List<TestResultEntity>, val j: List<HwJobEntity>, val d: List<DayPartEntity>,
    )

    private suspend fun readAll(): Loaded {
        val p = dao.allProgress()
        val e = dao.enrollments().toMutableList()
        // Version 0.1.0 had only the 150-day course and no enrollment table.
        if (e.isEmpty() && p.any { it.courseId == "c150" }) {
            val en = EnrollmentEntity("c150", p.minOf { it.updatedAt })
            dao.upsertEnrollment(en); e.add(en)
        }
        return Loaded(dao.state(), p, e, dao.reviews(), dao.notes(), dao.games(), dao.tests(), dao.jobs(), dao.dayParts())
    }

    private fun apply(l: Loaded) {
        savedState = l.state
        progress.clear(); progress.putAll(l.p.associateBy { it.courseId to it.lessonId })
        enrollments.clear(); enrollments.addAll(l.e)
        reviews.clear(); reviews.putAll(l.r.associateBy { it.lessonId to it.qIndex })
        notes.clear(); notes.putAll(l.n.associateBy { it.lessonId to it.kind })
        games.clear(); games.putAll(l.g.associateBy { it.gameId })
        tests.clear(); tests.addAll(l.t)
        jobs.clear(); jobs.addAll(l.j)
        dayParts.clear(); dayParts.putAll(l.d.associateBy { Triple(it.courseId, it.day, it.part) })
    }

    /** Small and fast: read once at start (on the main thread) so the first screen is already filled in, with no loading screen. */
    fun loadAll() = apply(runBlocking(Dispatchers.IO) { readAll() })

    fun saveState(s: AppStateEntity) { writer.launch { dao.upsertState(s) } }

    // ---------- Courses ----------
    fun enroll(courseId: String) {
        if (enrollments.any { it.courseId == courseId }) return
        val e = EnrollmentEntity(courseId, System.currentTimeMillis())
        enrollments.add(e)
        writer.launch { dao.upsertEnrollment(e) }
    }

    fun progressFor(courseId: String, lessonId: String) = progress[courseId to lessonId]

    fun saveProgress(p: ProgressEntity) {
        progress[p.courseId to p.lessonId] = p
        writer.launch { dao.upsert(p) }
    }

    fun dayComplete(course: Course, day: Int): Boolean {
        val ls = lessonsForDay(course, day)
        return ls.isNotEmpty() && ls.all { progressFor(course.id, it)?.completed == true }
    }

    fun daysTravelled(course: Course): Int = (1..course.days).count { dayComplete(course, it) }

    /** The first day that still has unfinished lessons (or the first day with no lessons yet). */
    fun currentDay(course: Course): Int = (1..course.days).firstOrNull { !dayComplete(course, it) } ?: course.days

    fun partDone(courseId: String, day: Int, part: String) = dayParts.containsKey(Triple(courseId, day, part))
    fun markPart(courseId: String, day: Int, part: String) {
        if (partDone(courseId, day, part)) return
        val d = DayPartEntity(courseId, day, part, System.currentTimeMillis())
        dayParts[Triple(courseId, day, part)] = d
        writer.launch { dao.upsertDayPart(d) }
    }

    // ---------- Revision (1, 3, 7, 16, 35 days) ----------
    fun recordLessonAnswer(lessonId: String, qIndex: Int, correct: Boolean) {
        if (correct) return
        val today = todayNumber()
        val old = reviews[lessonId to qIndex]
        val r = ReviewEntity(lessonId, qIndex, 0, today + INTERVALS[0], (old?.misses ?: 0) + 1, System.currentTimeMillis())
        reviews[lessonId to qIndex] = r
        writer.launch { dao.upsertReview(r) }
    }

    fun recordRevisionAnswer(lessonId: String, qIndex: Int, correct: Boolean) {
        val today = todayNumber()
        val old = reviews[lessonId to qIndex] ?: return
        if (correct) {
            val next = old.stage + 1
            if (next >= INTERVALS.size) {
                reviews.remove(lessonId to qIndex)
                writer.launch { dao.deleteReview(lessonId, qIndex) }
                return
            }
            val r = old.copy(stage = next, dueDay = today + INTERVALS[next], updatedAt = System.currentTimeMillis())
            reviews[lessonId to qIndex] = r
            writer.launch { dao.upsertReview(r) }
        } else {
            val r = old.copy(stage = 0, dueDay = today + INTERVALS[0], misses = old.misses + 1, updatedAt = System.currentTimeMillis())
            reviews[lessonId to qIndex] = r
            writer.launch { dao.upsertReview(r) }
        }
    }

    fun dueReviews(): List<ReviewEntity> {
        val today = todayNumber()
        return reviews.values.filter { it.dueDay <= today && lesson(it.lessonId)?.quiz?.questions?.getOrNull(it.qIndex) != null }
            .sortedWith(compareBy({ it.dueDay }, { it.lessonId }, { it.qIndex }))
    }

    // ---------- Notes ----------
    fun note(lessonId: String, kind: String): String = notes[lessonId to kind]?.text ?: ""
    fun saveNote(lessonId: String, kind: String, text: String) {
        val n = NoteEntity(lessonId, kind, text, System.currentTimeMillis())
        notes[lessonId to kind] = n
        writer.launch { dao.upsertNote(n) }
    }

    // ---------- Games and tests ----------
    fun game(id: String): GameStatEntity = games[id] ?: GameStatEntity(id, 1, 0, 0, 0)
    fun saveGame(g: GameStatEntity) {
        games[g.gameId] = g
        writer.launch { dao.upsertGame(g) }
    }

    fun saveTest(t: TestResultEntity) {
        tests.add(0, t)
        writer.launch { dao.upsertTest(t) }
    }

    // ---------- Handwriting jobs ----------
    suspend fun addJob(j: HwJobEntity): Long {
        val id = withContext(writer.coroutineContext) { dao.upsertJob(j) }
        refreshJobs()
        return id
    }

    suspend fun updateJob(j: HwJobEntity) {
        withContext(writer.coroutineContext) { dao.upsertJob(j.copy(updatedAt = System.currentTimeMillis())) }
        refreshJobs()
    }

    suspend fun deleteJob(id: Long) {
        withContext(writer.coroutineContext) { dao.deleteJob(id) }
        refreshJobs()
    }

    suspend fun job(id: Long): HwJobEntity? = withContext(Dispatchers.IO) { dao.job(id) }
    suspend fun pendingJobs(): List<HwJobEntity> = withContext(Dispatchers.IO) { dao.pendingJobs() }

    suspend fun refreshJobs() {
        val all = withContext(Dispatchers.IO) { dao.jobs() }
        withContext(Dispatchers.Main.immediate) { jobs.clear(); jobs.addAll(all) }
    }

    // ---------- Backup ----------
    fun exportBackup(): String {
        val o = JSONObject().put("app", "Manzil").put("format", 1).put("savedAt", System.currentTimeMillis())
        o.put("progress", JSONArray().apply {
            progress.values.forEach {
                put(JSONObject().put("courseId", it.courseId).put("lessonId", it.lessonId).put("stepIndex", it.stepIndex)
                    .put("questionIndex", it.questionIndex).put("stateJson", it.stateJson).put("completed", it.completed).put("updatedAt", it.updatedAt))
            }
        })
        o.put("enrollments", JSONArray().apply { enrollments.forEach { put(JSONObject().put("courseId", it.courseId).put("startedAt", it.startedAt)) } })
        o.put("reviews", JSONArray().apply {
            reviews.values.forEach { put(JSONObject().put("lessonId", it.lessonId).put("qIndex", it.qIndex).put("stage", it.stage).put("dueDay", it.dueDay).put("misses", it.misses).put("updatedAt", it.updatedAt)) }
        })
        o.put("notes", JSONArray().apply { notes.values.forEach { put(JSONObject().put("lessonId", it.lessonId).put("kind", it.kind).put("text", it.text).put("updatedAt", it.updatedAt)) } })
        o.put("games", JSONArray().apply { games.values.forEach { put(JSONObject().put("gameId", it.gameId).put("level", it.level).put("best", it.best).put("plays", it.plays).put("lastPlayed", it.lastPlayed)) } })
        o.put("tests", JSONArray().apply { tests.forEach { put(JSONObject().put("kind", it.kind).put("takenAt", it.takenAt).put("score", it.score).put("total", it.total).put("seconds", it.seconds).put("weakJson", it.weakJson)) } })
        o.put("dayParts", JSONArray().apply { dayParts.values.forEach { put(JSONObject().put("courseId", it.courseId).put("day", it.day).put("part", it.part).put("doneAt", it.doneAt)) } })
        return o.toString(1)
    }

    /** Merges a backup into this phone. Nothing is deleted; for the same lesson, the newer copy wins. Returns items merged. */
    suspend fun importBackup(text: String): Int {
        val o = JSONObject(text)
        require(o.optString("app") == "Manzil") { "This is not a Manzil backup file." }
        var n = 0
        withContext(writer.coroutineContext) {
            fun arr(k: String) = o.optJSONArray(k) ?: JSONArray()
            val oldProgress = dao.allProgress().associateBy { it.courseId to it.lessonId }
            arr("progress").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i)
                val p = ProgressEntity(x.getString("courseId"), x.getString("lessonId"), x.getInt("stepIndex"), x.getInt("questionIndex"), x.getString("stateJson"), x.getBoolean("completed"), x.getLong("updatedAt"))
                val old = oldProgress[p.courseId to p.lessonId]
                if (old == null || old.updatedAt < p.updatedAt) { dao.upsert(p); n++ }
            } }
            arr("enrollments").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i); dao.upsertEnrollment(EnrollmentEntity(x.getString("courseId"), x.getLong("startedAt"))); n++ } }
            arr("reviews").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i); dao.upsertReview(ReviewEntity(x.getString("lessonId"), x.getInt("qIndex"), x.getInt("stage"), x.getLong("dueDay"), x.getInt("misses"), x.getLong("updatedAt"))); n++ } }
            val oldNotes = dao.notes().associateBy { it.lessonId to it.kind }
            arr("notes").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i)
                val nn = NoteEntity(x.getString("lessonId"), x.getString("kind"), x.getString("text"), x.getLong("updatedAt"))
                val old = oldNotes[nn.lessonId to nn.kind]
                if (old == null || old.updatedAt < nn.updatedAt) { dao.upsertNote(nn); n++ }
            } }
            arr("games").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i); dao.upsertGame(GameStatEntity(x.getString("gameId"), x.getInt("level"), x.getInt("best"), x.getInt("plays"), x.getLong("lastPlayed"))); n++ } }
            arr("tests").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i); dao.upsertTest(TestResultEntity(0, x.getString("kind"), x.getLong("takenAt"), x.getInt("score"), x.getInt("total"), x.getInt("seconds"), x.optString("weakJson", "[]"))); n++ } }
            arr("dayParts").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i); dao.upsertDayPart(DayPartEntity(x.getString("courseId"), x.getInt("day"), x.getString("part"), x.getLong("doneAt"))); n++ } }
        }
        val l = withContext(Dispatchers.IO) { readAll() }
        withContext(Dispatchers.Main.immediate) { apply(l) }
        return n
    }

    companion object {
        val INTERVALS = listOf(1L, 3L, 7L, 16L, 35L)
    }
}
