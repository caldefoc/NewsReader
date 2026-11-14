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
import androidx.test.espresso.action.ViewActions.typeText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers
import androidx.test.espresso.matcher.ViewMatchers.isChecked
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withSpinnerText
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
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

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            application,
            Configuration.Builder().setMinimumLoggingLevel(Log.DEBUG).build()
        )
        runBlocking { application.database.clearAllTables() }
    }

    @After
    fun tearDown() {
        runBlocking { application.database.clearAllTables() }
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
            // checkRetrieveFullText and checkDownloadAllPictures are deliberately hidden until
            // their Stage 7/8 implementations land; ReleaseReadinessLayoutTest pins that state.
            // Only the per-feed control that actually works is driven here.
            onView(withId(R.id.checkWifiOnly)).perform(click())

            scenario.recreate()

            onView(withId(R.id.feedName)).check(matches(withText("Unsaved feed")))
            onView(withId(R.id.feedDisplayName)).check(matches(withText("Unsaved display")))
            onView(withId(R.id.feedUrl)).check(matches(withText("https://example.com/unsaved.xml")))
            onView(withId(R.id.categorySpinner))
                .check(matches(withSpinnerText(containsString("First category"))))
            onView(withId(R.id.checkWifiOnly)).check(matches(isChecked()))
            onView(withId(R.id.checkRetrieveFullText)).check(matches(not(isDisplayed())))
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
                .perform(typeText("Before recreation"))

            scenario.recreate()

            onView(withId(R.id.categoryName)).check(matches(withText("Before recreation")))
            onView(withId(R.id.categoryName)).perform(
                typeText(" after"),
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

            onView(withId(R.id.categoryName)).check(matches(withText("Unsaved category")))
        }
    }

    @Test
    fun addFeedConfirmation_restoresByRequestIdAndUsesDeterministicWorker() {
        val malformedUrl = "://invalid"

        ActivityScenario.launch(ManageFeedsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                AddFeedDialog().show(activity.supportFragmentManager, "add_feed")
                activity.supportFragmentManager.executePendingTransactions()
            }
            onView(withId(R.id.feedName)).perform(typeText("Restored feed"), closeSoftKeyboard())
            onView(withId(R.id.feedUrl)).perform(typeText(malformedUrl), closeSoftKeyboard())

            onView(withText("Add")).perform(click())
            scenario.recreate()

            val workInfo = runBlocking {
                withTimeout(5_000) {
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
                withTimeout(5_000) {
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
                withTimeout(5_000) {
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
            onView(withId(R.id.feedName)).perform(typeText("Unsaved feed"), closeSoftKeyboard())
            onView(withId(R.id.feedUrl)).perform(typeText("https://example.com/unsaved.xml"), closeSoftKeyboard())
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
