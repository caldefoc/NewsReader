package com.newsreader.ui

import android.util.Log
import androidx.fragment.app.DialogFragment
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onData
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers
import androidx.test.espresso.matcher.ViewMatchers.isChecked
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withSpinnerText
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.room.Room
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import com.newsreader.service.RssSyncWorker
import com.newsreader.ui.dialog.AddCategoryDialog
import com.newsreader.ui.dialog.AddFeedDialog
import com.newsreader.ui.dialog.EditCategoryDialog
import com.newsreader.ui.dialog.EditFeedDialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.hamcrest.Matchers.anything
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.not
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DialogRecreationTest {

    private lateinit var application: NewsReaderApplication
    private lateinit var database: NewsReaderDatabase
    private lateinit var repository: NewsRepository
    private val repositoryField = NewsReaderApplication::class.java.getDeclaredField("repository\$delegate")
        .apply { isAccessible = true }
    private var originalRepository: Any? = null
    private var installed = false

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        // Swap in a fresh in-memory repository so no test ever reads or clears real user data,
        // regardless of which applicationId the instrumentation targets.
        database = Room.inMemoryDatabaseBuilder(application, NewsReaderDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = NewsRepository(database.categoryDao(), database.feedDao(), database.articleDao(), database)
        originalRepository = repositoryField.get(application)
        repositoryField.set(application, lazyOf(repository))
        installed = true
        WorkManagerTestInitHelper.initializeTestWorkManager(
            application,
            Configuration.Builder().setMinimumLoggingLevel(Log.DEBUG).build()
        )
    }

    @After
    fun tearDown() {
        if (installed) {
            repositoryField.set(application, originalRepository)
            installed = false
        }
        if (::database.isInitialized) database.close()
    }

    @Test
    fun editFeedDialog_recreatesWithoutOverwritingUnsavedControls() {
        runBlocking {
            application.repository.insertCategory(Category(name = "First category"))
        }
        val secondCategoryId = runBlocking {
            application.repository.insertCategory(Category(name = "Second category"))
        }
        val feedId = runBlocking {
            application.repository.insertFeed(
                Feed(
                    name = "Original feed",
                    displayName = "Original display",
                    url = "https://example.com/original.xml",
                    categoryId = secondCategoryId,
                    downloadAllPictures = true
                )
            )
        }

        ActivityScenario.launch(ManageFeedsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                EditFeedDialog.newInstance(feedId)
                    .show(activity.supportFragmentManager, "edit_feed")
                // show() commits asynchronously; without this the first Espresso action can land
                // before the dialog window exists and resolve the unfocused activity window instead.
                activity.supportFragmentManager.executePendingTransactions()
            }
            onView(withId(R.id.feedName)).check(matches(withText("Original feed")))
            onView(withId(R.id.categorySpinner))
                .check(matches(withSpinnerText(containsString("Second category"))))

            onView(withId(R.id.feedName)).perform(replaceText("Unsaved feed"), closeSoftKeyboard())
            onView(withId(R.id.feedDisplayName)).perform(replaceText("Unsaved display"), closeSoftKeyboard())
            onView(withId(R.id.feedUrl)).perform(replaceText("https://example.com/unsaved.xml"), closeSoftKeyboard())
            onView(withId(R.id.categorySpinner)).perform(click())
            // The spinner list lives in its own popup window; without naming that root Espresso
            // resolves the activity window, which never takes focus while the popup is up.
            onData(anything()).inRoot(RootMatchers.isPlatformPopup()).atPosition(1).perform(click())
            // checkDownloadAllPictures stays hidden until its Stage 8 implementation lands;
            // ReleaseReadinessLayoutTest pins that state. checkRetrieveFullText is visible because
            // Stage 7 extraction works, so it is driven here alongside the other live control.
            onView(withId(R.id.checkWifiOnly)).perform(click())
            onView(withId(R.id.checkRetrieveFullText)).perform(click())

            scenario.recreate()

            onView(withId(R.id.feedName)).check(matches(withText("Unsaved feed")))
            onView(withId(R.id.feedDisplayName)).check(matches(withText("Unsaved display")))
            onView(withId(R.id.feedUrl)).check(matches(withText("https://example.com/unsaved.xml")))
            onView(withId(R.id.categorySpinner))
                .check(matches(withSpinnerText(containsString("First category"))))
            onView(withId(R.id.checkWifiOnly)).check(matches(isChecked()))
            onView(withId(R.id.checkRetrieveFullText)).check(matches(isChecked()))
            onView(withId(R.id.checkDownloadAllPictures)).check(matches(not(isDisplayed())))
        }
    }

    @Test
    fun addCategoryDialog_recreatesWithoutConstructorCallbackAndSaves() {
        ActivityScenario.launch(ManageCategoriesActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                AddCategoryDialog().show(activity.supportFragmentManager, "add_category")
                activity.supportFragmentManager.executePendingTransactions()
            }
            onView(withId(R.id.categoryName)).inRoot(RootMatchers.isDialog())
                .perform(replaceText("Before recreation"))

            scenario.recreate()

            onView(withId(R.id.categoryName)).check(matches(withText("Before recreation")))
            // replaceText, not typeText: the phone IME dropped the leading space of " after"
            // when typed into the restored field, saving "Before recreationafter".
            onView(withId(R.id.categoryName)).perform(
                replaceText("Before recreation after"),
                closeSoftKeyboard()
            )
            onView(withText("Add")).perform(click())

            onView(withText("Before recreation after")).check(matches(isDisplayed()))
            val categories = runBlocking { application.repository.getAllCategoriesSync() }
            assertEquals(listOf("Before recreation after"), categories.map { it.name })
        }
    }

    @Test
    fun editCategoryDialog_recreatesWithoutOverwritingUnsavedName() {
        val categoryId = runBlocking {
            application.repository.insertCategory(Category(name = "Original category"))
        }

        ActivityScenario.launch(ManageCategoriesActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                EditCategoryDialog.newInstance(categoryId)
                    .show(activity.supportFragmentManager, "edit_category")
                activity.supportFragmentManager.executePendingTransactions()
            }
            onView(withId(R.id.categoryName)).check(matches(withText("Original category")))
            onView(withId(R.id.categoryName)).perform(replaceText("Unsaved category"), closeSoftKeyboard())

            scenario.recreate()

            // Name the dialog root: after recreate the default root picker can settle on the
            // unfocused activity window and time out (RootViewWithoutFocusException).
            onView(withId(R.id.categoryName)).inRoot(RootMatchers.isDialog())
                .check(matches(withText("Unsaved category")))
        }
    }

    @Test
    fun addFeedConfirmation_restoresByRequestIdAndUsesDeterministicWorker() {
        val cleartextUrl = "http://example.com/restored-feed"

        ActivityScenario.launch(ManageFeedsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                AddFeedDialog().show(activity.supportFragmentManager, "add_feed")
                activity.supportFragmentManager.executePendingTransactions()
            }
            // These are restoration/worker tests, not IME tests; replaceText avoids IME flakiness.
            onView(withId(R.id.feedName)).perform(replaceText("Restored feed"), closeSoftKeyboard())
            onView(withId(R.id.feedUrl)).perform(replaceText(cleartextUrl), closeSoftKeyboard())
            onView(withId(R.id.feedName)).check(matches(withText("Restored feed")))
            onView(withId(R.id.feedUrl)).check(matches(withText(cleartextUrl)))

            onView(withText("Add")).perform(click())
            scenario.recreate()

            val workInfo = runBlocking {
                awaitCheckpoint("find-enqueued-work") {
                    var workInfo: WorkInfo?
                    do {
                        workInfo = WorkManager.getInstance(application)
                            .getWorkInfosByTag(RssSyncWorker.ADD_FEED_WORK_TAG)
                            .get()
                            .singleOrNull()
                        if (workInfo == null) delay(25)
                    } while (workInfo == null)
                    workInfo
                }
            }
            requireNotNull(WorkManagerTestInitHelper.getTestDriver(application))
                .setAllConstraintsMet(workInfo.id)

            val savedFeed = runBlocking {
                awaitCheckpoint("find-saved-feed") {
                    var feed: Feed?
                    do {
                        feed = application.repository.getFeedByAddRequestId(workInfo.id.toString())
                        if (feed == null) delay(25)
                    } while (feed == null)
                    feed
                }
            }
            assertEquals("Restored feed", savedFeed.name)
            assertEquals(workInfo.id.toString(), savedFeed.addRequestId)

            val fetchState = runBlocking {
                awaitCheckpoint("fetch-finished") {
                    var currentInfo: WorkInfo?
                    do {
                        currentInfo = WorkManager.getInstance(application)
                            .getWorkInfoById(workInfo.id)
                            .get()
                        if (currentInfo?.state?.isFinished != true) delay(25)
                    } while (currentInfo?.state?.isFinished != true)
                    currentInfo.state
                }
            }
            assertEquals(WorkInfo.State.FAILED, fetchState)
            onView(withText("Restored feed")).check(matches(isDisplayed()))
        }
    }

    private suspend fun <T> awaitCheckpoint(checkpoint: String, block: suspend () -> T): T = try {
        withTimeout(5_000) { block() }
    } catch (failure: kotlinx.coroutines.TimeoutCancellationException) {
        val work = WorkManager.getInstance(application).getWorkInfosByTag(RssSyncWorker.ADD_FEED_WORK_TAG).get()
        throw AssertionError("$checkpoint timed out; work=$work", failure)
    }

    @Test
    fun addFeedDialog_recreatesWithoutOverwritingUnsavedCategory() {
        runBlocking {
            application.repository.insertCategory(Category(name = "First category"))
        }

        ActivityScenario.launch(ManageFeedsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                AddFeedDialog().show(activity.supportFragmentManager, "add_feed")
                activity.supportFragmentManager.executePendingTransactions()
            }
            onView(withId(R.id.feedName)).perform(replaceText("Unsaved feed"), closeSoftKeyboard())
            onView(withId(R.id.feedUrl)).perform(replaceText("https://example.com/unsaved.xml"), closeSoftKeyboard())
            // AddFeedDialog fills the spinner from a suspend Room query, and the popup window is
            // not reachable as an Activity view, so no Espresso idling hook can observe it. Without
            // this bounded wait the adapter can still be empty when the popup opens and onData
            // reports "0 elements that matched".
            Thread.sleep(500)
            onView(withId(R.id.categorySpinner)).perform(click())
            onData(anything()).inRoot(RootMatchers.isPlatformPopup()).atPosition(1).perform(click())
            // Assert the pick landed before recreating: without this the test would pass even
            // if the selection never took, and could not distinguish that from a lost restore.
            onView(withId(R.id.categorySpinner))
                .check(matches(withSpinnerText(containsString("First category"))))
            onView(withId(R.id.feedName)).check(matches(withText("Unsaved feed")))
            onView(withId(R.id.feedUrl)).check(matches(withText("https://example.com/unsaved.xml")))

            scenario.recreate()

            onView(withId(R.id.feedName)).check(matches(withText("Unsaved feed")))
            onView(withId(R.id.feedUrl)).check(matches(withText("https://example.com/unsaved.xml")))
            onView(withId(R.id.categorySpinner))
                .check(matches(withSpinnerText(containsString("First category"))))

            // Dismiss explicitly: a dialog window left standing makes the next test in the class
            // wait for a root that never takes focus (RootViewWithoutFocusException).
            scenario.onActivity { activity ->
                (activity.supportFragmentManager.findFragmentByTag("add_feed") as? DialogFragment)
                    ?.dismissAllowingStateLoss()
            }
        }
    }
}
