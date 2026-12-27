package com.irtaza.manzil.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.irtaza.manzil.AppController
import com.irtaza.manzil.Screen
import com.irtaza.manzil.data.Question
import com.irtaza.manzil.data.Repository
import com.irtaza.manzil.ui.theme.Brand
import com.irtaza.manzil.ui.theme.LocalSpacing

/** Missed questions come back after 1, 3, 7, 16 and 35 days. */
@Composable
fun RevisionScreen(app: AppController, courseId: String?, day: Int) {
    val repo = app.repo
    val sp = LocalSpacing.current
    // Take the list once, so answering does not reshuffle it.
    val due = remember { repo.dueReviews() }
    var i by rememberSaveable { mutableIntStateOf(0) }
    var chosen by rememberSaveable { mutableIntStateOf(-1) }
    var right by rememberSaveable { mutableIntStateOf(0) }

    Page(app, "Revision") {
        if (due.isEmpty()) {
            Text("Nothing to revise today.", style = MaterialTheme.typography.headlineSmall)
            Text("When you miss a quiz question, it comes back here after 1 day, then 3, 7, 16 and 35 days, until you know it.", style = MaterialTheme.typography.bodyLarge)
            if (courseId != null) {
                Button(onClick = { repo.markPart(courseId, day, "revision"); app.back() }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Mark revision done") }
            }
            return@Page
        }
        if (i >= due.size) {
            Text("Revision done", style = MaterialTheme.typography.headlineSmall)
            Text("$right of ${due.size} correct. Correct ones come back later; missed ones come back tomorrow.", style = MaterialTheme.typography.bodyLarge)
            Button(onClick = { if (courseId != null) repo.markPart(courseId, day, "revision"); app.back() }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Finish") }
            return@Page
        }
        val item = due[i]
        val lesson = repo.lesson(item.lessonId) ?: return@Page
        val q = lesson.quiz!!.questions[item.qIndex]
        Text("Question ${i + 1} of ${due.size} · from \"${lesson.title}\"", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text("Stage ${item.stage + 1} of ${Repository.INTERVALS.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        QuestionBlock(q, chosen) { c ->
            chosen = c
            val ok = c == q.answer
            if (ok) right++
            repo.recordRevisionAnswer(item.lessonId, item.qIndex, ok)
        }
        if (chosen != -1) {
            Button(onClick = { i++; chosen = -1 }, modifier = Modifier.fillMaxWidth().heightIn(min = sp.minTouch)) { Text("Next") }
        }
    }
}

/** One multiple-choice question with instant feedback. Used by revision and tests. */
@Composable
fun QuestionBlock(q: Question, chosen: Int, showFeedback: Boolean = true, onChoose: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Text(q.q, style = MaterialTheme.typography.titleLarge)
    q.options.forEachIndexed { i, option ->
        val reveal = chosen != -1 && showFeedback
        val border = when {
            chosen == -1 -> colors.outline
            !showFeedback -> if (i == chosen) colors.primary else colors.outline
            i == q.answer -> Brand.Correct
            i == chosen -> Brand.Wrong
            else -> colors.outline
        }
        OptionRow(
            option, border,
            when {
                !reveal -> if (i == chosen) "•" else ""
                i == q.answer -> "✓"
                i == chosen -> "✕"
                else -> ""
            },
            enabled = chosen == -1,
        ) { onChoose(i) }
    }
    if (chosen != -1 && showFeedback) {
        Panel {
            Text(if (chosen == q.answer) "Correct." else "Not quite. That's how we learn.", style = MaterialTheme.typography.titleMedium)
            if (q.explain.isNotBlank()) Text(q.explain, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private val NOTE_KINDS = listOf("keypoints" to "Key points", "highlights" to "Highlights", "mistakes" to "My mistakes")

/** Personal notes. With a lesson: edit that lesson's notes. Without: list every lesson that has notes. */
@Composable
fun NotesScreen(app: AppController, lessonId: String?) {
    val repo = app.repo
    val sp = LocalSpacing.current
    if (lessonId == null) {
        Page(app, "My notes") {
            val withNotes = repo.notes.values.filter { it.text.isNotBlank() }.map { it.lessonId }.distinct()
            val all = (withNotes + repo.progress.keys.map { it.second }).distinct()
            if (all.isEmpty()) Text("Notes appear here once you start a lesson. Your mistakes are added by themselves.", style = MaterialTheme.typography.bodyLarge)
            all.forEach { id ->
                val n = NOTE_KINDS.count { repo.note(id, it.first).isNotBlank() }
                MenuCard(repo.lessonInfo(id)?.title ?: id, if (n == 0) "No notes yet" else "$n of 3 note pages filled", "Open") { app.open(Screen.Notes(id)) }
            }
        }
        return
    }
    val title = repo.lessonInfo(lessonId)?.title ?: lessonId
    Page(app, "Notes · $title") {
        Text("Saved on this phone as you type. App updates never change your notes.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        NOTE_KINDS.forEach { (kind, label) ->
            var text by remember(lessonId, kind) { mutableStateOf(repo.note(lessonId, kind)) }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it; repo.saveNote(lessonId, kind, it) },
                label = { Text(label) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(sp.s)) {
            OutlinedButton(onClick = { app.back() }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Done") }
        }
    }
}

@Composable
fun AboutScreen(app: AppController) {
    Page(app, "About Manzil") {
        Text("Manzil (منزل)", style = MaterialTheme.typography.headlineSmall)
        Text("A free study app for the CSS exam. Version 1.0.0.", style = MaterialTheme.typography.bodyLarge)
        Panel {
            Text("Not affiliated with FPSC", style = MaterialTheme.typography.titleMedium)
            Text("Manzil is a private study project. It is not made by, linked to or approved by the Federal Public Service Commission. Always check the official FPSC website for exam rules, syllabus and dates.", style = MaterialTheme.typography.bodyMedium)
        }
        Panel(MaterialTheme.colorScheme.surfaceVariant) {
            Text("About the content", style = MaterialTheme.typography.titleMedium)
            Text("Lessons list their sources. Facts that still need checking are marked \"Needs review\". If you find a mistake, tell the owner.", style = MaterialTheme.typography.bodyMedium)
        }
        Panel(MaterialTheme.colorScheme.surfaceVariant) {
            Text("Writing check and privacy", style = MaterialTheme.typography.titleMedium)
            Text("The writing check sends your photo and text to Google Gemini using your own key. Free-tier content may be used and reviewed by Google, so do not write your name or private details on the page. Everything else stays on your phone.", style = MaterialTheme.typography.bodyMedium)
        }
        Panel(MaterialTheme.colorScheme.surfaceVariant) {
            Text("Licences", style = MaterialTheme.typography.titleMedium)
            Text("Urdu font: Noto Nastaliq Urdu, SIL Open Font License 1.1.\nBuilt with Android Jetpack (Apache License 2.0).\nNews summaries are written fresh from headlines; each story links to its original source.", style = MaterialTheme.typography.bodyMedium)
        }
        TextButton(onClick = { app.back() }) { Text("Back") }
    }
}
