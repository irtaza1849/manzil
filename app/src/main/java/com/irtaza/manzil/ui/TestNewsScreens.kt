package com.irtaza.manzil.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import com.irtaza.manzil.AppController
import com.irtaza.manzil.data.News
import com.irtaza.manzil.data.NewsItem
import com.irtaza.manzil.data.Question
import com.irtaza.manzil.data.TestResultEntity
import com.irtaza.manzil.ui.theme.Brand
import com.irtaza.manzil.ui.theme.LocalSpacing
import com.irtaza.manzil.work.SyncWorker
import kotlinx.coroutines.delay
import org.json.JSONArray
import java.text.DateFormat
import java.util.Date

private data class TestQ(val lessonId: String, val topic: String, val qIndex: Int, val q: Question)

/** What a test covers and how long it may take. scope: null (choose), "topic:<subject>", "course:<course>:<day>". */
private data class TestPlan(val kind: String, val title: String, val ids: List<String>, val count: Int, val limitSec: Int, val courseId: String?, val day: Int)

private fun plans(app: AppController, scope: String?): List<TestPlan> {
    val repo = app.repo
    val done = repo.progress.values.filter { it.completed }.map { it.lessonId }.distinct()
    return when {
        scope?.startsWith("topic:") == true -> {
            val s = repo.catalog.subject(scope.removePrefix("topic:"))
            val ids = s?.lessonIds?.filter { it in done }.orEmpty().ifEmpty { s?.lessonIds.orEmpty() }
            listOf(TestPlan("topic", "${s?.title ?: "Topic"} test", ids, 15, 0, null, 0))
        }
        scope?.startsWith("course:") == true -> {
            val parts = scope.split(":")
            val course = repo.course(parts[1])
            val day = parts.getOrNull(2)?.toIntOrNull() ?: 1
            val ids = course?.let { repo.planner.lessonsSoFar(it, day) }.orEmpty().filter { repo.lesson(it) != null }
            val mock = course?.kind == "revision"
            listOf(TestPlan(if (mock) "mock" else "weekly", if (mock) "Timed mock" else "Weekly test",
                if (mock) ids else ids.takeLast(course?.lessonsPerDay?.times(7) ?: 20), if (mock) 30 else 20, if (mock) 30 * 60 else 0, course?.id, day))
        }
        else -> {
            val section = repo.settings.section
            val mine = done.filter { repo.catalog.subjectOf(it)?.section == section }
            val pool = mine.ifEmpty { repo.catalog.subjectsIn(section).flatMap { it.lessonIds } }
            listOf(
                TestPlan("mixed", "Quick mixed test", pool, 15, 0, null, 0),
                TestPlan("mock", "Timed mock (30 questions, 30 minutes)", pool, 30, 30 * 60, null, 0),
            )
        }
    }
}

/** Exam mode: answers are shown at the end, with time per question, weak topics and the next step. */
@Composable
fun TestScreen(app: AppController, scope: String?) {
    val repo = app.repo
    val sp = LocalSpacing.current
    val options = remember(scope) { plans(app, scope) }
    var plan by remember { mutableStateOf<TestPlan?>(if (options.size == 1) options.first() else null) }
    val questions = remember(plan) {
        plan?.let { p ->
            p.ids.mapNotNull { repo.lesson(it) }.flatMap { l ->
                val topic = repo.catalog.moduleOf(l.id)?.title ?: repo.catalog.subjectOf(l.id)?.title ?: "General"
                l.quiz.mapIndexed { i, q -> TestQ(l.id, topic, i, q) }
            }.shuffled().take(p.count)
        } ?: emptyList()
    }
    var started by remember { mutableStateOf(false) }
    var i by remember { mutableIntStateOf(0) }
    val answers = remember { mutableStateListOf<Int>() }
    val times = remember { mutableStateListOf<Int>() }
    var seconds by remember { mutableIntStateOf(0) }
    var qStart by remember { mutableIntStateOf(0) }
    var finished by remember { mutableStateOf(false) }

    fun finish() {
        if (finished) return
        finished = true
        val p = plan ?: return
        val right = questions.indices.count { answers.getOrNull(it) == questions[it].q.answer }
        questions.forEachIndexed { k, q ->
            val a = answers.getOrNull(k) ?: -1
            if (a != q.q.answer) repo.recordMiss(p.courseId ?: "test", q.lessonId, q.qIndex, if (a >= 0) q.q.options[a] else "(no answer)")
        }
        val weak = weakTopics(questions, answers)
        repo.saveTest(TestResultEntity(0, p.kind, System.currentTimeMillis(), right, questions.size, seconds, JSONArray(weak).toString()))
        if (p.courseId != null) repo.markPart(p.courseId, p.day, "test")
    }

    LaunchedEffect(started, finished) {
        while (started && !finished) {
            delay(1000); seconds++
            val limit = plan?.limitSec ?: 0
            if (limit > 0 && seconds >= limit) finish()
        }
    }

    Page(app, plan?.title ?: "Tests") {
        val p = plan
        if (p == null) {
            Text("Choose a test", style = MaterialTheme.typography.headlineSmall)
            options.forEach { o -> MenuCard(o.title, if (o.limitSec > 0) "Timed, like the exam" else "Answers at the end", "Start") { plan = o } }
            repo.catalog.subjectsIn(repo.settings.section).filter { s -> s.lessonIds.any { repo.lesson(it) != null } }.forEach { s ->
                MenuCard("${s.title} test", "Questions from this subject") { app.open(com.irtaza.manzil.Screen.Test("topic:${s.id}")) }
            }
            PastResults(app)
            return@Page
        }
        if (!started) {
            Text(p.title, style = MaterialTheme.typography.headlineSmall)
            Text("${questions.size} questions" + (if (p.limitSec > 0) " in ${p.limitSec / 60} minutes" else "") +
                ". Like the real exam, you see the answers at the end. Questions are written for Manzil, not taken from past papers.",
                style = MaterialTheme.typography.bodyLarge)
            if (questions.isEmpty()) { Text("No questions yet. Finish some lessons first."); return@Page }
            Button(onClick = { started = true; qStart = 0 }, modifier = Modifier.fillMaxWidth().heightIn(min = sp.minTouch)) { Text("Start test") }
            PastResults(app)
            return@Page
        }
        if (finished) {
            val right = questions.indices.count { answers.getOrNull(it) == questions[it].q.answer }
            val weak = weakTopics(questions, answers)
            val answered = answers.size.coerceAtLeast(1)
            Text("$right of ${questions.size}", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
            Text("Accuracy ${right * 100 / questions.size.coerceAtLeast(1)}% · ${seconds / 60} min ${seconds % 60} s · about ${times.sum() / answered} s a question",
                style = MaterialTheme.typography.titleMedium)
            if (answers.size < questions.size) Text("Time ran out after ${answers.size} questions.", style = MaterialTheme.typography.bodyMedium)
            questions.indices.groupBy { questions[it].topic }.forEach { (topic, idx) ->
                Text("$topic: ${idx.count { answers.getOrNull(it) == questions[it].q.answer }} of ${idx.size}", style = MaterialTheme.typography.bodyMedium)
            }
            Panel {
                Text("Next step", style = MaterialTheme.typography.titleMedium)
                Text(if (weak.isEmpty()) "Strong result. Keep going with your daily lessons."
                    else "Revise ${weak.joinToString(", ")}. Every question you missed is now in Revision and in My mistakes.",
                    style = MaterialTheme.typography.bodyMedium)
            }
            Text("Answers", style = MaterialTheme.typography.titleMedium)
            questions.forEachIndexed { k, tq ->
                val ok = answers.getOrNull(k) == tq.q.answer
                Text("${k + 1}. ${tq.q.q}", style = MaterialTheme.typography.bodyLarge)
                Text((if (ok) "✓ " else "✕ ") + "Answer: ${tq.q.options[tq.q.answer]}" + (times.getOrNull(k)?.let { " · $it s" } ?: ""),
                    style = MaterialTheme.typography.bodyMedium, color = if (ok) Brand.Correct else Brand.Wrong)
                if (!ok && tq.q.why.isNotBlank()) Text(tq.q.why, style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = { app.back() }, modifier = Modifier.fillMaxWidth().heightIn(min = sp.minTouch)) { Text("Done") }
            return@Page
        }
        val tq = questions[i]
        val left = if (p.limitSec > 0) p.limitSec - seconds else seconds
        Text("Question ${i + 1} of ${questions.size} · " + (if (p.limitSec > 0) "time left " else "") + "${left / 60}:%02d".format(left % 60),
            style = MaterialTheme.typography.labelLarge, color = if (p.limitSec > 0 && left < 120) Brand.Wrong else MaterialTheme.colorScheme.primary)
        Text(tq.topic, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        QuestionBlock(tq.q, answers.getOrNull(i) ?: -1, showFeedback = false) { c ->
            if (answers.size == i) { answers.add(c); times.add(seconds - qStart) }
        }
        if (answers.size > i) {
            Button(onClick = { if (i == questions.lastIndex) finish() else { i++; qStart = seconds } },
                modifier = Modifier.fillMaxWidth().heightIn(min = sp.minTouch)) { Text(if (i == questions.lastIndex) "Finish test" else "Next") }
        }
    }
}

private fun weakTopics(qs: List<TestQ>, answers: List<Int>): List<String> =
    qs.indices.groupBy { qs[it].topic }.filter { (_, idx) -> idx.count { answers.getOrNull(it) == qs[it].q.answer } * 10 < idx.size * 6 }.keys.toList()

@Composable
private fun PastResults(app: AppController) {
    val tests = app.repo.tests
    if (tests.isEmpty()) return
    Text("Past results", style = MaterialTheme.typography.titleMedium)
    tests.sortedByDescending { it.takenAt }.take(10).forEach { t ->
        val weak = runCatching { JSONArray(t.weakJson).let { a -> List(a.length()) { a.getString(it) } } }.getOrDefault(emptyList())
        Text(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(t.takenAt)) + " · ${t.kind} · ${t.score}/${t.total} · ${t.seconds / 60} min" +
            (if (weak.isNotEmpty()) " · weak: ${weak.joinToString(", ")}" else ""), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun NewsScreen(app: AppController, courseId: String?, day: Int) {
    val context = LocalContext.current
    val sp = LocalSpacing.current
    var reload by remember { mutableIntStateOf(0) }
    val news = remember(reload) { News.load(context) }
    Page(app, "News") {
        if (news == null) {
            Text("No news yet", style = MaterialTheme.typography.headlineSmall)
            Text("Today's news downloads by itself when the phone is online. It is written fresh each day from Pakistani and world headlines, with a link to every original story.", style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(sp.s)) {
                OutlinedButton(onClick = { SyncWorker.now(context, force = true) }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Download now") }
                TextButton(onClick = { reload++ }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Refresh") }
            }
        } else {
            Text("News of ${news.date}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text("Summaries are written by AI from headlines. Check the original before quoting a fact.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (news.national.isNotEmpty()) Text("Pakistan", style = MaterialTheme.typography.headlineSmall)
            news.national.forEach { NewsCard(it) }
            if (news.international.isNotEmpty()) Text("World", style = MaterialTheme.typography.headlineSmall)
            news.international.forEach { NewsCard(it) }
            TextButton(onClick = { SyncWorker.now(context, force = true); reload++ }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Check for newer news") }
        }
        if (courseId != null) {
            Button(onClick = { app.repo.markPart(courseId, day, "news"); app.back() }, modifier = Modifier.fillMaxWidth().heightIn(min = sp.minTouch)) { Text("Mark news done") }
        }
    }
}

@Composable
private fun NewsCard(n: NewsItem) {
    val uri = LocalUriHandler.current
    Panel(MaterialTheme.colorScheme.surfaceVariant) {
        Text(n.title, style = MaterialTheme.typography.titleMedium)
        if (n.summary.isNotBlank()) Text(n.summary, style = MaterialTheme.typography.bodyMedium)
        if (n.why.isNotBlank()) Text("Why it matters: ${n.why}", style = MaterialTheme.typography.bodyMedium)
        if (n.terms.isNotEmpty()) Text("Key terms: ${n.terms.joinToString(", ")}", style = MaterialTheme.typography.bodyMedium)
        if (n.question.isNotBlank()) Text("Think: ${n.question}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        Text(listOf(n.source, n.date).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.labelMedium)
        if (n.link.isNotBlank()) TextButton(onClick = { try { uri.openUri(n.link) } catch (_: Exception) { } }) { Text("Read the original") }
    }
}
