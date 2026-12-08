package com.perso.pronoia

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.perso.pronoia.data.Repository
import com.perso.pronoia.work.Scheduler

class PronoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_RESULTS, "Nouveaux pronos", NotificationManager.IMPORTANCE_DEFAULT)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PROGRESS, "Analyse en cours", NotificationManager.IMPORTANCE_LOW)
        )
        Repository.load(this)
        Scheduler.apply(this)
    }

    companion object {
        const val CHANNEL_RESULTS = "results"
        const val CHANNEL_PROGRESS = "progress"
    }
}
