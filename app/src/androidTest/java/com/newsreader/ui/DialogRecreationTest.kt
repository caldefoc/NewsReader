package com.newsreader.ui

import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.typeText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import androidx.work.WorkManager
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
        runBlocking { application.database.clearAllTables() }
    }

    @After
    fun tearDown() {
        runBlocking { application.database.clearAllTables() }
    }

    @Test
    fun editFeedDialog_recreatesWithArgumentsAndReloadsCurrentFeed() {
        val feedId = runBlocking {
            application.repository.insertFeed(
                Feed(name = "Original feed", url = "https://example.com/original.xml")
            )
        }

        ActivityScenario.launch(ManageFeedsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                EditFeedDialog.newInstance(feedId)
                    .show(activity.supportFragmentManager, "edit_feed")
            }
            onView(withId(R.id.feedName)).check(matches(withText("Original feed")))

            scenario.recreate()

            onView(withId(R.id.feedName)).check(matches(withText("Original feed")))
            onView(withId(R.id.feedUrl))
                .check(matches(withText("https://example.com/original.xml")))
        }
    }

    @Test
    fun addCategoryDialog_recreatesWithoutConstructorCallbackAndSaves() {
        ActivityScenario.launch(ManageCategoriesActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                AddCategoryDialog().show(activity.supportFragmentManager, "add_category")
            }
            onView(withId(R.id.categoryName)).perform(typeText("Before recreation"))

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
    fun editCategoryDialog_recreatesWithArgumentsAndReloadsCurrentCategory() {
        val categoryId = runBlocking {
            application.repository.insertCategory(Category(name = "Original category"))
        }

        ActivityScenario.launch(ManageCategoriesActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                EditCategoryDialog.newInstance(categoryId)
                    .show(activity.supportFragmentManager, "edit_category")
            }
            onView(withId(R.id.categoryName)).check(matches(withText("Original category")))

            scenario.recreate()

            onView(withId(R.id.categoryName)).check(matches(withText("Original category")))
        }
    }

    @Test
    fun addFeedConfirmation_savesWhenHostIsRecreatedImmediately() {
        val feedUrl = "https://example.invalid/restored-feed.xml"

        ActivityScenario.launch(ManageFeedsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                AddFeedDialog().show(activity.supportFragmentManager, "add_feed")
            }
            onView(withId(R.id.feedName)).perform(typeText("Restored feed"), closeSoftKeyboard())
            onView(withId(R.id.feedUrl)).perform(typeText(feedUrl), closeSoftKeyboard())

            onView(withText("Add")).perform(click())
            scenario.recreate()

            val savedFeed = runBlocking {
                withTimeout(10_000) {
                    var feed: Feed?
                    do {
                        feed = application.repository.getFeedByUrl(feedUrl)
                        if (feed == null) delay(50)
                    } while (feed == null)
                    feed
                }
            }
            assertEquals("Restored feed", savedFeed.name)

            val fetchState = runBlocking {
                withTimeout(20_000) {
                    var workInfo: WorkInfo?
                    do {
                        workInfo = WorkManager.getInstance(application)
                            .getWorkInfosForUniqueWork(RssSyncWorker.workNameForFeed(savedFeed.id))
                            .get()
                            .firstOrNull()
                        if (workInfo?.state?.isFinished != true) delay(50)
                    } while (workInfo?.state?.isFinished != true)
                    workInfo.state
                }
            }
            assertEquals(WorkInfo.State.FAILED, fetchState)
            onView(withText("Restored feed")).check(matches(isDisplayed()))
        }
    }
}
