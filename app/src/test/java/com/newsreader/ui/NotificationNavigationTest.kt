package com.newsreader.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.RecyclerView
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.service.FeedSyncOutcome
import com.newsreader.service.NotificationService
import com.newsreader.service.SyncResult
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import com.google.android.material.chip.Chip
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import com.newsreader.ui.adapter.ArticleAdapter
import com.newsreader.ui.main.ArticleListViewModel
import com.newsreader.ui.main.ArticleQuery
import com.newsreader.work.SyncScheduler
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class, sdk = [33])
class NotificationNavigationTest {
    private lateinit var app: NewsReaderApplication
    private lateinit var repository: NewsRepository
    private var originalRepository: Any? = null
    private val repositoryField = NewsReaderApplication::class.java.getDeclaredField("repository\$delegate").apply { isAccessible = true }
    private val articles = (1L..3L).map { Article(id = it, feedId = it, title = "Article $it", link = "https://example.com/$it", content = "<p>Local</p>") }

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        app = ApplicationProvider.getApplicationContext()
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean("update_on_start", false).apply()
        mockkStatic(androidx.work.WorkManager::class)
        every { androidx.work.WorkManager.getInstance(any()) } returns mockk(relaxed = true)
        mockkConstructor(SyncScheduler::class)
        every { anyConstructed<SyncScheduler>().reconcileOnLaunch() } just Runs
        repository = mockk()
        every { repository.getAllArticles() } returns MutableStateFlow(articles)
        every { repository.getArticlesByFeed(any()) } answers { flowOf(articles.filter { it.feedId == firstArg<Long>() }) }
        every { repository.observeArticles(any(), any(), any(), any(), any(), any()) } answers {
            val sourceType = firstArg<String>()
            val sourceId = arg<Long>(1)
            val sourceIds = arg<List<Long>>(2)
            val filterType = arg<String>(3)
            val search = arg<String>(4)
            articles.filter { article ->
                val sourceMatches = when (sourceType) {
                    "FEED" -> article.feedId == sourceId
                    "FEEDS" -> article.feedId in sourceIds
                    else -> true
                }
                val filterMatches = when (filterType) {
                    "UNREAD" -> !article.isRead
                    "FAVORITES" -> article.isFavorite
                    else -> true
                }
                val searchMatches = search.isEmpty() || article.title.contains(search, ignoreCase = true)
                sourceMatches && filterMatches && searchMatches
            }.let { flowOf(it) }
        }
        every { repository.observeUnreadCountsByFeed() } returns flowOf(emptyList())
        every { repository.getAllFeeds() } returns flowOf((1L..3L).map { Feed(id = it, name = "Feed $it", url = "https://example.com/$it") })
        every { repository.getAllCategories() } returns flowOf(emptyList())
        coEvery { repository.getAllCategoriesSync() } returns emptyList()
        coEvery { repository.getAllFeedsSync() } returns listOf(Feed(id = 1, name = "Feed", url = "https://example.com"))
        coEvery { repository.getFeedById(any()) } answers { Feed(id = firstArg(), name = "Feed ${firstArg<Long>()}", displayName = "Source ${firstArg<Long>()}", url = "https://example.com") }
        coEvery { repository.getArticleById(any()) } answers { articles.find { it.id == firstArg<Long>() } }
        every { repository.observeArticleById(any()) } answers {
            flowOf(articles.find { it.id == firstArg<Long>() })
        }
        coEvery { repository.updateReadStatus(any(), any()) } just Runs
        originalRepository = repositoryField.get(app)
        repositoryField.set(app, lazyOf(repository))
    }

    @After fun tearDown() {
        repositoryField.set(app, originalRepository)
        unmockkAll()
        Dispatchers.resetMain()
    }

    @Test fun drawerWithNoCategoriesListsEachFeedOnceUnderFeeds() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        try {
            settle()
            val drawer = controller.get().findViewById<LinearLayout>(R.id.drawerItems)
            val labels = (0 until drawer.childCount)
                .map { drawer.getChildAt(it) }
                .mapNotNull { view ->
                    when (view) {
                        is TextView -> view.text.toString()
                        is LinearLayout -> view.findViewById<TextView>(R.id.drawerItemLabel).text.toString()
                        else -> null
                    }
                }

            assertEquals(0, labels.count { it == app.getString(R.string.uncategorized) })
            assertEquals(1, labels.count { it == app.getString(R.string.feeds) })
            for (id in 1L..3L) {
                assertEquals(1, labels.count { it == "Feed $id" })
            }
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun drawerWithMixedCategoriesListsUncategorizedFeedsOnlyOnce() {
        every { repository.getAllCategories() } returns flowOf(listOf(com.newsreader.data.model.Category(id = 1, name = "Tech")))
        every { repository.getAllFeeds() } returns flowOf(
            listOf(
                Feed(id = 1, name = "Categorized", url = "https://example.com/1", categoryId = 1),
                Feed(id = 2, name = "Uncategorized feed", url = "https://example.com/2"),
                Feed(id = 3, name = "Also categorized", url = "https://example.com/3", categoryId = 1)
            )
        )
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        try {
            settle()
            val drawer = controller.get().findViewById<LinearLayout>(R.id.drawerItems)
            val labels = (0 until drawer.childCount)
                .map { drawer.getChildAt(it) }
                .mapNotNull { view ->
                    when (view) {
                        is TextView -> view.text.toString()
                        is LinearLayout -> view.findViewById<TextView>(R.id.drawerItemLabel).text.toString()
                        else -> null
                    }
                }

            assertEquals(2, labels.count { it == app.getString(R.string.uncategorized) })
            assertTrue(labels.indexOf(app.getString(R.string.feeds)) > labels.lastIndexOf(app.getString(R.string.uncategorized)))
            assertEquals(1, labels.count { it == "Uncategorized feed" })
            assertEquals(1, labels.count { it == "Categorized" })
            assertEquals(1, labels.count { it == "Also categorized" })
            assertEquals(1, labels.count { it == app.getString(R.string.feeds) })
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun coldMultiFeedIntentFiltersActualListAndRestoresWithoutReapplyingOldIntent() {
        val controller = Robolectric.buildActivity(MainActivity::class.java, target(1, 2, 2)).setup().visible()
        try {
            val activity = controller.get()
            awaitDisplayedFeeds(activity, setOf(1L, 2L))
            assertNull(activity.supportActionBar!!.title)
            assertNull(activity.supportActionBar!!.subtitle)
            assertEquals(ArticleQuery.Filter.ALL, viewModel(activity).query.value.filter)
            viewModel(activity).setSource(ArticleQuery.Source.Feed(3))
            activity.findViewById<Chip>(R.id.filterFavorites).isChecked = true
            controller.recreate()
            settle()
            assertNotSame(activity, controller.get())
            assertEquals(ArticleQuery.Source.Feed(3), viewModel(controller.get()).query.value.source)
            assertEquals(ArticleQuery.Filter.FAVORITES, viewModel(controller.get()).query.value.filter)
            assertTrue(controller.get().findViewById<Chip>(R.id.filterFavorites).isChecked)
            assertNull(controller.get().supportActionBar!!.title)
            assertNull(controller.get().supportActionBar!!.subtitle)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun multiFeedSourceSurvivesActivityRecreation() {
        val controller = Robolectric.buildActivity(MainActivity::class.java, target(1, 2)).setup().visible()
        try {
            settle()
            val original = controller.get()
            controller.recreate()
            settle()
            assertNotSame(original, controller.get())
            assertEquals(ArticleQuery.Source.Feeds(listOf(1, 2)), viewModel(controller.get()).query.value.source)
            awaitDisplayedFeeds(controller.get(), setOf(1L, 2L))
            assertNull(controller.get().supportActionBar!!.title)
            assertNull(controller.get().supportActionBar!!.subtitle)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun warmIntentReplacesSourceAndFavoritesAndUpdatesStoredIntentAndSubtitle() {
        val controller = Robolectric.buildActivity(MainActivity::class.java, target(1, 2)).setup().visible()
        try {
            val activity = controller.get()
            activity.findViewById<Chip>(R.id.filterFavorites).isChecked = true
            val incoming = target(3)
            controller.newIntent(incoming)
            settle()
            assertSame(incoming, activity.intent)
            assertEquals(ArticleQuery.Source.Feed(3), viewModel(activity).query.value.source)
            assertEquals(ArticleQuery.Filter.ALL, viewModel(activity).query.value.filter)
            assertTrue(activity.findViewById<Chip>(R.id.filterAll).isChecked)
            assertFalse(activity.findViewById<Chip>(R.id.filterFavorites).isChecked)
            assertNull(activity.supportActionBar!!.title)
            assertNull(activity.supportActionBar!!.subtitle)
            awaitDisplayedFeeds(activity, setOf(3L))
            controller.newIntent(target(1, 2))
            settle()
            awaitDisplayedFeeds(activity, setOf(1L, 2L))
            assertNull(activity.supportActionBar!!.title)
            assertNull(activity.supportActionBar!!.subtitle)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun filterRowSortPopupChangesOrderAndSurvivesRecreation() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            settle()
            val sort = sortButton(activity)
            assertEquals("Sort: Newest First", sort.contentDescription.toString())
            sort.performClick()
            val popup = org.robolectric.shadows.ShadowPopupMenu.getLatestPopupMenu()
            assertNotNull(popup)
            assertEquals(2, popup.menu.size())
            assertEquals("Newest First", popup.menu.getItem(0).title.toString())
            assertEquals("Oldest First", popup.menu.getItem(1).title.toString())
            val shadow = shadowOf(popup)
            assertTrue(shadow.onMenuItemClickListener.onMenuItemClick(popup.menu.getItem(1)))
            settle()

            assertFalse(viewModel(activity).query.value.newestFirst)
            assertEquals("Sort: Oldest First", sort.contentDescription.toString())
            verify { repository.observeArticles(any(), any(), any(), any(), any(), newestFirst = false) }

            controller.recreate()
            settle()
            val restored = controller.get()
            assertEquals("Sort: Oldest First", sortButton(restored).contentDescription.toString())
            assertFalse(viewModel(restored).query.value.newestFirst)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun malformedEmptyAndNonpositivePayloadsNeverWidenExistingSelection() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            viewModel(activity).setSource(ArticleQuery.Source.Feed(3))
            for (intent in listOf(target(), target(-1), target(0), target(1, -2),
                Intent(app, MainActivity::class.java).putExtra("notification_feed_ids", "1,2"),
                Intent(app, MainActivity::class.java))) {
                controller.newIntent(intent)
                settle()
                assertEquals(ArticleQuery.Source.Feed(3), viewModel(activity).query.value.source)
            }
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun directArticleEntryMarksOnlyLoadedArticleRead() {
        val controller = Robolectric.buildActivity(ArticleDetailActivity::class.java,
            Intent(app, ArticleDetailActivity::class.java).putExtra("article_id", 2L)).setup().visible()
        try {
            settle()
            assertEquals("Article 2", controller.get().findViewById<TextView>(R.id.articleTitle).text.toString())
            coVerify(exactly = 1) { repository.updateReadStatus(2L, true) }
            coVerify(exactly = 0) { repository.updateReadStatus(1L, any()) }
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun notificationArticleMarkedUnreadStaysUnreadAfterRecreation() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val database = Room.inMemoryDatabaseBuilder(app, NewsReaderDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        try {
            val realRepository = NewsRepository(database.categoryDao(), database.feedDao(), database.articleDao(), database)
            repositoryField.set(app, lazyOf(realRepository))
            val feedId = realRepository.insertFeed(Feed(name = "Feed", url = "https://example.com/rss"))
            val articleId = realRepository.insertArticle(articles[1].copy(id = 0, feedId = feedId, isRead = false))
            assertFalse(realRepository.getArticleById(articleId)!!.isRead)

            PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean("notifications_enabled", true).apply()
            shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            val manager = app.getSystemService(NotificationManager::class.java)
            shadowOf(manager).setNotificationsEnabled(true)
            manager.cancelAll()
            NotificationService.createNotificationChannel(app)
            NotificationService.showSyncNotification(app, SyncResult(syncedFeeds = listOf(
                FeedSyncOutcome.Synced(listOf(articleId), feedId, "Feed", false)
            )))
            shadowOf(manager).allNotifications.single().contentIntent.send()
            val intent = shadowOf(app).nextStartedActivity
            assertEquals(ArticleDetailActivity::class.java.name, intent.component!!.className)
            assertEquals(articleId, intent.getLongExtra("article_id", -1))
            val controller = Robolectric.buildActivity(ArticleDetailActivity::class.java, intent).setup().visible()
            try {
                advanceUntilIdle()
                settle()
                assertTrue("notification entry marks the stored article read", realRepository.getArticleById(articleId)!!.isRead)
                val activity = controller.get()
                val menu = activity.findViewById<Toolbar>(R.id.toolbar).menu
                assertTrue(activity.onOptionsItemSelected(menu.findItem(R.id.menu_mark_unread)))
                advanceUntilIdle()
                settle()
                assertFalse("Mark unread updates the stored article", realRepository.getArticleById(articleId)!!.isRead)

                controller.recreate()
                advanceUntilIdle()
                settle()
                assertNotSame(activity, controller.get())
                awaitTitle(controller, "Article 2")
                assertFalse("recreation must preserve explicit Mark unread", realRepository.getArticleById(articleId)!!.isRead)
            } finally { controller.pause().stop().destroy() }
        } finally { database.close() }
    }

    @Test fun missingArticleDoesNotMarkAnythingRead() {
        val controller = Robolectric.buildActivity(ArticleDetailActivity::class.java,
            Intent(app, ArticleDetailActivity::class.java).putExtra("article_id", 99L)).setup()
        try {
            settle()
            coVerify(exactly = 0) { repository.updateReadStatus(any(), any()) }
        } finally { controller.pause().stop().destroy() }
    }

    private fun sortButton(activity: MainActivity): android.widget.ImageButton {
        val id = activity.resources.getIdentifier("sortOrderButton", "id", activity.packageName)
        assertNotEquals("Sort belongs in the filter row", 0, id)
        return activity.findViewById(id)
    }

    private fun target(vararg ids: Long) = Intent(app, MainActivity::class.java).putExtra("notification_feed_ids", ids)
    private fun settle() = shadowOf(Looper.getMainLooper()).idle()
    private fun viewModel(activity: MainActivity) = MainActivity::class.java.getDeclaredField("articleListViewModel")
        .apply { isAccessible = true }.get(activity) as ArticleListViewModel
    private fun displayedFeeds(activity: MainActivity): Set<Long> =
        (activity.findViewById<RecyclerView>(R.id.articlesRecyclerView).adapter as ArticleAdapter).currentList.map { it.feedId }.toSet()

    /**
     * The rows arrive from a Room query on a background dispatcher, so idling the main looper alone can
     * read the adapter before the new list is submitted. Under full-suite load that window widens and
     * the assertion sees the previous selection's rows, which is a test-harness race, not a navigation bug.
     */
    private fun awaitDisplayedFeeds(activity: MainActivity, expected: Set<Long>) {
        val deadline = System.currentTimeMillis() + 5_000
        while (displayedFeeds(activity) != expected && System.currentTimeMillis() < deadline) {
            settle()
            Thread.sleep(10)
        }
        settle()
        assertEquals(expected, displayedFeeds(activity))
    }

    /**
     * The recreated header is painted by a coroutine that also waits on the download table, so the title
     * can lag the scheduler's idle point by a real-time slice. Polling keeps the assertion about state
     * rather than about how fast this machine happens to be.
     */
    private suspend fun TestScope.awaitTitle(
        controller: ActivityController<ArticleDetailActivity>,
        expected: String
    ) {
        val deadline = System.currentTimeMillis() + 5_000
        var title = controller.get().findViewById<TextView>(R.id.articleTitle).text.toString()
        while (title != expected && System.currentTimeMillis() < deadline) {
            advanceUntilIdle()
            settle()
            Thread.sleep(10)
            title = controller.get().findViewById<TextView>(R.id.articleTitle).text.toString()
        }
        assertEquals(expected, title)
    }
}
