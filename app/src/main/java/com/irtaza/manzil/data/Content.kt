package com.irtaza.manzil.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Minutes for each part of a day. */
data class DayPlan(val lessons: Int, val revision: Int, val games: Int, val news: Int) {
    val total: Int get() = lessons + revision + games + news
}

data class Course(
    val id: String,
    val title: String,
    val subtitle: String,
    val days: Int,
    val lessonsPerDay: Int,
    val plan: DayPlan,
    val writingEvery: Int,
    val order: Int,
)

data class LessonInfo(val id: String, val title: String, val subject: String, val minutes: Int)

data class ContentIndex(val version: Int, val courses: List<String>, val syllabus: List<String>, val lessons: List<LessonInfo>)

data class TimelineItem(val year: String, val text: String)
data class Question(val q: String, val options: List<String>, val answer: Int, val explain: String)
data class Source(val title: String, val url: String, val note: String)
data class GlossaryWord(val word: String, val urdu: String, val meaning: String)
data class VocabWord(val word: String, val meaning: String, val urdu: String)

sealed interface Step {
    val title: String

    /** goal, idea and example steps: a heading and some text. */
    data class Text(val kind: String, override val title: String, val body: String) : Step
    data class Recall(override val title: String, val prompt: String, val answer: String) : Step
    data class Timeline(override val title: String, val items: List<TimelineItem>) : Step
    /** [items] are stored in the correct order; the screen shuffles them. */
    data class Order(override val title: String, val prompt: String, val items: List<String>) : Step
    data class Quiz(override val title: String, val questions: List<Question>) : Step
    data class Summary(override val title: String, val points: List<String>) : Step
    data class Deeper(override val title: String, val body: String, val cssQuestion: String) : Step
    data class Sources(override val title: String, val items: List<Source>) : Step
}

data class Lesson(
    val id: String,
    val title: String,
    val subject: String,
    val minutes: Int,
    val review: String,
    val glossary: List<GlossaryWord>,
    val steps: List<Step>,
) {
    val quiz: Step.Quiz? get() = steps.firstOrNull { it is Step.Quiz } as Step.Quiz?
    val quizStepIndex: Int get() = steps.indexOfFirst { it is Step.Quiz }
}

/**
 * Reads courses and lessons. Downloaded files (in filesDir/content) win over the copies packed in the app,
 * so new lessons arrive without an app update. Lessons live in /content as JSON, separate from the code.
 */
object ContentLoader {
    fun downloadedDir(context: Context) = File(context.filesDir, "content")

    private fun readText(context: Context, path: String): String {
        val f = File(downloadedDir(context), path)
        if (f.isFile) runCatching { return f.readText() }
        return context.assets.open(path).bufferedReader().use { it.readText() }
    }

    fun exists(context: Context, path: String): Boolean =
        File(downloadedDir(context), path).isFile || runCatching { context.assets.open(path).close(); true }.getOrDefault(false)

    fun index(context: Context): ContentIndex = parseIndex(JSONObject(readText(context, "index.json")))

    fun parseIndex(o: JSONObject) = ContentIndex(
        version = o.optInt("version"),
        courses = o.getJSONArray("courses").strings(),
        syllabus = o.getJSONArray("syllabus").strings(),
        lessons = o.getJSONArray("lessons").objects().map { LessonInfo(it.getString("id"), it.getString("title"), it.optString("subject"), it.optInt("minutes", 7)) },
    )

    fun course(context: Context, id: String): Course {
        val o = JSONObject(readText(context, "courses/$id.json"))
        val p = o.getJSONObject("plan")
        return Course(
            o.getString("id"), o.getString("title"), o.optString("subtitle"), o.getInt("days"), o.getInt("lessonsPerDay"),
            DayPlan(p.optInt("lessons"), p.optInt("revision"), p.optInt("games"), p.optInt("news")),
            o.optInt("writingEvery", 7), o.optInt("order", 99),
        )
    }

    fun vocab(context: Context): List<VocabWord> = runCatching {
        JSONObject(readText(context, "vocab.json")).getJSONArray("words").objects().map {
            VocabWord(it.getString("word").uppercase(), it.optString("meaning"), it.optString("urdu"))
        }
    }.getOrDefault(emptyList())

    fun lesson(context: Context, id: String): Lesson = parseLesson(JSONObject(readText(context, "lessons/$id.json")))

    /** Throws if the JSON is not a valid lesson. Also used to check downloads before saving them. */
    fun parseLesson(o: JSONObject): Lesson {
        val steps = o.getJSONArray("steps").objects().map { s ->
            val title = s.optString("title")
            when (val type = s.getString("type")) {
                "goal", "idea", "example" -> Step.Text(type, title, s.getString("body"))
                "recall" -> Step.Recall(title, s.getString("prompt"), s.getString("answer"))
                "timeline" -> Step.Timeline(title, s.getJSONArray("items").objects().map {
                    TimelineItem(it.getString("year"), it.getString("text"))
                })
                "order" -> Step.Order(title, s.optString("prompt"), s.getJSONArray("items").strings())
                "quiz" -> Step.Quiz(title, s.getJSONArray("questions").objects().map {
                    val opts = it.getJSONArray("options").strings()
                    val ans = it.getInt("answer")
                    require(ans in opts.indices) { "Answer out of range" }
                    Question(it.getString("q"), opts, ans, it.optString("explain"))
                })
                "summary" -> Step.Summary(title, s.getJSONArray("points").strings())
                "deeper" -> Step.Deeper(title, s.optString("body"), s.optString("cssQuestion"))
                "sources" -> Step.Sources(title, s.getJSONArray("items").objects().map {
                    Source(it.getString("title"), it.optString("url"), it.optString("note"))
                })
                else -> Step.Text("idea", title, s.optString("body", "Unknown step type: $type"))
            }
        }
        require(steps.isNotEmpty()) { "Lesson has no steps" }
        val glossary = o.optJSONArray("glossary")?.objects()?.map {
            GlossaryWord(it.getString("word"), it.optString("urdu"), it.optString("meaning"))
        } ?: emptyList()
        return Lesson(o.getString("id"), o.getString("title"), o.optString("subject"), o.optInt("minutes", 7), o.optString("review"), glossary, steps)
    }

    fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }
    fun JSONArray.strings(): List<String> = List(length()) { getString(it) }
}
