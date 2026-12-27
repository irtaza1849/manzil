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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.irtaza.manzil.AppController
import com.irtaza.manzil.R
import com.irtaza.manzil.Screen
import com.irtaza.manzil.data.Course
import com.irtaza.manzil.ui.theme.LocalSpacing

@Composable
fun HomeScreen(app: AppController) {
    val sp = LocalSpacing.current
    val repo = app.repo
    val enrolled = repo.enrollments.mapNotNull { repo.course(it.courseId) }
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

        if (enrolled.isEmpty()) {
            Text("Choose your path", style = MaterialTheme.typography.titleLarge)
            Text("Pick how much time you have each day. You can add more courses later, and run them side by side.", style = MaterialTheme.typography.bodyLarge)
            repo.courses.forEach { c -> CourseChoice(app, c) }
        } else {
            enrolled.forEach { c -> CourseCard(app, c) }
            val due = repo.dueReviews().size
            Text("Practice", style = MaterialTheme.typography.titleMedium)
            MenuCard("Revision", if (due > 0) "$due ${if (due == 1) "question" else "questions"} to revise today" else "Nothing due today", if (due > 0) "$due" else "") {
                app.open(Screen.Revision(null, 0))
            }
            MenuCard("Games", "Timeline, word builder, mental maths, memory palace") { app.open(Screen.Games(null, 0)) }
            MenuCard("Practice test", "Mixed questions from lessons you have done") { app.open(Screen.Test(null)) }
            MenuCard("News", "Up to 5 national and 5 international stories") { app.open(Screen.News(null, 0)) }
            MenuCard("Writing check", "Photograph your handwriting and get it marked") {
                app.open(Screen.Writing("", null, 0))
            }
            MenuCard("My notes", "Key points, mistakes and highlights") { app.open(Screen.Notes(null)) }
            TextButton(onClick = { app.open(Screen.Courses) }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Add or change a course") }
        }
        TextButton(onClick = { app.open(Screen.About) }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("About Manzil") }
    }
}

@Composable
private fun CourseChoice(app: AppController, c: Course) {
    MenuCard(
        title = c.title,
        subtitle = "${c.days} days · ${c.subtitle} · ${c.lessonsPerDay} lessons a day",
        label = "Start",
    ) {
        app.repo.enroll(c.id)
        app.open(Screen.Day(c.id, app.repo.currentDay(c)))
    }
}

@Composable
private fun CourseCard(app: AppController, c: Course) {
    val sp = LocalSpacing.current
    val repo = app.repo
    val done = repo.daysTravelled(c)
    val day = repo.currentDay(c)
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.fillMaxWidth().padding(sp.l), verticalArrangement = Arrangement.spacedBy(sp.s)) {
            Text("${c.title} · ${c.subtitle}", style = MaterialTheme.typography.labelLarge)
            Text("$done ${if (done == 1) "day" else "days"} travelled, ${c.days - done} to go", style = MaterialTheme.typography.titleLarge)
            LinearProgressIndicator(
                progress = { done / c.days.toFloat() },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                color = MaterialTheme.colorScheme.tertiary,
                trackColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.25f),
                drawStopIndicator = {},
            )
            Text("Day $day today · about ${minutesText(c.plan.total)}", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(sp.s)) {
                Button(
                    onClick = { app.open(Screen.Day(c.id, day)) },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.onPrimary, contentColor = MaterialTheme.colorScheme.primary),
                    modifier = Modifier.weight(1f).heightIn(min = sp.minTouch),
                ) { Text("Continue Day $day") }
                OutlinedButton(onClick = { app.open(Screen.Road(c.id)) }, modifier = Modifier.heightIn(min = sp.minTouch)) {
                    Text("Road", color = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }
    }
}

@Composable
fun CoursesScreen(app: AppController) {
    Page(app, "Courses") {
        Text("You can run several courses at once. Each one keeps its own progress.", style = MaterialTheme.typography.bodyLarge)
        app.repo.courses.forEach { c ->
            val started = app.repo.enrollments.any { it.courseId == c.id }
            MenuCard(
                c.title,
                "${c.days} days · ${c.subtitle}\nEach day: ${c.plan.lessons} min lessons, ${c.plan.revision} revision, ${c.plan.games} games, ${c.plan.news} news",
                if (started) "Open" else "Start",
            ) {
                app.repo.enroll(c.id)
                app.replace(Screen.Road(c.id))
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
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(app, course.title)
        LazyColumn(state = rememberLazyListState(initialFirstVisibleItemIndex = (current - 2).coerceAtLeast(0)), modifier = Modifier.fillMaxSize()) {
            items((1..course.days).toList(), key = { it }) { day ->
                val lessons = repo.lessonsForDay(course, day)
                val completed = repo.dayComplete(course, day)
                val started = lessons.any { repo.progressFor(courseId, it) != null }
                val open = lessons.isNotEmpty()
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 72.dp)
                        .clickable { app.open(Screen.Day(courseId, day)) }
                        .padding(horizontal = sp.screen),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(28.dp).heightIn(min = 72.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.width(2.dp).height(72.dp).background(colors.outline))
                        Box(
                            Modifier.size(if (open) 18.dp else 10.dp).clip(CircleShape).background(
                                when {
                                    completed -> colors.tertiary
                                    open -> colors.primary
                                    else -> colors.outline
                                }
                            )
                        )
                    }
                    Spacer(Modifier.width(sp.m))
                    Column(Modifier.weight(1f)) {
                        Text("Day $day" + if (repo.isWritingDay(course, day)) " · writing day" else "", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        Text(
                            if (open) lessons.mapNotNull { repo.lessonInfo(it)?.title }.joinToString(" · ") else "Lessons not written yet",
                            style = if (open) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                            color = if (open) colors.onBackground else colors.onSurfaceVariant,
                            maxLines = 2,
                        )
                    }
                    Text(
                        when {
                            completed -> "Done"
                            started -> "Started"
                            day == current -> "Today"
                            else -> ""
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (completed) colors.onBackground else colors.primary,
                        textAlign = TextAlign.End,
                    )
                }
            }
        }
    }
}

@Composable
fun DayScreen(app: AppController, courseId: String, day: Int) {
    val repo = app.repo
    val course = repo.course(courseId) ?: return Page(app, "Day") { Text("Course not found.") }
    val lessons = repo.lessonsForDay(course, day)
    val writing = repo.isWritingDay(course, day)
    val p = course.plan
    Page(app, "Day $day of ${course.days}") {
        Text(course.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text("About ${minutesText(p.total)} today", style = MaterialTheme.typography.headlineSmall)
        Text(
            if (writing) "Lessons ${p.lessons} min · revision ${p.revision} min · writing ${p.games + p.news} min (writing replaces games and news today)"
            else "Lessons ${p.lessons} min · revision ${p.revision} min · games ${p.games} min · news ${p.news} min",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Text("1. Lessons · ${p.lessons} min", style = MaterialTheme.typography.titleMedium)
        if (lessons.isEmpty()) {
            SmallNote("The lessons for this day are not written yet. New lessons download by themselves when they are published. You can still do revision, games and news.")
        }
        lessons.forEach { id ->
            val info = repo.lessonInfo(id)
            val pr = repo.progressFor(courseId, id)
            val lesson = repo.lesson(id)
            MenuCard(
                info?.title ?: id,
                "${info?.subject ?: ""} · about ${info?.minutes ?: 7} min" + (if (pr != null && !pr.completed && lesson != null) " · step ${pr.stepIndex + 1} of ${lesson.steps.size}" else ""),
                when {
                    pr?.completed == true -> "Done ✓"
                    pr != null -> "Continue"
                    else -> "Start"
                },
            ) { app.open(Screen.Lesson(courseId, id)) }
        }

        val due = repo.dueReviews().size
        Text("2. Revision · ${p.revision} min", style = MaterialTheme.typography.titleMedium)
        MenuCard(
            "Revise missed questions",
            if (due > 0) "$due ${if (due == 1) "question" else "questions"} due" else "Nothing due. Questions you miss come back after 1, 3, 7, 16 and 35 days.",
            if (repo.partDone(courseId, day, "revision")) "Done ✓" else "Open",
        ) { app.open(Screen.Revision(courseId, day)) }

        if (writing) {
            Text("3. Writing · ${p.games + p.news} min", style = MaterialTheme.typography.titleMedium)
            val prompt = WRITING_PROMPTS[(day / course.writingEvery.coerceAtLeast(1)) % WRITING_PROMPTS.size]
            MenuCard("Write by hand, then check", prompt, if (repo.partDone(courseId, day, "writing")) "Done ✓" else "Open") {
                app.open(Screen.Writing(prompt, courseId, day))
            }
        } else {
            Text("3. Games · ${p.games} min", style = MaterialTheme.typography.titleMedium)
            MenuCard("Play a learning game", "Every game teaches CSS material or an exam skill", if (repo.partDone(courseId, day, "games")) "Done ✓" else "Open") {
                app.open(Screen.Games(courseId, day))
            }
            if (p.news > 0) {
                Text("4. News · ${p.news} min", style = MaterialTheme.typography.titleMedium)
                MenuCard("Today's news for CSS", "Short summaries and why they matter", if (repo.partDone(courseId, day, "news")) "Done ✓" else "Open") {
                    app.open(Screen.News(courseId, day))
                }
            }
        }
        if (repo.dayComplete(course, day)) {
            Panel(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.25f)) {
                Text("Day $day complete. One step closer.", style = MaterialTheme.typography.titleMedium)
            }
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
