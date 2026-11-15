package com.newsreader.work

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.newsreader.data.prefs.SettingsRepository
import com.newsreader.receiver.BootReceiver
import com.newsreader.service.EXTRA_SYNC_TRIGGER
import com.newsreader.service.RssSyncWorker
import com.newsreader.service.SyncTrigger
import kotlinx.coroutines.runBlocking
import java.util.Calendar
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Scheduling is the part of background sync that a user can neither see nor forgive: a second boot
 * that stacks a second periodic worker doubles the network traffic forever. Every case here therefore
 * counts the work that actually exists behind a unique name, against a real WorkManager database,
 * rather than verifying that a method was called.
 *
 * The application under test is deliberately plain: `NewsReaderApplication.onCreate` reconciles
 * through the real WorkManager, and these tests need the synchronous test instance instead.
 */
@RunWith(RobolectricTestRunner::class)
class SyncSchedulerTest {

    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var workManager: WorkManager
    private lateinit var scheduler: SyncScheduler

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        workManager = WorkManager.getInstance(context)
        prefs = PreferenceManager.getDefaultSharedPreferences(context)
        prefs.edit().clear()
            // The one-time upgrade cancel is its own case below; the rest of the suite starts on the
            // far side of it, exactly as an installed app would.
            .putBoolean(KEY_RECONCILED_V2, true)
            .putBoolean("auto_update", true)
            .putString("update_interval", "3600000")
            .apply()
        scheduler = SyncScheduler(context, SettingsRepository(prefs), workManager)
        SyncScheduler.resetLaunchReconcileClaim()
    }

    /**
     * The launch reconciliation is claimed once per process, so a rotation that recreates the launcher
     * must not re-run it — and, equally, an explicit [SyncScheduler.reconcile] on a settings change has
     * to keep working after the claim is spent.
     */
    @Test
    fun launchReconcilesOncePerProcessButExplicitReconcileStillWorks() {
        prefs.edit().putBoolean("auto_update", false).apply()

        scheduler.reconcileOnLaunch()
        prefs.edit().putBoolean("auto_update", true).apply()
        scheduler.reconcileOnLaunch()

        assertTrue(
            "the second launch in the same process must not re-read the settings",
            periodicWork().isEmpty()
        )

        scheduler.reconcile()
        assertEquals(1, periodicWork().size)
    }

    @Test
    fun autoUpdateDisabledSchedulesNoPeriodicWork() {
        prefs.edit().putBoolean("auto_update", false).apply()

        scheduler.reconcile()

        assertTrue(
            "auto-update off must not leave background fetching scheduled",
            periodicWork().isEmpty()
        )
    }

    @Test
    fun autoUpdateEnabledSchedulesExactlyOnePeriodicRequest() {
        scheduler.reconcile()

        val scheduled = periodicWork()
        assertEquals(1, scheduled.size)
        assertEquals(WorkInfo.State.ENQUEUED, scheduled.single().state)
    }

    @Test
    fun twoReconcilesLeaveExactlyOnePeriodicRequest() {
        scheduler.reconcile()
        val firstId = periodicWork().single().id

        scheduler.reconcile()

        val scheduled = periodicWork()
        assertEquals(1, scheduled.size)
        assertEquals(
            "an interval change must update the existing schedule in place, not replace it",
            firstId,
            scheduled.single().id
        )
    }

    @Test
    fun twoBootsLeaveExactlyOnePeriodicRequest() {
        repeat(2) { boot() }

        assertEquals(1, periodicWork().size)
    }

    @Test
    fun turningAutoUpdateOffCancelsTheExistingSchedule() {
        scheduler.reconcile()
        assertEquals(1, periodicWork().size)

        prefs.edit().putBoolean("auto_update", false).apply()
        scheduler.reconcile()

        val remaining = periodicWork().filter { it.state != WorkInfo.State.CANCELLED }
        assertTrue("disabling auto-update left ${remaining.size} live periodic request(s)", remaining.isEmpty())
    }

    @Test
    fun intervalBelowTheFifteenMinuteFloorIsClampedAndStaysUnique() {
        prefs.edit().putString("update_interval", "60000").apply()

        scheduler.reconcile()

        assertEquals(1, periodicWork().size)
        // Fed a raw sub-floor value on purpose: the repository already clamps what it reads, so passing
        // its output back in would assert the same clamp twice and prove nothing about this one.
        assertEquals(
            "WorkManager rejects a periodic interval under 15 minutes, which would drop the schedule",
            SyncScheduler.MIN_PERIODIC_INTERVAL_MILLIS,
            SyncScheduler.effectivePeriodicIntervalMillis(60_000L)
        )
        assertEquals(
            "a legal interval must be passed through untouched",
            3_600_000L,
            SyncScheduler.effectivePeriodicIntervalMillis(3_600_000L)
        )
    }

    @Test
    fun scheduledTimeAddsOneRequestWithoutDisturbingThePeriodicSchedule() {
        prefs.edit().putInt("scheduled_hour", 3).putInt("scheduled_minute", 30).apply()

        scheduler.reconcile()

        assertEquals(1, periodicWork().size)
        val scheduled = liveScheduled()
        assertEquals(1, scheduled.size)
        assertNotEquals(periodicWork().single().id, scheduled.single().id)
    }

    @Test
    fun clearingTheScheduledTimeCancelsOnlyTheScheduledRequest() {
        prefs.edit().putInt("scheduled_hour", 3).putInt("scheduled_minute", 30).apply()
        scheduler.reconcile()
        prefs.edit().remove("scheduled_hour").remove("scheduled_minute").apply()

        scheduler.reconcile()

        assertTrue(liveScheduled().isEmpty())
        assertEquals(1, periodicWork().size)
    }

    // --- re-arming the scheduled run -------------------------------------------------------

    /**
     * The scheduled update is a one-time request, so without a re-arm the user's chosen time fires once
     * and never again unless something else happens to reconcile. `rearmScheduled` was written for this
     * but had no caller and no test before; the worker now calls it after a scheduled run finishes.
     */
    @Test
    fun rearmScheduledArmsAnOccurrenceWhenNoneIsPending() {
        prefs.edit().putInt("scheduled_hour", 3).putInt("scheduled_minute", 30).apply()

        scheduler.rearmScheduled()

        assertEquals(1, liveScheduled().size)
    }

    @Test
    fun rearmingTheSameOccurrenceTwiceLeavesExactlyOneRequest() {
        prefs.edit().putInt("scheduled_hour", 3).putInt("scheduled_minute", 30).apply()

        scheduler.rearmScheduled()
        val firstId = liveScheduled().single().id
        scheduler.rearmScheduled()

        // KEEP against the occurrence-specific name: the same target instant must not stack.
        assertEquals(1, liveScheduled().size)
        assertEquals(firstId, liveScheduled().single().id)
    }

    @Test
    fun rearmScheduledArmsTheNextRunAfterTheLastOneHasBeenConsumed() {
        prefs.edit().putInt("scheduled_hour", 3).putInt("scheduled_minute", 30).apply()
        scheduler.reconcile()
        assertEquals(1, liveScheduled().size)

        // What WorkManager leaves behind once the occurrence has run.
        workManager.cancelAllWorkByTag(SyncScheduler.SCHEDULED_WORK_TAG)
        assertTrue(liveScheduled().isEmpty())

        scheduler.rearmScheduled()

        assertEquals(1, liveScheduled().size)
    }

    @Test
    fun rearmScheduledDoesNothingWhenAutoUpdateIsOff() {
        prefs.edit()
            .putBoolean("auto_update", false)
            .putInt("scheduled_hour", 3)
            .putInt("scheduled_minute", 30)
            .apply()

        scheduler.rearmScheduled()

        assertTrue("a disabled schedule must not re-arm itself", liveScheduled().isEmpty())
    }

    /**
     * The join between the two halves: the worker reads `SCHEDULED` off its input data and arms the next
     * occurrence when it finishes. Without this the re-arm code would still be unreachable in production,
     * which is exactly what the audit found.
     */
    @Test
    fun aFinishedScheduledRunArmsItsOwnSuccessor() = runBlocking {
        prefs.edit().putInt("scheduled_hour", 3).putInt("scheduled_minute", 30).apply()
        val worker = TestListenableWorkerBuilder<RssSyncWorker>(context)
            .setInputData(workDataOf(EXTRA_SYNC_TRIGGER to SyncTrigger.SCHEDULED.name))
            .build()

        val result = worker.doWork()

        // Robolectric reports no connection, so the fetch defers without touching the database.
        assertTrue("expected success, was $result", result is ListenableWorker.Result.Success)
        assertEquals("the finished run must arm the next one", 1, liveScheduled().size)
    }

    /** A run triggered any other way must never create a scheduled occurrence. */
    @Test
    fun aFinishedManualRunDoesNotArmAScheduledOccurrence() = runBlocking {
        prefs.edit().putInt("scheduled_hour", 3).putInt("scheduled_minute", 30).apply()
        val worker = TestListenableWorkerBuilder<RssSyncWorker>(context)
            .setInputData(workDataOf(EXTRA_SYNC_TRIGGER to SyncTrigger.MANUAL.name))
            .build()

        worker.doWork()

        assertTrue(liveScheduled().isEmpty())
    }

    @Test
    fun nextScheduledDelayRollsOverToTomorrow() {
        // A fixed local wall clock keeps this independent of the machine's zone; January avoids the
        // DST transitions that would make a "next 03:30" assertion depend on the calendar.
        val elevenThirtyNight = localMillis(2026, Calendar.JANUARY, 1, 23, 0)

        assertEquals(
            "23:00 to 03:30 is 4h30 the next day",
            4 * HOUR_MILLIS + 30 * MINUTE_MILLIS,
            SyncScheduler.nextScheduledDelayMillis(3, 30, elevenThirtyNight)
        )
        assertEquals(
            "a time that has just gone by waits a full day rather than firing immediately",
            24 * HOUR_MILLIS,
            SyncScheduler.nextScheduledDelayMillis(23, 0, elevenThirtyNight)
        )
    }

    @Test
    fun manualTriggerRunsOnceAndNeverCreatesPeriodicWork() {
        val first = scheduler.trigger(SyncTrigger.MANUAL)
        val second = scheduler.trigger(SyncTrigger.MANUAL)

        assertNotEquals(first, second)
        assertTrue(
            "manual refresh must not install a background schedule",
            periodicWork().isEmpty()
        )
        assertEquals(1, manualWork().size)
    }

    @Test
    fun updateOnStartIsClaimedOncePerProcess() {
        UpdateOnStartGate.reset()

        assertTrue(UpdateOnStartGate.claim())
        assertFalse("a second start in the same process must not re-sync", UpdateOnStartGate.claim())
    }

    /**
     * WorkInfo exposes no accessor for a request's input data in WorkManager 2.8.1, so the trigger has
     * to be observable through tags — which is also what makes a startup run queryable apart from the
     * periodic schedule once both exist.
     */
    @Test
    fun startupRequestIsTaggedByItsTrigger() {
        UpdateOnStartGate.reset()

        scheduler.trigger(SyncTrigger.STARTUP)

        val info = workManager
            .getWorkInfosForUniqueWork(SyncScheduler.STARTUP_WORK_NAME).get().single()
        assertEquals(WorkInfo.State.ENQUEUED, info.state)
        assertTrue(
            "startup work must carry its own tag, got ${info.tags}",
            info.tags.contains(SyncScheduler.STARTUP_WORK_TAG)
        )
        assertTrue(info.tags.contains(SyncScheduler.SYNC_WORK_TAG))
    }

    @Test
    fun everyScheduledRequestCarriesTheAppTag() {
        scheduler.reconcile()

        val tagged = workManager.getWorkInfosByTag(SyncScheduler.SYNC_WORK_TAG).get()
        assertEquals(1, tagged.size)
    }

    @Test
    fun theFirstReconcileAfterAnUpgradeCancelsLegacyWorkExactlyOnce() {
        // Legacy requests predate unique names and tags, so the upgrade has to clear them with broad
        // cancellation — but only once, or a later stage's cleanup worker would be cancelled too.
        //
        // The request is unnamed, exactly as releases 1 and 2 left it in BootReceiver, and it is held
        // back by an initial delay on purpose: under the synchronous test executor anything runnable
        // finishes before the cancel arrives, which makes the assertion a race rather than a proof.
        prefs.edit().putBoolean(KEY_RECONCILED_V2, false).apply()
        val legacyRequest = OneTimeWorkRequestBuilder<RssSyncWorker>()
            .setInitialDelay(1, TimeUnit.DAYS)
            .build()
        workManager.enqueue(legacyRequest)
        val legacyId = legacyRequest.id
        assertEquals(
            "the legacy request must still be pending, or this proves nothing about cancellation",
            WorkInfo.State.ENQUEUED,
            workManager.getWorkInfoById(legacyId).get().state
        )

        scheduler.reconcile()

        assertEquals(WorkInfo.State.CANCELLED, workManager.getWorkInfoById(legacyId).get().state)
        assertEquals(1, periodicWork().size)

        // A second reconcile must not cancel the schedule the first one just installed.
        scheduler.reconcile()
        assertEquals(1, periodicWork().size)
        assertTrue(prefs.getBoolean(KEY_RECONCILED_V2, false))
    }

    // --- the daily cleanup schedule ---------------------------------------------------------

    @Test
    fun anAutoCleanupIntervalSchedulesExactlyOneDailyWorker() {
        prefs.edit().putString("auto_cleanup_days", "7").apply()

        scheduler.reconcile()
        scheduler.reconcile()

        val cleanup = liveCleanup()
        assertEquals(1, cleanup.size)
        assertTrue(
            "the cleanup request must be findable again, got ${cleanup.single().tags}",
            cleanup.single().tags.contains(CleanupWorker.CLEANUP_WORK_TAG)
        )
    }

    @Test
    fun autoCleanupSetToNeverSchedulesNoDailyWorker() {
        prefs.edit().putString("auto_cleanup_days", "never").apply()

        scheduler.reconcile()

        assertTrue("Never must not leave a daily delete scheduled", liveCleanup().isEmpty())
    }

    @Test
    fun turningAutoCleanupOffCancelsTheDailyWorkerItScheduled() {
        prefs.edit().putString("auto_cleanup_days", "3").apply()
        scheduler.reconcile()
        assertEquals(1, liveCleanup().size)

        prefs.edit().putString("auto_cleanup_days", "never").apply()
        scheduler.reconcile()

        assertTrue("switching to Never must cancel the existing request", liveCleanup().isEmpty())
    }

    /**
     * The ordering inside `reconcile()` is load-bearing: cleanup is reconciled *before* the
     * auto-update early return, because ageing out the cache is a storage decision that must not stop
     * just because the user turned background fetching off.
     */
    @Test
    fun cleanupStaysScheduledWhileAutoUpdateIsOff() {
        prefs.edit()
            .putBoolean("auto_update", false)
            .putString("auto_cleanup_days", "7")
            .apply()

        scheduler.reconcile()

        assertTrue("auto-update off must not cancel cache cleanup", periodicWork().isEmpty())
        assertEquals(1, liveCleanup().size)
    }

    private fun boot() {
        BootReceiver().onReceive(
            context,
            Intent(Intent.ACTION_BOOT_COMPLETED).setPackage(context.packageName)
        )
    }

    private fun periodicWork(): List<WorkInfo> = live(workManager
        .getWorkInfosForUniqueWork(SyncScheduler.PERIODIC_WORK_NAME).get())

    private fun manualWork(): List<WorkInfo> = live(workManager
        .getWorkInfosForUniqueWork(SyncScheduler.MANUAL_WORK_NAME).get())

    private fun liveCleanup(): List<WorkInfo> = live(workManager
        .getWorkInfosForUniqueWork(CleanupWorker.DAILY_WORK_NAME).get())

    /**
     * Scheduled occurrences each carry their own unique name (it embeds the target instant, which is what
     * lets the worker re-arm without cancelling itself), so they are found by tag instead.
     */
    private fun liveScheduled(): List<WorkInfo> =
        live(workManager.getWorkInfosByTag(SyncScheduler.SCHEDULED_WORK_TAG).get())

    /**
     * Cancelling or replacing a request leaves its row behind in a terminal state. Only a request that
     * can still run counts as a scheduled fetch, which is what every case here is about.
     */
    private fun live(infos: List<WorkInfo>): List<WorkInfo> =
        infos.filter { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }

    private fun localMillis(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int
    ): Long = Calendar.getInstance().apply {
        clear()
        set(year, month, day, hour, minute, 0)
    }.timeInMillis

    private companion object {
        const val KEY_RECONCILED_V2 = "work_reconciled_v2"
        const val MINUTE_MILLIS = 60_000L
        const val HOUR_MILLIS = 60 * MINUTE_MILLIS
    }
}
