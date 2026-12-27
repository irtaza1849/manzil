package com.irtaza.manzil.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.irtaza.manzil.AppController
import com.irtaza.manzil.Screen
import com.irtaza.manzil.data.Lesson
import com.irtaza.manzil.data.ProgressEntity
import com.irtaza.manzil.data.Step
import com.irtaza.manzil.ui.theme.Brand
import com.irtaza.manzil.ui.theme.LocalMotion
import com.irtaza.manzil.ui.theme.LocalSpacing
import org.json.JSONObject
import kotlin.random.Random

/** The state of one lesson. Every change is saved at once, so the lesson reopens at the exact step and question. */
class LessonSession(val app: AppController, private val courseId: String, val lesson: Lesson, saved: ProgressEntity?) {
    var step by mutableIntStateOf(saved?.stepIndex?.coerceIn(0, lesson.steps.lastIndex) ?: 0)
        private set
    var question by mutableIntStateOf(saved?.questionIndex ?: 0)
        private set
    private val values = mutableStateMapOf<String, String>().apply {
        saved?.stateJson?.takeIf { it.isNotBlank() }?.let { j -> JSONObject(j).let { o -> o.keys().forEach { k -> put(k, o.getString(k)) } } }
    }
    private var completed = saved?.completed == true

    fun get(key: String): String? = values[key]
    fun set(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
        persist()
    }

    fun goTo(stepIndex: Int, questionIndex: Int = 0) {
        step = stepIndex.coerceIn(0, lesson.steps.lastIndex)
        question = questionIndex
        persist()
    }

    fun finish() {
        completed = true
        step = 0
        question = 0
        persist()
    }

    private fun persist() {
        app.repo.saveProgress(
            ProgressEntity(
                courseId = courseId,
                lessonId = lesson.id,
                stepIndex = step,
                questionIndex = question,
                stateJson = JSONObject(values.toMap()).toString(),
                completed = completed,
                updatedAt = System.currentTimeMillis(),
            )
        )
    }

    // Quiz answers are stored as "q0,q1,..." with -1 for not answered.
    fun quizAnswers(stepIndex: Int, count: Int): List<Int> {
        val raw = get("quiz:$stepIndex")?.split(",")?.mapNotNull { it.toIntOrNull() } ?: emptyList()
        return List(count) { raw.getOrNull(it) ?: -1 }
    }

    fun answer(stepIndex: Int, count: Int, q: Int, choice: Int) {
        val a = quizAnswers(stepIndex, count).toMutableList()
        if (a[q] != -1) return
        a[q] = choice
        set("quiz:$stepIndex", a.joinToString(","))
        val question = (lesson.steps[stepIndex] as? Step.Quiz)?.questions?.getOrNull(q) ?: return
        val correct = choice == question.answer
        app.repo.recordLessonAnswer(lesson.id, q, correct)
        if (!correct) {
            // "My mistakes" fills itself in, so the notes page is useful without typing.
            val line = "• ${question.q} → ${question.options[question.answer]}"
            val old = app.repo.note(lesson.id, "mistakes")
            if (!old.contains(line)) app.repo.saveNote(lesson.id, "mistakes", (old + "\n" + line).trim())
        }
    }
}

@Composable
fun LessonScreen(app: AppController, courseId: String, lessonId: String) {
    val sp = LocalSpacing.current
    val motion = LocalMotion.current
    val loaded = remember(lessonId) { app.repo.lesson(lessonId) }
        ?: return Page(app, "Lesson") { Text("This lesson could not be opened. It may still be downloading.") }
    val session = remember(courseId, lessonId) { LessonSession(app, courseId, loaded, app.repo.progressFor(courseId, lessonId)) }
    val lesson = session.lesson
    val step = lesson.steps[session.step]
    val isLast = session.step == lesson.steps.lastIndex

    // Next is only blocked inside a quiz until the current question is answered.
    val quizBlock = (step as? Step.Quiz)?.let { s ->
        session.quizAnswers(session.step, s.questions.size)[session.question.coerceIn(0, s.questions.lastIndex)] == -1
    } ?: false

    fun next() {
        if (step is Step.Quiz && session.question < step.questions.lastIndex) {
            session.goTo(session.step, session.question + 1)
        } else if (isLast) {
            session.finish()
            app.back()
        } else {
            session.goTo(session.step + 1)
        }
    }

    fun back() {
        if (step is Step.Quiz && session.question > 0) {
            session.goTo(session.step, session.question - 1)
        } else if (session.step > 0) {
            val prev = lesson.steps[session.step - 1]
            session.goTo(session.step - 1, if (prev is Step.Quiz) prev.questions.lastIndex else 0)
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = sp.s, vertical = sp.xs), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { app.back() }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("✕  Close") }
            Spacer(Modifier.width(sp.s))
            LinearProgressIndicator(
                progress = { (session.step + 1) / lesson.steps.size.toFloat() },
                modifier = Modifier.weight(1f).height(6.dp).clip(CircleShape),
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                drawStopIndicator = {},
            )
            Spacer(Modifier.width(sp.m))
            Text("${session.step + 1}/${lesson.steps.size}", style = MaterialTheme.typography.labelMedium)
            TextButton(onClick = { app.open(Screen.Notes(lesson.id)) }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Notes") }
        }

        AnimatedContent(
            targetState = session.step to session.question,
            transitionSpec = { fadeIn(tween(motion.medium)) togetherWith fadeOut(tween(motion.fast)) },
            modifier = Modifier.weight(1f),
            label = "step",
        ) { (stepIndex, q) ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = sp.screen, vertical = sp.m),
                verticalArrangement = Arrangement.spacedBy(sp.m),
            ) {
                StepBody(session, stepIndex, q)
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = sp.screen, vertical = sp.m),
            horizontalArrangement = Arrangement.spacedBy(sp.m),
        ) {
            OutlinedButton(
                onClick = ::back,
                enabled = session.step > 0 || session.question > 0,
                modifier = Modifier.weight(1f).heightIn(min = sp.minTouch),
            ) { Text("Back") }
            Button(
                onClick = ::next,
                enabled = !quizBlock,
                modifier = Modifier.weight(1f).heightIn(min = sp.minTouch),
            ) { Text(if (isLast) "Finish" else "Next") }
        }
    }
}

@Composable
private fun StepBody(session: LessonSession, stepIndex: Int, q: Int) {
    val sp = LocalSpacing.current
    val colors = MaterialTheme.colorScheme
    when (val step = session.lesson.steps[stepIndex]) {
        is Step.Text -> {
            if (stepIndex == 0) Text(session.lesson.title, style = MaterialTheme.typography.labelLarge, color = colors.primary)
            Text(step.title, style = MaterialTheme.typography.headlineSmall)
            GlossaryText(step.body, session.lesson.glossary)
            if (stepIndex == 0 && session.lesson.glossary.isNotEmpty()) {
                Text("Underlined words: tap to see the Urdu meaning.", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
            if (stepIndex == 0 && session.lesson.review.isNotBlank()) SmallNote(session.lesson.review)
        }

        is Step.Recall -> {
            Text(step.title, style = MaterialTheme.typography.headlineSmall)
            GlossaryText(step.prompt, session.lesson.glossary)
            val shown = session.get("recall:$stepIndex") != null
            if (shown) {
                Panel { GlossaryText(step.answer, session.lesson.glossary) }
            } else {
                OutlinedButton(onClick = { session.set("recall:$stepIndex", "1") }, modifier = Modifier.heightIn(min = sp.minTouch)) {
                    Text("Think first, then tap to see the answer")
                }
            }
        }

        is Step.Timeline -> {
            Text(step.title, style = MaterialTheme.typography.headlineSmall)
            step.items.forEachIndexed { i, item ->
                Row(verticalAlignment = Alignment.Top) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(56.dp)) {
                        Box(Modifier.size(14.dp).clip(CircleShape).background(colors.primary))
                        if (i < step.items.lastIndex) Box(Modifier.width(2.dp).height(48.dp).background(colors.outline))
                    }
                    Column {
                        Text(item.year, style = MaterialTheme.typography.titleMedium, color = colors.primary)
                        Text(item.text, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        is Step.Order -> OrderActivity(session, stepIndex, step)

        is Step.Quiz -> {
            val qi = q.coerceIn(0, step.questions.lastIndex)
            val question = step.questions[qi]
            val answers = session.quizAnswers(stepIndex, step.questions.size)
            val chosen = answers[qi]
            Text("${step.title} · question ${qi + 1} of ${step.questions.size}", style = MaterialTheme.typography.labelLarge, color = colors.primary)
            Text(question.q, style = MaterialTheme.typography.titleLarge)
            question.options.forEachIndexed { i, option ->
                val border = when {
                    chosen == -1 -> colors.outline
                    i == question.answer -> Brand.Correct
                    i == chosen -> Brand.Wrong
                    else -> colors.outline
                }
                OptionRow(
                    text = option,
                    border = border,
                    mark = when {
                        chosen == -1 -> ""
                        i == question.answer -> "✓"
                        i == chosen -> "✕"
                        else -> ""
                    },
                    enabled = chosen == -1,
                    onClick = { session.answer(stepIndex, step.questions.size, qi, i) },
                )
            }
            if (chosen != -1) {
                Panel {
                    Text(
                        if (chosen == question.answer) "Correct." else "Not quite. That's how we learn.",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (question.explain.isNotBlank()) Text(question.explain, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        is Step.Summary -> {
            Text(step.title, style = MaterialTheme.typography.headlineSmall)
            val quiz = session.lesson.steps.withIndex().firstOrNull { it.value is Step.Quiz }
            if (quiz != null) {
                val qs = (quiz.value as Step.Quiz).questions
                val a = session.quizAnswers(quiz.index, qs.size)
                val right = qs.indices.count { a[it] == qs[it].answer }
                Text("Quiz: $right of ${qs.size} correct", style = MaterialTheme.typography.titleMedium, color = colors.primary)
            }
            step.points.forEach { GlossaryText("•  $it", session.lesson.glossary) }
            TextButton(onClick = {
                val old = session.app.repo.note(session.lesson.id, "keypoints")
                if (old.isBlank()) session.app.repo.saveNote(session.lesson.id, "keypoints", step.points.joinToString("\n") { "• $it" })
                session.app.open(Screen.Notes(session.lesson.id))
            }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Save these to my notes") }
        }

        is Step.Deeper -> {
            Text(step.title.ifBlank { "Go deeper" }, style = MaterialTheme.typography.headlineSmall)
            Text("Optional. For when you want more.", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            val open = session.get("deeper:$stepIndex") != null
            if (open) {
                GlossaryText(step.body, session.lesson.glossary)
                if (step.cssQuestion.isNotBlank()) Panel {
                    Text("Exam-style question", style = MaterialTheme.typography.titleMedium)
                    Text(step.cssQuestion, style = MaterialTheme.typography.bodyLarge)
                }
            } else {
                OutlinedButton(onClick = { session.set("deeper:$stepIndex", "1") }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Show more detail") }
            }
        }

        is Step.Sources -> {
            val uri = LocalUriHandler.current
            Text(step.title, style = MaterialTheme.typography.headlineSmall)
            step.items.forEach { s ->
                Panel {
                    Text(s.title, style = MaterialTheme.typography.titleMedium)
                    if (s.note.isNotBlank()) Text(s.note, style = MaterialTheme.typography.bodyMedium)
                    if (s.url.isNotBlank()) {
                        TextButton(onClick = { try { uri.openUri(s.url) } catch (_: Exception) { } }, modifier = Modifier.heightIn(min = sp.minTouch)) {
                            Text("Open link (needs internet)")
                        }
                    }
                }
            }
            Text("Tap Finish to complete this lesson.", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun OrderActivity(session: LessonSession, stepIndex: Int, step: Step.Order) {
    val sp = LocalSpacing.current
    val colors = MaterialTheme.colorScheme
    val key = "order:$stepIndex"
    // Same shuffle every time, so the screen looks the same after a restart.
    val shuffled = remember(stepIndex) {
        val r = Random(session.lesson.id.hashCode() * 31 + stepIndex)
        var s = step.items.indices.shuffled(r)
        while (s == step.items.indices.toList() && step.items.size > 1) s = s.shuffled(r)
        s
    }
    val picked = session.get(key)?.split(",")?.mapNotNull { it.toIntOrNull() } ?: emptyList()
    val finished = picked.size == step.items.size
    val right = finished && picked == step.items.indices.toList()

    Text(step.title, style = MaterialTheme.typography.headlineSmall)
    Text(step.prompt, style = MaterialTheme.typography.bodyLarge)
    shuffled.forEach { idx ->
        val pos = picked.indexOf(idx)
        key(idx) {
            OptionRow(
                text = step.items[idx],
                border = when {
                    !finished -> if (pos >= 0) colors.primary else colors.outline
                    right -> Brand.Correct
                    pos == idx -> Brand.Correct
                    else -> Brand.Wrong
                },
                mark = if (pos >= 0) "${pos + 1}" else "",
                enabled = !finished && pos < 0,
                onClick = { session.set(key, (picked + idx).joinToString(",")) },
            )
        }
    }
    if (finished) {
        Panel {
            Text(if (right) "All in the right order." else "Some are out of order. The right order is:", style = MaterialTheme.typography.titleMedium)
            if (!right) step.items.forEachIndexed { i, s -> Text("${i + 1}. $s", style = MaterialTheme.typography.bodyMedium) }
        }
    }
    if (picked.isNotEmpty()) {
        TextButton(onClick = { session.set(key, null) }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Start this activity again") }
    }
}

