package com.irtaza.manzil.data

import org.json.JSONArray
import org.json.JSONObject

/*
 * Content format v3, written by Manzil Studio (see pc-app/manzil_studio/schemas.py).
 * Sections, subjects, levels, courses, lessons and game packs are all data:
 * a new subject or course appears on the phone without any code change.
 */

data class Section(val id: String, val title: String, val urdu: String, val summary: String, val order: Int, val accent: String)
data class Level(val id: String, val title: String, val order: Int)
data class Module(val id: String, val title: String, val level: String, val lessons: List<String>)
data class Subject(
    val id: String, val section: String, val title: String, val urdu: String, val summary: String, val group: String,
    val levels: List<String>, val priority: Int, val enabled: Boolean, val disclaimer: String, val modules: List<Module>,
) {
    val lessonIds: List<String> get() = modules.flatMap { it.lessons }
}

data class DayPlan(val lessons: Int, val revision: Int, val games: Int, val news: Int) {
    val total get() = lessons + revision + games + news
}

data class Course(
    val id: String, val section: String, val title: String, val subtitle: String,
    /** fixed, revision, cycle or ladder (see Planner) */
    val kind: String, val subjects: List<String>, val levels: List<String>,
    val days: Int, val lessonsPerDay: Int, val plan: DayPlan, val writingEvery: Int, val order: Int,
)

data class Catalog(val sections: List<Section>, val levels: List<Level>, val subjects: List<Subject>, val courses: List<Course>) {
    private val subjectById = subjects.associateBy { it.id }
    private val courseById = courses.associateBy { it.id }
    private val lessonSubject: Map<String, Subject> = buildMap { subjects.forEach { s -> s.lessonIds.forEach { put(it, s) } } }
    private val lessonModule: Map<String, Module> = buildMap { subjects.forEach { s -> s.modules.forEach { m -> m.lessons.forEach { put(it, m) } } } }

    fun subject(id: String) = subjectById[id]
    fun course(id: String) = courseById[id]
    fun section(id: String) = sections.firstOrNull { it.id == id }
    fun subjectOf(lessonId: String) = lessonSubject[lessonId]
    fun moduleOf(lessonId: String) = lessonModule[lessonId]
    fun levelOrder(id: String) = levels.firstOrNull { it.id == id }?.order ?: 9
    fun subjectsIn(section: String) = subjects.filter { it.section == section && it.enabled }.sortedWith(compareBy({ it.priority }, { it.title }))
    fun coursesIn(section: String) = courses.filter { it.section == section }.sortedBy { it.order }
    val allLessonIds: Set<String> get() = lessonSubject.keys
}

// ---------------------------------------------------------------- lessons
data class Figure(
    /** image, colregs, dayshape, signal, table, chart, timeline */
    val kind: String, val caption: String, val image: String, val credit: String, val licence: String,
    val sourceUrl: String, val spec: JSONObject,
)

data class Visual(val layout: String, val figures: List<Figure>)
data class GlossaryWord(val word: String, val urdu: String, val roman: String, val meaning: String, val context: String)
data class Question(val q: String, val options: List<String>, val answer: Int, val why: String)
data class Recall(val prompt: String, val answer: String)
data class Activity(
    /** order, match, label, gap or fix */
    val kind: String, val prompt: String, val items: List<String>, val pairs: List<String>,
    val text: String, val answers: List<String>, val figure: Figure?,
)
data class SourceRef(val id: String, val title: String, val url: String)

data class Lesson(
    val id: String, val subject: String, val module: String, val level: String, val title: String, val minutes: Int,
    val goal: String, val recall: List<Recall>, val idea: String, val visual: Visual, val activity: Activity,
    val example: String, val quiz: List<Question>, val summary: List<String>, val sources: List<SourceRef>,
    val deeper: String, val examQuestion: String, val glossary: List<GlossaryWord>, val disclaimer: String, val updated: String,
) {
    companion object {
        /** The nine fixed steps, always in this order. */
        val STEPS = listOf("Goal", "Quick recall", "One big idea", "Picture", "Activity", "Pakistani example", "Quiz", "Summary", "Sources")
    }
}

// ---------------------------------------------------------------- games
data class GameItem(
    val id: String, val level: Int, val prompt: String, val answer: String, val options: List<String>,
    val order: List<String>, val data: JSONObject, val lesson: String, val source: String,
)
data class GamePack(val game: String, val section: String, val title: String, val maxLevel: Int, val items: List<GameItem>)

data class NewsItem(
    val title: String, val summary: String, val why: String, val terms: List<String>,
    val question: String, val source: String, val link: String, val date: String,
)
data class NewsDay(val date: String, val national: List<NewsItem>, val international: List<NewsItem>)

data class ManifestFile(val path: String, val sha256: String, val size: Long)
data class Manifest(val version: Int, val minAppVersion: Int, val created: String, val files: List<ManifestFile>)

// ---------------------------------------------------------------- parsing
object Parse {
    private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else List(length()) { optString(it) }
    private inline fun <T> JSONArray?.objs(f: (JSONObject) -> T): List<T> = if (this == null) emptyList() else List(length()) { f(getJSONObject(it)) }

    fun catalog(o: JSONObject): Catalog {
        val sections = o.getJSONArray("sections").objs {
            Section(it.getString("id"), it.getString("title"), it.optString("urdu"), it.optString("summary"), it.optInt("order"), it.optString("accent", "#144D36"))
        }.sortedBy { it.order }
        val levels = o.getJSONArray("levels").objs { Level(it.getString("id"), it.getString("title"), it.optInt("order")) }.sortedBy { it.order }
        val subjects = o.getJSONArray("subjects").objs { s ->
            Subject(
                s.getString("id"), s.getString("section"), s.getString("title"), s.optString("urdu"), s.optString("summary"), s.optString("group"),
                s.optJSONArray("levels").strings(), s.optInt("priority", 5), s.optBoolean("enabled", true), s.optString("disclaimer"),
                s.optJSONArray("modules").objs { m -> Module(m.getString("id"), m.getString("title"), m.getString("level"), m.optJSONArray("lessons").strings()) },
            )
        }
        val courses = o.getJSONArray("courses").objs { c ->
            val p = c.optJSONObject("plan") ?: JSONObject()
            Course(
                c.getString("id"), c.getString("section"), c.getString("title"), c.optString("subtitle"), c.optString("kind", "fixed"),
                c.optJSONArray("subjects").strings(), c.optJSONArray("levels").strings(), c.getInt("days"), c.optInt("lessonsPerDay", 2),
                DayPlan(p.optInt("lessons", 35), p.optInt("revision", 10), p.optInt("games", 10), p.optInt("news", 5)),
                c.optInt("writingEvery", 0), c.optInt("order", 0),
            )
        }
        require(sections.isNotEmpty()) { "catalog has no sections" }
        return Catalog(sections, levels, subjects, courses)
    }

    fun figure(f: JSONObject) = Figure(
        f.getString("kind"), f.optString("caption"), f.optString("image"), f.optString("credit"), f.optString("licence"),
        f.optString("sourceUrl"), f.optJSONObject("spec") ?: JSONObject(),
    )

    fun lesson(o: JSONObject): Lesson {
        val v = o.getJSONObject("visual")
        val a = o.getJSONObject("activity")
        val quiz = o.getJSONArray("quiz").objs { q ->
            val opts = q.getJSONArray("options").strings()
            val ans = q.getInt("answer")
            require(ans in opts.indices) { "quiz answer out of range" }
            Question(q.getString("q"), opts, ans, q.optString("why"))
        }
        return Lesson(
            o.getString("id"), o.getString("subject"), o.optString("module"), o.optString("level", "basic"), o.getString("title"),
            o.optInt("minutes", 6), o.getString("goal"),
            o.getJSONArray("recall").objs { Recall(it.getString("prompt"), it.getString("answer")) },
            o.getString("idea"), Visual(v.optString("layout", "carousel"), v.getJSONArray("figures").objs(::figure)),
            Activity(
                a.getString("kind"), a.optString("prompt"), a.optJSONArray("items").strings(), a.optJSONArray("pairs").strings(),
                a.optString("text"), a.optJSONArray("answers").strings(), a.optJSONObject("figure")?.let(::figure),
            ),
            o.getString("example"), quiz, o.getJSONArray("summary").strings(),
            o.getJSONArray("sources").objs { SourceRef(it.getString("id"), it.optString("title"), it.optString("url")) },
            o.optString("deeper"), o.optString("examQuestion"),
            o.optJSONArray("glossary").objs { GlossaryWord(it.getString("word"), it.optString("urdu"), it.optString("roman"), it.optString("meaning"), it.optString("context")) },
            o.optString("disclaimer"), o.optString("updated"),
        )
    }

    fun pack(o: JSONObject) = GamePack(
        o.getString("game"), o.optString("section", "all"), o.optString("title"), o.optInt("maxLevel", 10),
        o.getJSONArray("items").objs { i ->
            GameItem(
                i.getString("id"), i.optInt("level", 1), i.optString("prompt"), i.optString("answer"), i.optJSONArray("options").strings(),
                i.optJSONArray("order").strings(), i.optJSONObject("data") ?: JSONObject(), i.optString("lesson"), i.optString("source"),
            )
        },
    )

    fun dictionary(o: JSONObject): List<GlossaryWord> = o.optJSONArray("words").objs {
        GlossaryWord(it.getString("word"), it.optString("urdu"), it.optString("roman"), it.optString("meaning"), it.optString("context"))
    }

    fun manifest(o: JSONObject) = Manifest(
        o.getInt("version"), o.optInt("minAppVersion", 1), o.optString("created"),
        o.getJSONArray("files").objs { ManifestFile(it.getString("path"), it.getString("sha256"), it.getLong("size")) },
    )

    fun news(o: JSONObject): NewsDay {
        fun items(a: JSONArray?) = a.objs { x ->
            NewsItem(x.getString("title"), x.optString("summary"), x.optString("why"), x.optJSONArray("terms").strings(),
                x.optString("question"), x.optString("source"), x.optString("link"), x.optString("date"))
        }
        return NewsDay(o.getString("date"), items(o.optJSONArray("national")), items(o.optJSONArray("international")))
    }
}
