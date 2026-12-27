package com.irtaza.manzil

import android.app.Application
import com.irtaza.manzil.data.Repository

class ManzilApp : Application() {
    lateinit var repo: Repository
        private set

    override fun onCreate() {
        super.onCreate()
        repo = Repository(this)
    }
}
