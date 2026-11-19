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
    private lateinit var database: com.newsreader.data.database.NewsReaderDatabase
    private var originalRepository: Any? = null
    private val repositoryField = NewsReaderApplication::class.java.getDeclaredField("repository\$delegate").apply { isAccessible = true }

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        database = androidx.room.Room.inMemoryDatabaseBuilder(application, com.newsreader.data.database.NewsReaderDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.build()
        originalRepository = repositoryField.get(application)
        repositoryField.set(application, lazyOf(com.newsreader.data.repository.NewsRepository(
            database.categoryDao(), database.feedDao(), database.articleDao(), database)))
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
        repositoryField.set(application, originalRepository)
        database.close()
        unmockkAll()
    }

    @Test
    fun invalidUrlsAreInlineAndNeverEnqueued() {
        ActivityScenario.launch(ManageFeedsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val fragment = AddFeedDialog()
                fragment.showNow(activity.supportFragmentManager, ADD_FEED_TAG)
                val dialog = fragment.requireDialog() as AlertDialog
                dialog.findViewById<android.widget.EditText>(R.id.feedName)!!.setText("Feed")
                val url = dialog.findViewById<android.widget.EditText>(R.id.feedUrl)!!
                for (invalid in listOf("", "https:///feed", "https://", "javascript:alert(1)", "file:///feed", "not a url")) {
                    url.setText(invalid)
                    dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
                    org.junit.Assert.assertEquals("That address is not a valid HTTP or HTTPS URL", url.error?.toString())
                }
            }
            verify(exactly = 0) { workManager.enqueueUniqueWork(any(), any<ExistingWorkPolicy>(), any<OneTimeWorkRequest>()) }
            kotlinx.coroutines.runBlocking { assertTrue(application.repository.getAllFeedsSync().isEmpty()) }
        }
    }

    @Test
    fun duplicateIsInlineBeforeEnqueueAndCorrectedUrlIsNormalized() {
        kotlinx.coroutines.runBlocking {
            database.feedDao().insertFeed(com.newsreader.data.model.Feed(name = "Legacy", url = "HTTPS://Example.COM:443/feed/#old"))
        }
        ActivityScenario.launch(ManageFeedsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val fragment = AddFeedDialog()
                fragment.showNow(activity.supportFragmentManager, ADD_FEED_TAG)
                val dialog = fragment.requireDialog() as AlertDialog
                dialog.findViewById<android.widget.EditText>(R.id.feedName)!!.setText("Feed")
                dialog.findViewById<android.widget.EditText>(R.id.feedUrl)!!.setText("https://example.com/feed")
                dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
            }
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity { activity ->
                val dialog = (activity.supportFragmentManager.findFragmentByTag(ADD_FEED_TAG) as AddFeedDialog).requireDialog() as AlertDialog
                val url = dialog.findViewById<android.widget.EditText>(R.id.feedUrl)!!
                org.junit.Assert.assertEquals("A feed with this URL already exists", url.error?.toString())
                assertTrue(dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).isEnabled)
                verify(exactly = 0) { workManager.enqueueUniqueWork(any(), any<ExistingWorkPolicy>(), any<OneTimeWorkRequest>()) }
                url.setText(" HTTPS://Other.COM:443/a/../rss#fragment ")
                dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
            }
            shadowOf(Looper.getMainLooper()).idle()
            val request = slot<OneTimeWorkRequest>()
            verify(exactly = 1) { workManager.enqueueUniqueWork(any(), any<ExistingWorkPolicy>(), capture(request)) }
            org.junit.Assert.assertEquals("https://other.com/rss", request.captured.workSpec.input.getString("feed_url"))
        }
    }

    @Test
    fun duplicateRaceFailureIsInlineWithoutSavedResult() {
        var result: Bundle? = null
        ActivityScenario.launch(ManageFeedsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val fragment = AddFeedDialog()
                fragment.showNow(activity.supportFragmentManager, ADD_FEED_TAG)
                activity.supportFragmentManager.setFragmentResultListener(AddFeedDialog.REQUEST_KEY, fragment) { _, value -> result = value }
                val dialog = fragment.requireDialog() as AlertDialog
                dialog.findViewById<android.widget.EditText>(R.id.feedName)!!.setText("Feed")
                dialog.findViewById<android.widget.EditText>(R.id.feedUrl)!!.setText("https://example.com/rss")
                dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
            }
            enqueueResult.set(Operation.SUCCESS)
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity { activity ->
                val failed = mockk<WorkInfo>()
                every { failed.progress } returns Data.EMPTY
                every { failed.outputData } returns workDataOf(com.newsreader.service.RssSyncWorker.EXTRA_ERROR_MESSAGE to "A feed with this URL already exists")
                every { failed.state } returns WorkInfo.State.FAILED
                workInfo.value = failed
                val dialog = (activity.supportFragmentManager.findFragmentByTag(ADD_FEED_TAG) as AddFeedDialog).requireDialog() as AlertDialog
                org.junit.Assert.assertEquals("A feed with this URL already exists", dialog.findViewById<android.widget.EditText>(R.id.feedUrl)!!.error?.toString())
                assertTrue(dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).isEnabled)
                assertNull(result)
            }
        }
    }

    @Test
    fun editValidatesInlineAndRejectsOtherFeedButAllowsSelf() {
        var result: Bundle? = null
        val id = kotlinx.coroutines.runBlocking {
            database.feedDao().insertFeed(com.newsreader.data.model.Feed(name = "Other", url = "HTTPS://Other.COM:443/rss/#old"))
            database.feedDao().insertFeed(com.newsreader.data.model.Feed(name = "Self", url = "https://example.com/rss"))
        }
        ActivityScenario.launch(ManageFeedsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val fragment = EditFeedDialog.newInstance(id)
                fragment.showNow(activity.supportFragmentManager, "edit")
                activity.supportFragmentManager.setFragmentResultListener(EditFeedDialog.REQUEST_KEY, fragment) { _, value -> result = value }
            }
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity { activity ->
                val dialog = (activity.supportFragmentManager.findFragmentByTag("edit") as EditFeedDialog).requireDialog() as AlertDialog
                val url = dialog.findViewById<android.widget.EditText>(R.id.feedUrl)!!
                for (invalid in listOf("", "https:///feed", "https://", "file:///feed", "javascript:alert(1)")) {
                    url.setText(invalid)
                    dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
                    org.junit.Assert.assertEquals("That address is not a valid HTTP or HTTPS URL", url.error?.toString())
                }
                url.setText("https://other.com/rss")
                dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
            }
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity { activity ->
                val dialog = (activity.supportFragmentManager.findFragmentByTag("edit") as EditFeedDialog).requireDialog() as AlertDialog
                val url = dialog.findViewById<android.widget.EditText>(R.id.feedUrl)!!
                org.junit.Assert.assertEquals("A feed with this URL already exists", url.error?.toString())
                assertTrue(dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).isEnabled)
                assertTrue(dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).isEnabled)
                assertNull(result)
                kotlinx.coroutines.runBlocking {
                    org.junit.Assert.assertEquals("https://example.com/rss", application.repository.getFeedById(id)!!.url)
                    org.junit.Assert.assertEquals(2, application.repository.getAllFeedsSync().size)
                }
                url.setText(" HTTPS://Example.COM:443/rss/#fragment ")
                dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
            }
            shadowOf(Looper.getMainLooper()).idle()
            kotlinx.coroutines.runBlocking { org.junit.Assert.assertEquals("https://example.com/rss/", application.repository.getFeedById(id)!!.url) }
            org.junit.Assert.assertEquals(id, result?.getLong(EditFeedDialog.EXTRA_FEED_ID))
            scenario.onActivity { activity ->
                activity.supportFragmentManager.executePendingTransactions()
                assertNull(activity.supportFragmentManager.findFragmentByTag("edit"))
            }
        }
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
    fun recreatedPendingEnqueueConfirmsRequestPersistedBetweenLookupAndValidation() {
        val feedDao = database.feedDao()
        var persistAfterLookup = false
        var persistedFeedId: Long? = null
        val lookupRequestIds = mutableListOf<String>()
        val interleavedDao = object : com.newsreader.data.dao.FeedDao by feedDao {
            override suspend fun getFeedByAddRequestId(addRequestId: String): com.newsreader.data.model.Feed? {
                lookupRequestIds.add(addRequestId)
                val existing = feedDao.getFeedByAddRequestId(addRequestId)
                if (persistAfterLookup) {
                    persistAfterLookup = false
                    assertNull(existing)
                    // The original worker commits after the lookup's snapshot, before validation.
                    persistedFeedId = feedDao.insertFeedForAddRequest(com.newsreader.data.model.Feed(
                        name = "Racing feed", url = "https://example.com/race.xml", addRequestId = addRequestId
                    ))
                }
                return existing
            }
        }
        repositoryField.set(application, lazyOf(com.newsreader.data.repository.NewsRepository(
            database.categoryDao(), interleavedDao, database.articleDao(), database)))
        var feedResult: Bundle? = null
        var resultCount = 0
        ActivityScenario.launch(ManageFeedsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val fragment = AddFeedDialog()
                fragment.showNow(activity.supportFragmentManager, ADD_FEED_TAG)
                val dialog = fragment.requireDialog() as AlertDialog
                dialog.findViewById<android.widget.EditText>(R.id.feedName)!!.setText("Racing feed")
                dialog.findViewById<android.widget.EditText>(R.id.feedUrl)!!.setText("https://example.com/race.xml")
                dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
            }
            shadowOf(Looper.getMainLooper()).idle()
            val request = slot<OneTimeWorkRequest>()
            verify(exactly = 1) {
                workManager.enqueueUniqueWork(any(), any<ExistingWorkPolicy>(), capture(request))
            }
            assertTrue(!enqueueResult.isDone)
            scenario.onActivity { activity ->
                val manager = activity.supportFragmentManager
                val original = manager.findFragmentByTag(ADD_FEED_TAG) as AddFeedDialog
                val pendingState = Bundle()
                original.onSaveInstanceState(pendingState)
                org.junit.Assert.assertEquals(request.captured.id.toString(), pendingState.getString("pending_work_id"))
                assertTrue(!pendingState.getBoolean("enqueue_completed"))
                val savedState = manager.saveFragmentInstanceState(original)
                manager.beginTransaction().remove(original).commitNow()
                manager.setFragmentResultListener(AddFeedDialog.REQUEST_KEY, activity) { _, result ->
                    feedResult = result
                    resultCount++
                }
                persistAfterLookup = true
                AddFeedDialog().apply { setInitialSavedState(savedState) }.showNow(manager, ADD_FEED_TAG)
            }
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(persistedFeedId != null)
            org.junit.Assert.assertEquals(persistedFeedId, feedResult?.getLong(AddFeedDialog.EXTRA_FEED_ID))
            org.junit.Assert.assertEquals(request.captured.id.toString(), feedResult?.getString(AddFeedDialog.EXTRA_WORK_ID))
            org.junit.Assert.assertEquals(1, resultCount)
            org.junit.Assert.assertEquals(List(3) { request.captured.id.toString() }, lookupRequestIds)
            kotlinx.coroutines.runBlocking {
                org.junit.Assert.assertEquals(1, application.repository.getAllFeedsSync().size)
            }
            verify(exactly = 1) {
                workManager.enqueueUniqueWork(any(), any<ExistingWorkPolicy>(), any<OneTimeWorkRequest>())
            }
            scenario.onActivity { activity ->
                activity.supportFragmentManager.executePendingTransactions()
                assertNull(activity.supportFragmentManager.findFragmentByTag(ADD_FEED_TAG))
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
