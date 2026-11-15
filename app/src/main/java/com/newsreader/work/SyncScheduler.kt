package com.newsreader.work

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.newsreader.data.prefs.SettingsRepository
import com.newsreader.service.RssSyncWorker
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.TimeUnit

/**
 * Why a sync run was asked for. The trigger travels with the work so the worker can tell a retryable
 * background failure from one the user is watching for, and so a startup or manual run can never be
 * mistaken for the periodic schedule.
 */
enum class SyncTrigger {
    MANUAL,
    PERIODIC,
    SCHEDULED,
    STARTUP,
    FEED_ADDED
}

/**
 * The single owner of background sync scheduling.
 *
 * Every decision about whether sync work exists, at what interval, and under which unique name goes
 * through [reconcile], so repeated calls — application start, a preference change, two boots in a row —
 * converge on one schedule instead of stacking requests. Before this existed `BootReceiver` enqueued a
 * fresh periodic request with the plain, unnamed `enqueue()`, which meant every reboot added another
 * repeating fetch that nothing could find or cancel.
 */
class SyncScheduler(
    private val context: Context,
    private val settings: SettingsRepository = SettingsRepository(context),
    private val workManager: WorkManager = WorkManager.getInstance(context.applicationContext)
) {

    /** Brings the scheduled work in line with the current settings. Safe to call as often as needed. */
    fun reconcile() {
        cancelLegacyWorkOnce()

        // Cleanup is reconciled first and independently of auto-update: ageing out the local cache is a
        // storage decision with nothing to do with fetching feeds, so turning background sync off must not
        // quietly stop the cache from ever being trimmed. It also has to sit after the one-off legacy
        // cancellation above, which is broad by design and would otherwise wipe this schedule too.
        reconcileCleanup()

        if (!settings.autoUpdateEnabled) {
            cancel()
            return
        }

        workManager.enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            // UPDATE keeps the same work specification and applies the new interval, so an interval
            // change does not restart the delay the system is already waiting through.
            ExistingPeriodicWorkPolicy.UPDATE,
            periodicRequest()
        )

        if (settings.scheduledTimeSet) {
            workManager.enqueueUniqueWork(
                SCHEDULED_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                scheduledRequest()
            )
        } else {
            workManager.cancelUniqueWork(SCHEDULED_WORK_NAME)
        }
    }

    /**
     * Reconciles the first time the app is brought to the foreground in a process, and never again for
     * that process. Rotation recreates the launcher Activity, which would otherwise re-run the
     * reconciliation — harmless for the schedule, but it re-reads preferences and touches WorkManager on
     * every configuration change for no reason.
     */
    fun reconcileOnLaunch() {
        if (!launchReconcileClaimed.compareAndSet(false, true)) return
        reconcile()
    }

    /** Runs one sync outside the schedule. Never touches the periodic request. */
    fun trigger(trigger: SyncTrigger): UUID {
        val request = oneTimeRequest(trigger)
        workManager.enqueueUniqueWork(
            workNameFor(trigger),
            ExistingWorkPolicy.REPLACE,
            request
        )
        return request.id
    }

    /**
     * Re-arms the approximate scheduled-time run after it has fired. WorkManager has no daily-at-a-
     * clock-time primitive that survives a reboot on its own, so the request carries its own successor
     * rather than pretending the schedule is durable.
     */
    fun rearmScheduled() {
        if (!settings.autoUpdateEnabled || !settings.scheduledTimeSet) return
        workManager.enqueueUniqueWork(
            SCHEDULED_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            scheduledRequest()
        )
    }

    fun cancel() {
        workManager.cancelUniqueWork(PERIODIC_WORK_NAME)
        workManager.cancelUniqueWork(SCHEDULED_WORK_NAME)
    }

    /**
     * Keeps exactly one daily cleanup request alive while "Auto Cleanup" names a real interval, and
     * removes it the moment the preference goes back to Never (or an unparsable value).
     *
     * `UPDATE` rather than `KEEP` so that a changed interval is honoured without a reinstall, and a
     * unique name rather than a plain enqueue because, as `BootReceiver` used to demonstrate, an unnamed
     * repeating request cannot be found again and simply stacks up once per reboot.
     *
     * No network constraint: this work only ever deletes rows the app already owns, so requiring
     * connectivity would let the cache grow forever on a device that is usually offline.
     */
    private fun reconcileCleanup() {
        val keepDays = settings.autoCleanupDays
        if (keepDays == null || keepDays <= 0) {
            workManager.cancelUniqueWork(CleanupWorker.DAILY_WORK_NAME)
            return
        }
        workManager.enqueueUniquePeriodicWork(
            CleanupWorker.DAILY_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<CleanupWorker>(1, TimeUnit.DAYS)
                .addTag(CleanupWorker.CLEANUP_WORK_TAG)
                .build()
        )
    }

    /**
     * Releases 1 and 2 shipped sync requests that carry no unique name and no tag, so they cannot be
     * found by name. They are cleared with one broad cancellation, on the first reconcile only, behind a
     * persisted flag: once the cleanup and download workers of later stages exist, broad cancellation
     * would silently destroy their schedules too. That is why every call site runs it before enqueueing
     * anything, while the cleanup schedule above is still reconciled afterwards.
     */
    private fun cancelLegacyWorkOnce() {
        if (settings.isWorkScheduleReconciled) return
        workManager.cancelAllWork()
        settings.markWorkScheduleReconciled()
    }

    private fun periodicRequest(): PeriodicWorkRequest =
        PeriodicWorkRequestBuilder<RssSyncWorker>(
            effectivePeriodicIntervalMillis(settings.updateIntervalMillis), TimeUnit.MILLISECONDS
        )
            .setInputData(inputData(SyncTrigger.PERIODIC))
            .setConstraints(networkConstraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_DELAY_MILLIS, TimeUnit.MILLISECONDS)
            .addTag(SYNC_WORK_TAG)
            .addTag(PERIODIC_WORK_TAG)
            .build()

    private fun scheduledRequest(): OneTimeWorkRequest =
        OneTimeWorkRequestBuilder<RssSyncWorker>()
            .setInitialDelay(
                nextScheduledDelayMillis(
                    hour = settings.scheduledHour,
                    minute = settings.scheduledMinute,
                    nowMillis = System.currentTimeMillis()
                ),
                TimeUnit.MILLISECONDS
            )
            .setInputData(inputData(SyncTrigger.SCHEDULED))
            .setConstraints(networkConstraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_DELAY_MILLIS, TimeUnit.MILLISECONDS)
            .addTag(SYNC_WORK_TAG)
            .addTag(SCHEDULED_WORK_TAG)
            .build()

    private fun oneTimeRequest(trigger: SyncTrigger): OneTimeWorkRequest =
        OneTimeWorkRequestBuilder<RssSyncWorker>()
            .setInputData(inputData(trigger))
            .setConstraints(networkConstraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_DELAY_MILLIS, TimeUnit.MILLISECONDS)
            .addTag(SYNC_WORK_TAG)
            .addTag(workTagFor(trigger))
            .build()

    /**
     * `UNMETERED` is deliberately not a synonym for the "WiFi Only" label: it also matches unmetered
     * cellular and Ethernet. The constraint keeps the system from waking the app on a metered
     * connection, while the exact Wi-Fi transport test stays in `RssSyncService`, which is what makes
     * the label honest. Per-feed Wi-Fi policy is enforced there as well, since one request covers every
     * feed.
     */
    private fun networkConstraints(): Constraints = Constraints.Builder()
        .setRequiredNetworkType(
            if (settings.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        )
        .build()

    private fun inputData(trigger: SyncTrigger): Data =
        workDataOf(EXTRA_TRIGGER to trigger.name)

    private fun workNameFor(trigger: SyncTrigger): String = when (trigger) {
        SyncTrigger.MANUAL -> MANUAL_WORK_NAME
        SyncTrigger.STARTUP -> STARTUP_WORK_NAME
        SyncTrigger.SCHEDULED -> SCHEDULED_WORK_NAME
        SyncTrigger.PERIODIC -> PERIODIC_WORK_NAME
        SyncTrigger.FEED_ADDED -> ADD_FEED_WORK_NAME_PREFIX
    }

    private fun workTagFor(trigger: SyncTrigger): String = when (trigger) {
        SyncTrigger.MANUAL -> MANUAL_WORK_TAG
        SyncTrigger.STARTUP -> STARTUP_WORK_TAG
        SyncTrigger.SCHEDULED -> SCHEDULED_WORK_TAG
        SyncTrigger.PERIODIC -> PERIODIC_WORK_TAG
        SyncTrigger.FEED_ADDED -> RssSyncWorker.ADD_FEED_WORK_TAG
    }

    companion object {
        const val PERIODIC_WORK_NAME = "feed-sync-periodic"
        const val SCHEDULED_WORK_NAME = "feed-sync-scheduled"
        const val MANUAL_WORK_NAME = "feed-sync-manual"
        const val STARTUP_WORK_NAME = "feed-sync-startup"
        const val ADD_FEED_WORK_NAME_PREFIX = "feed-sync-added"

        const val SYNC_WORK_TAG = "feed-sync"
        const val PERIODIC_WORK_TAG = "feed-sync-periodic"
        const val SCHEDULED_WORK_TAG = "feed-sync-scheduled"
        const val STARTUP_WORK_TAG = "feed-sync-startup"
        const val MANUAL_WORK_TAG = "feed-sync-manual"

        const val EXTRA_TRIGGER = "sync_trigger"

        /** WorkManager rejects a periodic interval below this, which would drop the schedule entirely. */
        const val MIN_PERIODIC_INTERVAL_MILLIS = 15L * 60L * 1000L

        private const val BACKOFF_DELAY_MILLIS = 10L * 60L * 1000L

        private val launchReconcileClaimed = AtomicBoolean(false)

        @VisibleForTesting
        internal fun resetLaunchReconcileClaim() {
            launchReconcileClaimed.set(false)
        }

        internal fun effectivePeriodicIntervalMillis(requested: Long): Long =
            maxOf(requested, MIN_PERIODIC_INTERVAL_MILLIS)

        /**
         * Millis until the next [hour]:[minute] in the device's local time. A time that has already
         * passed today waits a full day rather than firing immediately, and the scheduled run is
         * approximate by design — WorkManager applies its own flex window and defers to battery
         * optimizations, so this is "around 03:30", never an alarm.
         */
        internal fun nextScheduledDelayMillis(hour: Int, minute: Int, nowMillis: Long): Long {
            val target = Calendar.getInstance().apply {
                timeInMillis = nowMillis
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (target.timeInMillis <= nowMillis) {
                target.add(Calendar.DAY_OF_YEAR, 1)
            }
            return target.timeInMillis - nowMillis
        }
    }
}
