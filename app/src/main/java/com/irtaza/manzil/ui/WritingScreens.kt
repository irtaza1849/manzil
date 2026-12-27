package com.irtaza.manzil.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.irtaza.manzil.AppController
import com.irtaza.manzil.Screen
import com.irtaza.manzil.data.HwJobEntity
import com.irtaza.manzil.ui.theme.LocalSpacing
import com.irtaza.manzil.work.CheckWorker
import com.irtaza.manzil.work.photoDir
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.DateFormat
import java.util.Date

/** Reads a photo at a sensible size and turns it upright using its EXIF data. */
fun loadUpright(context: Context, uri: Uri, maxSide: Int = 2000): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
    val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
    val rotation = runCatching {
        context.contentResolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
    }.getOrDefault(0)
    return if (rotation == 0) bmp else rotate(bmp, rotation)
}

fun rotate(b: Bitmap, degrees: Int): Bitmap = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)

/**
 * Sharpness score: variance of the Laplacian on a small grey copy.
 * Low values mean a blurry photo. The limit was chosen to catch clearly blurred pages; it is a hint, not a block.
 */
fun sharpness(b: Bitmap): Double {
    val w = 400
    val h = (b.height * w / b.width.toFloat()).toInt().coerceAtLeast(3)
    val s = Bitmap.createScaledBitmap(b, w, h, true)
    val px = IntArray(w * h).also { s.getPixels(it, 0, w, 0, 0, w, h) }
    val g = DoubleArray(px.size) { i -> val c = px[i]; 0.299 * (c shr 16 and 255) + 0.587 * (c shr 8 and 255) + 0.114 * (c and 255) }
    var sum = 0.0; var sum2 = 0.0; var n = 0
    for (y in 1 until h - 1) for (x in 1 until w - 1) {
        val i = y * w + x
        val l = g[i - 1] + g[i + 1] + g[i - w] + g[i + w] - 4 * g[i]
        sum += l; sum2 += l * l; n++
    }
    val mean = sum / n
    return sum2 / n - mean * mean
}

const val BLUR_LIMIT = 60.0

@Composable
fun WritingScreen(app: AppController, prompt: String, courseId: String?, day: Int) {
    val context = LocalContext.current
    val sp = LocalSpacing.current
    val scope = rememberCoroutineScope()
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var sharp by remember { mutableStateOf(0.0) }
    var message by remember { mutableStateOf("") }
    var cameraFile by remember { mutableStateOf<File?>(null) }
    var task by remember { mutableStateOf(prompt) }

    fun use(uri: Uri) {
        scope.launch {
            val b = withContext(Dispatchers.Default) { loadUpright(context, uri) }
            if (b == null) { message = "Could not open that photo."; return@launch }
            bitmap = b
            sharp = withContext(Dispatchers.Default) { sharpness(b) }
            message = ""
        }
    }

    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = cameraFile
        if (ok && f != null) use(Uri.fromFile(f))
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) use(uri) }

    Page(app, "Writing check") {
        Text("1. Write by hand on paper", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(task, { task = it }, label = { Text("Task (what you were asked to write)") }, modifier = Modifier.fillMaxWidth())
        Text("2. Take a clear photo in good light, the whole page flat. Do not write your name on it.", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(sp.s)) {
            Button(onClick = {
                val f = File(photoDir(context), "camera-${System.currentTimeMillis()}.jpg")
                cameraFile = f
                val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
                runCatching { takePicture.launch(uri) }.onFailure { message = "No camera app found. Choose a photo instead." }
            }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Take photo") }
            OutlinedButton(onClick = { pick.launch("image/*") }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Choose photo") }
        }
        if (message.isNotBlank()) SmallNote(message)

        bitmap?.let { b ->
            Image(b.asImageBitmap(), contentDescription = "Your page", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp))
            if (sharp < BLUR_LIMIT) SmallNote("This photo looks blurry (sharpness ${sharp.toInt()}). Retake it for better reading, or send it anyway.")
            else Text("Photo looks sharp enough.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(sp.s)) {
                OutlinedButton(onClick = { bitmap = rotate(b, -90) }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("↺ Rotate") }
                OutlinedButton(onClick = { bitmap = rotate(b, 90) }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("↻ Rotate") }
            }
            Text("3. Send it. It waits in a queue if there is no internet, and you get a notification when it is ready.", style = MaterialTheme.typography.titleMedium)
            Button(onClick = {
                scope.launch {
                    val f = File(photoDir(context), "page-${System.currentTimeMillis()}.jpg")
                    withContext(Dispatchers.IO) { f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
                    cameraFile?.delete()
                    val now = System.currentTimeMillis()
                    val status = if (app.repo.settings.hasApiKey) "queued_ocr" else "needs_key"
                    val id = app.repo.addJob(HwJobEntity(createdAt = now, prompt = task, imagePath = f.absolutePath, status = status, updatedAt = now))
                    CheckWorker.enqueue(context)
                    if (courseId != null) app.repo.markPart(courseId, day, "writing")
                    bitmap = null
                    app.open(Screen.Job(id))
                }
            }, modifier = Modifier.fillMaxWidth().heightIn(min = sp.minTouch)) { Text("Send for checking") }
        }

        if (app.repo.jobs.isNotEmpty()) {
            Text("Your pages", style = MaterialTheme.typography.titleMedium)
            app.repo.jobs.forEach { j ->
                MenuCard(
                    j.prompt.ifBlank { "Free writing" }.take(70),
                    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(j.createdAt)),
                    statusLabel(j.status),
                ) { app.open(Screen.Job(j.id)) }
            }
        }
    }
}

fun statusLabel(s: String) = when (s) {
    "queued_ocr" -> "Waiting to read"
    "ocr_ready" -> "Check the words"
    "queued_mark" -> "Waiting to mark"
    "done" -> "Marked"
    "needs_key" -> "Needs API key"
    "failed" -> "Problem"
    else -> s
}

@Composable
fun JobScreen(app: AppController, jobId: Long) {
    val context = LocalContext.current
    val sp = LocalSpacing.current
    val scope = rememberCoroutineScope()
    val job = app.repo.jobs.firstOrNull { it.id == jobId }
    if (job == null) { Page(app, "Writing check") { Text("This page was deleted.") }; return }
    var text by remember(job.id, job.status) { mutableStateOf(job.correctedText.ifBlank { job.ocrText }) }

    Page(app, "Writing check · ${statusLabel(job.status)}") {
        if (job.prompt.isNotBlank()) Text(job.prompt, style = MaterialTheme.typography.titleMedium)
        when (job.status) {
            "needs_key" -> {
                Panel {
                    Text("Add a Gemini API key first", style = MaterialTheme.typography.titleMedium)
                    Text("Your page is saved and waiting. Add the key in Settings and it will be checked by itself.", style = MaterialTheme.typography.bodyMedium)
                }
                Button(onClick = { app.open(Screen.Settings) }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Open Settings") }
            }
            "queued_ocr", "queued_mark" -> {
                Text(if (job.status == "queued_ocr") "Reading your handwriting…" else "Marking your writing…", style = MaterialTheme.typography.headlineSmall)
                Text("You can close the app. You will get a notification when it is ready.", style = MaterialTheme.typography.bodyLarge)
                if (job.error.isNotBlank()) SmallNote(job.error)
                OutlinedButton(onClick = { CheckWorker.enqueue(context) }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Try now") }
            }
            "ocr_ready" -> {
                Text("Check the words", style = MaterialTheme.typography.headlineSmall)
                Text("This is what was read, exactly as written. Fix only words that were misread. Do not fix your own mistakes, or the marking cannot find them.", style = MaterialTheme.typography.bodyLarge)
                OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp))
                Button(onClick = {
                    scope.launch {
                        app.repo.updateJob(job.copy(correctedText = text, status = "queued_mark", error = ""))
                        CheckWorker.enqueue(context)
                    }
                }, modifier = Modifier.fillMaxWidth().heightIn(min = sp.minTouch)) { Text("Send for marking") }
            }
            "done" -> MarkResult(job)
            "failed" -> {
                Panel { Text("Something went wrong", style = MaterialTheme.typography.titleMedium); Text(job.error, style = MaterialTheme.typography.bodyMedium) }
                if (job.error.contains("API key")) {
                    OutlinedButton(onClick = { app.open(Screen.Settings) }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Open Settings") }
                }
                Button(onClick = {
                    scope.launch {
                        app.repo.updateJob(job.copy(status = if (job.ocrText.isBlank()) "queued_ocr" else "queued_mark", error = ""))
                        CheckWorker.enqueue(context)
                    }
                }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Try again") }
            }
        }
        TextButton(onClick = {
            scope.launch { File(job.imagePath).delete(); app.repo.deleteJob(job.id); app.back() }
        }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Delete this page") }
    }
}

@Composable
private fun MarkResult(job: HwJobEntity) {
    val r = runCatching { JSONObject(job.resultJson) }.getOrNull()
    if (r == null) { Text("The result could not be read."); return }
    fun list(k: String): JSONArray = r.optJSONArray(k) ?: JSONArray()
    Text("${r.opt("score") ?: "?"} / ${r.opt("outOf") ?: "?"}", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
    if (r.optString("summary").isNotBlank()) Text(r.optString("summary"), style = MaterialTheme.typography.titleMedium)
    val grammar = list("grammar")
    if (grammar.length() > 0) Panel(MaterialTheme.colorScheme.surfaceVariant) {
        Text("Grammar", style = MaterialTheme.typography.titleMedium)
        for (i in 0 until grammar.length()) {
            val g = grammar.optJSONObject(i) ?: continue
            Text("✕ ${g.optString("wrong")}\n✓ ${g.optString("right")}" + (g.optString("why").takeIf { it.isNotBlank() }?.let { "\n$it" } ?: ""), style = MaterialTheme.typography.bodyMedium)
        }
    }
    val spelling = list("spelling")
    if (spelling.length() > 0) Panel(MaterialTheme.colorScheme.surfaceVariant) {
        Text("Spelling", style = MaterialTheme.typography.titleMedium)
        for (i in 0 until spelling.length()) {
            val g = spelling.optJSONObject(i) ?: continue
            Text("${g.optString("wrong")} → ${g.optString("right")}", style = MaterialTheme.typography.bodyMedium)
        }
    }
    listOf("structure" to "Structure", "argument" to "Argument").forEach { (k, label) ->
        if (r.optString(k).isNotBlank()) Panel(MaterialTheme.colorScheme.surfaceVariant) {
            Text(label, style = MaterialTheme.typography.titleMedium); Text(r.optString(k), style = MaterialTheme.typography.bodyMedium)
        }
    }
    listOf("facts" to "Facts to check", "suggestions" to "What to do next").forEach { (k, label) ->
        val a = list(k)
        if (a.length() > 0) Panel {
            Text(label, style = MaterialTheme.typography.titleMedium)
            for (i in 0 until a.length()) Text("• " + a.optString(i), style = MaterialTheme.typography.bodyMedium)
        }
    }
    Text("Your text", style = MaterialTheme.typography.titleMedium)
    Text(job.correctedText, style = MaterialTheme.typography.bodyMedium)
    SmallNote("Marked by AI. Use it as a guide, not a final exam mark.")
}
