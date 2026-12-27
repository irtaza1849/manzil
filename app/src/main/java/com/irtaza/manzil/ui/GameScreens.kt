package com.irtaza.manzil.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.irtaza.manzil.AppController
import com.irtaza.manzil.Screen
import com.irtaza.manzil.data.GameStatEntity
import com.irtaza.manzil.data.Step
import com.irtaza.manzil.data.TimelineItem
import com.irtaza.manzil.ui.theme.Brand
import com.irtaza.manzil.ui.theme.LocalSpacing
import kotlinx.coroutines.delay
import kotlin.random.Random

data class GameInfo(val id: String, val title: String, val teaches: String)

val GAMES = listOf(
    GameInfo("timeline", "Timeline", "Put events in order. Teaches Pakistan Affairs and history dates."),
    GameInfo("words", "Word builder", "Build a word from its letters and meaning. Teaches vocabulary and spelling for English papers."),
    GameInfo("maths", "Mental maths", "60-second rounds. Teaches the General Ability (MPT and CSS) arithmetic."),
    GameInfo("palace", "Memory palace", "Place facts in rooms, then recall them. Teaches a memory method for long lists."),
)

private const val MAX_LEVEL = 10

@Composable
fun GamesScreen(app: AppController, courseId: String?, day: Int) {
    Page(app, "Games") {
        Text("Every game teaches exam material. Levels go from 1 to 10; score well to move up.", style = MaterialTheme.typography.bodyLarge)
        GAMES.forEach { g ->
            val st = app.repo.game(g.id)
            MenuCard(g.title, g.teaches + if (st.plays > 0) "\nBest: ${st.best} · played ${st.plays} times" else "", "Level ${st.level}") {
                app.open(Screen.Game(g.id, courseId, day))
            }
        }
    }
}

@Composable
fun GameScreen(app: AppController, gameId: String, courseId: String?, day: Int) {
    val info = GAMES.firstOrNull { it.id == gameId } ?: return
    val stat = app.repo.game(gameId)
    var round by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<Pair<Int, Int>?>(null) } // score, max

    fun finish(score: Int, max: Int) {
        val old = app.repo.game(gameId)
        val passed = max > 0 && score * 10 >= max * 8
        app.repo.saveGame(
            GameStatEntity(
                gameId,
                if (passed) (old.level + 1).coerceAtMost(MAX_LEVEL) else old.level,
                maxOf(old.best, score), old.plays + 1, System.currentTimeMillis(),
            )
        )
        if (courseId != null) app.repo.markPart(courseId, day, "games")
        result = score to max
    }

    Page(app, "${info.title} · level ${stat.level}") {
        val r = result
        if (r != null) {
            val (score, max) = r
            val passed = max > 0 && score * 10 >= max * 8
            Text(if (gameId == "maths") "$score correct" else "$score of $max", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
            Text(
                if (passed && stat.level < MAX_LEVEL) "Well done. Level ${stat.level} unlocked." else if (passed) "Top level. Excellent."
                else "Score 80% to reach the next level. Each try makes it stick.",
                style = MaterialTheme.typography.titleMedium,
            )
            if (gameId == "maths") Text("The aim at this level was $max.", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(LocalSpacing.current.s)) {
                Button(onClick = { result = null; round++ }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Play again") }
                OutlinedButton(onClick = { app.back() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Done") }
            }
            return@Page
        }
        androidx.compose.runtime.key(round) {
            when (gameId) {
                "timeline" -> TimelineGame(app, stat.level, round, ::finish)
                "words" -> WordGame(app, stat.level, round, ::finish)
                "maths" -> MathsGame(stat.level, round, ::finish)
                "palace" -> PalaceGame(app, stat.level, round, ::finish)
            }
        }
    }
}

/** First 3 or 4 digit number in a date such as "March 1940" or "1947", for sorting. */
private fun yearOf(s: String): Int? = Regex("\\d{3,4}").find(s)?.value?.toIntOrNull()

private fun allEvents(app: AppController): List<TimelineItem> =
    app.repo.index.lessons.mapNotNull { app.repo.lesson(it.id) }
        // The lesson name gives each event its context (an event may say "it" about the lesson's topic).
        .flatMap { l -> l.steps.filterIsInstance<Step.Timeline>().flatMap { s -> s.items.map { TimelineItem(it.year, "${it.text} (${l.title})") } } }
        .filter { yearOf(it.year) != null }
        .distinctBy { yearOf(it.year) }

@Composable
private fun TimelineGame(app: AppController, level: Int, round: Int, finish: (Int, Int) -> Unit) {
    val sp = LocalSpacing.current
    val events = remember { allEvents(app) }
    if (events.size < 3) {
        Text("More lessons with timelines are needed for this game. Finish a few history lessons first.", style = MaterialTheme.typography.bodyLarge)
        return
    }
    val count = (3 + level / 2).coerceAtMost(events.size)
    val chosen = remember { events.shuffled(Random(System.nanoTime() + round)).take(count) }
    val correct = remember { chosen.sortedBy { yearOf(it.year) } }
    val picked = remember { mutableStateListOf<TimelineItem>() }
    val done = picked.size == chosen.size

    Text("Tap the events from oldest to newest.", style = MaterialTheme.typography.titleMedium)
    chosen.forEach { e ->
        val pos = picked.indexOf(e)
        OptionRow(
            e.text + if (done) "  (${e.year})" else "",
            when {
                !done -> if (pos >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                correct.indexOf(e) == pos -> Brand.Correct
                else -> Brand.Wrong
            },
            if (pos >= 0) "${pos + 1}" else "",
            enabled = !done && pos < 0,
        ) { picked.add(e) }
    }
    if (done) {
        val score = picked.indices.count { picked[it] == correct[it] }
        Panel {
            Text("Correct order:", style = MaterialTheme.typography.titleMedium)
            correct.forEachIndexed { i, e -> Text("${i + 1}. ${e.year}: ${e.text}", style = MaterialTheme.typography.bodyMedium) }
        }
        Button(onClick = { finish(score, chosen.size) }, modifier = Modifier.fillMaxWidth().heightIn(min = sp.minTouch)) { Text("See score") }
    } else if (picked.isNotEmpty()) {
        OutlinedButton(onClick = { picked.clear() }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Start again") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WordGame(app: AppController, level: Int, round: Int, finish: (Int, Int) -> Unit) {
    val sp = LocalSpacing.current
    val maxLen = 4 + level
    val pool = remember { app.repo.vocab.filter { it.word.length in 3..maxLen && it.word.all { c -> c.isLetter() } } }
    if (pool.size < 3) {
        Text("The word list is not ready yet.", style = MaterialTheme.typography.bodyLarge)
        return
    }
    val words = remember { pool.shuffled(Random(System.nanoTime() + round)).take(5) }
    var i by remember { mutableIntStateOf(0) }
    var score by remember { mutableIntStateOf(0) }
    var showUrdu by remember { mutableStateOf(false) }
    var solved by remember { mutableStateOf<Boolean?>(null) }
    val w = words[i]
    val tiles = remember(i) { w.word.toList().withIndex().shuffled(Random(i * 7L + round)) }
    val used = remember(i) { mutableStateListOf<Int>() }
    val built = used.joinToString("") { idx -> tiles.first { it.index == idx }.value.toString() }

    Text("Word ${i + 1} of ${words.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    Text("Meaning: ${w.meaning}", style = MaterialTheme.typography.titleMedium)
    if (showUrdu && w.urdu.isNotBlank()) UrduText(w.urdu)
    Text(built.ifEmpty { "_ ".repeat(w.word.length) }, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(sp.s), verticalArrangement = Arrangement.spacedBy(sp.s)) {
        tiles.forEach { t ->
            FilledTonalButton(
                onClick = {
                    used.add(t.index)
                    val b = used.joinToString("") { idx -> tiles.first { it.index == idx }.value.toString() }
                    if (b.length == w.word.length) { val ok = b == w.word; if (ok) score++; solved = ok }
                },
                enabled = solved == null && t.index !in used,
                modifier = Modifier.size(52.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
            ) { Text(t.value.toString(), style = MaterialTheme.typography.titleLarge) }
        }
    }
    when (solved) {
        null -> Row(horizontalArrangement = Arrangement.spacedBy(sp.s)) {
            OutlinedButton(onClick = { if (used.isNotEmpty()) used.removeAt(used.lastIndex) }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Undo") }
            OutlinedButton(onClick = { showUrdu = true }, enabled = !showUrdu, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Urdu hint") }
        }
        else -> {
            Panel { Text(if (solved == true) "Correct: ${w.word}" else "The word is ${w.word}", style = MaterialTheme.typography.titleMedium) }
            Button(onClick = {
                if (i == words.lastIndex) finish(score, words.size) else { i++; solved = null; showUrdu = false }
            }, modifier = Modifier.fillMaxWidth().heightIn(min = sp.minTouch)) { Text(if (i == words.lastIndex) "See score" else "Next word") }
        }
    }
}

/** Question and answer for mental maths. Harder kinds unlock as the level rises. */
fun mathsQuestion(level: Int, r: Random): Pair<String, Int> {
    val kind = r.nextInt(0, minOf(level, 6) + 1)
    return when (kind) {
        0 -> { val a = r.nextInt(2, 10 + level * 5); val b = r.nextInt(2, 10 + level * 5); "$a + $b" to a + b }
        1 -> { val a = r.nextInt(10, 20 + level * 8); val b = r.nextInt(1, a); "$a − $b" to a - b }
        2 -> { val a = r.nextInt(2, 10 + level); val b = r.nextInt(2, 10); "$a × $b" to a * b }
        3 -> { val p = listOf(10, 20, 25, 50, 75)[r.nextInt(5)]; val n = r.nextInt(1, 20) * 20; "$p% of $n" to n * p / 100 }
        4 -> { val b = r.nextInt(2, 12); val ans = r.nextInt(2, 10 + level); "${b * ans} ÷ $b" to ans }
        5 -> { val a = r.nextInt(11, 30 + level * 3); val b = r.nextInt(11, 20 + level); "$a × $b" to a * b }
        else -> { val p = listOf(5, 12, 15, 30, 40)[r.nextInt(5)]; val n = r.nextInt(1, 25) * 20; "$p% of $n" to n * p / 100 }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MathsGame(level: Int, round: Int, finish: (Int, Int) -> Unit) {
    val sp = LocalSpacing.current
    val rnd = remember { Random(System.nanoTime() + round) }
    var q by remember { mutableStateOf(mathsQuestion(level, rnd)) }
    var input by remember { mutableStateOf("") }
    var score by remember { mutableIntStateOf(0) }
    var asked by remember { mutableIntStateOf(0) }
    var left by remember { mutableIntStateOf(60) }
    var started by remember { mutableStateOf(false) }
    val target = 8 + level // a pass needs 80% of this

    LaunchedEffect(started) {
        if (!started) return@LaunchedEffect
        while (left > 0) { delay(1000); left-- }
        finish(score, target)
    }
    if (!started) {
        Text("Answer as many as you can in 60 seconds. Aim for $target.", style = MaterialTheme.typography.titleMedium)
        Button(onClick = { started = true }, modifier = Modifier.fillMaxWidth().heightIn(min = sp.minTouch)) { Text("Start") }
        return
    }
    LinearProgressIndicator(progress = { left / 60f }, modifier = Modifier.fillMaxWidth(), drawStopIndicator = {})
    Text("$left s · score $score", style = MaterialTheme.typography.labelLarge)
    Text(q.first + " = ?", style = MaterialTheme.typography.displaySmall)
    Text(input.ifEmpty { " " }, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(sp.s), verticalArrangement = Arrangement.spacedBy(sp.s), maxItemsInEachRow = 3) {
        (listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "OK")).forEach { k ->
            FilledTonalButton(onClick = {
                when (k) {
                    "⌫" -> input = input.dropLast(1)
                    "OK" -> if (input.isNotEmpty()) {
                        asked++
                        if (input.toIntOrNull() == q.second) score++
                        input = ""; q = mathsQuestion(level, rnd)
                    }
                    else -> if (input.length < 6) input += k
                }
            }, modifier = Modifier.size(width = 96.dp, height = 56.dp)) { Text(k, style = MaterialTheme.typography.titleLarge) }
        }
    }
}

private val ROOMS = listOf("Front gate", "Hallway", "Kitchen", "Study", "Bedroom", "Roof", "Garden", "Garage")

@Composable
private fun PalaceGame(app: AppController, level: Int, round: Int, finish: (Int, Int) -> Unit) {
    val sp = LocalSpacing.current
    val n = (3 + level / 2).coerceAtMost(ROOMS.size)
    // Facts to remember: timeline events and vocabulary meanings.
    val facts = remember {
        val ev = allEvents(app).map { "${it.year}: ${it.text}" }
        val vw = app.repo.vocab.map { "${it.word.lowercase()} = ${it.meaning}" }
        (ev + vw).shuffled(Random(System.nanoTime() + round)).take(n)
    }
    if (facts.size < 3) { Text("More lessons are needed for this game.", style = MaterialTheme.typography.bodyLarge); return }
    val rooms = ROOMS.take(facts.size)
    var phase by remember { mutableIntStateOf(0) } // 0 learn, 1 recall
    var i by remember { mutableIntStateOf(0) }
    var score by remember { mutableIntStateOf(0) }
    var chosen by remember { mutableIntStateOf(-1) }

    if (phase == 0) {
        Text("Walk through your house. Picture each fact in its room, as vividly as you can.", style = MaterialTheme.typography.titleMedium)
        rooms.forEachIndexed { k, room ->
            Panel(MaterialTheme.colorScheme.surfaceVariant) {
                Text(room, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(facts[k], style = MaterialTheme.typography.bodyLarge)
            }
        }
        Button(onClick = { phase = 1 }, modifier = Modifier.fillMaxWidth().heightIn(min = sp.minTouch)) { Text("I'm ready: test me") }
        return
    }
    val options = remember(i) { facts.shuffled(Random(i * 13L + round)) }
    Text("Room ${i + 1} of ${rooms.size}: ${rooms[i]}. What did you place here?", style = MaterialTheme.typography.titleMedium)
    options.forEach { f ->
        val idx = options.indexOf(f)
        OptionRow(
            f,
            when {
                chosen == -1 -> MaterialTheme.colorScheme.outline
                f == facts[i] -> Brand.Correct
                idx == chosen -> Brand.Wrong
                else -> MaterialTheme.colorScheme.outline
            },
            if (chosen != -1 && f == facts[i]) "✓" else "",
            enabled = chosen == -1,
        ) {
            chosen = idx
            if (f == facts[i]) score++
        }
    }
    if (chosen != -1) {
        Button(onClick = {
            if (i == rooms.lastIndex) finish(score, rooms.size) else { i++; chosen = -1 }
        }, modifier = Modifier.fillMaxWidth().heightIn(min = sp.minTouch)) { Text(if (i == rooms.lastIndex) "See score" else "Next room") }
    }
}
