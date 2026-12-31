package com.irtaza.manzil.work

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.irtaza.manzil.MainActivity
import com.irtaza.manzil.ManzilApp
import com.irtaza.manzil.R
import com.irtaza.manzil.data.Gemini
import com.irtaza.manzil.data.HttpError
import com.irtaza.manzil.data.Sync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.Calendar
import java.util.concurrent.TimeUnit

object Notify {
    const val CH_REMINDER = "reminder"
    const val CH_CHECK = "check"

    fun channels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_REMINDER, "Daily reminder", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_CHECK, "Writing checked", NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun show(context: Context, channel: String, id: Int, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val open = PendingIntent.getActivity(
            context, id, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_manzil)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(id, n) }
    }
}

/**
 * Downloads news on any connection (it is tiny), and new content when allowed
 * (Wi-Fi only by default). Runs twice a day and when the app opens.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext as ManzilApp
        val repo = app.repo
        var ok = true
        runCatching { Sync.news(applicationContext) }.onFailure { ok = false }
        val cm = applicationContext.getSystemService(android.net.ConnectivityManager::class.java)
        // A tap on "Check now" (force) downloads on any connection; background checks respect Wi-Fi only.
        val force = inputData.getBoolean("force", false)
        if (force || !repo.settings.wifiOnly || cm?.isActiveNetworkMetered == false) {
            runCatching {
                val r = Sync.content(repo)
                repo.settings.lastSyncNote = r.message
                if (r.downloaded > 0 || r.reused > 0) withContext(Dispatchers.Main) { repo.reloadContent() }
            }.onFailure { ok = false; repo.settings.lastSyncNote = "Could not update: ${it.message ?: "no connection"}" }
        }
        if (ok) repo.settings.lastSync = System.currentTimeMillis()
        if (ok) Result.success() else Result.retry()
    }

    companion object {
        fun schedule(context: Context, wifiOnly: Boolean) {
            val c = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "sync", ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<SyncWorker>(12, TimeUnit.HOURS).setConstraints(c).build(),
            )
        }

        /** force = the user asked (any connection, replaces a waiting check); false = the quiet check at app start. */
        fun now(context: Context, force: Boolean) {
            val c = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "sync-now", if (force) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(c)
                    .setInputData(androidx.work.workDataOf("force" to force)).build(),
            )
        }
    }
}

/**
 * The handwriting queue. Each page is a job that survives app restarts, lost internet and used-up limits:
 * on those errors WorkManager tries again later. The user is notified when a step is ready.
 */
class CheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repo = (applicationContext as ManzilApp).repo
        val key = repo.settings.apiKey()
        var retry = false
        for (job in repo.pendingJobs()) {
            if (key.isNullOrBlank()) {
                if (job.status != "needs_key") repo.updateJob(job.copy(status = "needs_key", error = "Add your Gemini key in Settings."))
                continue
            }
            val gemini = Gemini(key, repo.settings.model)
            try {
                when (job.status) {
                    "queued_ocr", "needs_key" -> if (job.ocrText.isBlank()) {
                        val text = withContext(Dispatchers.IO) { gemini.ocr(jpegFor(job.imagePath)) }
                        repo.updateJob(job.copy(status = "ocr_ready", ocrText = text, correctedText = text, error = ""))
                        Notify.show(applicationContext, Notify.CH_CHECK, job.id.toInt(), "Your page is typed", "Check the words, then send it for marking.")
                    } else {
                        repo.updateJob(job.copy(status = "queued_mark"))
                        retry = true
                    }
                    "queued_mark" -> {
                        val result = withContext(Dispatchers.IO) { gemini.mark(job.prompt, job.correctedText) }
                        repo.updateJob(job.copy(status = "done", resultJson = result.toString(), error = ""))
                        Notify.show(applicationContext, Notify.CH_CHECK, job.id.toInt(), "Your writing is marked", "Open Manzil to see the result.")
                    }
                }
            } catch (e: HttpError) {
                if (e.code == 429 || e.code >= 500 || e.code == 401) {
                    // 429: free limit used up. 5xx: server busy. 401: a new key can take a minute to work.
                    repo.updateJob(job.copy(error = "Waiting to try again (${e.code})."))
                    retry = true
                } else {
                    val keyProblem = e.code == 403 || (e.message ?: "").contains("API key", ignoreCase = true)
                    repo.updateJob(job.copy(status = "failed", error =
                        if (keyProblem) "Google did not accept the API key. Change it in Settings, then tap Try again."
                        else "Google could not check this page (${e.code}): ${e.message}"))
                }
            } catch (e: IOException) {
                repo.updateJob(job.copy(error = "No internet. Will try again."))
                retry = true
            } catch (e: Exception) {
                repo.updateJob(job.copy(status = "failed", error = e.message ?: "Unexpected error"))
            }
        }
        return if (retry) Result.retry() else Result.success()
    }

    /** Shrinks the photo so it uploads quickly on slow connections. */
    private fun jpegFor(path: String): ByteArray {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opts)
        var sample = 1
        while (maxOf(opts.outWidth, opts.outHeight) / sample > 2000) sample *= 2
        val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IllegalStateException("Photo file is missing")
        return ByteArrayOutputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it); it.toByteArray() }
    }

    companion object {
        fun enqueue(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "check", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<CheckWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 2, TimeUnit.MINUTES)
                    .build(),
            )
        }
    }
}

/** Daily reminder at the user's chosen time. Inexact on purpose (saves battery, needs no special permission). */
object Reminder {
    fun schedule(context: Context) {
        val repo = (context.applicationContext as ManzilApp).repo
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(context, 1, Intent(context, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        am.cancel(pi)
        if (!repo.settings.reminderOn) return
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, repo.settings.reminderHour); set(Calendar.MINUTE, repo.settings.reminderMinute)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        // A 30-minute window: on time without the special "exact alarm" permission. Re-armed each day by the receiver.
        am.setWindow(AlarmManager.RTC_WAKEUP, cal.timeInMillis, 30 * 60 * 1000L, pi)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Notify.show(context, Notify.CH_REMINDER, 1, "Manzil", "Today's step is ready. One step closer every day.")
        Reminder.schedule(context) // tomorrow
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) Reminder.schedule(context)
    }
}

/** Where handwriting photos are kept (inside the app, never shared). */
fun photoDir(context: Context) = File(context.filesDir, "photos").apply { mkdirs() }
