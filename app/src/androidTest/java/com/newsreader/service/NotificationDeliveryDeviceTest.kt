package com.newsreader.service

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.ViewTreeObserver
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.RecyclerView
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import com.newsreader.ui.ArticleDetailActivity
import com.newsreader.ui.MainActivity
import com.newsreader.ui.adapter.ArticleAdapter
import com.newsreader.work.SyncScheduler
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.hamcrest.Matchers.allOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.reflect.Field
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

// Run alone on an unlocked API 33+ device; the runner grants or revokes permission before each method.
@RunWith(AndroidJUnit4::class)
class NotificationDeliveryDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val lifecycle = ActivityLifecycleMonitorRegistry.getInstance()
    private val token = "Device-${UUID.randomUUID().toString().take(8)}"
    private lateinit var application: NewsReaderApplication
    private lateinit var manager: NotificationManager
    private lateinit var preferences: SharedPreferences
    private lateinit var database: NewsReaderDatabase
    private lateinit var repository: NewsRepository
    private lateinit var parser: RssParser
    private lateinit var parserField: Field
    private lateinit var repositoryField: Field
    private var originalParser: Any? = null
    private var originalRepositoryDelegate: Any? = null
    private var parserInstalled = false
    private var repositoryInstalled = false
    private var lifecycleInstalled = false
    private var launchGate: AtomicBoolean? = null
    private var originalLaunchGate = false
    private val savedPreferences = linkedMapOf<String, Boolean?>()
    private val feedsByUrl = ConcurrentHashMap<String, Feed>()
    private val fixturesByUrl = ConcurrentHashMap<String, List<Article>>()
    private var baseline = emptyMap<String, NotificationState>()
    private val ownedNotifications = linkedMapOf<String, Pair<String?, Int>>()
    // Accessed only on the main thread; includes replacement instances created by recreate().
    private val ownedActivities = linkedSetOf<Activity>()
    private lateinit var channelId: String

    private val activityTracker = ActivityLifecycleCallback { activity, stage ->
        if (activity.packageName == application.packageName) {
            if (stage == Stage.CREATED) ownedActivities += activity
            if (stage == Stage.DESTROYED) ownedActivities -= activity
        }
    }

    @Before
    fun setUp() {
        prerequisite("API 33+ is required", Build.VERSION.SDK_INT >= 33)
        application = ApplicationProvider.getApplicationContext()
        assertEquals("Run only in the isolated device-test installation",
            "com.newsreader.phase4test", application.packageName)
        manager = application.getSystemService(NotificationManager::class.java)
        baseline = snapshot()
        preferences = PreferenceManager.getDefaultSharedPreferences(application)
        val connectivity = application.getSystemService(ConnectivityManager::class.java)
        prerequisite(
            "A connected network is required by real sync even though feed transport is fake",
            connectivity.getNetworkCapabilities(connectivity.activeNetwork)
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        )
        var existingActivities = false
        instrumentation.runOnMainSync {
            existingActivities = Stage.values().filter { it != Stage.DESTROYED }.any { stage ->
                lifecycle.getActivitiesInStage(stage).any { it.packageName == application.packageName }
            }
        }
        prerequisite("No pre-existing app Activity may be using the user's repository", !existingActivities)

        channelId = NotificationService::class.java.getDeclaredField("CHANNEL_ID").let {
            it.isAccessible = true
            it.get(NotificationService) as String
        }
        for (key in listOf("notifications_enabled", "wifi_only", "update_on_start")) {
            savedPreferences[key] = if (preferences.contains(key)) preferences.getBoolean(key, false) else null
        }
        assertTrue(preferences.edit()
            .putBoolean("notifications_enabled", true)
            .putBoolean("wifi_only", false)
            .putBoolean("update_on_start", false)
            .commit())

        database = Room.inMemoryDatabaseBuilder(application, NewsReaderDatabase::class.java).build()
        repository = NewsRepository(database.categoryDao(), database.feedDao(), database.articleDao(), database)
        parser = mockk()
        coEvery { parser.parseFeed(any(), any()) } answers {
            val url = firstArg<String>()
            val feedId = secondArg<Long>()
            val feed = requireNotNull(feedsByUrl[url]) { "Unexpected transport URL: $url" }
            assertEquals("Parser must receive the persisted feed ID", feed.id, feedId)
            feed to fixturesByUrl.getValue(url).map { it.copy(feedId = feedId) }
        }
        parserField = RssSyncService::class.java.getDeclaredField("parser").apply { isAccessible = true }
        originalParser = parserField.get(RssSyncService)
        parserField.set(RssSyncService, parser)
        parserInstalled = true

        repositoryField = NewsReaderApplication::class.java.getDeclaredField("repository\$delegate")
            .apply { isAccessible = true }
        instrumentation.runOnMainSync {
            originalRepositoryDelegate = repositoryField.get(application)
            repositoryField.set(application, lazyOf(repository))
            repositoryInstalled = true
            assertSame("Activities must never obtain the user's database", repository, application.repository)

            // MainActivity.reconcileOnLaunch would otherwise write scheduling prefs and enqueue work.
            // Hold only its in-process guard; never change scheduling preferences or mock a worker.
            val field = SyncScheduler::class.java.getDeclaredField("launchReconcileClaimed")
                .apply { isAccessible = true }
            launchGate = field.get(null) as AtomicBoolean
            originalLaunchGate = requireNotNull(launchGate).getAndSet(true)
            lifecycle.addLifecycleCallback(activityTracker)
            lifecycleInstalled = true
        }
    }

    @After
    fun tearDown() {
        var failure: Throwable? = null
        fun cleanUp(action: () -> Unit) {
            try {
                action()
            } catch (error: Throwable) {
                if (failure == null) failure = error else failure!!.addSuppressed(error)
            }
        }
        var activitiesFinished = !lifecycleInstalled
        cleanUp {
            if (lifecycleInstalled) finishOwnedActivities()
            activitiesFinished = true
        }
        cleanUp {
            if (repositoryInstalled) instrumentation.runOnMainSync {
                repositoryField.set(application, originalRepositoryDelegate)
                repositoryInstalled = false
            }
        }
        cleanUp { launchGate?.set(originalLaunchGate) }
        cleanUp {
            if (parserInstalled) parserField.set(RssSyncService, originalParser)
            if (::parser.isInitialized) clearMocks(parser)
        }
        cleanUp {
            if (savedPreferences.isNotEmpty()) {
                val editor = preferences.edit()
                savedPreferences.forEach { (key, value) ->
                    if (value == null) editor.remove(key) else editor.putBoolean(key, value)
                }
                assertTrue("Restore the three touched preference keys", editor.commit())
            }
        }
        cleanUp {
            if (::manager.isInitialized) runBlocking {
                var quietSince = SystemClock.elapsedRealtime()
                withTimeout(TIMEOUT_MS) {
                    while (true) {
                        rememberOwnedNotifications()
                        val active = manager.activeNotifications.filter { it.key in ownedNotifications }
                        active.forEach { manager.cancel(it.tag, it.id) }
                        if (active.isNotEmpty() || snapshot() != baseline) {
                            quietSince = SystemClock.elapsedRealtime()
                        } else if (SystemClock.elapsedRealtime() - quietSince >= QUIET_WINDOW_MS) {
                            break
                        }
                        delay(25)
                    }
                }
            }
        }
        cleanUp {
            if (lifecycleInstalled) instrumentation.runOnMainSync {
                lifecycle.removeLifecycleCallback(activityTracker)
            }
        }
        // A failed lifecycle timeout must not leave an Activity reading a closed database.
        cleanUp {
            if (::database.isInitialized && activitiesFinished && !repositoryInstalled) database.close()
        }
        failure?.let { throw it }
    }

    @Test
    fun deniedPermissionSuppressesDelivery() {
        prerequisite("Run this method with POST_NOTIFICATIONS denied", !permissionGranted())
        val feed = createFeed("Denied")
        addItems(feed, "initial")
        deliverSilently(sync(SyncTrigger.PERIODIC, 1), "First import with denied permission")
        assertTrue(runBlocking { repository.getFeedById(feed.id) }!!.lastUpdateTime > 0)

        addItems(feed, "new-established-article")
        // This is a real eligible established-feed result, not a synthetic empty/first-import result.
        deliverSilently(sync(SyncTrigger.PERIODIC, 1), "Denied permission must suppress eligible delivery")
        assertEquals(2, runBlocking { repository.getAllArticles().first().size })
        assertEquals(baseline, snapshot())
    }

    @Test
    fun grantedPermissionDeliversEligibleRunsAndStableDestinations() {
        prerequisite("Run the granted suite with POST_NOTIFICATIONS granted", permissionGranted())
        prerequisite("App notifications must already be enabled; harness will not enable them",
            NotificationManagerCompat.from(application).areNotificationsEnabled())
        val channel = manager.getNotificationChannel(channelId)
        val groupId = channel?.group
        val groupEnabled = groupId == null || manager.getNotificationChannelGroup(groupId)?.isBlocked != true
        prerequisite("The existing article channel must be enabled; harness will not create/change it",
            channel != null && channel.importance != NotificationManager.IMPORTANCE_NONE && groupEnabled)

        val alpha = createFeed("Alpha")
        val beta = createFeed("Beta")
        addItems(alpha, "initial")
        addItems(beta, "initial")
        deliverSilently(sync(SyncTrigger.PERIODIC, 2), "First periodic import persists but is silent")
        assertTrue(runBlocking { repository.getAllFeedsSync() }.all { it.lastUpdateTime > 0 })
        val original = runBlocking { repository.getAllArticles().first().first { it.feedId == alpha.id } }
        runBlocking {
            repository.updateReadStatus(original.id, true)
            repository.updateFavoriteStatus(original.id, true)
        }
        deliverSilently(sync(SyncTrigger.PERIODIC, 0), "Unchanged first import is silent")
        val refetched = runBlocking { repository.getArticleById(original.id) }!!
        assertTrue("Refetch preserves read state in real Room", refetched.isRead)
        assertTrue("Refetch preserves favorite state in real Room", refetched.isFavorite)

        addItems(alpha, "manual")
        deliverSilently(sync(SyncTrigger.MANUAL, 1), "Manual new articles are silent")
        addItems(beta, "feed-added")
        deliverSilently(sync(SyncTrigger.FEED_ADDED, 1), "Feed-added new articles are silent")
        assertTrue(preferences.edit().putBoolean("notifications_enabled", false).commit())
        addItems(alpha, "disabled")
        addItems(beta, "disabled")
        deliverSilently(sync(SyncTrigger.PERIODIC, 2), "Disabled preference suppresses established items")
        assertTrue(preferences.edit().putBoolean("notifications_enabled", true).commit())

        // A third feed's first import in this same batch must not contribute to the notification/link.
        val unrelated = createFeed("Unrelated")
        addItems(unrelated, "initial")
        val alphaNew = addItems(alpha, "periodic-one", "periodic-two")
        val betaNew = addItems(beta, "periodic-one")
        val multi = deliver(sync(SyncTrigger.PERIODIC, 4))
        assertInbox(multi.notification, mapOf(alpha.name to 2, beta.name to 1))
        val oldMultiIntent = requireNotNull(multi.notification.contentIntent)
        val main = awaitResumed(MainActivity::class.java) { oldMultiIntent.send() }
        val subtitle = assertFeedDestination(main, setOf(alpha.id, beta.id), alphaNew + betaNew)
        val recreated = awaitResumed(MainActivity::class.java, { it !== main }) {
            instrumentation.runOnMainSync { main.recreate() }
        }
        assertEquals("Recreation retains the notification source subtitle", subtitle,
            assertFeedDestination(recreated, setOf(alpha.id, beta.id), alphaNew + betaNew))
        cancelOwned(multi)
        deliverSilently(sync(SyncTrigger.PERIODIC, 0), "No-new run cannot resurrect the dismissed notification")

        val scheduledBeta = addItems(beta, "scheduled")
        val scheduledOther = addItems(unrelated, "scheduled")
        val scheduled = deliver(sync(SyncTrigger.SCHEDULED, 2))
        assertInbox(scheduled.notification, mapOf(beta.name to 1, unrelated.name to 1))
        val warm = awaitResumed(MainActivity::class.java) { scheduled.notification.contentIntent.send() }
        assertSame("A warm notification must use MainActivity.onNewIntent", recreated, warm)
        assertFeedDestination(warm, setOf(beta.id, unrelated.id), scheduledBeta + scheduledOther)

        // Exercise an old PendingIntent after a newer MainActivity notification has been posted.
        val oldDestination = awaitResumed(MainActivity::class.java) { oldMultiIntent.send() }
        assertSame(warm, oldDestination)
        assertFeedDestination(oldDestination, setOf(alpha.id, beta.id), alphaNew + betaNew)
        cancelOwned(scheduled)
        finishOwnedActivities()

        val startupTitle = addItems(alpha, "startup-single").single()
        val startup = deliver(sync(SyncTrigger.STARTUP, 1))
        val oldSingleIntent = requireNotNull(startup.notification.contentIntent)
        val detail = awaitResumed(ArticleDetailActivity::class.java) { oldSingleIntent.send() }
        assertArticleDestination(detail, startupTitle, alpha.name)
        finishOwnedActivities()
        cancelOwned(startup)

        val newerTitle = addItems(beta, "newer-single").single()
        val newer = deliver(sync(SyncTrigger.PERIODIC, 1))
        val newerDetail = awaitResumed(ArticleDetailActivity::class.java) { newer.notification.contentIntent.send() }
        assertArticleDestination(newerDetail, newerTitle, beta.name)
        finishOwnedActivities()
        val retainedDetail = awaitResumed(ArticleDetailActivity::class.java) { oldSingleIntent.send() }
        assertArticleDestination(retainedDetail, startupTitle, alpha.name)
        finishOwnedActivities()
        cancelOwned(newer)
        deliverSilently(sync(SyncTrigger.PERIODIC, 0), "Final repeat is silent")
    }

    private fun createFeed(suffix: String): Feed {
        val feed = Feed(name = "$token $suffix", url = "https://example.invalid/$token/$suffix.xml",
            lastUpdateTime = 0)
        val saved = feed.copy(id = runBlocking { repository.insertFeed(feed) })
        feedsByUrl[saved.url] = saved
        fixturesByUrl[saved.url] = emptyList()
        return saved
    }

    private fun addItems(feed: Feed, vararg suffixes: String): List<String> {
        val articles = suffixes.map { suffix ->
            Article(feedId = feed.id, title = "${feed.name} $suffix", link = "${feed.url}/$suffix",
                guid = "$token-${feed.id}-$suffix", description = "Local notification delivery fixture",
                content = "<p>Local fixture only; no external images or article requests.</p>")
        }
        fixturesByUrl[feed.url] = fixturesByUrl.getValue(feed.url) + articles
        return articles.map { it.title }
    }

    private fun sync(trigger: SyncTrigger, expectedInserted: Int): SyncResult {
        val before = snapshot()
        val result = runBlocking { RssSyncService.syncAllFeeds(application, repository, trigger) }
        assertFalse("Sync was deferred: ${result.deferredReason}", result.wasDeferred)
        assertEquals("Unexpected feed failures", emptyList<FeedSyncFailure>(), result.failures)
        assertEquals(trigger, result.trigger)
        assertEquals(feedsByUrl.size, result.feedsAttempted)
        assertEquals("Genuinely inserted IDs for $trigger", expectedInserted, result.insertedArticleIds.size)
        val persisted = runBlocking { repository.getAllArticles().first() }
        assertEquals("Every fixture is persisted once", fixturesByUrl.values.sumOf { it.size }, persisted.size)
        assertTrue(result.insertedArticleIds.all { id -> persisted.any { it.id == id } })
        assertUnchanged(before, "Sync itself must not post; the worker's delivery step owns posting")
        return result
    }

    private fun deliverSilently(result: SyncResult, reason: String) {
        val before = snapshot()
        NotificationService.showSyncNotification(application, result)
        assertUnchanged(before, reason)
    }

    private fun deliver(result: SyncResult): StatusBarNotification {
        assertEquals("Cancel only earlier test items before the next run", baseline, snapshot())
        NotificationService.showSyncNotification(application, result)
        awaitCondition("An eligible run should post one notification") {
            rememberOwnedNotifications()
            manager.activeNotifications.any { it.key !in baseline }
        }
        rememberOwnedNotifications()
        val added = manager.activeNotifications.filter { it.key !in baseline }
        assertEquals("One aggregate notification per sync run", 1, added.size)
        assertTrue("Posted notification must be owned by this fixture", added.single().key in ownedNotifications)
        assertEquals(channelId, added.single().notification.channelId)
        assertNotNull(added.single().notification.contentIntent)
        // Catch delayed extra posts/replacements, rather than just observing the first arrival.
        assertUnchanged(snapshot(), "An eligible run must produce exactly one stable notification")
        return added.single()
    }

    private fun assertInbox(notification: Notification, expectedCounts: Map<String, Int>) {
        val extras = notification.extras
        assertEquals("android.app.Notification\$InboxStyle", extras.getString(Notification.EXTRA_TEMPLATE))
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString() }.orEmpty()
        assertEquals("Exactly one line per contributing feed", expectedCounts.size, lines.size)
        expectedCounts.forEach { (name, count) ->
            val line = lines.singleOrNull { it.contains(name) }
            assertNotNull("Missing or duplicate feed line for $name: $lines", line)
            assertTrue("Wrong count for $name: $line", containsNumber(line.orEmpty(), count))
        }
        val summary = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_SUMMARY_TEXT)
            .joinToString(" ") { extras.getCharSequence(it)?.toString().orEmpty() }
        assertTrue("Summary must show the eligible total ${expectedCounts.values.sum()}: $summary",
            containsNumber(summary, expectedCounts.values.sum()))
    }

    private fun assertArticleDestination(activity: ArticleDetailActivity, title: String, source: String) {
        assertEquals(ArticleDetailActivity::class.java.name, activity.intent.component?.className)
        awaitUi(activity, "Article title and source from the injected Room repository") {
            activity.findViewById<TextView>(R.id.articleTitle).text.toString() == title &&
                activity.findViewById<TextView>(R.id.articleSource).text.toString() == source
        }
        onView(withId(R.id.articleTitle)).check(matches(allOf(isDisplayed(), withText(title))))
        onView(withId(R.id.articleSource)).check(matches(allOf(isDisplayed(), withText(source))))
    }

    private fun assertFeedDestination(activity: MainActivity, feedIds: Set<Long>, titles: List<String>): String {
        assertEquals(MainActivity::class.java.name, activity.intent.component?.className)
        awaitUi(activity, "RecyclerView must contain only contributing feeds and the new articles") {
            val adapter = activity.findViewById<RecyclerView>(R.id.articlesRecyclerView).adapter as? ArticleAdapter
            val articles = adapter?.currentList.orEmpty()
            val subtitle = activity.findViewById<Toolbar>(R.id.toolbar).subtitle
            articles.map { it.feedId }.toSet() == feedIds && articles.map { it.title }.containsAll(titles) &&
                !subtitle.isNullOrBlank() && subtitle.toString() != application.getString(R.string.all_feeds)
        }
        onView(withId(R.id.articlesRecyclerView)).check { view, error ->
            if (error != null) throw error
            val articles = ((view as RecyclerView).adapter as ArticleAdapter).currentList
            assertEquals("Unrelated feeds must be excluded", feedIds, articles.map { it.feedId }.toSet())
            assertTrue(articles.map { it.title }.containsAll(titles))
        }
        var subtitle = ""
        onView(withId(R.id.toolbar)).check { view, error ->
            if (error != null) throw error
            subtitle = (view as Toolbar).subtitle?.toString().orEmpty()
            assertTrue("A notification destination needs a source subtitle", subtitle.isNotBlank())
            assertFalse("The filtered screen must not claim All feeds", subtitle == application.getString(R.string.all_feeds))
        }
        return subtitle
    }

    private fun <T : Activity> awaitResumed(
        type: Class<T>,
        accept: (T) -> Boolean = { true },
        action: () -> Unit
    ): T {
        val resumed = CountDownLatch(1)
        val found = AtomicReference<T>()
        val callback = ActivityLifecycleCallback { activity, stage ->
            if (stage == Stage.RESUMED && type.isInstance(activity)) {
                val candidate = type.cast(activity)!!
                if (accept(candidate)) {
                    found.set(candidate)
                    resumed.countDown()
                }
            }
        }
        instrumentation.runOnMainSync { lifecycle.addLifecycleCallback(callback) }
        try {
            action()
            assertTrue("Timed out waiting for ${type.simpleName} to resume", resumed.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))
            instrumentation.waitForIdleSync()
            return requireNotNull(found.get())
        } finally {
            instrumentation.runOnMainSync { lifecycle.removeLifecycleCallback(callback) }
        }
    }

    private fun awaitUi(activity: Activity, reason: String, ready: () -> Boolean) {
        val drawn = CountDownLatch(1)
        val listener = ViewTreeObserver.OnPreDrawListener {
            if (ready()) drawn.countDown()
            true
        }
        instrumentation.runOnMainSync {
            activity.window.decorView.viewTreeObserver.addOnPreDrawListener(listener)
            if (ready()) drawn.countDown()
            activity.window.decorView.invalidate()
        }
        try {
            assertTrue(reason, drawn.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))
        } finally {
            instrumentation.runOnMainSync {
                activity.window.decorView.viewTreeObserver.takeIf { it.isAlive }?.removeOnPreDrawListener(listener)
            }
        }
        instrumentation.waitForIdleSync()
    }

    private fun finishOwnedActivities() {
        val destroyed = CountDownLatch(1)
        val callback = ActivityLifecycleCallback { _, stage ->
            if (stage == Stage.DESTROYED && ownedActivities.all { it.isDestroyed }) destroyed.countDown()
        }
        instrumentation.runOnMainSync {
            lifecycle.addLifecycleCallback(callback)
            if (ownedActivities.isEmpty()) destroyed.countDown()
            ownedActivities.toList().forEach { if (!it.isFinishing) it.finish() }
        }
        try {
            assertTrue("Every test-created Activity must finish before restoring/closing Room",
                destroyed.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync { assertTrue(ownedActivities.isEmpty()) }
        } finally {
            instrumentation.runOnMainSync { lifecycle.removeLifecycleCallback(callback) }
        }
    }

    private fun cancelOwned(notification: StatusBarNotification) {
        assertTrue(notification.key in ownedNotifications)
        assertFalse(notification.key in baseline)
        manager.cancel(notification.tag, notification.id)
        awaitCondition("Test notification cancellation") { manager.activeNotifications.none { it.key == notification.key } }
        assertEquals("Baseline notifications are preserved", baseline, snapshot())
    }

    private fun rememberOwnedNotifications() {
        manager.activeNotifications.filter { it.key !in baseline }.forEach { posted ->
            val state = notificationState(posted)
            if (listOf(state.title, state.text, state.lines.joinToString(" ")).any { it?.contains(token) == true }) {
                ownedNotifications[posted.key] = posted.tag to posted.id
            }
        }
    }

    private fun snapshot(): Map<String, NotificationState> =
        manager.activeNotifications.associate { it.key to notificationState(it) }

    private fun notificationState(posted: StatusBarNotification): NotificationState {
        val notification = posted.notification
        return NotificationState(posted.postTime, notification.channelId,
            notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            notification.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString() }.orEmpty(),
            notification.contentIntent)
    }

    private fun assertUnchanged(expected: Map<String, NotificationState>, reason: String) = runBlocking {
        // NotificationManager is asynchronous and has no observer without a privileged listener.
        // Repeated bounded observations check silence; this is not a blind sleep before an assertion.
        val deadline = SystemClock.elapsedRealtime() + QUIET_WINDOW_MS
        do {
            rememberOwnedNotifications()
            assertEquals(reason, expected, snapshot())
            delay(25)
        } while (SystemClock.elapsedRealtime() < deadline)
    }

    private fun awaitCondition(reason: String, condition: () -> Boolean) = runBlocking {
        try {
            withTimeout(TIMEOUT_MS) { while (!condition()) delay(25) }
        } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("Timed out: $reason", timeout)
        }
    }

    private fun permissionGranted(): Boolean = ContextCompat.checkSelfPermission(
        application, Manifest.permission.POST_NOTIFICATIONS
    ) == PackageManager.PERMISSION_GRANTED

    private fun prerequisite(reason: String, satisfied: Boolean) {
        if (!satisfied) {
            val message = "NotificationDeliveryDeviceTest ASSUMPTION: $reason"
            Log.w("NotificationDeviceTest", message)
            instrumentation.sendStatus(0, Bundle().apply { putString("stream", "\n$message\n") })
        }
        assumeTrue(reason, satisfied)
    }

    private fun containsNumber(text: String, value: Int): Boolean =
        Regex("(?<![A-Za-z0-9])$value(?![A-Za-z0-9])").containsMatchIn(text)

    private data class NotificationState(
        val postTime: Long,
        val channel: String?,
        val title: String?,
        val text: String?,
        val lines: List<String>,
        val contentIntent: PendingIntent?
    )

    companion object {
        private const val TIMEOUT_MS = 10_000L
        private const val QUIET_WINDOW_MS = 600L
    }
}
