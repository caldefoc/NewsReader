package com.newsreader.ui

import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.test.core.app.ApplicationProvider
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import com.newsreader.service.RssParser
import com.newsreader.util.NetworkStatus
import io.mockk.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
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
import org.robolectric.annotation.Config
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowToast
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class, sdk = [33])
class ArticleDetailSecurityTest {
    private lateinit var app: NewsReaderApplication
    private lateinit var repository: NewsRepository
    private val field = NewsReaderApplication::class.java.getDeclaredField("repository\$delegate").apply { isAccessible = true }
    private var original: Any? = null
    private val controllers = mutableListOf<ActivityController<ArticleDetailActivity>>()
    private var article = Article(id = 12, feedId = 3, title = "Article title", link = "https://example.org/news/item", content = "<p>CONTENT</p><script>BAD</script><img src='../image.png'>", description = "DESCRIPTION")

    @Before fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        app = ApplicationProvider.getApplicationContext()
        repository = mockk()
        every { repository.observeArticleById(12) } answers { flowOf(article) }
        coEvery { repository.getFeedById(3) } returns Feed(id = 3, name = "Source", url = "https://example.org/rss", retrieveFullText = true)
        coEvery { repository.updateReadStatus(any(), any()) } just Runs
        coEvery { repository.updateContent(any(), any()) } just Runs
        coEvery { repository.updateFavoriteStatus(any(), any()) } just Runs
        coEvery { repository.getReaderContent(any()) } returns null
        coEvery { repository.saveReaderContent(any()) } just Runs
        // Stage 8 gates extraction, image requests and the offline banner on connectivity, and Robolectric
        // reports no network by default. These tests describe online rendering; the one case that does not
        // restates the answer inside the test.
        mockkObject(NetworkStatus)
        every { NetworkStatus.isOnline(any()) } returns true
        original = field.get(app)
        field.set(app, lazyOf(repository))
    }

    @After fun teardown() {
        controllers.filterNot { it.get().isDestroyed }.forEach { it.pause().stop().destroy() }
        field.set(app, original)
        unmockkAll()
        Dispatchers.resetMain()
    }

    private fun launch(): ActivityController<ArticleDetailActivity> = Robolectric.buildActivity(ArticleDetailActivity::class.java,
        Intent(app, ArticleDetailActivity::class.java).putExtra("article_id", 12L)).setup().also { controllers += it }
    private fun web(c: ActivityController<ArticleDetailActivity>) = c.get().findViewById<WebView>(R.id.articleWebView)
    private fun awaitLoad(view: WebView) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (shadowOf(view).lastLoadDataWithBaseURL == null && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.yield()
        }
        assertNotNull("Reader load must finish", shadowOf(view).lastLoadDataWithBaseURL)
    }
    private fun request(url: String, mainFrame: Boolean = true, accept: String? = null): WebResourceRequest = mockk {
        every { getUrl() } returns Uri.parse(url)
        every { isForMainFrame } returns mainFrame
        every { requestHeaders } returns if (accept == null) emptyMap() else mapOf("Accept" to accept)
    }

    @Test fun securitySettingsInstalledBeforeRepositoryReturns() {
        val gate = CompletableDeferred<Article?>()
        every { repository.observeArticleById(12) } answers { flow { emit(gate.await()) } }
        val view = web(launch())
        assertNull(shadowOf(view).lastLoadDataWithBaseURL)
        assertFalse(view.settings.javaScriptEnabled)
        assertFalse(view.settings.allowFileAccess)
        assertFalse(view.settings.allowContentAccess)
        assertFalse(view.settings.allowFileAccessFromFileURLs)
        assertFalse(view.settings.allowUniversalAccessFromFileURLs)
        assertFalse(view.settings.javaScriptCanOpenWindowsAutomatically)
        assertFalse(view.settings.supportMultipleWindows())
        assertEquals(WebSettings.MIXED_CONTENT_NEVER_ALLOW, view.settings.mixedContentMode)
        assertNotNull(view.webViewClient)
        assertTrue(view.webViewClient.shouldOverrideUrlLoading(view, "javascript:bad()"))
    }

    @Test fun contentWinsIsSanitizedAndUsesOriginalBase() {
        val c = launch(); val view = web(c); awaitLoad(view)
        val load = shadowOf(view).lastLoadDataWithBaseURL
        assertEquals(article.link, load.baseUrl)
        assertTrue(load.data.contains("CONTENT"))
        assertFalse(load.data.contains("DESCRIPTION"))
        assertFalse(load.data.contains("BAD"))
        assertTrue(load.data.contains("https://example.org/image.png"))
        assertTrue(load.data.contains("<meta name=\"viewport\""))
        assertEquals("Article title", c.get().findViewById<TextView>(R.id.articleTitle).text.toString())
        coVerify(exactly = 0) { repository.updateContent(any(), any()) }
    }

    @Test fun descriptionWinsOverFetchAndUnsafeBaseBecomesNull() {
        article = article.copy(content = "", description = "<p>DESCRIPTION</p><a href='/relative'>x</a><script>BAD</script>", link = "file:///private")
        val view = web(launch()); awaitLoad(view)
        val load = shadowOf(view).lastLoadDataWithBaseURL
        assertNull(load.baseUrl)
        assertTrue(load.data.contains("DESCRIPTION"))
        assertFalse(load.data.contains("BAD"))
        assertFalse(load.data.contains("href="))
        coVerify(exactly = 0) { repository.updateContent(any(), any()) }
    }

    @Test fun fetchIsStoredSanitizedInReaderStorageAndRendered() {
        article = article.copy(content = "", description = "")
        mockkConstructor(RssParser::class)
        val fetched = "<html><body><h1>Headline</h1><p>FETCHED</p><script>BAD</script></body></html>"
        coEvery { anyConstructed<RssParser>().fetchFullContent(article.link) } returns fetched
        val view = web(launch()); awaitLoad(view)
        assertTrue(shadowOf(view).lastLoadDataWithBaseURL.data.contains("FETCHED"))
        assertFalse(shadowOf(view).lastLoadDataWithBaseURL.data.contains("BAD"))
        // Reader text is persisted sanitized in its own store, never as the feed-owned body.
        coVerify(exactly = 1) {
            repository.saveReaderContent(match {
                it.articleId == 12L && it.html.contains("FETCHED") && !it.html.contains("BAD")
            })
        }
        coVerify(exactly = 0) { repository.updateContent(any(), any()) }
    }

    /**
     * Stage 8's offline gate: with no network the screen says so, spends no request on extraction, and
     * answers image loads locally instead of letting the WebView time out against a dead connection.
     */
    @Test fun offlineLabelsTheScreenSkipsExtractionAndServesImagePlaceholders() {
        article = article.copy(content = "", description = "")
        every { NetworkStatus.isOnline(any()) } returns false
        mockkConstructor(RssParser::class)
        val c = launch(); val view = web(c); awaitLoad(view)
        coVerify(exactly = 0) { anyConstructed<RssParser>().fetchFullContent(any()) }
        assertEquals(android.view.View.VISIBLE, c.get().findViewById<TextView>(R.id.offlineStatusText).visibility)
        val load = shadowOf(view).lastLoadDataWithBaseURL
        assertTrue("an uncached picture reserves a visible box", load.data.contains("min-height"))
        assertEquals(137, view.webViewClient.shouldInterceptRequest(view, "https://example.org/shot.png")!!.data.read())
        assertEquals(137, view.webViewClient.shouldInterceptRequest(
            view, request("https://example.org/episode", false, accept = "image/*")
        )!!.data.read())
        assertNull("a non-image request is still allowed to try", view.webViewClient.shouldInterceptRequest(view, request("https://example.org/page", false)))
    }

    @Test fun existingReaderContentIsRenderedWithoutRefetching() {
        article = article.copy(content = "", description = "")
        coEvery { repository.getReaderContent(12) } returns com.newsreader.data.model.ReaderContent(
            articleId = 12L,
            title = "Headline",
            byline = "Byline",
            html = "<p>STORED</p>",
            fetchedAt = 1L
        )
        mockkConstructor(RssParser::class)
        coEvery { anyConstructed<RssParser>().fetchFullContent(any()) } returns "<p>SHOULD NOT FETCH</p>"
        val view = web(launch()); awaitLoad(view)
        assertTrue(shadowOf(view).lastLoadDataWithBaseURL.data.contains("STORED"))
        assertFalse(shadowOf(view).lastLoadDataWithBaseURL.data.contains("SHOULD NOT FETCH"))
        coVerify(exactly = 0) { repository.saveReaderContent(any()) }
    }

    @Test fun noBodyShowsExplicitMessageAndOpenOriginalAction() {
        article = article.copy(content = "", description = "")
        coEvery { repository.getFeedById(3) } returns Feed(
            id = 3, name = "Source", url = "https://example.org/rss", retrieveFullText = false
        )
        val view = web(launch()); awaitLoad(view)
        val data = shadowOf(view).lastLoadDataWithBaseURL.data
        assertTrue(data.contains("No article text is available"))
        assertTrue(data.contains("Open original page"))
        assertTrue(data.contains(article.link))
        coVerify(exactly = 0) { repository.updateContent(any(), any()) }
    }

    @Test fun navigationConsumesBothOverloadsAndOnlyLaunchesHttpMainFrames() {
        val c = launch(); val view = web(c); awaitLoad(view)
        val client = view.webViewClient
        for (url in listOf("file:///private", "content://private", "javascript:bad()", "data:text/html,bad", "intent://bad", "blob:https://example.org/x", "https://user:pass@example.org/", "https:/bad")) {
            assertTrue(client.shouldOverrideUrlLoading(view, url))
            assertTrue(client.shouldOverrideUrlLoading(view, request(url)))
            assertNull(shadowOf(c.get()).nextStartedActivity)
        }
        assertTrue(client.shouldOverrideUrlLoading(view, request("https://example.org/subframe", false)))
        assertNull(shadowOf(c.get()).nextStartedActivity)
        assertTrue(client.shouldOverrideUrlLoading(view, request("https://example.org/external#part")))
        assertEquals("https://example.org/external#part", shadowOf(c.get()).nextStartedActivity.dataString)
        assertTrue(client.shouldOverrideUrlLoading(view, "http://example.org/external"))
        assertEquals(Intent.ACTION_VIEW, shadowOf(c.get()).nextStartedActivity.action)
    }

    @Test fun interceptDeniesLocalResourcesWithoutLaunchingUi() {
        val c = launch(); val view = web(c); awaitLoad(view)
        for (url in listOf("file:///private", "content://private", "data:image/png,x", "javascript:bad()", "blob:https://example.org/x", "https://user@example.org/")) {
            assertEquals(-1, view.webViewClient.shouldInterceptRequest(view, url)!!.data.read())
            assertEquals(-1, view.webViewClient.shouldInterceptRequest(view, request(url, false))!!.data.read())
        }
        assertNull(view.webViewClient.shouldInterceptRequest(view, "https://example.org/image.png"))
        assertNull(view.webViewClient.shouldInterceptRequest(view, "http://example.org/image.png"))
        assertEquals(WebSettings.MIXED_CONTENT_NEVER_ALLOW, view.settings.mixedContentMode)
        assertNull(shadowOf(c.get()).nextStartedActivity)
    }

    @Test fun browserMenuUsesSamePolicyAndShareMenuRemains() {
        article = article.copy(link = "intent://bad")
        val c = launch(); awaitLoad(web(c)); val activity = c.get()
        val menu = activity.findViewById<Toolbar>(R.id.toolbar).menu
        activity.onCreateOptionsMenu(menu)
        activity.onOptionsItemSelected(menu.findItem(R.id.menu_open_browser))
        assertNull(shadowOf(activity).nextStartedActivity)
        activity.onOptionsItemSelected(menu.findItem(R.id.menu_share))
        val chooser = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals("Article title\nintent://bad", send.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test fun missingBrowserShowsUsefulFeedback() {
        val c = launch(); val view = web(c); awaitLoad(view)
        shadowOf(app).checkActivities(true)
        assertTrue(view.webViewClient.shouldOverrideUrlLoading(view, "https://example.org/external"))
        assertTrue(ShadowToast.getTextOfLatestToast().toString().contains("browser", ignoreCase = true))
    }

    @Test fun viewportUsesConstraintsWithoutNestedScrollOrShareFabAndKeepsGenericToolbarTitle() {
        val c = launch(); val view = web(c); awaitLoad(view)
        assertEquals(c.get().getString(R.string.app_name), c.get().supportActionBar!!.title)
        val params = view.layoutParams as androidx.constraintlayout.widget.ConstraintLayout.LayoutParams
        assertEquals(0, params.height)
        assertEquals(0, params.bottomToBottom)
        assertEquals(R.id.offlineStatusText, params.topToBottom)
        assertEquals(0, view.minimumHeight)
        var parent = view.parent
        while (parent != null) {
            assertFalse(parent is androidx.core.widget.NestedScrollView)
            parent = parent.parent
        }
        val fabId = app.resources.getIdentifier("fabShare", "id", app.packageName)
        assertTrue(fabId == 0 || c.get().findViewById<android.view.View>(fabId) == null)
    }

    @Test
    @Config(qualifiers = "w640dp-h360dp-land-mdpi")
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun longHeaderLeavesMeasuredUsableViewportInLandscapeAtDoubleFontScale() {
        org.robolectric.RuntimeEnvironment.setFontScale(2f)
        article = article.copy(title = "A very long article headline ".repeat(100), pubDate = 1700000000000L)
        coEvery { repository.getFeedById(3) } returns Feed(id = 3, name = "A very long source name ".repeat(100), url = "https://example.org/rss")
        val c = launch(); val view = web(c); awaitLoad(view)
        c.visible()
        val activity = c.get()
        val root = activity.findViewById<android.view.View>(R.id.root)
        val density = activity.resources.displayMetrics.density
        // Reserve 48dp for system bars in a 640x360dp landscape window.
        val width = (640 * density).toInt()
        val height = (312 * density).toInt()
        root.measure(android.view.View.MeasureSpec.makeMeasureSpec(width, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(height, android.view.View.MeasureSpec.EXACTLY))
        root.layout(0, 0, width, height)
        val title = activity.findViewById<TextView>(R.id.articleTitle)
        val source = activity.findViewById<TextView>(R.id.articleSource)
        val date = activity.findViewById<TextView>(R.id.articleDate)
        val header = title.parent.parent as? ScrollView
        val viewportTop = header?.bottom ?: -1
        val measurements = "root=${root.width / density}x${root.height / density}dp, " +
            "title=${title.height / density}dp/${title.lineCount} lines, source=${source.height / density}dp, " +
            "date=${date.height / density}dp, header=${header?.height}, webMeasured=${view.measuredWidth / density}x${view.measuredHeight / density}dp, " +
            "viewportTop=${viewportTop / density}dp"
        println("Reader layout: $measurements")
        assertEquals(2f, activity.resources.configuration.fontScale)
        // Robolectric's WebView provider does not implement setFrame; use the real framework
        // measurement and laid-out header bounds, not the provider's always-zero frame.
        assertTrue(measurements, view.measuredHeight >= 80 * density)
        assertEquals(width, view.measuredWidth)
        assertTrue(measurements, viewportTop > 0)
        assertEquals(measurements, root.height, viewportTop + view.measuredHeight)
        assertEquals(android.view.View.VISIBLE, view.visibility)
        assertTrue(measurements, header != null)
        assertTrue(measurements, header!!.height <= root.height * 0.4f)
        assertTrue(measurements, header.getChildAt(0).height > header.height)
        assertTrue(measurements, title.lineCount > 2)
    }

    @Test
    @Config(qualifiers = "w392dp-h791dp-port-mdpi")
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun longPortraitHeaderIsScrollableAndLeavesReaderViewportAtDoubleFontScale() {
        org.robolectric.RuntimeEnvironment.setFontScale(2f)
        article = article.copy(title = "A very long article headline ".repeat(100), pubDate = 1700000000000L)
        coEvery { repository.getFeedById(3) } returns Feed(
            id = 3,
            name = "A very long source name ".repeat(100),
            url = "https://example.org/rss"
        )
        val c = launch()
        val view = web(c)
        awaitLoad(view)
        c.visible()
        val activity = c.get()
        val root = activity.findViewById<android.view.View>(R.id.root)
        val density = activity.resources.displayMetrics.density
        val width = (392 * density).toInt()
        val height = (791 * density).toInt()
        root.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(width, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(height, android.view.View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, width, height)
        val title = activity.findViewById<TextView>(R.id.articleTitle)
        val header = title.parent.parent as? ScrollView
        val measurements = "root=${root.width}x${root.height}, header=${header?.height}, " +
            "measuredWeb=${view.measuredWidth}x${view.measuredHeight}, titleLines=${title.lineCount}"

        assertTrue("Pathological portrait headers must scroll: $measurements", header != null)
        assertTrue(measurements, header!!.height <= root.height * 0.4f)
        assertTrue(measurements, header.getChildAt(0).height > header.height)
        assertTrue(measurements, view.measuredHeight >= 200 * density)
        assertTrue(measurements, title.lineCount > 2)
        assertEquals(View.VISIBLE, view.visibility)
    }

    @Test fun destructionStopsDetachesAndDestroysWebView() {
        val c = launch(); val view = web(c); awaitLoad(view)
        c.pause().stop().destroy()
        assertNull(view.parent)
        assertTrue(shadowOf(view).wasDestroyCalled())
    }

    @Test fun lateRepositoryResultCannotLoadDestroyedWebView() {
        val gate = CompletableDeferred<Article?>()
        every { repository.observeArticleById(12) } answers { flow { emit(gate.await()) } }
        val c = launch(); val view = web(c)
        c.pause().stop().destroy()
        gate.complete(article)
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(shadowOf(view).lastLoadDataWithBaseURL)
        assertTrue(shadowOf(view).wasDestroyCalled())
    }

    @Test fun sanitationRunsOffMainAndCannotLoadAfterDestruction() {
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val finished = java.util.concurrent.CountDownLatch(1)
        val sanitizerThread = java.util.concurrent.atomic.AtomicReference<Thread>()
        mockkObject(com.newsreader.service.reader.HtmlSanitizer)
        every { com.newsreader.service.reader.HtmlSanitizer.sanitize(any(), any()) } answers {
            sanitizerThread.set(Thread.currentThread())
            entered.countDown()
            try {
                check(release.await(10, TimeUnit.SECONDS))
                "<p>Late safe result</p>"
            } finally { finished.countDown() }
        }
        val c = launch(); val view = web(c)
        try {
            assertTrue(entered.await(10, TimeUnit.SECONDS))
            assertNotSame(Looper.getMainLooper().thread, sanitizerThread.get())
            assertNull(shadowOf(view).lastLoadDataWithBaseURL)
            c.pause().stop().destroy()
        } finally { release.countDown() }
        assertTrue(finished.await(10, TimeUnit.SECONDS))
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(shadowOf(view).lastLoadDataWithBaseURL)
        assertTrue(shadowOf(view).wasDestroyCalled())
    }

    @Test fun lateFetchCannotPersistOrRenderAfterDestruction() {
        article = article.copy(content = "", description = "")
        val gate = CompletableDeferred<String>()
        mockkConstructor(RssParser::class)
        coEvery { anyConstructed<RssParser>().fetchFullContent(any()) } coAnswers { gate.await() }
        val c = launch(); val view = web(c)
        c.pause().stop().destroy()
        gate.complete("<p>Late fetched result</p>")
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(shadowOf(view).lastLoadDataWithBaseURL)
        coVerify(exactly = 0) { repository.updateContent(any(), any()) }
        coVerify(exactly = 0) { repository.saveReaderContent(any()) }
    }

    @Test fun browserMenuOpensValidatedOriginalLinkAndUpUsesBackDispatcher() {
        val c = launch(); awaitLoad(web(c)); val activity = c.get()
        val menu = activity.findViewById<Toolbar>(R.id.toolbar).menu
        activity.onCreateOptionsMenu(menu)
        activity.onOptionsItemSelected(menu.findItem(R.id.menu_open_browser))
        val external = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, external.action)
        assertEquals(article.link, external.dataString)
        var backDispatched = false
        activity.onBackPressedDispatcher.addCallback(activity, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { backDispatched = true }
        })
        activity.onOptionsItemSelected(menu.add(0, android.R.id.home, 0, "Up"))
        assertTrue(backDispatched)
        assertFalse(activity.isFinishing)
    }

    @Test fun oversizedLegacyContentRendersVisibleMessageAndEmptyContentStillLoads() {
        article = article.copy(content = "x".repeat(5 * 1024 * 1024 + 1))
        val oversized = web(launch()); awaitLoad(oversized)
        assertTrue(shadowOf(oversized).lastLoadDataWithBaseURL.data.contains("too large"))
        assertFalse(shadowOf(oversized).lastLoadDataWithBaseURL.data.contains("xxxxx"))
        article = article.copy(content = "", description = "")
        coEvery { repository.getFeedById(3) } returns Feed(id = 3, name = "Source", url = "https://example.org/rss", retrieveFullText = false)
        val empty = web(launch()); awaitLoad(empty)
        assertTrue(shadowOf(empty).lastLoadDataWithBaseURL.data.contains("<body>"))
        coVerify(exactly = 0) { repository.updateContent(any(), any()) }
    }

    @Test fun recreationKeepsUnreadAndFavoriteSemanticsAndBackFinishes() {
        val c = launch(); awaitLoad(web(c))
        val activity = c.get(); val menu = activity.findViewById<Toolbar>(R.id.toolbar).menu
        activity.onCreateOptionsMenu(menu)
        activity.onOptionsItemSelected(menu.findItem(R.id.menu_mark_unread))
        activity.onOptionsItemSelected(menu.findItem(R.id.menu_favorite))
        coVerify { repository.updateReadStatus(12, false) }
        coVerify { repository.updateFavoriteStatus(12, true) }
        c.recreate(); awaitLoad(web(c))
        coVerify(exactly = 1) { repository.updateReadStatus(12, true) }
        assertEquals("Article title", c.get().findViewById<TextView>(R.id.articleTitle).text.toString())
        c.get().onBackPressedDispatcher.onBackPressed()
        assertTrue(c.get().isFinishing)
    }

    @Test fun externalDestinationIsLabelledAndOpensItsOwnTarget() {
        article = article.copy(externalUrl = "https://elsewhere.example/post?a=1")
        val c = launch(); awaitLoad(web(c))
        val notice = c.get().findViewById<TextView>(R.id.externalNotice)
        assertEquals(android.view.View.VISIBLE, notice.visibility)
        assertTrue("host must be shown, was: ${notice.text}", notice.text.toString().contains("elsewhere.example"))
        assertFalse("the notice labels the destination, it does not dump the url",
            notice.text.toString().contains("/post?a=1"))
        notice.performClick()
        val started = shadowOf(c.get()).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, started?.action)
        assertEquals("https://elsewhere.example/post?a=1", started?.dataString)
    }

    @Test fun absentOrDuplicateExternalDestinationLeavesTheNoticeHidden() {
        listOf(null, "", article.link).forEach { external ->
            article = article.copy(externalUrl = external)
            val c = launch(); awaitLoad(web(c))
            assertEquals("externalUrl=$external", android.view.View.GONE,
                c.get().findViewById<TextView>(R.id.externalNotice).visibility)
        }
    }
}
