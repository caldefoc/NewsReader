package com.newsreader.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.newsreader.data.prefs.SettingsRepository
import com.newsreader.service.RssSyncWorker
import java.util.concurrent.TimeUnit

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            scheduleSync(context)
        }
    }
    
    private fun scheduleSync(context: Context) {
        val settings = SettingsRepository(context)
        if (settings.autoUpdateEnabled) {
            val workRequest = PeriodicWorkRequestBuilder<RssSyncWorker>(
                settings.updateIntervalMillis, TimeUnit.MILLISECONDS
            ).build()
            WorkManager.getInstance(context).enqueue(workRequest)
        }
    }
}
