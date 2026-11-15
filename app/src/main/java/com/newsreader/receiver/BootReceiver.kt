package com.newsreader.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.newsreader.work.SyncScheduler

/**
 * Reboots do not clear WorkManager's schedule, so this is a reconciliation rather than a place to
 * enqueue: an already-satisfied periodic request is left alone, and a settings change made while the
 * device was off is applied. Booting twice must not produce two repeating fetches, which is exactly what
 * the unnamed `enqueue()` this replaces used to do.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            SyncScheduler(context.applicationContext).reconcile()
        }
    }
}
