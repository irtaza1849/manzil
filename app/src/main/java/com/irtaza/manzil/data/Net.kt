package com.irtaza.manzil.data

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class HttpError(val code: Int, message: String) : IOException(message)

object Http {
    fun get(url: String, timeoutMs: Int = 20_000): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeoutMs
        c.readTimeout = timeoutMs
        c.setRequestProperty("User-Agent", "Manzil-Android")
        try {
            val code = c.responseCode
            if (code !in 200..299) throw HttpError(code, "HTTP $code")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    fun postJson(url: String, body: String, headers: Map<String, String>, timeoutMs: Int = 90_000): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 20_000
        c.readTimeout = timeoutMs
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        try {
            c.outputStream.use { it.write(body.toByteArray()) }
            val code = c.responseCode
            if (code !in 200..299) {
                val err = runCatching { c.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
                // Google sends {"error": {"message": "..."}}; keep just the message.
                val msg = runCatching { JSONObject(err).getJSONObject("error").getString("message") }.getOrNull() ?: err.take(200)
                throw HttpError(code, msg)
            }
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}

/**
 * Talks to the Gemini API with the user's own key. Easy to replace: only this object knows the API.
 * Free-tier content may be used and reviewed by Google; the app tells the user so.
 */
class Gemini(private val key: String, private val model: String) {
    private fun endpoint() = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"

    private fun call(parts: JSONArray, json: Boolean): String {
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", JSONObject().apply {
                put("temperature", 0.2)
                if (json) put("responseMimeType", "application/json")
            })
        val res = JSONObject(Http.postJson(endpoint(), body.toString(), mapOf("x-goog-api-key" to key)))
        val cand = res.optJSONArray("candidates")?.optJSONObject(0) ?: throw IOException("No answer from Gemini")
        val outParts = cand.optJSONObject("content")?.optJSONArray("parts") ?: throw IOException("Empty answer from Gemini")
        return buildString { for (i in 0 until outParts.length()) append(outParts.getJSONObject(i).optString("text")) }.trim()
    }

    /** Step 2 of the handwriting check: type the words exactly as written, without fixing mistakes. */
    fun ocr(jpeg: ByteArray): String {
        val parts = JSONArray()
            .put(JSONObject().put("text", OCR_PROMPT))
            .put(JSONObject().put("inlineData", JSONObject().put("mimeType", "image/jpeg").put("data", Base64.encodeToString(jpeg, Base64.NO_WRAP))))
        return call(parts, json = false)
    }

    /** Step 4: check grammar, spelling, structure, argument and facts; return JSON. */
    fun mark(prompt: String, text: String): JSONObject {
        val p = MARK_PROMPT.replace("{PROMPT}", prompt.ifBlank { "(free writing)" }).replace("{TEXT}", text)
        val raw = call(JSONArray().put(JSONObject().put("text", p)), json = true)
        return JSONObject(raw.removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
    }

    companion object {
        const val OCR_PROMPT = "Transcribe the handwriting in this photo exactly as written. Keep every spelling and grammar mistake. " +
            "Do not correct, add or remove anything. Keep line breaks between paragraphs. If a word cannot be read, write [?]. Return only the text."
        const val MARK_PROMPT = """You are a strict but encouraging CSS (Pakistan civil service exam) English examiner.
Task given to the student: {PROMPT}
Student's answer (typed from their handwriting; do not penalise [?] marks):
<<<
{TEXT}
>>>
Return JSON only, with these keys:
"grammar": list of {"wrong": "...", "right": "...", "why": "..."},
"spelling": list of {"wrong": "...", "right": "..."},
"structure": short paragraph,
"argument": short paragraph,
"facts": list of statements that may be wrong or need a source (say "Needs review" if unsure),
"suggestions": list of 3 to 5 short actions,
"score": number, "outOf": number (use 20 for a paragraph, 100 for an essay),
"summary": one encouraging sentence.
Do not invent facts. If unsure about a fact, put it in "facts" with "Needs review"."""
    }
}

/** Downloads new lessons and the daily news from the public GitHub repository. */
object Sync {
    const val BASE = "https://raw.githubusercontent.com/irtaza1849/manzil/main"

    /** Returns the number of new or updated files saved. Every file is checked before it is saved. */
    fun content(context: Context): Int {
        val dir = ContentLoader.downloadedDir(context)
        val indexText = Http.get("$BASE/content/index.json")
        val index = ContentLoader.parseIndex(JSONObject(indexText))
        val local = runCatching { ContentLoader.index(context) }.getOrNull()
        var saved = 0
        val known = local?.lessons?.map { it.id }?.toSet() ?: emptySet()
        for (info in index.lessons) {
            val path = "lessons/${info.id}.json"
            if (info.id in known && ContentLoader.exists(context, path) && (local?.version ?: 0) >= index.version) continue
            val text = runCatching { Http.get("$BASE/content/$path") }.getOrNull() ?: continue
            if (runCatching { ContentLoader.parseLesson(JSONObject(text)) }.isFailure) continue
            File(dir, path).apply { parentFile?.mkdirs() }.writeText(text); saved++
        }
        for (c in index.courses) {
            val text = runCatching { Http.get("$BASE/content/courses/$c.json") }.getOrNull() ?: continue
            if (runCatching { JSONObject(text).getInt("days") }.isFailure) continue
            File(dir, "courses/$c.json").apply { parentFile?.mkdirs() }.writeText(text)
        }
        runCatching { Http.get("$BASE/content/vocab.json") }.getOrNull()?.let { t ->
            if (runCatching { JSONObject(t).getJSONArray("words") }.isSuccess) File(dir, "vocab.json").writeText(t)
        }
        // Save the index last, so a half-finished download never points at missing lessons.
        File(dir, "index.json").apply { parentFile?.mkdirs() }.writeText(indexText)
        return saved
    }

    fun newsFile(context: Context) = File(context.filesDir, "news/latest.json")

    /** False when there is no news file yet (the daily job has not run). */
    fun news(context: Context): Boolean {
        val text = try { Http.get("$BASE/news/latest.json") } catch (e: HttpError) { if (e.code == 404) return false else throw e }
        News.parse(JSONObject(text)) // throws if bad
        newsFile(context).apply { parentFile?.mkdirs() }.writeText(text)
        return true
    }
}

data class NewsItem(
    val title: String, val summary: String, val why: String, val terms: List<String>,
    val question: String, val source: String, val link: String, val date: String,
)

data class NewsDay(val date: String, val national: List<NewsItem>, val international: List<NewsItem>)

object News {
    fun parse(o: JSONObject): NewsDay {
        fun items(a: JSONArray?): List<NewsItem> = if (a == null) emptyList() else List(a.length()) { i ->
            val x = a.getJSONObject(i)
            NewsItem(
                x.getString("title"), x.optString("summary"), x.optString("why"),
                x.optJSONArray("terms")?.let { t -> List(t.length()) { t.getString(it) } } ?: emptyList(),
                x.optString("question"), x.optString("source"), x.optString("link"), x.optString("date"),
            )
        }
        return NewsDay(o.getString("date"), items(o.optJSONArray("national")), items(o.optJSONArray("international")))
    }

    fun load(context: Context): NewsDay? = runCatching {
        parse(JSONObject(Sync.newsFile(context).readText()))
    }.getOrNull()
}
