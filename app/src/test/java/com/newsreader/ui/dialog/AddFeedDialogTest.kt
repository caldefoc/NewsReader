package com.newsreader.ui.dialog

import android.os.Bundle
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.MutableLiveData
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.Operation
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.google.common.util.concurrent.SettableFuture
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.ui.ManageFeedsActivity
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.util.UUID
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class AddFeedDialogTest {

    private lateinit var application: NewsReaderApplication
    private lateinit var workManager: WorkManager
    private lateinit var enqueueResult: SettableFuture<Operation.State.SUCCESS>
    private lateinit var workInfo: MutableLiveData<WorkInfo>

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        workManager = mockk(relaxed = true)
        enqueueResult = SettableFuture.create()
        val operation = mockk<Operation>()
        every { operation.result } returns enqueueResult
        workInfo = MutableLiveData<WorkInfo>()

        mockkStatic(WorkManager::class)
        every { WorkManager.getInstance(any()) } returns workManager
        every {
            workManager.enqueueUniqueWork(any(), any<ExistingWorkPolicy>(), any<OneTimeWorkRequest>())
        } returns operation
        every { workManager.getWorkInfoByIdLiveData(any()) } returns workInfo
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun delayedEnqueueDoesNotObserveMissingWorkOrAllowASecondAdd() {
        ActivityScenario.launch(ManageFeedsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                AddFeedDialog().show(activity.supportFragmentManager, ADD_FEED_TAG)
                activity.supportFragmentManager.executePendingTransactions()
            }
            scenario.onActivity { activity ->
                val dialog = activity.supportFragmentManager
                    .findFragmentByTag(ADD_FEED_TAG) as AddFeedDialog
                dialog.requireDialog().findViewById<android.widget.EditText>(R.id.feedName)
                    .setText("Delayed feed")
                dialog.requireDialog().findViewById<android.widget.EditText>(R.id.feedUrl)
                    .setText("https://example.com/feed.xml")
                (dialog.requireDialog() as AlertDialog)
                    .getButton(android.content.DialogInterface.BUTTON_POSITIVE)
                    .performClick()
            }

            verify(exactly = 1) {
                workManager.enqueueUniqueWork(any(), any<ExistingWorkPolicy>(), any<OneTimeWorkRequest>())
            }
            verify(exactly = 0) { workManager.getWorkInfoByIdLiveData(any()) }

            shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS)
            scenario.onActivity { activity ->
                val dialog = activity.supportFragmentManager
                    .findFragmentByTag(ADD_FEED_TAG) as AddFeedDialog
                (dialog.requireDialog() as AlertDialog)
                    .getButton(android.content.DialogInterface.BUTTON_POSITIVE)
                    .callOnClick()
            }
            verify(exactly = 1) {
                workManager.enqueueUniqueWork(any(), any<ExistingWorkPolicy>(), any<OneTimeWorkRequest>())
            }
            verify(exactly = 0) { workManager.getWorkInfoByIdLiveData(any()) }

            enqueueResult.set(Operation.SUCCESS)
            shadowOf(Looper.getMainLooper()).idle()
            verify(exactly = 1) { workManager.getWorkInfoByIdLiveData(any()) }

            scenario.onActivity { activity ->
                val dialog = activity.supportFragmentManager
                    .findFragmentByTag(ADD_FEED_TAG) as AddFeedDialog
                (dialog.requireDialog() as AlertDialog)
                    .getButton(android.content.DialogInterface.BUTTON_POSITIVE)
                    .callOnClick()
            }
            verify(exactly = 1) {
                workManager.enqueueUniqueWork(any(), any<ExistingWorkPolicy>(), any<OneTimeWorkRequest>())
            }
        }
    }

    @Test
    fun completionWhileStateSavedWaitsForSafeResumption() {
        var feedResult: Bundle? = null
        ActivityScenario.launch(ManageFeedsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                AddFeedDialog().show(activity.supportFragmentManager, ADD_FEED_TAG)
                activity.supportFragmentManager.executePendingTransactions()
                val dialog = activity.supportFragmentManager
                    .findFragmentByTag(ADD_FEED_TAG) as AddFeedDialog
                activity.supportFragmentManager.setFragmentResultListener(
                    AddFeedDialog.REQUEST_KEY,
                    dialog
                ) { _, result -> feedResult = result }
            }
            scenario.onActivity { activity ->
                val dialog = activity.supportFragmentManager
                    .findFragmentByTag(ADD_FEED_TAG) as AddFeedDialog
                dialog.requireDialog().findViewById<android.widget.EditText>(R.id.feedName)
                    .setText("State-saved feed")
                dialog.requireDialog().findViewById<android.widget.EditText>(R.id.feedUrl)
                    .setText("https://example.com/feed.xml")
                (dialog.requireDialog() as AlertDialog)
                    .getButton(android.content.DialogInterface.BUTTON_POSITIVE)
                    .performClick()
            }
            enqueueResult.set(Operation.SUCCESS)
            shadowOf(Looper.getMainLooper()).idle()
            val workId = slot<UUID>()
            verify(exactly = 1) { workManager.getWorkInfoByIdLiveData(capture(workId)) }

            scenario.onActivity { activity ->
                setStateSaved(activity.supportFragmentManager, true)
                val dialog = activity.supportFragmentManager
                    .findFragmentByTag(ADD_FEED_TAG) as AddFeedDialog
                assertTrue(dialog.dialog != null)
                assertTrue(dialog.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
                assertTrue(activity.supportFragmentManager.isStateSaved)
                val completedWork = mockk<WorkInfo>()
                every { completedWork.progress } returns Data.EMPTY
                every { completedWork.outputData } returns workDataOf(
                    com.newsreader.service.RssSyncWorker.EXTRA_FEED_ID to 73L
                )
                every { completedWork.state } returns WorkInfo.State.SUCCEEDED
                workInfo.value = completedWork
            }
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity { activity ->
                val dialog = activity.supportFragmentManager
                    .findFragmentByTag(ADD_FEED_TAG) as AddFeedDialog
                assertTrue(dialog.dialog != null)
                assertTrue(dialog.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
                assertTrue(activity.supportFragmentManager.isStateSaved)
                assertNull(feedResult)
            }

            scenario.onActivity { activity ->
                val dialog = activity.supportFragmentManager
                    .findFragmentByTag(ADD_FEED_TAG) as AddFeedDialog
                setStateSaved(activity.supportFragmentManager, false)
                dialog.onResume()
            }
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity { activity ->
                activity.supportFragmentManager.executePendingTransactions()
                org.junit.Assert.assertEquals(73L, feedResult?.getLong(AddFeedDialog.EXTRA_FEED_ID))
                assertNull(activity.supportFragmentManager.findFragmentByTag(ADD_FEED_TAG))
            }
        }
    }

    private fun setStateSaved(fragmentManager: FragmentManager, stateSaved: Boolean) {
        FragmentManager::class.java.getDeclaredField("mStateSaved").apply {
            isAccessible = true
            setBoolean(fragmentManager, stateSaved)
        }
    }

    private companion object {
        const val ADD_FEED_TAG = "add_feed"
    }
}
