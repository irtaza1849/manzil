package com.irtaza.manzil

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.irtaza.manzil.data.AppStateEntity
import com.irtaza.manzil.data.Repository
import com.irtaza.manzil.ui.AboutScreen
import com.irtaza.manzil.ui.CoursesScreen
import com.irtaza.manzil.ui.DayScreen
import com.irtaza.manzil.ui.GameScreen
import com.irtaza.manzil.ui.GamesScreen
import com.irtaza.manzil.ui.HomeScreen
import com.irtaza.manzil.ui.JobScreen
import com.irtaza.manzil.ui.LessonScreen
import com.irtaza.manzil.ui.NewsScreen
import com.irtaza.manzil.ui.NotesScreen
import com.irtaza.manzil.ui.RevisionScreen
import com.irtaza.manzil.ui.RoadScreen
import com.irtaza.manzil.ui.SettingsScreen
import com.irtaza.manzil.ui.TestScreen
import com.irtaza.manzil.ui.WritingScreen
import com.irtaza.manzil.ui.theme.ManzilTheme
import com.irtaza.manzil.work.SyncWorker

sealed interface Screen {
    data object Home : Screen
    data object Courses : Screen
    data class Road(val courseId: String) : Screen
    data class Day(val courseId: String, val day: Int) : Screen
    data class Lesson(val courseId: String, val lessonId: String) : Screen
    data class Revision(val courseId: String?, val day: Int) : Screen
    data class Games(val courseId: String?, val day: Int) : Screen
    data class Game(val gameId: String, val courseId: String?, val day: Int) : Screen
    data class Test(val courseId: String?) : Screen
    data class News(val courseId: String?, val day: Int) : Screen
    data class Writing(val prompt: String, val courseId: String?, val day: Int) : Screen
    data class Job(val jobId: Long) : Screen
    data class Notes(val lessonId: String?) : Screen
    data object Settings : Screen
    data object About : Screen
}

/** What is on screen (a simple back stack) plus the data. The open lesson is saved, so the app reopens exactly there. */
class AppController(val repo: Repository) {
    val stack = mutableStateListOf<Screen>(Screen.Home)
    val top: Screen get() = stack.last()
    var themeVersion by mutableStateOf(0)

    init {
        val s = repo.savedState
        if (s?.screen == "lesson" && s.courseId != null && s.lessonId != null && repo.lesson(s.lessonId) != null) {
            val course = repo.course(s.courseId)
            val day = course?.let { c -> (1..c.days).firstOrNull { repo.lessonsForDay(c, it).contains(s.lessonId) } }
            if (course != null && day != null) stack.add(Screen.Day(course.id, day))
            stack.add(Screen.Lesson(s.courseId, s.lessonId))
        }
    }

    fun open(next: Screen) {
        stack.add(next)
        persist()
    }

    /** Replace the top screen (used when finishing a lesson or game). */
    fun replace(next: Screen) {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
        stack.add(next)
        persist()
    }

    fun back(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        persist()
        return true
    }

    fun home() {
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        persist()
    }

    private fun persist() {
        val t = top
        repo.saveState(
            if (t is Screen.Lesson) AppStateEntity(screen = "lesson", courseId = t.courseId, lessonId = t.lessonId)
            else AppStateEntity(screen = "home", courseId = null, lessonId = null)
        )
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as ManzilApp
        val controller = AppController(app.repo)
        SyncWorker.now(this, app.repo.settings.wifiOnly)

        setContent {
            @Suppress("UNUSED_EXPRESSION") controller.themeVersion
            val dark = when (app.repo.settings.theme) {
                "light" -> false
                "dark" -> true
                else -> isSystemInDarkTheme()
            }
            // The app's own theme choice also decides the status bar icon colour.
            SideEffect {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            ManzilTheme(dark = dark) {
                // Surface (not a plain Box) so every text gets the right colour for light or dark.
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    BackHandler(enabled = controller.stack.size > 1) { controller.back() }
                    when (val s = controller.top) {
                        Screen.Home -> HomeScreen(controller)
                        Screen.Courses -> CoursesScreen(controller)
                        is Screen.Road -> RoadScreen(controller, s.courseId)
                        is Screen.Day -> DayScreen(controller, s.courseId, s.day)
                        is Screen.Lesson -> LessonScreen(controller, s.courseId, s.lessonId)
                        is Screen.Revision -> RevisionScreen(controller, s.courseId, s.day)
                        is Screen.Games -> GamesScreen(controller, s.courseId, s.day)
                        is Screen.Game -> GameScreen(controller, s.gameId, s.courseId, s.day)
                        is Screen.Test -> TestScreen(controller, s.courseId)
                        is Screen.News -> NewsScreen(controller, s.courseId, s.day)
                        is Screen.Writing -> WritingScreen(controller, s.prompt, s.courseId, s.day)
                        is Screen.Job -> JobScreen(controller, s.jobId)
                        is Screen.Notes -> NotesScreen(controller, s.lessonId)
                        Screen.Settings -> SettingsScreen(controller)
                        Screen.About -> AboutScreen(controller)
                    }
                }
            }
        }
    }
}
