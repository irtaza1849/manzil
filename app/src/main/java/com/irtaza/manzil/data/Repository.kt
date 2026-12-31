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
import java.io.File
import java.util.TimeZone

/** Today as a day number, in the phone's time zone. */
fun todayNumber(now: Long = System.currentTimeMillis()): Long = (now + TimeZone.getDefault().getOffset(now)) / 86_400_000L

/** Reads the app's bundled content (assets/v3). */
class AssetSource(private val context: Context) : ContentSource {
    override val name = "bundled"
    override fun read(path: String): ByteArray? = runCatching { context.assets.open("v3/$path").use { it.readBytes() } }.getOrNull()
}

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
    val store = ContentStore(
        File(context.filesDir, "content-v3"), AssetSource(context), APP_VERSION,
        fetch = { url -> Http.getBytes(url) },
    )
    private var source: ContentSource = store.active()
    var catalog by mutableStateOf(loadCatalog())
        private set
    var contentVersion by mutableStateOf(store.activeVersion())
        private set
    private val lessonCache = HashMap<String, Lesson?>()
    private val packCache = HashMap<String, GamePack?>()

    private fun loadCatalog(): Catalog = Parse.catalog(JSONObject(String(source.read("catalog.json")!!)))

    fun packageVersion(): String = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""

    fun readContent(path: String): ByteArray? = source.read(path)

    val planner get() = Planner(catalog) { lesson(it) != null }

    fun lesson(id: String): Lesson? = synchronized(lessonCache) {
        lessonCache.getOrPut(id) { runCatching { Parse.lesson(JSONObject(String(source.read("lessons/$id.json")!!))) }.getOrNull() }
    }

    fun pack(game: String): GamePack? = synchronized(packCache) {
        packCache.getOrPut(game) { runCatching { Parse.pack(JSONObject(String(source.read("packs/$game.json")!!))) }.getOrNull() }
    }

    val colregs: JSONObject by lazy { runCatching { JSONObject(String(source.read("colregs.json")!!)) }.getOrDefault(JSONObject()) }

    val dictionary: Map<String, GlossaryWord> by lazy {
        runCatching { Parse.dictionary(JSONObject(String(source.read("dictionary.json")!!))) }.getOrDefault(emptyList())
            .associateBy { it.word.lowercase() }
    }

    /** Re-read content after a download. */
    fun reloadContent() {
        source = store.active()
        synchronized(lessonCache) { lessonCache.clear() }
        synchronized(packCache) { packCache.clear() }
        catalog = loadCatalog()
        contentVersion = store.activeVersion()
    }

    fun course(id: String): Course? = catalog.course(id) ?: subjectTrack(id)

    /** Every subject can be studied on its own as course "subject:<id>", made from the catalog. */
    private fun subjectTrack(id: String): Course? {
        if (!id.startsWith("subject:")) return null
        val s = catalog.subject(id.removePrefix("subject:")) ?: return null
        return Course(id, s.section, s.title, "Study this subject on its own", "ladder", listOf(s.id), emptyList(),
            maxOf(1, (s.lessonIds.size + 1) / 2), 2, DayPlan(15, 5, 5, 0), 0, 99)
    }

    fun lessonsForDay(course: Course, day: Int) = planner.lessonsForDay(course, day)

    // ---------- State ----------
    val progress = mutableStateMapOf<Pair<String, String>, ProgressEntity>()
    val enrollments = mutableStateListOf<EnrollmentEntity>()
    val reviews = mutableStateMapOf<Pair<String, Int>, ReviewEntity>()
    val notes = mutableStateMapOf<Pair<String, String>, NoteEntity>()
    val games = mutableStateMapOf<String, GameStatEntity>()
    val tests = mutableStateListOf<TestResultEntity>()
    val jobs = mutableStateListOf<HwJobEntity>()
    val dayParts = mutableStateMapOf<Triple<String, Int, String>, DayPartEntity>()
    val mistakes = mutableStateListOf<MistakeEntity>()
    var savedState: AppStateEntity? = null
        private set

    private class Loaded(
        val state: AppStateEntity?, val p: List<ProgressEntity>, val e: List<EnrollmentEntity>, val r: List<ReviewEntity>,
        val n: List<NoteEntity>, val g: List<GameStatEntity>, val t: List<TestResultEntity>, val j: List<HwJobEntity>,
        val d: List<DayPartEntity>, val m: List<MistakeEntity>,
    )

    private suspend fun readAll(): Loaded {
        val p = dao.allProgress()
        val e = dao.enrollments().toMutableList()
        // Version 0.1.0 had only the 150-day course and no enrollment table.
        if (e.isEmpty() && p.any { it.courseId == "c150" }) {
            val en = EnrollmentEntity("c150", p.minOf { it.updatedAt })
            dao.upsertEnrollment(en); e.add(en)
        }
        return Loaded(dao.state(), p, e, dao.reviews(), dao.notes(), dao.games(), dao.tests(), dao.jobs(), dao.dayParts(), dao.mistakes())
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
        mistakes.clear(); mistakes.addAll(l.m)
    }

    /** Small and fast: read once at start so the first screen is already filled in, with no loading screen. */
    fun loadAll() = apply(runBlocking(Dispatchers.IO) { readAll() })

    fun saveState(s: AppStateEntity) { savedState = s; writer.launch { dao.upsertState(s) } }

    // ---------- Courses ----------
    fun enroll(courseId: String) {
        if (enrollments.any { it.courseId == courseId }) return
        val e = EnrollmentEntity(courseId, System.currentTimeMillis())
        enrollments.add(e)
        writer.launch { dao.upsertEnrollment(e) }
    }

    fun leave(courseId: String) {
        val i = enrollments.indexOfFirst { it.courseId == courseId }
        if (i < 0) return
        val e = enrollments[i].copy(active = false)
        enrollments[i] = e
        writer.launch { dao.upsertEnrollment(e) }
    }

    fun rejoin(courseId: String) {
        val i = enrollments.indexOfFirst { it.courseId == courseId }
        if (i < 0) return enroll(courseId)
        val e = enrollments[i].copy(active = true)
        enrollments[i] = e
        writer.launch { dao.upsertEnrollment(e) }
    }

    fun activeCourses(section: String): List<Course> =
        enrollments.filter { it.active }.mapNotNull { course(it.courseId) }.filter { it.section == section }

    fun progressFor(courseId: String, lessonId: String) = progress[courseId to lessonId]
    fun lessonDoneAnywhere(lessonId: String) = progress.values.any { it.lessonId == lessonId && it.completed }

    fun saveProgress(p: ProgressEntity) {
        progress[p.courseId to p.lessonId] = p
        writer.launch { dao.upsert(p) }
    }

    fun dayComplete(course: Course, day: Int): Boolean {
        if (course.kind == "revision") return partDone(course.id, day, "revision")
        val ls = lessonsForDay(course, day)
        return ls.isNotEmpty() && ls.all { progressFor(course.id, it)?.completed == true }
    }

    fun daysTravelled(course: Course): Int = (1..course.days).count { dayComplete(course, it) }

    /** The first day that still has unfinished work. */
    fun currentDay(course: Course): Int = (1..course.days).firstOrNull { !dayComplete(course, it) } ?: course.days

    fun partDone(courseId: String, day: Int, part: String) = dayParts.containsKey(Triple(courseId, day, part))
    fun markPart(courseId: String, day: Int, part: String) {
        if (partDone(courseId, day, part)) return
        val d = DayPartEntity(courseId, day, part, System.currentTimeMillis())
        dayParts[Triple(courseId, day, part)] = d
        writer.launch { dao.upsertDayPart(d) }
    }

    // ---------- Revision ----------
    private fun card(r: ReviewEntity) = Scheduler.Card(r.stage, r.ease, r.dueDay, r.misses)

    /** A wrong answer in a lesson or test: the question comes back tomorrow, and goes into My Mistakes. */
    fun recordMiss(courseId: String, lessonId: String, qIndex: Int, chosen: String) {
        val l = lesson(lessonId) ?: return
        val q = l.quiz.getOrNull(qIndex) ?: return
        val old = reviews[lessonId to qIndex]
        val c = Scheduler.missed(old?.let(::card), todayNumber())
        val r = ReviewEntity(lessonId, qIndex, c.stage, c.due, c.misses, System.currentTimeMillis(), c.ease)
        reviews[lessonId to qIndex] = r
        val m = MistakeEntity(0, System.currentTimeMillis(), courseId, lessonId, q.q, chosen, q.options[q.answer], q.why)
        mistakes.add(0, m)
        writer.launch { dao.upsertReview(r); dao.addMistake(m) }
    }

    fun recordRevisionAnswer(lessonId: String, qIndex: Int, correct: Boolean, fast: Boolean, chosen: String) {
        val old = reviews[lessonId to qIndex] ?: return
        val next = Scheduler.reviewed(card(old), correct, fast, todayNumber())
        if (!correct) {
            val q = lesson(lessonId)?.quiz?.getOrNull(qIndex)
            if (q != null) {
                val m = MistakeEntity(0, System.currentTimeMillis(), "revision", lessonId, q.q, chosen, q.options[q.answer], q.why)
                mistakes.add(0, m)
                writer.launch { dao.addMistake(m) }
            }
        }
        if (next == null) {
            reviews.remove(lessonId to qIndex)
            writer.launch { dao.deleteReview(lessonId, qIndex) }
            return
        }
        val r = old.copy(stage = next.stage, dueDay = next.due, misses = next.misses, ease = next.ease, updatedAt = System.currentTimeMillis())
        reviews[lessonId to qIndex] = r
        writer.launch { dao.upsertReview(r) }
    }

    fun dueReviews(section: String? = null): List<ReviewEntity> {
        val today = todayNumber()
        val due = reviews.values.filter { r ->
            r.dueDay <= today && lesson(r.lessonId)?.quiz?.getOrNull(r.qIndex) != null &&
                (section == null || catalog.subjectOf(r.lessonId)?.section == section)
        }
        return Scheduler.order(due, { it.ease }, { it.lessonId })
    }

    // ---------- Notes ----------
    fun note(lessonId: String, kind: String): String = notes[lessonId to kind]?.text ?: ""
    fun saveNote(lessonId: String, kind: String, text: String) {
        val n = NoteEntity(lessonId, kind, text, System.currentTimeMillis())
        notes[lessonId to kind] = n
        writer.launch { dao.upsertNote(n) }
    }

    fun notesMarkdown(): String = buildString {
        appendLine("# My Manzil notes\n")
        notes.values.groupBy { it.lessonId }.forEach { (lid, ns) ->
            appendLine("## ${lesson(lid)?.title ?: lid}")
            ns.sortedBy { it.kind }.forEach { appendLine("### ${it.kind.replaceFirstChar(Char::uppercase)}\n${it.text}\n") }
        }
        if (mistakes.isNotEmpty()) {
            appendLine("## My mistakes")
            mistakes.forEach { appendLine("- ${it.question}\n  - My answer: ${it.chosen}\n  - Right answer: ${it.correct}${if (it.why.isNotBlank()) "\n  - Why: ${it.why}" else ""}") }
        }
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
        val o = JSONObject().put("app", "Manzil").put("format", 2).put("savedAt", System.currentTimeMillis())
        o.put("progress", JSONArray().apply {
            progress.values.forEach {
                put(JSONObject().put("courseId", it.courseId).put("lessonId", it.lessonId).put("stepIndex", it.stepIndex)
                    .put("questionIndex", it.questionIndex).put("stateJson", it.stateJson).put("completed", it.completed).put("updatedAt", it.updatedAt)
                    .put("moduleId", it.moduleId).put("scrollOffset", it.scrollOffset))
            }
        })
        o.put("enrollments", JSONArray().apply { enrollments.forEach { put(JSONObject().put("courseId", it.courseId).put("startedAt", it.startedAt).put("active", it.active)) } })
        o.put("reviews", JSONArray().apply {
            reviews.values.forEach { put(JSONObject().put("lessonId", it.lessonId).put("qIndex", it.qIndex).put("stage", it.stage).put("dueDay", it.dueDay).put("misses", it.misses).put("updatedAt", it.updatedAt).put("ease", it.ease)) }
        })
        o.put("notes", JSONArray().apply { notes.values.forEach { put(JSONObject().put("lessonId", it.lessonId).put("kind", it.kind).put("text", it.text).put("updatedAt", it.updatedAt)) } })
        o.put("games", JSONArray().apply { games.values.forEach { put(JSONObject().put("gameId", it.gameId).put("level", it.level).put("best", it.best).put("plays", it.plays).put("lastPlayed", it.lastPlayed)) } })
        o.put("tests", JSONArray().apply { tests.forEach { put(JSONObject().put("kind", it.kind).put("takenAt", it.takenAt).put("score", it.score).put("total", it.total).put("seconds", it.seconds).put("weakJson", it.weakJson)) } })
        o.put("dayParts", JSONArray().apply { dayParts.values.forEach { put(JSONObject().put("courseId", it.courseId).put("day", it.day).put("part", it.part).put("doneAt", it.doneAt)) } })
        o.put("mistakes", JSONArray().apply { mistakes.forEach { put(JSONObject().put("at", it.at).put("courseId", it.courseId).put("lessonId", it.lessonId).put("question", it.question).put("chosen", it.chosen).put("correct", it.correct).put("why", it.why)) } })
        return o.toString(1)
    }

    /** Merges a backup into this phone. Nothing is deleted; for the same item, the newer copy wins. Returns items merged. */
    suspend fun importBackup(text: String): Int {
        val o = JSONObject(text)
        require(o.optString("app") == "Manzil") { "This is not a Manzil backup file." }
        var n = 0
        withContext(writer.coroutineContext) {
            fun arr(k: String) = o.optJSONArray(k) ?: JSONArray()
            val oldProgress = dao.allProgress().associateBy { it.courseId to it.lessonId }
            arr("progress").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i)
                val p = ProgressEntity(x.getString("courseId"), x.getString("lessonId"), x.getInt("stepIndex"), x.getInt("questionIndex"),
                    x.getString("stateJson"), x.getBoolean("completed"), x.getLong("updatedAt"), x.optString("moduleId"), x.optInt("scrollOffset"))
                val old = oldProgress[p.courseId to p.lessonId]
                if (old == null || old.updatedAt < p.updatedAt) { dao.upsert(p); n++ }
            } }
            val oldEnrol = dao.enrollments().associateBy { it.courseId }
            arr("enrollments").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i)
                if (x.getString("courseId") !in oldEnrol) { dao.upsertEnrollment(EnrollmentEntity(x.getString("courseId"), x.getLong("startedAt"), x.optBoolean("active", true))); n++ }
            } }
            val oldRev = dao.reviews().associateBy { it.lessonId to it.qIndex }
            arr("reviews").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i)
                val r = ReviewEntity(x.getString("lessonId"), x.getInt("qIndex"), x.getInt("stage"), x.getLong("dueDay"), x.getInt("misses"), x.getLong("updatedAt"), x.optInt("ease", 250))
                val old = oldRev[r.lessonId to r.qIndex]
                if (old == null || old.updatedAt < r.updatedAt) { dao.upsertReview(r); n++ }
            } }
            val oldNotes = dao.notes().associateBy { it.lessonId to it.kind }
            arr("notes").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i)
                val nn = NoteEntity(x.getString("lessonId"), x.getString("kind"), x.getString("text"), x.getLong("updatedAt"))
                val old = oldNotes[nn.lessonId to nn.kind]
                if (old == null || old.updatedAt < nn.updatedAt) { dao.upsertNote(nn); n++ }
            } }
            val oldGames = dao.games().associateBy { it.gameId }
            arr("games").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i)
                val g = GameStatEntity(x.getString("gameId"), x.getInt("level"), x.getInt("best"), x.getInt("plays"), x.getLong("lastPlayed"))
                val old = oldGames[g.gameId]
                if (old == null || old.lastPlayed < g.lastPlayed) { dao.upsertGame(g); n++ }
            } }
            val oldTests = dao.tests().map { it.takenAt }.toSet()
            arr("tests").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i)
                if (x.getLong("takenAt") !in oldTests) { dao.upsertTest(TestResultEntity(0, x.getString("kind"), x.getLong("takenAt"), x.getInt("score"), x.getInt("total"), x.getInt("seconds"), x.optString("weakJson", "[]"))); n++ }
            } }
            arr("dayParts").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i); dao.upsertDayPart(DayPartEntity(x.getString("courseId"), x.getInt("day"), x.getString("part"), x.getLong("doneAt"))); n++ } }
            val oldMistakes = dao.mistakes().map { it.at to it.question }.toSet()
            arr("mistakes").let { a -> for (i in 0 until a.length()) { val x = a.getJSONObject(i)
                if ((x.getLong("at") to x.getString("question")) !in oldMistakes) {
                    dao.addMistake(MistakeEntity(0, x.getLong("at"), x.optString("courseId"), x.optString("lessonId"), x.getString("question"), x.optString("chosen"), x.optString("correct"), x.optString("why"))); n++
                }
            } }
        }
        val l = withContext(Dispatchers.IO) { readAll() }
        withContext(Dispatchers.Main.immediate) { apply(l) }
        return n
    }

    companion object {
        /** Must match versionCode in app/build.gradle.kts; content needing a newer app waits. */
        const val APP_VERSION = 3
    }
}
