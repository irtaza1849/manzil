package com.irtaza.manzil

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.irtaza.manzil.data.AppStateEntity
import com.irtaza.manzil.data.ProgressEntity
import com.irtaza.manzil.data.Repository
import com.irtaza.manzil.data.Snapshot
import com.irtaza.manzil.ui.HomeScreen
import com.irtaza.manzil.ui.LessonScreen
import com.irtaza.manzil.ui.RoadScreen
import com.irtaza.manzil.ui.theme.ManzilTheme

sealed interface Screen {
    data object Home : Screen
    data object Road : Screen
    data class Lesson(val lessonId: String) : Screen
}

/** Holds what is on screen and all progress. Every change is written to Room straight away. */
class AppController(val repo: Repository, snapshot: Snapshot) {
    val courseId: String = repo.course.id
    val progress = mutableStateMapOf<Pair<String, String>, ProgressEntity>().apply { putAll(snapshot.progress) }

    var screen: Screen by mutableStateOf(
        snapshot.state.let { s ->
            when (s?.screen) {
                "lesson" -> s.lessonId?.let { id -> runCatching { repo.lesson(id) }.getOrNull()?.let { Screen.Lesson(id) } } ?: Screen.Home
                "road" -> Screen.Road
                else -> Screen.Home
            }
        }
    )
        private set

    fun open(next: Screen) {
        screen = next
        repo.saveState(
            when (next) {
                Screen.Home -> AppStateEntity(screen = "home", courseId = courseId, lessonId = null)
                Screen.Road -> AppStateEntity(screen = "road", courseId = courseId, lessonId = null)
                is Screen.Lesson -> AppStateEntity(screen = "lesson", courseId = courseId, lessonId = next.lessonId)
            }
        )
    }

    fun progressFor(lessonId: String): ProgressEntity? = progress[courseId to lessonId]

    fun save(p: ProgressEntity) {
        progress[p.courseId to p.lessonId] = p
        repo.save(p)
    }

    val completedCount: Int get() = progress.values.count { it.courseId == courseId && it.completed }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val repo = (application as ManzilApp).repo
        val controller = AppController(repo, repo.loadSnapshot())

        setContent {
            ManzilTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    when (val s = controller.screen) {
                        Screen.Home -> HomeScreen(controller)
                        Screen.Road -> {
                            BackHandler { controller.open(Screen.Home) }
                            RoadScreen(controller)
                        }
                        is Screen.Lesson -> {
                            BackHandler { controller.open(Screen.Road) }
                            LessonScreen(controller, s.lessonId)
                        }
                    }
                }
            }
        }
    }
}
