package com.irtaza.manzil.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class CourseDay(val day: Int, val lessonId: String?)

data class Course(
    val id: String,
    val title: String,
    val subtitle: String,
    val days: Int,
    val lessons: List<CourseDay>,
) {
    fun lessonForDay(day: Int): String? = lessons.firstOrNull { it.day == day }?.lessonId
}

data class TimelineItem(val year: String, val text: String)
data class Question(val q: String, val options: List<String>, val answer: Int, val explain: String)
data class Source(val title: String, val url: String, val note: String)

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
    data class Sources(override val title: String, val items: List<Source>) : Step
}

data class Lesson(
    val id: String,
    val title: String,
    val subject: String,
    val minutes: Int,
    val review: String,
    val steps: List<Step>,
)

/** Reads courses and lessons from the JSON files in /content (packed into the app as assets). */
object ContentLoader {
    private fun read(context: Context, path: String): JSONObject =
        JSONObject(context.assets.open(path).bufferedReader().use { it.readText() })

    fun course(context: Context, id: String): Course {
        val o = read(context, "courses/$id.json")
        val days = o.getJSONArray("lessons").objects().map {
            CourseDay(it.getInt("day"), it.optString("lessonId").ifEmpty { null })
        }
        return Course(o.getString("id"), o.getString("title"), o.optString("subtitle"), o.getInt("days"), days)
    }

    fun lesson(context: Context, id: String): Lesson {
        val o = read(context, "lessons/$id.json")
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
                    Question(it.getString("q"), it.getJSONArray("options").strings(), it.getInt("answer"), it.optString("explain"))
                })
                "summary" -> Step.Summary(title, s.getJSONArray("points").strings())
                "sources" -> Step.Sources(title, s.getJSONArray("items").objects().map {
                    Source(it.getString("title"), it.optString("url"), it.optString("note"))
                })
                else -> Step.Text("idea", title, s.optString("body", "Unknown step type: $type"))
            }
        }
        return Lesson(o.getString("id"), o.getString("title"), o.optString("subject"), o.optInt("minutes"), o.optString("review"), steps)
    }

    private fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }
    private fun JSONArray.strings(): List<String> = List(length()) { getString(it) }
}
