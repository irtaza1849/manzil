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
import com.irtaza.manzil.ui.theme.LocalSpacing
import com.irtaza.manzil.work.SyncWorker
import kotlinx.coroutines.delay
import org.json.JSONArray
import java.text.DateFormat
import java.util.Date

private data class TestQ(val lessonId: String, val subject: String, val qIndex: Int, val q: Question)

/** A mixed practice test in exam mode: answers are shown at the end. */
@Composable
fun TestScreen(app: AppController, courseId: String?) {
    val repo = app.repo
    val sp = LocalSpacing.current
    val questions = remember {
        val done = repo.progress.values.filter { it.completed }.map { it.lessonId }.toSet()
        val ids = repo.index.lessons.map { it.id }.let { all -> if (done.size >= 3) all.filter { it in done } else all }
        ids.mapNotNull { repo.lesson(it) }.flatMap { l ->
            l.quiz?.questions?.mapIndexed { i, q -> TestQ(l.id, l.subject.ifBlank { "General" }, i, q) } ?: emptyList()
        }.shuffled().take(15)
    }
    var started by remember { mutableStateOf(false) }
    var i by remember { mutableIntStateOf(0) }
    val answers = remember { mutableStateListOf<Int>() }
    var seconds by remember { mutableIntStateOf(0) }
    var finished by remember { mutableStateOf(false) }

    LaunchedEffect(started, finished) {
        while (started && !finished) { delay(1000); seconds++ }
    }

    Page(app, "Practice test") {
        if (!started) {
            Text("Mixed test", style = MaterialTheme.typography.headlineSmall)
            Text(
                "${questions.size} questions from " + (if (repo.progress.values.count { it.completed } >= 3) "lessons you have finished" else "all lessons so far") +
                    ". Like the real exam, you see the answers at the end. Aim for about 1 minute a question.",
                style = MaterialTheme.typography.bodyLarge,
            )
            if (questions.isEmpty()) { Text("No questions yet."); return@Page }
            Button(onClick = { started = true }, modifier = Modifier.fillMaxWidth().heightIn(min = sp.minTouch)) { Text("Start test") }
            if (repo.tests.isNotEmpty()) {
                Text("Past results", style = MaterialTheme.typography.titleMedium)
                repo.tests.take(10).forEach { t ->
                    Text(
                        DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(t.takenAt)) + " · ${t.score}/${t.total} · ${t.seconds / 60} min ${t.seconds % 60} s",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            return@Page
        }
        if (finished) {
            val right = questions.indices.count { answers.getOrNull(it) == questions[it].q.answer }
            val bySubject = questions.indices.groupBy { questions[it].subject }
            val weak = bySubject.filter { (_, idx) -> idx.count { answers.getOrNull(it) == questions[it].q.answer } * 10 < idx.size * 6 }.keys.toList()
            Text("$right of ${questions.size}", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
            Text("Accuracy ${right * 100 / questions.size}% · time ${seconds / 60} min ${seconds % 60} s", style = MaterialTheme.typography.titleMedium)
            bySubject.forEach { (subj, idx) ->
                Text("$subj: ${idx.count { answers.getOrNull(it) == questions[it].q.answer }} of ${idx.size}", style = MaterialTheme.typography.bodyMedium)
            }
            Panel {
                Text("Next step", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (weak.isEmpty()) "Strong result. Keep going with your daily lessons."
                    else "Revise ${weak.joinToString(", ")}. The questions you missed are now in Revision.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text("Answers", style = MaterialTheme.typography.titleMedium)
            questions.forEachIndexed { k, tq ->
                val ok = answers.getOrNull(k) == tq.q.answer
                Text("${k + 1}. ${tq.q.q} (${repo.lessonInfo(tq.lessonId)?.title ?: ""})", style = MaterialTheme.typography.bodyLarge)
                Text((if (ok) "✓ " else "✕ ") + "Answer: ${tq.q.options[tq.q.answer]}", style = MaterialTheme.typography.bodyMedium,
                    color = if (ok) com.irtaza.manzil.ui.theme.Brand.Correct else com.irtaza.manzil.ui.theme.Brand.Wrong)
            }
            Button(onClick = { app.back() }, modifier = Modifier.fillMaxWidth().heightIn(min = sp.minTouch)) { Text("Done") }
            return@Page
        }
        val tq = questions[i]
        Text("From the lesson: " + (repo.lessonInfo(tq.lessonId)?.title ?: tq.lessonId), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Question ${i + 1} of ${questions.size} · ${seconds / 60}:%02d".format(seconds % 60), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        QuestionBlock(tq.q, answers.getOrNull(i) ?: -1, showFeedback = false) { c ->
            if (answers.size == i) answers.add(c)
        }
        if (answers.size > i) {
            Button(onClick = {
                if (i == questions.lastIndex) {
                    finished = true
                    val right = questions.indices.count { answers[it] == questions[it].q.answer }
                    questions.forEachIndexed { k, q -> repo.recordLessonAnswer(q.lessonId, q.qIndex, answers[k] == q.q.answer) }
                    val weak = questions.indices.groupBy { questions[it].subject }
                        .filter { (_, idx) -> idx.count { answers[it] == questions[it].q.answer } * 10 < idx.size * 6 }.keys
                    repo.saveTest(TestResultEntity(0, "mixed", System.currentTimeMillis(), right, questions.size, seconds, JSONArray(weak.toList()).toString()))
                } else i++
            }, modifier = Modifier.fillMaxWidth().heightIn(min = sp.minTouch)) { Text(if (i == questions.lastIndex) "Finish test" else "Next") }
        }
    }
}

@Composable
fun NewsScreen(app: AppController, courseId: String?, day: Int) {
    val context = LocalContext.current
    val sp = LocalSpacing.current
    var reload by remember { mutableIntStateOf(0) }
    val news = remember(reload) { News.load(context) }
    Page(app, "News for CSS") {
        if (news == null) {
            Text("No news yet", style = MaterialTheme.typography.headlineSmall)
            Text("Today's news downloads by itself when the phone is online. It is written fresh each day from Pakistani and world headlines, with a link to every original story.", style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(sp.s)) {
                OutlinedButton(onClick = { SyncWorker.now(context, false) }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Download now") }
                TextButton(onClick = { reload++ }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Refresh") }
            }
        } else {
            Text("News of ${news.date}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text("Summaries are written by AI from headlines. Check the original before quoting a fact.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (news.national.isNotEmpty()) Text("Pakistan", style = MaterialTheme.typography.headlineSmall)
            news.national.forEach { NewsCard(it) }
            if (news.international.isNotEmpty()) Text("World", style = MaterialTheme.typography.headlineSmall)
            news.international.forEach { NewsCard(it) }
            TextButton(onClick = { SyncWorker.now(context, false); reload++ }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Check for newer news") }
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
        if (n.why.isNotBlank()) Text("Why it matters for CSS: ${n.why}", style = MaterialTheme.typography.bodyMedium)
        if (n.terms.isNotEmpty()) Text("Key terms: ${n.terms.joinToString(", ")}", style = MaterialTheme.typography.bodyMedium)
        if (n.question.isNotBlank()) Text("Think: ${n.question}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        Text(listOf(n.source, n.date).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.labelMedium)
        if (n.link.isNotBlank()) TextButton(onClick = { try { uri.openUri(n.link) } catch (_: Exception) { } }) { Text("Read the original") }
    }
}
