package com.irtaza.manzil.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import com.irtaza.manzil.ui.theme.LocalSpacing

@Composable
fun HomeScreen(app: AppController) {
    val sp = LocalSpacing.current
    val course = app.repo.course
    val done = app.completedCount
    // The lesson to continue: one in progress, otherwise the first one not finished yet.
    val inProgress = course.lessons.firstOrNull { d -> d.lessonId?.let { app.progressFor(it) }?.let { !it.completed } == true }
    val next = inProgress ?: course.lessons.firstOrNull { d -> d.lessonId != null && app.progressFor(d.lessonId)?.completed != true }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = sp.screen, vertical = sp.m),
        verticalArrangement = Arrangement.spacedBy(sp.l),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.manzil_logo), contentDescription = null, modifier = Modifier.size(52.dp).clip(MaterialTheme.shapes.medium))
            Spacer(Modifier.width(sp.m))
            Column {
                Text("Manzil", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
                Text("One step closer every day", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
            shape = MaterialTheme.shapes.large,
        ) {
            Column(Modifier.fillMaxWidth().padding(sp.l), verticalArrangement = Arrangement.spacedBy(sp.s)) {
                Text(course.title, style = MaterialTheme.typography.labelLarge)
                Text("$done ${if (done == 1) "day" else "days"} travelled, ${course.days - done} to go", style = MaterialTheme.typography.titleLarge)
                LinearProgressIndicator(
                    progress = { done / course.days.toFloat() },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    color = MaterialTheme.colorScheme.tertiary,
                    trackColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.25f),
                    drawStopIndicator = {},
                )
            }
        }

        if (next?.lessonId != null) {
            val lesson = app.repo.lesson(next.lessonId)
            val p = app.progressFor(lesson.id)
            Card(shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.fillMaxWidth().padding(sp.l), verticalArrangement = Arrangement.spacedBy(sp.s)) {
                    Text(
                        if (p != null) "Continue, Day ${next.day}" else "Today, Day ${next.day}",
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                    )
                    Text(lesson.title, style = MaterialTheme.typography.titleLarge)
                    Text(
                        if (p != null) "${lesson.subject} · step ${p.stepIndex + 1} of ${lesson.steps.size}" else "${lesson.subject} · about ${lesson.minutes} minutes",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(sp.xs))
                    Button(onClick = { app.open(Screen.Lesson(lesson.id)) }, modifier = Modifier.fillMaxWidth().heightIn(min = sp.minTouch)) {
                        Text(if (p != null) "Continue" else "Start")
                    }
                }
            }
        } else {
            Text("You have finished every lesson written so far. More are on the way.", style = MaterialTheme.typography.bodyLarge)
        }

        TextButton(onClick = { app.open(Screen.Road) }, modifier = Modifier.heightIn(min = sp.minTouch)) {
            Text("See the course road")
        }
    }
}

@Composable
fun RoadScreen(app: AppController) {
    val sp = LocalSpacing.current
    val course = app.repo.course
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = sp.s, vertical = sp.s), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { app.open(Screen.Home) }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("‹ Home") }
            Spacer(Modifier.width(sp.s))
            Text(course.title, style = MaterialTheme.typography.titleMedium)
        }
        LazyColumn(state = rememberLazyListState(), modifier = Modifier.fillMaxSize()) {
            items((1..course.days).toList(), key = { it }) { day ->
                val lessonId = course.lessonForDay(day)
                val lesson = lessonId?.let { app.repo.lesson(it) }
                val p = lessonId?.let { app.progressFor(it) }
                val completed = p?.completed == true
                val open = lesson != null
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 72.dp)
                        .clickable(enabled = open) { app.open(Screen.Lesson(lessonId!!)) }
                        .padding(horizontal = sp.screen),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // The road: a line with a milestone for each day.
                    Box(Modifier.width(28.dp).fillMaxHeight().heightIn(min = 72.dp), contentAlignment = Alignment.Center) {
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
                        Text("Day $day", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        Text(
                            lesson?.title ?: "Not written yet",
                            style = if (open) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                            color = if (open) colors.onBackground else colors.onSurfaceVariant,
                        )
                    }
                    Text(
                        when {
                            completed -> "Done"
                            p != null -> "Step ${p.stepIndex + 1}"
                            open -> "Start"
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
