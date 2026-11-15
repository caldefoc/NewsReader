package com.newsreader.receiver

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import com.newsreader.NewsReaderApplication
import com.newsreader.work.SyncScheduler
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Field

/**
 * Boot scheduling has to obey the same switches the Settings screen writes. The preference keys stay
 * exactly as they are consumed today - only the file they are read from changes - so the interval below
 * is read back out of the enqueued request instead of being asserted on a new seam.
 *
 * The request is now scheduled through `SyncScheduler.reconcile()`, which owns the unique name: a boot
 * that merely enqueued another anonymous periodic request used to stack a second repeating fetch on top
 * of the first.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class)
class BootReceiverSettingsTest {

    private lateinit var application: NewsReaderApplication
    private lateinit var defaultPrefs: SharedPreferences
    private lateinit var legacyPrefs: SharedPreferences
    private lateinit var workManager: WorkManager

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        defaultPrefs = PreferenceManager.getDefaultSharedPreferences(application)
        defaultPrefs.edit().clear().apply()
        legacyPrefs = application.getSharedPreferences("settings", Context.MODE_PRIVATE)
        legacyPrefs.edit().clear().apply()
        workManager = mockk(relaxed = true)
        mockkStatic(WorkManager::class)
        every { WorkManager.getInstance(any()) } returns workManager
    }

    @After
    fun releaseMocks() {
        unmockkAll()
    }

    @Test
    fun bootDoesNotScheduleAnythingWhenAutoUpdateIsOff() {
        defaultPrefs.edit().putBoolean("auto_update", false).apply()

        receiveBoot()

        verify(exactly = 0) {
            workManager.enqueueUniquePeriodicWork(any(), any(), any<PeriodicWorkRequest>())
        }
        verify { workManager.cancelUniqueWork(SyncScheduler.PERIODIC_WORK_NAME) }
    }

    @Test
    fun bootSchedulesTheIntervalTheUserPicked() {
        defaultPrefs.edit()
            .putBoolean("auto_update", true)
            .putString("update_interval", "7200000")
            .apply()
        val enqueued = slot<PeriodicWorkRequest>()

        receiveBoot()

        verify(exactly = 1) {
            workManager.enqueueUniquePeriodicWork(
                SyncScheduler.PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                capture(enqueued)
            )
        }
        assertEquals(7_200_000L, intervalMillisOf(enqueued.captured))
    }

    @Test
    fun bootClampsAnIntervalBelowThePeriodicWorkFloor() {
        defaultPrefs.edit()
            .putBoolean("auto_update", true)
            .putString("update_interval", "60000")
            .apply()
        val enqueued = slot<PeriodicWorkRequest>()

        receiveBoot()

        verify(exactly = 1) {
            workManager.enqueueUniquePeriodicWork(
                any(),
                any(),
                capture(enqueued)
            )
        }
        assertEquals(900_000L, intervalMillisOf(enqueued.captured))
    }

    @Test
    fun bootNeverUsesBroadCancellationOnceTheScheduleIsReconciled() {
        defaultPrefs.edit().putBoolean("work_reconciled_v2", true).apply()

        receiveBoot()

        verify(exactly = 0) { workManager.cancelAllWork() }
    }

    @Test
    fun theFirstBootAfterAnUpgradeClearsLegacyWorkExactlyOnce() {
        defaultPrefs.edit()
            .putBoolean("work_reconciled_v2", false)
            .putBoolean("auto_update", true)
            .apply()

        receiveBoot()

        verify(exactly = 1) { workManager.cancelAllWork() }
        assertTrue(
            "the upgrade clear must not run again on the next boot",
            defaultPrefs.getBoolean("work_reconciled_v2", false)
        )
    }

    private fun receiveBoot() {
        BootReceiver().onReceive(settingsContext(), Intent(Intent.ACTION_BOOT_COMPLETED))
    }

    private fun settingsContext(): Context = object : ContextWrapper(application) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            if (name == "settings") legacyPrefs else defaultPrefs
    }

    private fun intervalMillisOf(request: PeriodicWorkRequest): Long {
        val workSpec = fieldOf(request, "workSpec").get(request)!!
        return fieldOf(workSpec, "intervalDuration").getLong(workSpec)
    }

    private fun fieldOf(target: Any, name: String): Field =
        generateSequence<Class<*>>(target.javaClass) { it.superclass }
            .flatMap { it.declaredFields.toList() }
            .first { it.name == name }
            .apply { isAccessible = true }
}
