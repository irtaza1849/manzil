package com.irtaza.manzil.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.irtaza.manzil.AppController
import com.irtaza.manzil.data.Activity
import com.irtaza.manzil.data.Lesson
import com.irtaza.manzil.data.ProgressEntity
import com.irtaza.manzil.ui.theme.Brand
import com.irtaza.manzil.ui.theme.LocalMotion
import com.irtaza.manzil.ui.theme.LocalSpacing
import kotlinx.coroutines.flow.debounce
import org.json.JSONObject
import kotlin.random.Random

/** The state of one lesson. Every change is saved at once, so the lesson reopens at the exact step, question and scroll. */
class LessonSession(val app: AppController, val courseId: String, val lesson: Lesson, saved: ProgressEntity?) {
    var step by mutableIntStateOf(saved?.stepIndex?.coerceIn(0, Lesson.STEPS.lastIndex) ?: 0)
        private set
    var question by mutableIntStateOf((saved?.questionIndex ?: 0).coerceIn(0, maxOf(0, lesson.quiz.lastIndex)))
        private set
    var scroll = saved?.scrollOffset ?: 0
        private set
    private val values = mutableStateMapOf<String, String>().apply {
        saved?.stateJson?.takeIf { it.isNotBlank() }?.let { j -> runCatching { JSONObject(j) }.getOrNull()?.let { o -> o.keys().forEach { k -> put(k, o.getString(k)) } } }
    }
    var completed = saved?.completed == true
        private set

    fun get(key: String): String? = values[key]
    fun set(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
        persist()
    }

    fun goTo(stepIndex: Int, questionIndex: Int = 0) {
        step = stepIndex.coerceIn(0, Lesson.STEPS.lastIndex)
        question = questionIndex
        scroll = 0
        persist()
    }

    fun saveScroll(v: Int) { if (v != scroll) { scroll = v; persist() } }

    fun finish() {
        completed = true
        step = 0; question = 0; scroll = 0
        persist()
    }

    private fun persist() {
        app.repo.saveProgress(
            ProgressEntity(courseId, lesson.id, step, question, JSONObject(values.toMap()).toString(), completed,
                System.currentTimeMillis(), lesson.module, scroll)
        )
    }

    fun quizAnswers(): List<Int> {
        val raw = get("quiz")?.split(",")?.mapNotNull { it.toIntOrNull() } ?: emptyList()
        return List(lesson.quiz.size) { raw.getOrNull(it) ?: -1 }
    }

    fun answer(q: Int, choice: Int) {
        val a = quizAnswers().toMutableList()
        if (a[q] != -1) return
        a[q] = choice
        set("quiz", a.joinToString(","))
        val question = lesson.quiz[q]
        if (choice != question.answer) app.repo.recordMiss(courseId, lesson.id, q, question.options[choice])
    }
}

@Composable
fun LessonScreen(app: AppController, courseId: String, lessonId: String) {
    val sp = LocalSpacing.current
    val motion = LocalMotion.current
    val loaded = remember(lessonId, app.repo.contentVersion) { app.repo.lesson(lessonId) }
        ?: return Page(app, "Lesson") { Text("This lesson could not be opened. It may still be downloading.") }
    val session = remember(courseId, lessonId) { LessonSession(app, courseId, loaded, app.repo.progressFor(courseId, lessonId)) }
    val lesson = session.lesson
    val isLast = session.step == Lesson.STEPS.lastIndex

    val blocked = when (session.step) {
        1 -> lesson.recall.indices.any { session.get("recall:$it") == null }               // recall before reveal
        6 -> lesson.quiz.isNotEmpty() && session.quizAnswers()[session.question] == -1      // answer before moving on
        else -> false
    }

    fun next() {
        if (session.step == 6 && session.question < lesson.quiz.lastIndex) session.goTo(6, session.question + 1)
        else if (isLast) { session.finish(); app.back() }
        else session.goTo(session.step + 1)
    }

    fun prev() {
        if (session.step == 6 && session.question > 0) session.goTo(6, session.question - 1)
        else if (session.step > 0) session.goTo(session.step - 1, if (session.step - 1 == 6) lesson.quiz.lastIndex.coerceAtLeast(0) else 0)
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(app, lesson.title, action = { TextButton(onClick = { app.open(com.irtaza.manzil.Screen.Notes(lesson.id)) }) { Text("Notes") } })
        LinearProgressIndicator(
            progress = { (session.step + 1f) / Lesson.STEPS.size },
            modifier = Modifier.fillMaxWidth().padding(horizontal = sp.screen),
        )
        Text("Step ${session.step + 1} of 9 · ${Lesson.STEPS[session.step]}", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = sp.screen, vertical = sp.xs))
        AnimatedContent(
            targetState = session.step to session.question,
            transitionSpec = { fadeIn(tween(motion.medium)) togetherWith fadeOut(tween(motion.fast)) },
            modifier = Modifier.weight(1f), label = "step",
        ) { (stepIndex, q) ->
            val scroll = remember(stepIndex, q) { ScrollState(if (stepIndex == session.step) session.scroll else 0) }
            LaunchedEffect(scroll) {
                @OptIn(kotlinx.coroutines.FlowPreview::class)
                snapshotFlow { scroll.value }.debounce(700).collect { session.saveScroll(it) }
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = sp.screen, vertical = sp.s),
                verticalArrangement = Arrangement.spacedBy(sp.m),
            ) { StepBody(app, session, stepIndex, q) }
        }
        Row(Modifier.fillMaxWidth().padding(sp.m), horizontalArrangement = Arrangement.spacedBy(sp.s)) {
            OutlinedButton(onClick = ::prev, enabled = session.step > 0 || session.question > 0, modifier = Modifier.weight(1f).heightIn(min = sp.minTouch)) { Text("Back") }
            Button(onClick = ::next, enabled = !blocked, modifier = Modifier.weight(2f).heightIn(min = sp.minTouch)) {
                Text(when {
                    blocked && session.step == 1 -> "Reveal first"
                    blocked -> "Choose an answer"
                    isLast -> "Finish lesson"
                    else -> "Next"
                })
            }
        }
    }
}

@Composable
private fun StepBody(app: AppController, s: LessonSession, step: Int, q: Int) {
    val l = s.lesson
    val repo = app.repo
    val subject = repo.catalog.subject(l.subject)
    when (step) {
        0 -> {
            Text(l.title, style = MaterialTheme.typography.headlineSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = {}, label = { Text(subject?.title ?: l.subject) })
                AssistChip(onClick = {}, label = { Text(l.level.replaceFirstChar(Char::uppercase)) })
                AssistChip(onClick = {}, label = { Text("${l.minutes} min") })
            }
            Panel { Text("Goal", style = MaterialTheme.typography.titleMedium); GlossaryText(l.goal, l.glossary) }
            if (l.disclaimer.isNotBlank()) SmallNote(l.disclaimer)
        }
        1 -> {
            Text("Think first. Try to answer in your head, then reveal.", style = MaterialTheme.typography.bodyMedium)
            l.recall.forEachIndexed { i, r ->
                Panel(MaterialTheme.colorScheme.surfaceContainer) {
                    Text(r.prompt, style = MaterialTheme.typography.titleMedium)
                    val shown = s.get("recall:$i")
                    if (shown == null) Button(onClick = { s.set("recall:$i", "shown") }) { Text("Reveal") }
                    else {
                        Text(r.answer, style = MaterialTheme.typography.bodyLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(shown == "knew", onClick = { s.set("recall:$i", "knew") }, label = { Text("I knew it") })
                            FilterChip(shown == "not", onClick = { s.set("recall:$i", "not") }, label = { Text("Not yet") })
                        }
                    }
                }
            }
        }
        2 -> {
            l.idea.split("\n").filter { it.isNotBlank() }.forEach { GlossaryText(it.trim(), l.glossary) }
            Deeper(s)
        }
        3 -> {
            Text("Look closely. ${if (l.visual.figures.size > 1) "There are ${l.visual.figures.size} pictures." else ""}", style = MaterialTheme.typography.bodyMedium)
            FigureCarousel(repo, l.visual.figures, l.visual.layout)
        }
        4 -> ActivityView(s, l.activity)
        5 -> Panel { Text("Pakistani example", style = MaterialTheme.typography.titleMedium); GlossaryText(l.example, l.glossary) }
        6 -> QuizStep(s, q)
        7 -> {
            Text("In short", style = MaterialTheme.typography.titleLarge)
            l.summary.forEach { Text("• $it", style = MaterialTheme.typography.bodyLarge) }
            val saved = repo.note(l.id, "keypoints").contains(l.summary.first())
            OutlinedButton(onClick = {
                val old = repo.note(l.id, "keypoints")
                repo.saveNote(l.id, "keypoints", (old + "\n" + l.summary.joinToString("\n") { "• $it" }).trim())
            }, enabled = !saved) { Text(if (saved) "Saved to my notes" else "Save these to my notes") }
            Deeper(s)
        }
        else -> {
            Text("Sources", style = MaterialTheme.typography.titleLarge)
            val uri = LocalUriHandler.current
            l.sources.forEach { src ->
                Surface(onClick = { if (src.url.isNotBlank()) runCatching { uri.openUri(src.url) } }, shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(src.title, style = MaterialTheme.typography.bodyMedium)
                        if (src.url.isNotBlank()) Text(src.url, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                    }
                }
            }
            if (l.updated.isNotBlank()) Text("Written ${l.updated}.", style = MaterialTheme.typography.labelMedium)
            if (l.disclaimer.isNotBlank()) SmallNote(l.disclaimer)
            Text("Well done. One step closer.", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun Deeper(s: LessonSession) {
    val l = s.lesson
    if (l.deeper.isBlank() && l.examQuestion.isBlank()) return
    val open = s.get("deeper") == "1"
    OutlinedButton(onClick = { s.set("deeper", if (open) null else "1") }) { Text(if (open) "Hide Go deeper" else "Go deeper") }
    AnimatedVisibility(open) {
        Panel(MaterialTheme.colorScheme.surfaceContainer) {
            l.deeper.split("\n").filter { it.isNotBlank() }.forEach { GlossaryText(it.trim(), l.glossary, MaterialTheme.typography.bodyMedium) }
            if (l.examQuestion.isNotBlank()) {
                Text("Exam-style question", style = MaterialTheme.typography.titleMedium)
                Text(l.examQuestion, style = MaterialTheme.typography.bodyMedium)
                Text("Practice question written for Manzil; not from a past paper.", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun QuizStep(s: LessonSession, q: Int) {
    val l = s.lesson
    if (l.quiz.isEmpty()) { Text("No quiz in this lesson."); return }
    val question = l.quiz[q]
    val chosen = s.quizAnswers()[q]
    Text("Question ${q + 1} of ${l.quiz.size}", style = MaterialTheme.typography.labelMedium)
    Text(question.q, style = MaterialTheme.typography.titleLarge)
    question.options.forEachIndexed { i, o ->
        val colour = when {
            chosen == -1 -> MaterialTheme.colorScheme.outlineVariant
            i == question.answer -> Brand.Correct
            i == chosen -> Brand.Wrong
            else -> MaterialTheme.colorScheme.outlineVariant
        }
        OptionRow(o, colour, if (chosen != -1 && i == question.answer) "✓" else if (i == chosen) "✗" else "", chosen == -1) { s.answer(q, i) }
    }
    if (chosen != -1) {
        Panel(if (chosen == question.answer) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
            Text(if (chosen == question.answer) "Correct." else "Not quite. It will come back in revision tomorrow.", style = MaterialTheme.typography.titleMedium)
            if (question.why.isNotBlank()) Text(question.why, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

// ---------------------------------------------------------------- activities
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActivityView(s: LessonSession, a: Activity) {
    Text(a.prompt.ifBlank { "Try this." }, style = MaterialTheme.typography.titleMedium)
    val checked = s.get("act:checked") == "1"
    when (a.kind) {
        "order" -> {
            val start = remember(a) { a.items.indices.shuffled(Random(a.items.hashCode())).joinToString(",") }
            val order = (s.get("act:order") ?: start).split(",").mapNotNull { it.toIntOrNull() }.filter { it in a.items.indices }
                .let { if (it.size == a.items.size) it else start.split(",").map(String::toInt) }
            order.forEachIndexed { pos, idx ->
                key(idx) {
                    val ok = checked && idx == pos
                    Surface(shape = MaterialTheme.shapes.small, border = BorderStroke(2.dp, if (!checked) MaterialTheme.colorScheme.outlineVariant else if (ok) Brand.Correct else Brand.Wrong),
                        modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${pos + 1}. ${a.items[idx]}", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { swap(s, order, pos, pos - 1) }, enabled = pos > 0 && !checked) { Text("▲") }
                            TextButton(onClick = { swap(s, order, pos, pos + 1) }, enabled = pos < order.lastIndex && !checked) { Text("▼") }
                        }
                    }
                }
            }
            if (checked) { if (order != a.items.indices.toList()) { Text("The right order:", style = MaterialTheme.typography.titleMedium); a.items.forEachIndexed { i, t -> Text("${i + 1}. $t") } } }
        }
        "match", "label" -> {
            if (a.kind == "label" && a.figure != null) FigureCard(s.app.repo, a.figure)
            val right = if (a.kind == "label") a.items else a.pairs
            val left = if (a.kind == "label") a.items.indices.map { "Mark ${it + 1}" } else a.items
            val shuffled = remember(a) { right.indices.shuffled(Random(right.hashCode())) }
            val picks = (s.get("act:pairs") ?: "").split(",").map { it.toIntOrNull() ?: -1 }.let { p -> List(left.size) { p.getOrElse(it) { -1 } } }
            var selected by remember { mutableIntStateOf(-1) }
            Text("Tap an item on the left, then its match.", style = MaterialTheme.typography.labelMedium)
            left.forEachIndexed { i, t ->
                val pick = picks[i]
                val border = when { checked && pick == i -> Brand.Correct; checked -> Brand.Wrong; selected == i -> MaterialTheme.colorScheme.primary; else -> MaterialTheme.colorScheme.outlineVariant }
                Surface(onClick = { if (!checked) selected = i }, shape = MaterialTheme.shapes.small, border = BorderStroke(2.dp, border), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        Text(t, fontWeight = FontWeight.Medium)
                        Text(if (pick >= 0) "→ ${right[pick]}" else "→ …", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        if (checked && pick != i) Text("Right: ${right[i]}", style = MaterialTheme.typography.labelMedium, color = Brand.Correct)
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                shuffled.forEach { r ->
                    FilterChip(selected = r in picks, enabled = selected >= 0 && !checked, onClick = {
                        val p = picks.toMutableList(); p.replaceAll { if (it == r) -1 else it }; p[selected] = r
                        s.set("act:pairs", p.joinToString(",")); selected = -1
                    }, label = { Text(right[r]) })
                }
            }
        }
        "gap" -> {
            val parts = a.text.split("___")
            val words = remember(a) { a.answers.shuffled(Random(a.answers.hashCode())) }
            val filled = (s.get("act:gap") ?: "").split("|").let { f -> List(a.answers.size) { f.getOrElse(it) { "" } } }
            Panel(MaterialTheme.colorScheme.surfaceContainer) {
                Text(buildString { parts.forEachIndexed { i, p -> append(p); if (i < a.answers.size) append(if (filled[i].isBlank()) " ____ " else " [${filled[i]}] ") } },
                    style = MaterialTheme.typography.bodyLarge)
            }
            if (!checked) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                words.forEach { w ->
                    AssistChip(onClick = {
                        val f = filled.toMutableList(); val slot = f.indexOfFirst { it.isBlank() }
                        if (slot >= 0) { f[slot] = w; s.set("act:gap", f.joinToString("|")) }
                    }, label = { Text(w) })
                }
                TextButton(onClick = { s.set("act:gap", null) }) { Text("Clear") }
            }
            if (checked) a.answers.forEachIndexed { i, ans ->
                val ok = filled[i].equals(ans, true)
                Text("Gap ${i + 1}: ${if (ok) "✓ $ans" else "✗ ${filled[i].ifBlank { "empty" }}: right answer is $ans"}", color = if (ok) Brand.Correct else Brand.Wrong)
            }
        }
        "fix" -> {
            Panel(MaterialTheme.colorScheme.surfaceContainer) { Text(a.text, style = MaterialTheme.typography.bodyLarge) }
            var typed by remember { mutableStateOf(s.get("act:fix") ?: a.text) }
            OutlinedTextField(typed, { typed = it; s.set("act:fix", it) }, label = { Text("Correct the sentence") }, enabled = !checked, modifier = Modifier.fillMaxWidth())
            if (checked) {
                val ok = norm(typed) == norm(a.answers.first())
                Text(if (ok) "✓ Correct." else "Model answer: ${a.answers.first()}", color = if (ok) Brand.Correct else MaterialTheme.colorScheme.onSurface)
            }
        }
    }
    if (!checked) Button(onClick = { s.set("act:checked", "1") }) { Text("Check") }
    else TextButton(onClick = { s.set("act:checked", null); s.set("act:order", null); s.set("act:pairs", null); s.set("act:gap", null) }) { Text("Try again") }
}

private fun norm(t: String) = t.lowercase().replace(Regex("[^a-z0-9 ]"), "").replace(Regex("\\s+"), " ").trim()

private fun swap(s: LessonSession, order: List<Int>, a: Int, b: Int) {
    if (b !in order.indices) return
    val o = order.toMutableList(); val t = o[a]; o[a] = o[b]; o[b] = t
    s.set("act:order", o.joinToString(","))
}

