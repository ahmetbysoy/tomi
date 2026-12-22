package com.tomi.app

import android.app.Application
import com.tomi.app.data.local.TomiDatabase
import com.tomi.app.data.local.TomiPreferences
import com.tomi.app.data.local.TomiRepository
import com.tomi.app.service.NotificationHelper

class TomiApplication : Application() {

    lateinit var preferences: TomiPreferences
        private set

    lateinit var repository: TomiRepository
        private set

    override fun onCreate() {
        super.onCreate()
        preferences = TomiPreferences(this)
        val db = TomiDatabase.getInstance(this)
        repository = TomiRepository(db.clipDao(), preferences)
        NotificationHelper.createChannels(this)
    }
}
