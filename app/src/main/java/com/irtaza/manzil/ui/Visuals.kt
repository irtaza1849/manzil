package com.irtaza.manzil.ui

import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.irtaza.manzil.data.Colregs
import com.irtaza.manzil.data.Figure
import com.irtaza.manzil.data.Repository
import com.irtaza.manzil.ui.theme.Brand
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.sin

private val Night = Color(0xFF060B14)
private val Sea = Color(0xFF0B1A2A)
private val HullNight = Color(0xFF1C2633)

fun lightColour(name: String): Color = when (name) {
    "red" -> Color(0xFFFF3B30); "green" -> Color(0xFF30D158); "yellow" -> Color(0xFFFFD60A); else -> Color(0xFFFFFBF0)
}

/** Several pictures: swipe between them. One picture: shown alone. */
@Composable
fun FigureCarousel(repo: Repository, figures: List<Figure>, layout: String = "carousel") {
    if (figures.isEmpty()) return
    if (figures.size == 1 || layout == "single") {
        figures.forEach { FigureCard(repo, it) }
        return
    }
    if (layout == "compare") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            figures.take(2).forEach { Box(Modifier.weight(1f)) { FigureCard(repo, it) } }
        }
        return
    }
    val pager = rememberPagerState { figures.size }
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HorizontalPager(pager, pageSpacing = 12.dp, modifier = Modifier.fillMaxWidth()) { FigureCard(repo, figures[it]) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { scope.launch { pager.animateScrollToPage(maxOf(0, pager.currentPage - 1)) } }, enabled = pager.currentPage > 0) { Text("‹") }
            figures.indices.forEach { i ->
                Box(Modifier.padding(3.dp).size(if (i == pager.currentPage) 9.dp else 6.dp).clip(CircleShape)
                    .background(if (i == pager.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
            }
            TextButton(onClick = { scope.launch { pager.animateScrollToPage(minOf(figures.lastIndex, pager.currentPage + 1)) } }, enabled = pager.currentPage < figures.lastIndex) { Text("›") }
        }
        Text("Picture ${pager.currentPage + 1} of ${figures.size}: swipe for more", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun FigureCard(repo: Repository, f: Figure) {
    var zoom by remember { mutableStateOf(false) }
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth().clickable(enabled = f.kind in ZOOMABLE) { zoom = true }) { FigureBody(repo, f) }
            if (f.caption.isNotBlank()) Text(f.caption, style = MaterialTheme.typography.bodyMedium)
            if (f.credit.isNotBlank()) Text("${f.credit}. ${f.licence}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (f.kind in ZOOMABLE) Text("Tap to enlarge", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
    if (zoom) ZoomDialog(onClose = { zoom = false }) { FigureBody(repo, f) }
}

private val ZOOMABLE = setOf("image", "colregs", "dayshape", "chart", "table")

@Composable
fun FigureBody(repo: Repository, f: Figure) {
    when (f.kind) {
        "image" -> ContentImage(repo, f.image)
        "colregs" -> ColregsFigure(repo, f.spec)
        "dayshape" -> {
            val t = remember { Colregs.parse(repo.colregs) }
            val v = t.vessel(f.spec.optString("vessel"))
            DayShapes(v?.shapes ?: f.spec.optJSONArray("shapes")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList())
        }
        "signal" -> {
            val t = remember { Colregs.parse(repo.colregs) }
            val s = t.signal(f.spec.optString("signal"))
            if (s != null) SignalView(s.pattern, s.meaning) else Text("Signal: ${f.spec.optString("signal")}")
        }
        "table" -> TableView(f.spec)
        "timeline" -> TimelineView(f.spec)
        "chart" -> BarChart(f.spec)
        else -> Text(f.caption)
    }
}

// ---------------------------------------------------------------- images
@Composable
fun ContentImage(repo: Repository, path: String, modifier: Modifier = Modifier.fillMaxWidth()) {
    val bmp = remember(path) {
        repo.readContent(path)?.let { b ->
            val o = BitmapFactory.Options().apply { inSampleSize = 1 }
            BitmapFactory.decodeByteArray(b, 0, b.size, o)?.asImageBitmap()
        }
    }
    if (bmp == null) Text("Picture not downloaded yet.", style = MaterialTheme.typography.labelMedium)
    else Image(bmp, contentDescription = null, contentScale = ContentScale.Fit, modifier = modifier.aspectRatio(bmp.width.toFloat() / bmp.height))
}

/** Full screen, pinch to zoom and drag. */
@Composable
fun ZoomDialog(onClose: () -> Unit, content: @Composable () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Pinch to zoom", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f).padding(start = 8.dp))
                    TextButton(onClick = onClose) { Text("Close") }
                }
                Box(Modifier.fillMaxSize().pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        offset = if (scale == 1f) Offset.Zero else offset + pan
                    }
                }, contentAlignment = Alignment.Center) {
                    Box(Modifier.fillMaxWidth().padding(12.dp).graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y }) { content() }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- COLREGs
@Composable
fun ColregsFigure(repo: Repository, spec: JSONObject) {
    val t = remember { Colregs.parse(repo.colregs) }
    val sit = t.situation(spec.optString("situation"))
    if (sit != null) { SituationView(t, sit); return }
    val v = t.vessel(spec.optString("vessel")) ?: t.vessels.firstOrNull() ?: return
    val rel = when (spec.optString("aspect")) { "port" -> 270f; "starboard" -> 90f; "stern" -> 180f; "all" -> -1f; else -> 0f }
    if (rel < 0f) ArcsView(t, v) else NightView(t, v, rel)
}

/**
 * What an observer at relative bearing [rel] sees at night. Lights are placed by projecting the
 * ship (fore-aft, athwartships) onto the observer's view; only lights whose Rule 21 arc covers
 * the observer are drawn.
 */
@Composable
fun NightView(t: Colregs.Table, v: Colregs.Vessel, rel: Float, showHull: Boolean = true, label: Boolean = true, modifier: Modifier = Modifier) {
    val pulse = rememberInfiniteTransition(label = "flash")
    val flash by pulse.animateFloat(0.15f, 1f, infiniteRepeatable(tween(350, easing = LinearEasing), RepeatMode.Reverse), label = "flashA")
    val seen = Colregs.visible(t, v, rel)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(modifier.fillMaxWidth().aspectRatio(1.6f).clip(MaterialTheme.shapes.small).background(Night)) {
            val w = size.width; val h = size.height
            drawRect(Brush.verticalGradient(listOf(Night, Sea), startY = h * 0.55f, endY = h), topLeft = Offset(0f, h * 0.62f), size = Size(w, h * 0.38f))
            val cx = w / 2f; val sc = w * 0.32f; val water = h * 0.72f
            if (showHull) {
                val pts = listOf(-1f to -0.3f, -1f to 0.3f, 0.7f to 0.3f, 1f to 0f, 0.7f to -0.3f).map { (x, y) -> cx + Colregs.screenX(x, y, rel) * sc }
                val left = pts.min(); val right = pts.max()
                val hull = Path().apply {
                    moveTo(left, water); lineTo(right, water); lineTo(right - (right - left) * 0.04f, water - h * 0.09f)
                    lineTo(left + (right - left) * 0.04f, water - h * 0.09f); close()
                }
                drawPath(hull, HullNight)
                drawRect(HullNight, Offset(cx + Colregs.screenX(-0.2f, 0f, rel) * sc - 3f, water - h * 0.55f), Size(6f, h * 0.46f))
            }
            v.lights.forEachIndexed { i, l ->
                if (l !in seen) return@forEachIndexed
                val x = cx + Colregs.screenX(l.x, Colregs.lateral(l, i), rel) * sc
                val y = water - l.y * h * 0.62f
                val a = if (l.flash) flash else 1f
                val c = lightColour(l.colour)
                drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.55f * a), Color.Transparent), Offset(x, y), 26f), 26f, Offset(x, y))
                drawCircle(c.copy(alpha = a), 6.5f, Offset(x, y))
            }
        }
        if (label) Text("Seen from the ${Colregs.aspectName(rel)}: ${Colregs.describe(seen)}", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Top view of a vessel with the arc of every light drawn to scale (Rule 21). */
@Composable
fun ArcsView(t: Colregs.Table, v: Colregs.Vessel, observer: Float? = null, heading: Float = 0f) {
    Canvas(Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.small).background(Night)) {
        val c = Offset(size.width / 2, size.height / 2)
        val r = size.minDimension * 0.42f
        rotate(heading, c) {
            val drawn = HashSet<String>()
            v.lights.forEach { l ->
                val key = l.arc + l.colour
                if (!drawn.add(key)) return@forEach
                val (a, b) = t.arcs[l.arc] ?: return@forEach
                val sweep = Colregs.norm(b - a).let { if (it == 0f) 360f else it }
                val rr = r * when (l.arc) { "masthead" -> 1f; "all" -> 0.55f; "towing" -> 0.7f; else -> 0.85f }
                drawArc(lightColour(l.colour).copy(alpha = 0.22f), a - 90f, sweep, true, Offset(c.x - rr, c.y - rr), Size(rr * 2, rr * 2))
                drawArc(lightColour(l.colour).copy(alpha = 0.8f), a - 90f, sweep, false, Offset(c.x - rr, c.y - rr), Size(rr * 2, rr * 2), style = Stroke(3f))
            }
            shipPlan(c, r * 0.32f, Color(0xFFDCE3EA))
        }
        if (observer != null) {
            val ang = Math.toRadians((observer + heading - 90f).toDouble())
            val o = Offset(c.x + (r * 1.08f * cos(ang)).toFloat(), c.y + (r * 1.08f * sin(ang)).toFloat())
            drawCircle(Brand.Gold, 10f, o)
            drawLine(Brand.Gold.copy(alpha = 0.6f), o, c, 2f)
        }
    }
}

private fun DrawScope.shipPlan(c: Offset, len: Float, color: Color) {
    val p = Path().apply {
        moveTo(c.x, c.y - len); lineTo(c.x + len * 0.28f, c.y - len * 0.35f); lineTo(c.x + len * 0.28f, c.y + len * 0.9f)
        lineTo(c.x - len * 0.28f, c.y + len * 0.9f); lineTo(c.x - len * 0.28f, c.y - len * 0.35f); close()
    }
    drawPath(p, color)
}

/** Head-on, crossing or overtaking, seen from above, with who gives way. */
@Composable
fun SituationView(t: Colregs.Table, s: Colregs.Situation) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(1.2f).clip(MaterialTheme.shapes.small).background(Sea)) {
            val d = size.minDimension * 0.36f
            val own = Offset(size.width * 0.5f, size.height * (if (s.otherBearing in 90f..270f) 0.4f else 0.66f))
            val rad = Math.toRadians(s.otherBearing.toDouble())
            val other = Offset(own.x + (d * sin(rad)).toFloat(), own.y - (d * cos(rad)).toFloat())
            rotate(s.own, own) { shipPlan(own, 30f, Color(0xFF8CC7A8)) }
            rotate(s.other, other) { shipPlan(other, 30f, Color(0xFFE6E3DA)) }
            // Rule 14: both turn; Rule 15: the ship with the other on her starboard side; Rule 13: the overtaking ship.
            val giveWay = when (s.id) { "head-on" -> listOf(own to s.own, other to s.other); "overtaking" -> listOf(other to s.other); else -> listOf(own to s.own) }
            giveWay.forEach { (p, hd) ->
                // Rule 13 sets no side for the overtaking ship, so it is ringed, not given a turn.
                if (s.id == "overtaking") { drawCircle(Brand.Gold, 46f, p, style = Stroke(5f)); return@forEach }
                rotate(hd, p) {
                    drawPath(Path().apply { moveTo(p.x, p.y - 40f); quadraticTo(p.x, p.y - 85f, p.x + 42f, p.y - 100f) }, Brand.Gold, style = Stroke(5f))
                }
            }
        }
        Text("Rule ${s.rule}: ${s.action}", style = MaterialTheme.typography.bodyMedium)
        Text("Green ship: you. Gold arrow: the ship that must act, and its turn.", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Day shapes one above the other, drawn to their Annex I proportions. */
@Composable
fun DayShapes(shapes: List<String>, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    if (shapes.isEmpty()) { Text("No day shape for this vessel.", style = MaterialTheme.typography.labelMedium); return }
    Canvas(modifier.fillMaxWidth().height((shapes.size * 64 + 24).dp)) {
        val cx = size.width / 2; val u = 22.dp.toPx(); var y = 16.dp.toPx()
        drawLine(ink.copy(alpha = 0.4f), Offset(cx, 0f), Offset(cx, size.height), 2f)
        shapes.forEach { s ->
            when (s) {
                "ball" -> drawCircle(ink, u, Offset(cx, y + u))
                "cone-down" -> drawPath(Path().apply { moveTo(cx - u, y); lineTo(cx + u, y); lineTo(cx, y + 2 * u); close() }, ink)
                "cone-up" -> drawPath(Path().apply { moveTo(cx, y); lineTo(cx + u, y + 2 * u); lineTo(cx - u, y + 2 * u); close() }, ink)
                "diamond" -> drawPath(Path().apply { moveTo(cx, y); lineTo(cx + u, y + u); lineTo(cx, y + 2 * u); lineTo(cx - u, y + u); close() }, ink)
                "cylinder" -> drawRect(ink, Offset(cx - u * 0.6f, y), Size(u * 1.2f, u * 2f))
                "cones-together" -> {
                    drawPath(Path().apply { moveTo(cx - u * 0.7f, y); lineTo(cx + u * 0.7f, y); lineTo(cx, y + u); close() }, ink)
                    drawPath(Path().apply { moveTo(cx, y + u); lineTo(cx + u * 0.7f, y + 2 * u); lineTo(cx - u * 0.7f, y + 2 * u); close() }, ink)
                }
            }
            y += 2 * u + 20.dp.toPx()
        }
    }
}

/** A sound signal as bars (short 1 s, prolonged 5 s) that light up in time, with a Play button. */
@Composable
fun SignalView(pattern: String, meaning: String, showMeaning: Boolean = true) {
    var playing by remember { mutableStateOf(false) }
    var lit by remember { mutableStateOf(-1) }
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 80) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { tone?.release() } }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        pattern.forEachIndexed { i, ch ->
            lit = i
            val ms = when (ch) { 's' -> 1000; 'P' -> 5000; 'B' -> 5000; else -> 700 }
            when (ch) {
                'B' -> repeat(20) { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120); delay(250) }
                in '0'..'9' -> repeat(ch - '0') { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 150); delay(500) }
                else -> { tone?.startTone(ToneGenerator.TONE_SUP_DIAL, ms); delay(ms.toLong()) }
            }
            lit = -1
            delay(1000)
        }
        playing = false
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            pattern.forEachIndexed { i, ch ->
                val w = when (ch) { 's' -> 22.dp; 'P' -> 90.dp; else -> 40.dp }
                Box(Modifier.width(w).height(20.dp).clip(MaterialTheme.shapes.small)
                    .background(if (i == lit) Brand.Gold else MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)))
            }
        }
        Text(Colregs.patternWords(pattern), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (showMeaning) Text(meaning, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        OutlinedButton(onClick = { playing = !playing }) { Text(if (playing) "Stop" else "Play the signal") }
    }
}

// ---------------------------------------------------------------- tables, timelines, charts
@Composable
fun TableView(spec: JSONObject) {
    val head = spec.optJSONArray("head")
    val rows = spec.optJSONArray("rows") ?: return
    Column(Modifier.horizontalScroll(rememberScrollState())) {
        if (head != null) Row { for (i in 0 until head.length()) Cell(head.optString(i), bold = true) }
        for (r in 0 until rows.length()) {
            val row = rows.optJSONArray(r) ?: continue
            Row { for (i in 0 until row.length()) Cell(row.optString(i)) }
        }
    }
}

@Composable
private fun Cell(text: String, bold: Boolean = false) {
    Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier.width(if (text.length > 40) 260.dp else 150.dp).padding(6.dp))
}

@Composable
fun TimelineView(spec: JSONObject) {
    val items = spec.optJSONArray("items") ?: return
    val line = MaterialTheme.colorScheme.primary
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        for (i in 0 until items.length()) {
            val it = items.getJSONObject(i)
            Row(verticalAlignment = Alignment.Top) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(24.dp)) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(line))
                    if (i < items.length() - 1) Box(Modifier.width(2.dp).height(36.dp).background(line.copy(alpha = 0.4f)))
                }
                Column(Modifier.padding(start = 8.dp, bottom = 8.dp)) {
                    Text(it.optString("date"), style = MaterialTheme.typography.labelLarge, color = line)
                    Text(it.optString("text"), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
fun BarChart(spec: JSONObject) {
    val labels = spec.optJSONArray("labels") ?: return
    val values = spec.optJSONArray("values") ?: return
    val unit = spec.optString("unit")
    val max = (0 until values.length()).maxOfOrNull { values.optDouble(it) }?.takeIf { it > 0 } ?: 1.0
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (i in 0 until minOf(labels.length(), values.length())) {
            val v = values.optDouble(i)
            Text(labels.optString(i), style = MaterialTheme.typography.labelMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.fillMaxWidth((v / max).toFloat().coerceIn(0.02f, 0.85f)).height(16.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.primary))
                Text("  ${if (v % 1.0 == 0.0) v.toLong() else v}$unit", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
