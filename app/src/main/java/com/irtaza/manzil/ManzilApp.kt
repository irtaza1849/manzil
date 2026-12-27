package com.irtaza.manzil

import android.app.Application
import com.irtaza.manzil.data.Repository
import com.irtaza.manzil.work.Notify
import com.irtaza.manzil.work.Reminder
import com.irtaza.manzil.work.SyncWorker

class ManzilApp : Application() {
    lateinit var repo: Repository
        private set

    override fun onCreate() {
        super.onCreate()
        repo = Repository(this)
        repo.loadAll()
        Notify.channels(this)
        SyncWorker.schedule(this, repo.settings.wifiOnly)
        Reminder.schedule(this)
    }
}
