package com.irtaza.manzil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.irtaza.manzil.AppController
import com.irtaza.manzil.Screen
import com.irtaza.manzil.data.Colregs
import com.irtaza.manzil.data.GameItem
import com.irtaza.manzil.data.GamePack
import com.irtaza.manzil.data.GameStatEntity
import com.irtaza.manzil.ui.theme.Brand
import kotlinx.coroutines.delay
import kotlin.random.Random

/** The 12 games. Content comes from packs made by Manzil Studio; this table only says how each one is played. */
data class GameInfo(val id: String, val title: String, val blurb: String, val section: String, val mode: String)

val GAMES = listOf(
    GameInfo("nightwatch", "Bridge Lights Night-Watch", "Name the vessel from its lights alone, then decide who gives way.", "navy", "choice"),
    GameInfo("dayshape", "Day-Shape and Whistle Decoder", "Read day shapes and sound signals.", "navy", "choice"),
    GameInfo("spotter", "Hull and Sensor Spotter", "Recognise Indian Navy ships, classes and sensors.", "navy", "choice"),
    GameInfo("hydromet", "Hydro-Met and Chart Triage", "Winds, pressure, fronts, currents and sea states.", "navy", "choice"),
    GameInfo("navmath", "Mental Maths and Nav-Math Sprint", "Percentages, ratios, speed-time-distance and closing speed.", "all", "number"),
    GameInfo("timeline", "Timeline Weaver", "Put events in the right order.", "all", "order"),
    GameInfo("lexicon", "Word and Lexicon Builder", "Words for the exam, with Urdu hints at first.", "all", "choice"),
    GameInfo("palace", "Memory Palace Architect", "Place key points in rooms, then walk back through them.", "all", "palace"),
    GameInfo("treaty", "Treaty and Clause Matcher", "UNCLOS articles, laws and constitutional points.", "all", "choice"),
    GameInfo("rapidfire", "Cross-Exam Rapid Fire", "Mixed questions from every lesson, against the clock.", "all", "choice"),
    GameInfo("precis", "Precis Condenser", "Find the summary that keeps the core.", "css", "choice"),
    GameInfo("fallacy", "Argument and Fallacy Surgeon", "Spot the flaw in an argument.", "css", "choice"),
)

private val ROOMS = listOf("Front gate", "Hallway", "Kitchen", "Stairs", "Study", "Roof", "Garden")

@Composable
fun GamesScreen(app: AppController, courseId: String?, day: Int) {
    val section = courseId?.let { app.repo.course(it)?.section } ?: app.repo.settings.section
    Page(app, "Games") {
        Text("Every game uses your lessons. Score 80% to reach the next level.", style = MaterialTheme.typography.bodyMedium)
        if (section == "navy") MenuCard("Bridge night mode", "Turn a ship and watch its lights change. No score, just practice.") { app.open(Screen.Bridge) }
        GAMES.filter { it.section == "all" || it.section == section }.forEach { g ->
            val pack = app.repo.pack(g.id)
            val stat = app.repo.game(g.id)
            val n = pack?.items?.size ?: 0
            MenuCard(g.title, if (n == 0) "Cards arrive as the Studio writes lessons." else g.blurb,
                if (n == 0) "Soon" else "Level ${stat.level}", enabled = n > 0) { app.open(Screen.Game(g.id, courseId, day)) }
        }
    }
}

private class Round(val items: List<GameItem>, val seconds: Int)

private fun makeRound(pack: GamePack, info: GameInfo, level: Int, rnd: Random): Round {
    val size = when (info.mode) { "order", "palace" -> 3; "number" -> 10; else -> 8 }
    val pool = (level downTo 1).asSequence().flatMap { lv -> pack.items.filter { it.level == lv }.shuffled(rnd) }
        .filter { info.mode !in setOf("order", "palace") || it.order.size >= 3 }
        .filter { info.mode != "choice" || (it.options.size >= 2 && it.answer in it.options) }.toList()
    val chosen = (pool.take(size) + pack.items.shuffled(rnd)).distinctBy { it.id }.take(size)
        .filter { info.mode !in setOf("order", "palace") || it.order.size >= 3 }
    val secs = when (info.mode) { "order" -> 70 - level * 3; "palace" -> 0; else -> maxOf(6, 26 - level * 2) }
    return Round(chosen, secs)
}

/** Options for a level: fewer choices early, all of them later (harder distractors). */
private fun optionsFor(item: GameItem, level: Int, rnd: Random): List<String> {
    val wrong = item.options.filter { it != item.answer }.shuffled(rnd)
    val n = when { level <= 3 -> 2; level <= 6 -> 3; else -> wrong.size }
    return (wrong.take(n) + item.answer).shuffled(rnd)
}

@Composable
fun GameScreen(app: AppController, gameId: String, courseId: String?, day: Int) {
    val info = GAMES.firstOrNull { it.id == gameId } ?: return Page(app, "Game") { Text("Unknown game.") }
    val pack = remember(gameId, app.repo.contentVersion) { app.repo.pack(gameId) }
    if (pack == null || pack.items.isEmpty()) return Page(app, info.title) { Text("No cards yet. They arrive with new lessons.") }
    val stat = app.repo.game(gameId)
    var seed by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val rnd = remember(seed) { Random(seed) }
    val round = remember(seed) { makeRound(pack, info, stat.level, rnd) }
    var index by remember(seed) { mutableIntStateOf(0) }
    val results = remember(seed) { mutableStateListOf<Pair<Boolean, Long>>() }
    var startedAt by remember(seed, index) { mutableLongStateOf(System.currentTimeMillis()) }
    var feedback by remember(seed, index) { mutableStateOf<Pair<Boolean, String>?>(null) }

    fun record(ok: Boolean, note: String) {
        if (feedback != null) return
        feedback = ok to note
        results.add(ok to (System.currentTimeMillis() - startedAt))
    }

    Page(app, info.title, action = { Text("Level ${stat.level}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }) {
        if (round.items.isEmpty()) { Text("Not enough cards at this level yet."); return@Page }
        if (index >= round.items.size) {
            GameResult(app, info, pack, stat, results, courseId, day) { seed = System.currentTimeMillis() }
            return@Page
        }
        val item = round.items[index]
        LinearProgressIndicator(progress = { index / round.items.size.toFloat() }, modifier = Modifier.fillMaxWidth())
        Text("${index + 1} of ${round.items.size}", style = MaterialTheme.typography.labelMedium)
        if (round.seconds > 0 && feedback == null) Countdown(round.seconds, key = "$seed-$index") { record(false, "Time is up. Answer: ${item.answer.ifBlank { item.order.joinToString(" → ") }}") }
        Prompt(app, info, item, stat.level)
        when (info.mode) {
            "choice" -> {
                val opts = remember(item.id, seed) { optionsFor(item, stat.level, rnd) }
                var chosen by remember(item.id, seed) { mutableStateOf<String?>(null) }
                opts.forEach { o ->
                    // Some lights look the same from one side: any vessel that shows them is accepted.
                    val ok = o == item.answer || item.data.optJSONArray("accept")?.let { a -> (0 until a.length()).any { a.getString(it) == o } } == true
                    val colour = when {
                        feedback == null -> MaterialTheme.colorScheme.outlineVariant
                        ok -> Brand.Correct
                        o == chosen -> Brand.Wrong
                        else -> MaterialTheme.colorScheme.outlineVariant
                    }
                    OptionRow(o, colour, if (feedback != null && ok) "✓" else if (feedback != null && o == chosen) "✗" else "", feedback == null) {
                        chosen = o
                        record(ok, if (ok) "Correct." else "Answer: ${item.answer}")
                    }
                }
            }
            "number" -> {
                var typed by remember(item.id, seed) { mutableStateOf("") }
                OutlinedTextField(typed, { typed = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Your answer") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), enabled = feedback == null, modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    val tol = item.data.optDouble("tolerance", 0.1)
                    val ok = typed.toDoubleOrNull()?.let { kotlin.math.abs(it - item.answer.toDouble()) <= tol } ?: false
                    record(ok, if (ok) "Correct." else "Answer: ${item.answer}")
                }, enabled = feedback == null && typed.isNotBlank()) { Text("Check") }
            }
            "order" -> OrderGame(item, rnd, feedback == null) { ok -> record(ok, if (ok) "Correct order." else "Right order: ${item.order.joinToString(" → ")}") }
            "palace" -> PalaceGame(item, stat.level, rnd, feedback == null) { ok -> record(ok, if (ok) "You walked the palace perfectly." else "Rooms: " + item.order.take(ROOMS.size).mapIndexed { i, t -> "${ROOMS[i]}: $t" }.joinToString("; ")) }
        }
        feedback?.let { (ok, note) ->
            Surface(shape = MaterialTheme.shapes.medium, color = if (ok) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(note, style = MaterialTheme.typography.bodyMedium)
                    item.data.optString("why").takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
                    item.data.optString("explain").takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
                    if (item.source.isNotBlank()) Text("Source: ${item.source}", style = MaterialTheme.typography.labelMedium)
                }
            }
            Button(onClick = { index++ }, modifier = Modifier.fillMaxWidth()) { Text(if (index == round.items.lastIndex) "See result" else "Next") }
        }
    }
}

@Composable
private fun Prompt(app: AppController, info: GameInfo, item: GameItem, level: Int) {
    val repo = app.repo
    when (info.id) {
        "nightwatch" -> {
            val t = remember { Colregs.parse(repo.colregs) }
            val v = t.vessel(item.data.optString("vessel"))
            if (v != null) {
                NightView(t, v, item.data.optDouble("rel", 0.0).toFloat(), showHull = level < 8, label = false)
                Text(if (level <= 3) item.prompt else "Lights only. What is it?", style = MaterialTheme.typography.titleMedium)
            } else Text(item.prompt, style = MaterialTheme.typography.titleMedium)
        }
        "dayshape" -> {
            val shapes = item.data.optJSONArray("shapes")
            val pattern = item.data.optString("pattern")
            when {
                shapes != null -> { Text(item.prompt, style = MaterialTheme.typography.titleMedium); DayShapes(List(shapes.length()) { shapes.getString(it) }) }
                pattern.isNotBlank() -> { Text(item.prompt, style = MaterialTheme.typography.titleMedium); SignalView(pattern, "", showMeaning = false) }
                else -> Text(item.prompt, style = MaterialTheme.typography.titleMedium)
            }
        }
        "spotter" -> {
            val img = item.data.optString("image")
            if (img.isNotBlank()) {
                ContentImage(repo, img)
                Text("${item.data.optString("credit")}. ${item.data.optString("licence")}", style = MaterialTheme.typography.labelMedium)
            }
            Text(item.prompt, style = MaterialTheme.typography.titleMedium)
        }
        "lexicon" -> {
            Text(item.prompt, style = MaterialTheme.typography.headlineSmall)
            if (level <= 3 && item.data.optString("urdu").isNotBlank()) UrduText(item.data.optString("urdu"))
            Text("Choose the meaning.", style = MaterialTheme.typography.labelMedium)
        }
        "precis" -> {
            Panel(MaterialTheme.colorScheme.surfaceContainer) { Text(item.prompt, style = MaterialTheme.typography.bodyMedium) }
            Text("Which one-line summary keeps the core? (about ${item.data.optInt("budget")} words would be a good precis)", style = MaterialTheme.typography.titleMedium)
        }
        "timeline" -> Text(item.prompt.ifBlank { "Put these in order, earliest first." }, style = MaterialTheme.typography.titleMedium)
        "palace" -> Text("Memory palace: ${item.prompt}", style = MaterialTheme.typography.titleMedium)
        else -> Text(item.prompt, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun Countdown(seconds: Int, key: String, onEnd: () -> Unit) {
    var left by remember(key) { mutableIntStateOf(seconds) }
    LaunchedEffect(key) {
        while (left > 0) { delay(1000); left-- }
        onEnd()
    }
    LinearProgressIndicator(progress = { left / seconds.toFloat() }, modifier = Modifier.fillMaxWidth(),
        color = if (left <= 3) Brand.Wrong else MaterialTheme.colorScheme.tertiary)
}

@Composable
private fun OrderGame(item: GameItem, rnd: Random, active: Boolean, done: (Boolean) -> Unit) {
    val list = remember(item.id) { mutableStateListOf<String>().apply { addAll(item.order.shuffled(rnd).let { if (it == item.order) it.reversed() else it }) } }
    list.forEachIndexed { i, t ->
        Surface(shape = MaterialTheme.shapes.small, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}. $t", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(enabled = active && i > 0, onClick = { val x = list[i]; list[i] = list[i - 1]; list[i - 1] = x }) { Text("▲") }
                TextButton(enabled = active && i < list.lastIndex, onClick = { val x = list[i]; list[i] = list[i + 1]; list[i + 1] = x }) { Text("▼") }
            }
        }
    }
    Button(enabled = active, onClick = { done(list.toList() == item.order) }) { Text("Check order") }
}

/** Study: each point sits in a room for a few seconds. Recall: walk the rooms and put each point back. */
@Composable
private fun PalaceGame(item: GameItem, level: Int, rnd: Random, active: Boolean, done: (Boolean) -> Unit) {
    val points = item.order.take(ROOMS.size)
    var studying by remember(item.id) { mutableStateOf(true) }
    val studySecs = maxOf(8, 40 - level * 3)
    if (studying) {
        Text("Picture each point in its room. You have $studySecs seconds.", style = MaterialTheme.typography.bodyMedium)
        points.forEachIndexed { i, p -> Panel(MaterialTheme.colorScheme.surfaceContainer) { Text(ROOMS[i], style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary); Text(p) } }
        Countdown(studySecs, key = item.id + "study") { studying = false }
        OutlinedButton(onClick = { studying = false }) { Text("I am ready") }
        return
    }
    val pool = remember(item.id) { points.shuffled(rnd) }
    val placed = remember(item.id) { mutableStateListOf<String>() }
    Text("Walk through the palace. What was in the ${ROOMS.getOrElse(placed.size) { "last room" }}?", style = MaterialTheme.typography.bodyMedium)
    placed.forEachIndexed { i, p -> Text("${ROOMS[i]}: $p", style = MaterialTheme.typography.labelMedium) }
    pool.filter { it !in placed }.forEach { p ->
        OptionRow(p, MaterialTheme.colorScheme.outlineVariant, "", active) {
            placed.add(p)
            if (placed.size == points.size) done(placed.toList() == points)
        }
    }
}

@Composable
private fun GameResult(app: AppController, info: GameInfo, pack: GamePack, stat: GameStatEntity, results: List<Pair<Boolean, Long>>, courseId: String?, day: Int, again: () -> Unit) {
    val right = results.count { it.first }
    val pct = if (results.isEmpty()) 0 else right * 100 / results.size
    val avg = if (results.isEmpty()) 0 else (results.sumOf { it.second } / results.size / 1000).toInt()
    val passed = pct >= 80
    val saved = remember {
        val next = if (passed) minOf(stat.level + 1, pack.maxLevel) else stat.level
        GameStatEntity(info.id, next, maxOf(stat.best, pct), stat.plays + 1, System.currentTimeMillis()).also {
            app.repo.saveGame(it)
            if (courseId != null) app.repo.markPart(courseId, day, "games")
        }
    }
    Panel {
        Text("$right of ${results.size} correct ($pct%)", style = MaterialTheme.typography.headlineSmall)
        Text("About $avg seconds a card.", style = MaterialTheme.typography.bodyMedium)
        Text(
            when {
                passed && saved.level > stat.level -> "Level ${saved.level} unlocked. Harder cards and less time next round."
                passed -> "Top level reached. New levels arrive as the Studio writes more."
                else -> "Good practice. Score 80% to move up; mistakes are how memory grows."
            }, style = MaterialTheme.typography.bodyLarge,
        )
    }
    Button(onClick = again, modifier = Modifier.fillMaxWidth()) { Text("Play again") }
    OutlinedButton(onClick = { app.back() }, modifier = Modifier.fillMaxWidth()) { Text("Done") }
}
