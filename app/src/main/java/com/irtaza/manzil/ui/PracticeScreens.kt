package com.irtaza.manzil.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.irtaza.manzil.AppController
import com.irtaza.manzil.Screen
import com.irtaza.manzil.data.Colregs
import com.irtaza.manzil.data.Question
import com.irtaza.manzil.data.Scheduler
import com.irtaza.manzil.ui.theme.Brand
import com.irtaza.manzil.ui.theme.LocalSpacing
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

/** One revision card: a due review, or (when nothing is due) a mixed-recall question from a finished lesson. */
private data class RevCard(val lessonId: String, val qIndex: Int, val due: Boolean)

/** Missed questions come back after 1, 3, 7, 16 and 35 days. A fast correct answer can skip a box. */
@Composable
fun RevisionScreen(app: AppController, courseId: String?, day: Int) {
    val repo = app.repo
    val sp = LocalSpacing.current
    val section = courseId?.let { repo.course(it)?.section } ?: repo.settings.section
    // Take the list once, so answering does not reshuffle it.
    val cards = remember {
        val due = Scheduler.order(repo.dueReviews(section), { it.ease }, { repo.catalog.subjectOf(it.lessonId)?.id ?: "" })
            .map { RevCard(it.lessonId, it.qIndex, true) }
        if (due.size >= 5) due.take(40) else {
            val dueKeys = due.map { it.lessonId to it.qIndex }.toSet()
            val done = repo.progress.values.filter { it.completed }.map { it.lessonId }.distinct()
                .filter { repo.catalog.subjectOf(it)?.section == section }
            val mixed = done.flatMap { id -> repo.lesson(id)?.quiz?.indices?.map { RevCard(id, it, false) } ?: emptyList() }
                .filter { (it.lessonId to it.qIndex) !in dueKeys }.shuffled().take(10 - due.size)
            due + mixed
        }
    }
    var i by rememberSaveable { mutableIntStateOf(0) }
    var chosen by rememberSaveable { mutableIntStateOf(-1) }
    var right by rememberSaveable { mutableIntStateOf(0) }
    var shownAt by remember(i) { mutableLongStateOf(System.currentTimeMillis()) }

    Page(app, "Revision") {
        if (cards.isEmpty()) {
            Text("Nothing to revise yet.", style = MaterialTheme.typography.headlineSmall)
            Text("Finish a lesson first. Questions you miss come back after 1 day, then 3, 7, 16 and 35 days, until you know them.", style = MaterialTheme.typography.bodyLarge)
            if (courseId != null) Button(onClick = { repo.markPart(courseId, day, "revision"); app.back() }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Mark revision done") }
            return@Page
        }
        if (i >= cards.size) {
            Text("Revision done", style = MaterialTheme.typography.headlineSmall)
            Text("$right of ${cards.size} correct. Correct ones come back later; missed ones come back tomorrow.", style = MaterialTheme.typography.bodyLarge)
            Button(onClick = { if (courseId != null) repo.markPart(courseId, day, "revision"); app.back() }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Finish") }
            return@Page
        }
        val card = cards[i]
        val lesson = repo.lesson(card.lessonId)
        val q = lesson?.quiz?.getOrNull(card.qIndex)
        if (lesson == null || q == null) { i++; return@Page }
        val review = repo.reviews[card.lessonId to card.qIndex]
        val startBox = remember(i) { review?.stage }   // the box before answering
        Text("Question ${i + 1} of ${cards.size} · from \"${lesson.title}\"", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(
            when {
                !card.due || startBox == null -> "Mixed recall"
                chosen == -1 -> "Box ${startBox + 1} of ${Scheduler.INTERVALS.size}"
                review == null -> "Learned: it will not come back."
                else -> "Box ${startBox + 1} → box ${review.stage + 1}. Next time in ${Scheduler.INTERVALS[review.stage]} ${if (Scheduler.INTERVALS[review.stage] == 1L) "day" else "days"}."
            }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        QuestionBlock(q, chosen) { c ->
            chosen = c
            val ok = c == q.answer
            if (ok) right++
            val fast = System.currentTimeMillis() - shownAt < 8_000
            if (card.due) repo.recordRevisionAnswer(card.lessonId, card.qIndex, ok, fast, q.options[c])
            else if (!ok) repo.recordMiss("revision", card.lessonId, card.qIndex, q.options[c])
        }
        if (chosen != -1) Button(onClick = { i++; chosen = -1 }, modifier = Modifier.fillMaxWidth().heightIn(min = sp.minTouch)) { Text("Next") }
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
        OptionRow(option, border, when { !reveal -> if (i == chosen) "•" else ""; i == q.answer -> "✓"; i == chosen -> "✕"; else -> "" }, enabled = chosen == -1) { onChoose(i) }
    }
    if (chosen != -1 && showFeedback) {
        Panel {
            Text(if (chosen == q.answer) "Correct." else "Not quite. That's how we learn.", style = MaterialTheme.typography.titleMedium)
            if (q.why.isNotBlank()) Text(q.why, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private val NOTE_KINDS = listOf("keypoints" to "Key points", "highlights" to "Highlights", "mistakes" to "My own notes on mistakes")

private fun share(context: android.content.Context, subject: String, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, "Export notes"))
}

/** Personal notes. With a lesson: edit that lesson's notes. Without: every lesson with notes, the mistake log, and export. */
@Composable
fun NotesScreen(app: AppController, lessonId: String?) {
    val repo = app.repo
    val sp = LocalSpacing.current
    val context = LocalContext.current
    if (lessonId == null) {
        var tab by rememberSaveable { mutableIntStateOf(0) }
        Page(app, "My notes") {
            Row(horizontalArrangement = Arrangement.spacedBy(sp.s)) {
                FilterChip(tab == 0, { tab = 0 }, { Text("Notes") })
                FilterChip(tab == 1, { tab = 1 }, { Text("My mistakes (${repo.mistakes.size})") })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(sp.s)) {
                OutlinedButton(onClick = { share(context, "Manzil notes", repo.notesMarkdown()) }) { Text("Export Markdown") }
                OutlinedButton(onClick = { share(context, "Manzil notes (JSON)", notesJson(app)) }) { Text("Export JSON") }
            }
            if (tab == 1) {
                if (repo.mistakes.isEmpty()) Text("No mistakes logged yet. Every question you miss is saved here, with the right answer.", style = MaterialTheme.typography.bodyLarge)
                repo.mistakes.sortedByDescending { it.at }.take(200).forEach { m ->
                    Panel(MaterialTheme.colorScheme.surfaceContainer) {
                        Text(m.question, style = MaterialTheme.typography.titleSmall)
                        Text("You chose: ${m.chosen}", style = MaterialTheme.typography.bodyMedium, color = Brand.Wrong)
                        Text("Answer: ${m.correct}", style = MaterialTheme.typography.bodyMedium, color = Brand.Correct)
                        if (m.why.isNotBlank()) Text(m.why, style = MaterialTheme.typography.bodySmall)
                        Text("${repo.lesson(m.lessonId)?.title ?: m.lessonId} · ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(m.at))}", style = MaterialTheme.typography.labelSmall)
                    }
                }
                return@Page
            }
            val withNotes = repo.notes.values.filter { it.text.isNotBlank() }.map { it.lessonId }
            val all = (withNotes + repo.progress.keys.map { it.second }).distinct()
            if (all.isEmpty()) Text("Notes appear here once you start a lesson.", style = MaterialTheme.typography.bodyLarge)
            all.forEach { id ->
                val n = NOTE_KINDS.count { repo.note(id, it.first).isNotBlank() }
                MenuCard(repo.lesson(id)?.title ?: id, if (n == 0) "No notes yet" else "$n of 3 note pages filled", "Open") { app.open(Screen.Notes(id)) }
            }
        }
        return
    }
    val title = repo.lesson(lessonId)?.title ?: lessonId
    Page(app, "Notes · $title") {
        Text("Saved on this phone as you type. Content updates never change your notes.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        NOTE_KINDS.forEach { (kind, label) ->
            var text by remember(lessonId, kind) { mutableStateOf(repo.note(lessonId, kind)) }
            OutlinedTextField(text, { text = it; repo.saveNote(lessonId, kind, it) }, label = { Text(label) }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp))
        }
        val missed = repo.mistakes.filter { it.lessonId == lessonId }
        if (missed.isNotEmpty()) {
            Text("Missed in this lesson", style = MaterialTheme.typography.titleMedium)
            missed.distinctBy { it.question }.forEach { Text("• ${it.question} → ${it.correct}", style = MaterialTheme.typography.bodyMedium) }
        }
        OutlinedButton(onClick = { app.back() }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Done") }
    }
}

private fun notesJson(app: AppController): String {
    val repo = app.repo
    val notes = JSONArray()
    repo.notes.values.filter { it.text.isNotBlank() }.forEach {
        notes.put(JSONObject().put("lesson", it.lessonId).put("title", repo.lesson(it.lessonId)?.title ?: "").put("kind", it.kind).put("text", it.text).put("updatedAt", it.updatedAt))
    }
    val mistakes = JSONArray()
    repo.mistakes.forEach { mistakes.put(JSONObject().put("lesson", it.lessonId).put("question", it.question).put("chosen", it.chosen).put("correct", it.correct).put("why", it.why).put("at", it.at)) }
    return JSONObject().put("app", "Manzil").put("notes", notes).put("mistakes", mistakes).toString(2)
}

private val CATEGORY_NAMES = mapOf(
    "power" to "Power-driven", "sailing" to "Sailing", "towing" to "Towing and pushing", "nuc" to "Not under command",
    "ram" to "Restricted in ability to manoeuvre", "cbd" to "Constrained by draught", "fishing" to "Fishing",
    "anchor" to "Anchored and aground", "pilot" to "Pilot", "aground" to "Aground",
)

/** Interactive Rule 20-31 trainer: pick a vessel and turn it; see which lights an observer would see. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BridgeScreen(app: AppController) {
    val t = remember { Colregs.parse(app.repo.colregs) }
    if (t.vessels.isEmpty()) return Page(app, "Bridge night mode") { Text("The rules table is still downloading.") }
    var vesselId by rememberSaveable { mutableStateOf(t.vessels.first().id) }
    var rel by rememberSaveable { mutableFloatStateOf(0f) }
    var hull by rememberSaveable { mutableStateOf(true) }
    var category by rememberSaveable { mutableStateOf(t.vessels.first().category) }
    val v = t.vessel(vesselId) ?: t.vessels.first()
    Page(app, "Bridge night mode") {
        SmallNote("For study only. Not for real navigation: always use official, current publications at sea.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            t.vessels.map { it.category }.distinct().forEach { c -> FilterChip(c == category, { category = c }, { Text(CATEGORY_NAMES[c] ?: c.replaceFirstChar(Char::uppercase)) }) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            t.vessels.filter { it.category == category }.forEach { x -> FilterChip(x.id == vesselId, { vesselId = x.id }, { Text(x.name) }) }
        }
        NightView(t, v, rel, showHull = hull)
        Text("You are looking at her ${Colregs.aspectName(rel)}. Lights seen: ${Colregs.describe(Colregs.visible(t, v, rel)).ifBlank { "none" }}.",
            style = MaterialTheme.typography.bodyLarge)
        Text("Turn the ship: ${rel.toInt()}° from her bow", style = MaterialTheme.typography.labelLarge)
        Slider(rel, { rel = it }, valueRange = 0f..359f)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("Bow" to 0f, "Stbd" to 90f, "Stern" to 180f, "Port" to 270f).forEach { (n, a) -> TextButton(onClick = { rel = a }) { Text(n) } }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(hull, { hull = it }); Text("Show the ship outline (turn off for lights only)")
        }
        Text("From above", style = MaterialTheme.typography.titleMedium)
        ArcsView(t, v, observer = rel)
        Panel(MaterialTheme.colorScheme.surfaceContainer) {
            Text("${v.name} · ${v.rule}", style = MaterialTheme.typography.titleMedium)
            if (v.note.isNotBlank()) Text(v.note, style = MaterialTheme.typography.bodyMedium)
            if (v.shapes.isNotEmpty()) { Text("By day", style = MaterialTheme.typography.labelLarge); DayShapes(v.shapes) }
            if (v.sound.isNotBlank()) {
                Text("In restricted visibility", style = MaterialTheme.typography.labelLarge)
                SignalView(v.sound, Colregs.patternWords(v.sound))
            }
        }
    }
}

/** Every licensed picture of a subject, with credits (the Indian Orbit spotter cards live here too). */
@Composable
fun GalleryScreen(app: AppController, subjectId: String) {
    val repo = app.repo
    val s = repo.catalog.subject(subjectId)
    val figures = remember(subjectId, repo.contentVersion) {
        (s?.lessonIds ?: emptyList()).mapNotNull { repo.lesson(it) }.flatMap { it.visual.figures + listOfNotNull(it.activity.figure) }
            .filter { it.kind == "image" && it.image.isNotBlank() }.distinctBy { it.image }
    }
    Page(app, "${s?.title ?: "Subject"} gallery") {
        if (subjectId == "indian-orbit") SmallNote("Open sources only. Each fact is dated; navies change, so check the date.")
        if (figures.isEmpty()) Text("No pictures yet. They arrive with new lessons.")
        figures.forEach { FigureCard(repo, it) }
    }
}

@Composable
fun AboutScreen(app: AppController) {
    val version = remember { runCatching { app.repo.packageVersion() }.getOrDefault("") }
    Page(app, "About Manzil") {
        Text("Manzil (منزل)", style = MaterialTheme.typography.headlineSmall)
        Text("A free study app for the CSS exam and Pakistan Navy subjects. Version $version · content ${app.repo.contentVersion}.", style = MaterialTheme.typography.bodyLarge)
        Panel {
            Text("Not affiliated", style = MaterialTheme.typography.titleMedium)
            Text("Not affiliated with FPSC or any government/military authority. Manzil is a private study project. Always check the official FPSC website for exam rules, syllabus and dates.", style = MaterialTheme.typography.bodyMedium)
        }
        Panel(MaterialTheme.colorScheme.surfaceVariant) {
            Text("About the content", style = MaterialTheme.typography.titleMedium)
            Text("Lessons are written by AI from public sources and checked by a second AI pass against those sources before they are published. Each lesson lists its sources. Navy lessons use public, unclassified material only. Navigation lessons are for study only. If you find a mistake, tell the owner.", style = MaterialTheme.typography.bodyMedium)
        }
        Panel(MaterialTheme.colorScheme.surfaceVariant) {
            Text("Writing check and privacy", style = MaterialTheme.typography.titleMedium)
            Text("The writing check sends your photo and text to Google Gemini using your own key. Free-tier content may be used and reviewed by Google, so do not write your name or private details on the page. Everything else stays on your phone.", style = MaterialTheme.typography.bodyMedium)
        }
        Panel(MaterialTheme.colorScheme.surfaceVariant) {
            Text("Licences", style = MaterialTheme.typography.titleMedium)
            Text("Urdu font: Noto Nastaliq Urdu, SIL Open Font License 1.1.\nPhotos: Wikimedia Commons, credited under each picture with its licence.\nCOLREGs wording checked against the US Coast Guard Navigation Rules (public domain).\nQR reading: ZXing (Apache License 2.0). Built with Android Jetpack (Apache License 2.0).\nNews summaries are written fresh from headlines; each story links to its original source.", style = MaterialTheme.typography.bodyMedium)
        }
        TextButton(onClick = { app.back() }) { Text("Back") }
    }
}
