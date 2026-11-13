package com.newsreader.ui.dialog

import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.MutableLiveData
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.Operation
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.google.common.util.concurrent.SettableFuture
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.ui.ManageFeedsActivity
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class AddFeedDialogTest {

    private lateinit var application: NewsReaderApplication
    private lateinit var workManager: WorkManager
    private lateinit var enqueueResult: SettableFuture<Operation.State.SUCCESS>

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        workManager = mockk(relaxed = true)
        enqueueResult = SettableFuture.create()
        val operation = mockk<Operation>()
        every { operation.result } returns enqueueResult
        val workInfo = MutableLiveData<WorkInfo>()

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

    private companion object {
        const val ADD_FEED_TAG = "add_feed"
    }
}
