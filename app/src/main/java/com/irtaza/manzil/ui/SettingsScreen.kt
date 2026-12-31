package com.irtaza.manzil.ui

import android.Manifest
import android.app.TimePickerDialog
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import com.irtaza.manzil.AppController
import com.irtaza.manzil.Screen
import com.irtaza.manzil.data.KeyQr
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import androidx.core.content.FileProvider
import java.io.File
import com.irtaza.manzil.ui.theme.LocalSpacing
import com.irtaza.manzil.work.CheckWorker
import com.irtaza.manzil.work.Reminder
import com.irtaza.manzil.work.SyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

@Composable
fun SettingsScreen(app: AppController) {
    val repo = app.repo
    val s = repo.settings
    val sp = LocalSpacing.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    // Bumped after each change so the screen redraws with the new values.
    var tick by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_EXPRESSION") tick

    val notifyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) message = "Notifications are off for Manzil. You can turn them on in the phone's settings."
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            message = runCatching {
                val text = repo.exportBackup()
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) } }
                "Backup saved."
            }.getOrElse { "Could not save the backup: ${it.message}" }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            message = runCatching {
                val text = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)!!.use { it.bufferedReader().readText() } }
                val n = repo.importBackup(text)
                "Backup restored. $n items merged. Nothing was deleted."
            }.getOrElse { "Could not read that file: ${it.message}" }
        }
    }

    var keyDialog by remember { mutableStateOf(false) }

    var shareDialog by remember { mutableStateOf(false) }
    var qrFile by remember { mutableStateOf<File?>(null) }

    // "Get key from PC": the QR path needs no password (see KeyQr). The photo is deleted straight after reading.
    fun useQr(read: suspend () -> String?) {
        scope.launch {
            val text = runCatching { withContext(Dispatchers.Default) { read() } }.getOrNull()
            qrFile?.delete()
            val p = KeyQr.parse(text)
            message = when {
                p == null && text == null -> "No QR code found. Hold the phone steady, fill the photo with the QR, and try again."
                p == null -> "That QR is not a Manzil key."
                else -> {
                    s.saveApiKey(p.key)
                    if (p.model.isNotBlank()) s.model = p.model
                    CheckWorker.enqueue(context)
                    "Key saved (${s.apiKeyHint})."
                }
            }
            tick++
        }
    }
    val qrPhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = qrFile
        if (ok && f != null) useQr { KeyQr.read(f) } else f?.delete()
    }
    val qrPick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) useQr {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val f = File(context.cacheDir, "key-qr-pick.jpg")
                f.outputStream().use { input.copyTo(it) }
                KeyQr.read(f).also { f.delete() }
            }
        }
    }

    Page(app, "Settings") {
        if (message.isNotBlank()) SmallNote(message)

        Text("Theme", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(sp.s)) {
            listOf("system" to "Phone", "light" to "Light", "dark" to "Dark").forEach { (v, label) ->
                FilterChip(selected = s.theme == v, onClick = { s.theme = v; app.themeVersion++; tick++ }, label = { Text(label) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(sp.s)) {
            listOf("sepia" to "Sepia (easy reading)", "contrast" to "High contrast").forEach { (v, label) ->
                FilterChip(selected = s.theme == v, onClick = { s.theme = v; app.themeVersion++; tick++ }, label = { Text(label) })
            }
        }

        Text("Daily reminder", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                if (s.reminderOn) "On, at %02d:%02d".format(s.reminderHour, s.reminderMinute) else "Off",
                style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f),
            )
            Switch(checked = s.reminderOn, onCheckedChange = { on ->
                s.reminderOn = on
                if (on && Build.VERSION.SDK_INT >= 33) notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                Reminder.schedule(context); tick++
            })
        }
        if (s.reminderOn) {
            OutlinedButton(onClick = {
                TimePickerDialog(context, { _, h, m ->
                    s.reminderHour = h; s.reminderMinute = m; Reminder.schedule(context); tick++
                }, s.reminderHour, s.reminderMinute, false).show()
            }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Change time") }
        }

        Text("New lessons and news", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("Download on Wi-Fi only", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(checked = s.wifiOnly, onCheckedChange = { s.wifiOnly = it; SyncWorker.schedule(context, it); tick++ })
        }
        Text(
            if (s.lastSync == 0L) "Not downloaded yet." else "Last checked: " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(s.lastSync)),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text("Lessons: content version ${repo.contentVersion}" + (if (s.lastSyncNote.isNotBlank()) " · ${s.lastSyncNote}" else ""),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = {
            SyncWorker.now(context, force = true)
            message = "Checking for new lessons and news now."
        }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Check now (any internet)") }

        Text("Backup", style = MaterialTheme.typography.titleMedium)
        Text("Save your progress, notes and scores to a file. Restoring merges with this phone and never deletes anything.", style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(sp.s)) {
            Button(onClick = { exportLauncher.launch("manzil-backup.json") }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Save backup") }
            OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Restore") }
        }

        Text("Writing check (Gemini)", style = MaterialTheme.typography.titleMedium)
        Text("Key: ${s.apiKeyHint} · Model: ${s.model}", style = MaterialTheme.typography.bodyMedium)
        Button(onClick = {
            val f = File(File(context.filesDir, "photos").apply { mkdirs() }, "key-qr.jpg")
            qrFile = f
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
            runCatching { qrPhoto.launch(uri) }.onFailure { message = "No camera app found. Use \"QR from a picture\" instead." }
        }, modifier = Modifier.fillMaxWidth().heightIn(min = sp.minTouch)) { Text("Get key from PC (scan QR)") }
        Text("In Manzil Studio on the PC open \"Key and settings\", press \"Show code for my phone\", then photograph the screen.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(sp.s)) {
            OutlinedButton(onClick = { qrPick.launch("image/*") }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("QR from a picture") }
            TextButton(onClick = { keyDialog = true }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("Type the key (needs password)") }
        }
        if (s.hasApiKey) OutlinedButton(onClick = { shareDialog = true }, modifier = Modifier.fillMaxWidth().heightIn(min = sp.minTouch)) {
            Text("Share key with another phone (needs password)")
        }
        Text("The key is kept encrypted on this phone only. To give it to another phone, show the code here and scan it there with \"Get key from PC (scan QR)\".",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

        TextButton(onClick = { app.open(Screen.About) }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("About Manzil") }
    }

    if (shareDialog) ApiKeyDialog(app, share = true, onDone = { msg ->
        shareDialog = false
        if (msg.isNotBlank()) message = msg
    })
    if (keyDialog) ApiKeyDialog(app, onDone = { msg ->
        keyDialog = false
        if (msg.isNotBlank()) message = msg
        tick++
    })
}

/**
 * Owner's design: ask for the settings password first (starts as "password"), then the key.
 * The first time, the app also asks for a new password, because "password" is written in the public code.
 */
@Composable
private fun ApiKeyDialog(app: AppController, share: Boolean = false, onDone: (String) -> Unit) {
    val s = app.repo.settings
    val context = LocalContext.current
    var stage by remember { mutableIntStateOf(0) } // 0 password, 1 new password, 2 key
    var pw by remember { mutableStateOf("") }
    var newPw by remember { mutableStateOf("") }
    var newPw2 by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(s.model) }
    var error by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { onDone("") },
        title = { Text(when (stage) { 0 -> "Settings password"; 1 -> "Choose a new password"; else -> if (share) "Scan this on the other phone" else "Gemini API key" }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(LocalSpacing.current.s)) {
                when (stage) {
                    0 -> {
                        Text(if (s.passwordIsDefault) "Enter the settings password. The first time it is: password" else "Enter your settings password.")
                        OutlinedTextField(pw, { pw = it }, label = { Text("Password") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    }
                    1 -> {
                        Text("\"password\" is the same for everyone, so choose your own now (at least 6 characters).")
                        OutlinedTextField(newPw, { newPw = it }, label = { Text("New password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                        OutlinedTextField(newPw2, { newPw2 = it }, label = { Text("Type it again") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    }
                    else -> if (share) {
                        val code = remember { s.apiKey()?.let { runCatching { KeyQr.bitmap(KeyQr.payload(it, s.model)) }.getOrNull() } }
                        LaunchedEffect(Unit) { delay(120_000); onDone("Code hidden.") }      // never left on screen
                        if (code == null) Text("No key on this phone.") else {
                            Text("On the other phone: Settings, \"Get key from PC (scan QR)\", then photograph this code. It hides itself after 2 minutes.")
                            Image(code.asImageBitmap(), "Key code for another phone", filterQuality = FilterQuality.None,
                                modifier = Modifier.size(260.dp).align(Alignment.CenterHorizontally))
                            Text("Anyone who sees this code can use your key.", color = MaterialTheme.colorScheme.error)
                        }
                    } else {
                        Text("Paste your key. It is saved encrypted and used everywhere in the app at once. Pasting a new key later replaces the old one.")
                        OutlinedTextField(key, { key = it }, label = { Text("API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                        OutlinedTextField(model, { model = it }, label = { Text("Model") }, singleLine = true)
                        if (s.hasApiKey) TextButton(onClick = { s.removeApiKey(); onDone("Key removed.") }) { Text("Remove the saved key") }
                    }
                }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(onClick = {
                error = ""
                when (stage) {
                    0 -> if (s.checkPassword(pw)) stage = if (s.passwordIsDefault) 1 else 2 else error = "Wrong password."
                    1 -> when {
                        newPw.length < 6 -> error = "Use at least 6 characters."
                        newPw == "password" -> error = "Choose something other than \"password\"."
                        newPw != newPw2 -> error = "The two passwords are different."
                        else -> { s.setPassword(newPw); stage = 2 }
                    }
                    else -> {
                        if (share) { onDone(""); return@Button }
                        val k = key.trim()
                        if (k.isBlank() && model.trim() == s.model) { onDone(""); return@Button }
                        if (k.isNotBlank()) {
                            if (k.length < 20 || k.any { it.isWhitespace() }) { error = "That does not look like a key."; return@Button }
                            s.saveApiKey(k)
                        }
                        s.model = model
                        CheckWorker.enqueue(context) // pages waiting for a key start now
                        onDone(if (k.isNotBlank()) "Key saved. A new key can take a minute to start working." else "Model saved.")
                    }
                }
            }) { Text(if (stage == 2) (if (share) "Done" else "Save") else "Next") }
        },
        dismissButton = { TextButton(onClick = { onDone("") }) { Text("Cancel") } },
    )
}
