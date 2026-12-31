package com.irtaza.manzil.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.irtaza.manzil.AppController
import com.irtaza.manzil.R
import com.irtaza.manzil.Screen
import com.irtaza.manzil.data.Course
import com.irtaza.manzil.ui.theme.LocalSpacing

fun parseColour(hex: String, fallback: Color): Color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(fallback)

private fun cap(s: String) = s.replaceFirstChar(Char::uppercase)

@Composable
fun HomeScreen(app: AppController) {
    val sp = LocalSpacing.current
    val repo = app.repo
    val cat = repo.catalog
    var section by remember { mutableStateOf(repo.settings.section.takeIf { cat.section(it) != null } ?: cat.sections.first().id) }
    val sec = cat.section(section)!!
    val enrolled = repo.activeCourses(section)
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = sp.screen, vertical = sp.m),
        verticalArrangement = Arrangement.spacedBy(sp.l),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.manzil_logo), contentDescription = null, modifier = Modifier.size(52.dp).clip(MaterialTheme.shapes.medium))
            Spacer(Modifier.width(sp.m))
            Column(Modifier.weight(1f)) {
                Text("Manzil", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
                Text("One step closer every day", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { app.open(Screen.Settings) }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Settings") }
        }
        if (cat.sections.size > 1) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                cat.sections.forEachIndexed { i, s ->
                    SegmentedButton(selected = s.id == section, onClick = { section = s.id; repo.settings.section = s.id },
                        shape = SegmentedButtonDefaults.itemShape(i, cat.sections.size)) { Text(s.title) }
                }
            }
        }
        if (sec.summary.isNotBlank()) Text(sec.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

        if (enrolled.isEmpty()) {
            Text("Choose your path", style = MaterialTheme.typography.titleLarge)
            Text("Pick a course. You can run several side by side, and each keeps its own place.", style = MaterialTheme.typography.bodyLarge)
            cat.coursesIn(section).forEach { c -> CourseChoice(app, c) }
        } else {
            enrolled.forEach { c -> CourseCard(app, c, parseColour(sec.accent, MaterialTheme.colorScheme.primary)) }
            TextButton(onClick = { app.open(Screen.Courses(section)) }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Add or change a course") }
        }

        Text("Subjects", style = MaterialTheme.typography.titleMedium)
        cat.subjectsIn(section).groupBy { it.group }.forEach { (group, subs) ->
            if (group.isNotBlank()) Text(group, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            subs.forEach { s ->
                val n = s.lessonIds.count { repo.lesson(it) != null }
                val done = s.lessonIds.count { repo.lessonDoneAnywhere(it) }
                val span = if (s.levels.size > 1) "${cap(s.levels.first())} to ${cap(s.levels.last())}" else cap(s.levels.firstOrNull() ?: "")
                MenuCard(s.title, if (n == 0) "Lessons are being written · $span" else "$done of $n lessons done · $span",
                    if (s.priority <= 2 && section == "navy") "★" else "") { app.open(Screen.Subject(s.id)) }
            }
        }

        val due = repo.dueReviews(section).size
        Text("Practice", style = MaterialTheme.typography.titleMedium)
        MenuCard("Revision", if (due > 0) "$due ${if (due == 1) "question" else "questions"} to revise today" else "Nothing due today", if (due > 0) "$due" else "") {
            app.open(Screen.Revision(null, 0))
        }
        MenuCard("Games", if (section == "navy") "Night-watch, day shapes, ship spotter, nav-maths and more" else "Timeline, words, precis, fallacies, maths and more") { app.open(Screen.Games(null, 0)) }
        if (section == "navy") MenuCard("Bridge night mode", "Turn a ship and watch its lights change") { app.open(Screen.Bridge) }
        MenuCard("Tests", "Topic tests, weekly tests and timed mocks") { app.open(Screen.Test(null)) }
        MenuCard("News", "Up to 5 Pakistan and 5 world stories") { app.open(Screen.News(null, 0)) }
        if (section == "css") MenuCard("Writing check", "Photograph your handwriting and get it marked") { app.open(Screen.Writing("", null, 0)) }
        MenuCard("My notes and mistakes", "Key points, highlights and every question you missed") { app.open(Screen.Notes(null)) }
        TextButton(onClick = { app.open(Screen.About) }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("About Manzil") }
    }
}

private fun courseLine(c: Course) =
    if (c.kind == "revision") "${c.days} days · ${c.subtitle}" else "${c.days} days · ${c.subtitle} · ${c.lessonsPerDay} lessons a day"

@Composable
private fun CourseChoice(app: AppController, c: Course) {
    MenuCard(title = c.title, subtitle = courseLine(c), label = "Start") {
        app.repo.rejoin(c.id)
        app.open(Screen.Day(c.id, app.repo.currentDay(c)))
    }
}

@Composable
private fun CourseCard(app: AppController, c: Course, accent: Color) {
    val sp = LocalSpacing.current
    val repo = app.repo
    val done = repo.daysTravelled(c)
    val day = repo.currentDay(c)
    Card(colors = CardDefaults.cardColors(containerColor = accent, contentColor = Color.White), shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(sp.l), verticalArrangement = Arrangement.spacedBy(sp.s)) {
            Text("${c.title} · ${c.subtitle}", style = MaterialTheme.typography.labelLarge)
            Text("$done ${if (done == 1) "day" else "days"} travelled, ${c.days - done} to go", style = MaterialTheme.typography.titleLarge)
            LinearProgressIndicator(
                progress = { done / c.days.toFloat() },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                color = MaterialTheme.colorScheme.tertiary, trackColor = Color.White.copy(alpha = 0.25f), drawStopIndicator = {},
            )
            Text("Day $day today · about ${minutesText(c.plan.total)}", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(sp.s)) {
                Button(onClick = { app.open(Screen.Day(c.id, day)) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = accent),
                    modifier = Modifier.weight(1f).heightIn(min = sp.minTouch)) { Text("Continue Day $day") }
                OutlinedButton(onClick = { app.open(Screen.Road(c.id)) }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Road", color = Color.White) }
            }
        }
    }
}

@Composable
fun CoursesScreen(app: AppController, section: String) {
    val repo = app.repo
    Page(app, "${repo.catalog.section(section)?.title ?: ""} courses") {
        Text("You can run several courses at once. Each one keeps its own progress.", style = MaterialTheme.typography.bodyLarge)
        repo.catalog.coursesIn(section).forEach { c ->
            val e = repo.enrollments.firstOrNull { it.courseId == c.id }
            val p = c.plan
            MenuCard(
                c.title,
                courseLine(c) + "\nEach day: " + listOfNotNull(
                    p.lessons.takeIf { it > 0 }?.let { "$it min lessons" }, p.revision.takeIf { it > 0 }?.let { "$it revision" },
                    p.games.takeIf { it > 0 }?.let { "$it games" }, p.news.takeIf { it > 0 }?.let { "$it news" }).joinToString(", "),
                when { e?.active == true -> "Open"; e != null -> "Resume"; else -> "Start" },
            ) { repo.rejoin(c.id); app.replace(Screen.Road(c.id)) }
            if (e?.active == true) TextButton(onClick = { repo.leave(c.id) }) { Text("Pause ${c.title} (progress is kept)") }
        }
    }
}

@Composable
fun SubjectScreen(app: AppController, subjectId: String) {
    val repo = app.repo
    val s = repo.catalog.subject(subjectId) ?: return Page(app, "Subject") { Text("Subject not found.") }
    val courseId = "subject:${s.id}"
    Page(app, s.title) {
        if (s.urdu.isNotBlank()) UrduText(s.urdu)
        if (s.summary.isNotBlank()) Text(s.summary, style = MaterialTheme.typography.bodyLarge)
        if (s.disclaimer.isNotBlank()) SmallNote(s.disclaimer)
        if (s.id == "ror") MenuCard("Bridge night mode", "Turn a ship and see which lights show") { app.open(Screen.Bridge) }
        if (s.lessonIds.any { id -> repo.lesson(id)?.visual?.figures?.any { it.kind == "image" } == true }) {
            MenuCard("Photo gallery", "Every picture in this subject, with credits") { app.open(Screen.Gallery(s.id)) }
        }
        MenuCard("Test this subject", "Questions from the lessons you have done") { app.open(Screen.Test("topic:${s.id}")) }
        if (s.modules.isEmpty()) SmallNote("The first lessons of this subject are being written. They download by themselves.")
        repo.catalog.levels.forEach { lv ->
            val mods = s.modules.filter { it.level == lv.id }
            if (mods.isEmpty()) return@forEach
            Text(lv.title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            mods.forEach { m ->
                Text(m.title, style = MaterialTheme.typography.titleMedium)
                m.lessons.forEach { id ->
                    val l = repo.lesson(id) ?: return@forEach
                    val done = repo.lessonDoneAnywhere(id)
                    val pr = repo.progressFor(courseId, id)
                    MenuCard(l.title, "${l.minutes} min", when { done -> "Done ✓"; pr != null -> "Continue"; else -> "Start" }) {
                        app.open(Screen.Lesson(courseId, id))
                    }
                }
            }
        }
    }
}

@Composable
fun RoadScreen(app: AppController, courseId: String) {
    val sp = LocalSpacing.current
    val repo = app.repo
    val course = repo.course(courseId) ?: return Page(app, "Course") { Text("Course not found.") }
    val colors = MaterialTheme.colorScheme
    val current = repo.currentDay(course)
    val planner = remember(repo.contentVersion) { repo.planner }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(app, course.title)
        LazyColumn(state = rememberLazyListState(initialFirstVisibleItemIndex = (current - 2).coerceAtLeast(0)), modifier = Modifier.fillMaxSize()) {
            items((1..course.days).toList(), key = { it }) { day ->
                val lessons = planner.lessonsForDay(course, day)
                val completed = repo.dayComplete(course, day)
                val started = lessons.any { repo.progressFor(courseId, it) != null }
                val open = lessons.isNotEmpty() || course.kind == "revision"
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable { app.open(Screen.Day(courseId, day)) }.padding(horizontal = sp.screen),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(28.dp).heightIn(min = 72.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.width(2.dp).height(72.dp).background(colors.outline))
                        Box(Modifier.size(if (open) 18.dp else 10.dp).clip(CircleShape).background(when { completed -> colors.tertiary; open -> colors.primary; else -> colors.outline }))
                    }
                    Spacer(Modifier.width(sp.m))
                    Column(Modifier.weight(1f)) {
                        val tags = listOfNotNull(
                            planner.subjectOfDay(course, day)?.title, "writing day".takeIf { planner.isWritingDay(course, day) },
                            "test day".takeIf { planner.isTestDay(course, day) })
                        Text("Day $day" + tags.joinToString("") { " · $it" }, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        Text(
                            when {
                                course.kind == "revision" -> "Revision and mixed recall"
                                lessons.isNotEmpty() -> lessons.mapNotNull { repo.lesson(it)?.title }.joinToString(" · ")
                                else -> "Lessons are being written"
                            },
                            style = if (open) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                            color = if (open) colors.onBackground else colors.onSurfaceVariant, maxLines = 2,
                        )
                    }
                    Text(when { completed -> "Done"; started -> "Started"; day == current -> "Today"; else -> "" },
                        style = MaterialTheme.typography.labelMedium, color = if (completed) colors.onBackground else colors.primary, textAlign = TextAlign.End)
                }
            }
        }
    }
}

@Composable
fun DayScreen(app: AppController, courseId: String, day: Int) {
    val repo = app.repo
    val course = repo.course(courseId) ?: return Page(app, "Day") { Text("Course not found.") }
    val planner = remember(repo.contentVersion) { repo.planner }
    val lessons = planner.lessonsForDay(course, day)
    val writing = planner.isWritingDay(course, day)
    val testDay = planner.isTestDay(course, day)
    val p = course.plan
    var n = 0
    Page(app, "Day $day of ${course.days}") {
        Text(course.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text("About ${minutesText(p.total)} today", style = MaterialTheme.typography.headlineSmall)
        planner.subjectOfDay(course, day)?.let { Text("Today's subject: ${it.title}", style = MaterialTheme.typography.titleMedium) }

        if (course.kind != "revision") {
            Text("${++n}. Lessons · ${p.lessons} min", style = MaterialTheme.typography.titleMedium)
            if (lessons.isEmpty()) SmallNote("The lessons for this day are being written and download by themselves. Revision and games work meanwhile.")
            lessons.forEach { id ->
                val l = repo.lesson(id) ?: return@forEach
                val pr = repo.progressFor(courseId, id)
                MenuCard(l.title, "${repo.catalog.subject(l.subject)?.title ?: ""} · about ${l.minutes} min" +
                    (if (pr != null && !pr.completed) " · step ${pr.stepIndex + 1} of 9" else ""),
                    when { pr?.completed == true -> "Done ✓"; pr != null -> "Continue"; else -> "Start" }) { app.open(Screen.Lesson(courseId, id)) }
            }
        }

        val due = repo.dueReviews(course.section).size
        Text("${++n}. Revision · ${p.revision} min", style = MaterialTheme.typography.titleMedium)
        MenuCard("Revise", if (due > 0) "$due ${if (due == 1) "question" else "questions"} due, plus mixed recall" else "Mixed recall from lessons you have done. Missed questions return after 1, 3, 7, 16 and 35 days.",
            if (repo.partDone(courseId, day, "revision")) "Done ✓" else "Open") { app.open(Screen.Revision(courseId, day)) }

        if (testDay) {
            Text("${++n}. Test", style = MaterialTheme.typography.titleMedium)
            MenuCard(if (course.kind == "revision") "Timed mock" else "Weekly test", "Questions from what you have studied, with time per question",
                if (repo.partDone(courseId, day, "test")) "Done ✓" else "Open") { app.open(Screen.Test("course:$courseId:$day")) }
        }
        if (writing) {
            Text("${++n}. Writing · ${p.games + p.news} min", style = MaterialTheme.typography.titleMedium)
            val prompt = WRITING_PROMPTS[(day / course.writingEvery.coerceAtLeast(1)) % WRITING_PROMPTS.size]
            MenuCard("Write by hand, then check", prompt, if (repo.partDone(courseId, day, "writing")) "Done ✓" else "Open") { app.open(Screen.Writing(prompt, courseId, day)) }
        } else {
            if (p.games > 0) {
                Text("${++n}. Games · ${p.games} min", style = MaterialTheme.typography.titleMedium)
                MenuCard("Play a learning game", "Every game uses your lessons", if (repo.partDone(courseId, day, "games")) "Done ✓" else "Open") { app.open(Screen.Games(courseId, day)) }
            }
            if (p.news > 0) {
                Text("${++n}. News · ${p.news} min", style = MaterialTheme.typography.titleMedium)
                MenuCard("Today's news", "Short summaries and why they matter", if (repo.partDone(courseId, day, "news")) "Done ✓" else "Open") { app.open(Screen.News(courseId, day)) }
            }
        }
        if (repo.dayComplete(course, day)) {
            Panel(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.25f)) { Text("Day $day complete. One step closer.", style = MaterialTheme.typography.titleMedium) }
        }
    }
}

val WRITING_PROMPTS = listOf(
    "Write one paragraph (120-150 words): Why is education important for Pakistan's future?",
    "Write a précis of any newspaper editorial you read this week, in about one third of its length.",
    "Write one paragraph (120-150 words): The role of youth in national development.",
    "Write an essay outline (thesis and 5 main points): Climate change and Pakistan.",
    "Write one paragraph (120-150 words): Is social media a blessing or a curse?",
    "Write one paragraph (120-150 words): What did the Lahore Resolution of 1940 ask for, and why does it still matter?",
)
