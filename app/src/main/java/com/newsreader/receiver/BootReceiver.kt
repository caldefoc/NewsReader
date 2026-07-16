package com.newsreader.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.newsreader.service.RssSyncWorker
import java.util.concurrent.TimeUnit

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            scheduleSync(context)
        }
    }
    
    private fun scheduleSync(context: Context) {
        val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        if (prefs.getBoolean("auto_update", true)) {
            val interval = prefs.getLong("update_interval", 3600000L)
            val workRequest = PeriodicWorkRequestBuilder<RssSyncWorker>(
                interval, TimeUnit.MILLISECONDS
            ).build()
            WorkManager.getInstance(context).enqueue(workRequest)
        }
    }
}
