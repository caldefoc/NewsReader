package com.newsreader.ui

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import org.junit.Rule
import org.junit.rules.ErrorCollector
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.Lifecycle
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.pressBackUnconditionally
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Real WebView checks, with no JS evaluation, replacement WebViewClient, or user DB mutations. */
@RunWith(AndroidJUnit4::class)
class ArticleReaderSecurityDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var app: NewsReaderApplication
    private lateinit var database: NewsReaderDatabase
    private lateinit var repository: NewsRepository
    private val repositoryField = NewsReaderApplication::class.java.getDeclaredField("repository\$delegate")
        .apply { isAccessible = true }
    private var originalRepository: Any? = null
    private var installed = false
    private var scenario: ActivityScenario<ArticleDetailActivity>? = null
    private var monitor: Instrumentation.ActivityMonitor? = null
    private val ownedFiles = mutableListOf<File>()
    private var originalLink = "https://reader.invalid/chapter/article"
    // loadDataWithBaseURL uses the null historyUrl as about:blank, not the resource base URL.
    // Base resolution is asserted independently against the actual saved MHTML resources/links.
    private val readerDocumentUrl = "about:blank"
    private var articleId = 0L
    @get:Rule val errors = ErrorCollector()

    @Before fun setup() {
        originalLink = "https://reader.invalid/chapter/article"
        // getWebViewClient() permits exercising the installed production client from API 26.
        assumeTrue(Build.VERSION.SDK_INT >= 26)
        app = ApplicationProvider.getApplicationContext()
        assertFalse("Unlock the test device before running rendered-reader checks",
            app.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked)
        instrumentation.runOnMainSync {
            val lifecycle = ActivityLifecycleMonitorRegistry.getInstance()
            assertTrue("Close existing app activities before replacing the repository",
                Stage.values().filter { it != Stage.DESTROYED }.all { lifecycle.getActivitiesInStage(it).isEmpty() })
        }
        database = Room.inMemoryDatabaseBuilder(app, NewsReaderDatabase::class.java).build()
        repository = NewsRepository(database.categoryDao(), database.feedDao(), database.articleDao(), database)
        instrumentation.runOnMainSync {
            originalRepository = repositoryField.get(app)
            repositoryField.set(app, lazyOf(repository))
            installed = true
            assertSame(repository, app.repository)
        }
        // This canary is newly created test data, never an existing application file or secret.
        val canary = File.createTempFile("reader-canary-", ".html", app.cacheDir).also { ownedFiles += it }
        canary.writeText("<p>LOCAL_FILE_CANARY_MUST_NOT_RENDER</p>")
        val local = Uri.fromFile(canary)
        articleId = runBlocking {
            val feedId = repository.insertFeed(Feed(name = "Reader fixture", url = "https://reader.invalid/rss"))
            repository.insertArticle(Article(feedId = feedId, title = "Reader security fixture", link = originalLink,
                content = """
                    <p>SAFE_READER_CONTENT</p>
                    <a href="../destination#part">External fixture</a>
                    <base href="https://poison.invalid/">
                    <script>document.body.textContent='SCRIPT_CANARY';location.href='intent://script-canary';</script>
                    <style>body { display:none }</style>
                    <form><input value="FORM_CANARY"><button>FORM_CANARY</button></form>
                    <iframe src="$local">FRAME_CANARY</iframe>
                    <object data="$local">OBJECT_CANARY</object>
                    <svg onload="alert(1)"><text>SVG_CANARY</text></svg>
                    <img src="$local" onerror="document.title='EVENT_CANARY'">
                    <img src="content://reader.invalid/canary">
                    <a href="jav&#x61;script:alert(1)">Blocked script</a>
                    <a href="$local">Blocked local</a>
                    <a href="data:text/html,DATA_CANARY">Blocked data</a>
                """.trimIndent()))
        }
        // Intercept ACTION_VIEW at the Activity boundary; never replace the WebView security client.
        val filter = IntentFilter(Intent.ACTION_VIEW).apply {
            addDataScheme("https"); addDataScheme("http"); addDataScheme("intent")
            addDataScheme("file"); addDataScheme("content"); addDataScheme("data")
        }
        monitor = instrumentation.addMonitor(filter, Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true)
    }

    @After fun teardown() {
        try {
            scenario?.close()
            instrumentation.waitForIdleSync()
        } finally {
            monitor?.let { instrumentation.removeMonitor(it) }
            if (installed) instrumentation.runOnMainSync {
                repositoryField.set(app, originalRepository)
                installed = false
            }
            if (::database.isInitialized) database.close()
            ownedFiles.forEach { it.delete() }
        }
    }

    @Test fun maliciousContentRendersSafelyAndInstalledClientDeniesLocalAndSubframeRequests() {
        val reader = launch()
        assertSettings(reader)
        val archive = archive(reader)
        assertTrue(archive.contains("SAFE_READER_CONTENT"))
        assertTrue("Original base, not injected base, resolves links",
            archive.contains("https://reader.invalid/destination#part"))
        for (canary in listOf("SCRIPT_CANARY", "FORM_CANARY", "FRAME_CANARY", "OBJECT_CANARY", "SVG_CANARY",
            "LOCAL_FILE_CANARY_MUST_NOT_RENDER", "EVENT_CANARY", "DATA_CANARY", "poison.invalid")) {
            assertFalse("Unsafe content survived: $canary", archive.contains(canary))
        }
        assertEquals("Untrusted content must not launch an activity", 0, monitor!!.hits)
        reader.onActivity { activity ->
            val view = activity.findViewById<WebView>(R.id.articleWebView)
            val client = view.webViewClient
            for (url in listOf("file:///android_asset/reader-canary.html", "content://reader.invalid/canary",
                "data:text/html,bad", "javascript:alert(1)", "intent://bad", "https://user:pass@reader.invalid/")) {
                assertTrue(client.shouldOverrideUrlLoading(view, url))
                assertTrue(client.shouldOverrideUrlLoading(view, request(url, true)))
                assertEquals(-1, client.shouldInterceptRequest(view, request(url, false))!!.data.read())
            }
            assertTrue(client.shouldOverrideUrlLoading(view, request("https://reader.invalid/subframe", false)))
            assertEquals(0, monitor!!.hits)
            assertTrue(client.shouldOverrideUrlLoading(view, request("https://reader.invalid/destination#part", true)))
            assertEquals(1, monitor!!.hits)
            activity.onOptionsItemSelected(activity.findViewById<Toolbar>(R.id.toolbar).menu.findItem(R.id.menu_open_browser))
            assertEquals(2, monitor!!.hits)
            assertEquals(readerDocumentUrl, view.url)
        }
    }

    @Test fun relativeHttpsImageLoadsAsRealWebViewResource() {
        val base = InstrumentationRegistry.getArguments().getString("reader_image_base")
        assumeTrue("Requires controlled HTTPS fixture: -e reader_image_base https://localhost:18443/images/article",
            !base.isNullOrBlank())
        originalLink = requireNotNull(base)
        assertEquals("Controlled image fixture must use HTTPS", "https", Uri.parse(originalLink).scheme)
        val imageUrl = java.net.URI(originalLink).resolve("pixel.png").toString()
        articleId = runBlocking {
            val feedId = repository.insertFeed(Feed(name = "HTTPS image fixture", url = "$originalLink/rss"))
            repository.insertArticle(Article(feedId = feedId, title = "Relative HTTPS image", link = originalLink,
                content = """<img src="pixel.png" alt="LOCAL_HTTPS_IMAGE">"""))
        }
        val reader = launch()
        assertSettings(reader)
        val rendered = archive(reader)
        val imageSection = rendered.split(Regex("(?m)^--[^\\r\\n]+"))
            .firstOrNull { section ->
                section.lineSequence().any { it.trim() == "Content-Location: $imageUrl" } &&
                    section.lineSequence().any { it.trim().equals("Content-Type: image/png", ignoreCase = true) }
            }
        assertNotNull("MHTML must contain the resolved HTTPS image as an image/png resource, not merely an img src", imageSection)
        assertEquals("Image loading must not launch an external activity", 0, monitor!!.hits)
        reader.onActivity { assertEquals(readerDocumentUrl, it.findViewById<WebView>(R.id.articleWebView).url) }
    }

    @Test fun realRenderedLinkOpensExternallyWithoutNavigatingReader() {
        val automation = instrumentation.uiAutomation
        val reader = launch()
        var link: AccessibilityNodeInfo? = null
        // Chromium's node provider returns an empty list for findAccessibilityNodeInfosByText.
        // Walk its real virtual accessibility children instead; never synthesize a client callback.
        await {
            link = findRenderedLink(automation.rootInActiveWindow)
            link != null
        }
        val node = requireNotNull(link)
        val bounds = android.graphics.Rect().also { node.getBoundsInScreen(it) }
        assertTrue("Located link must be clickable", node.isClickable)
        tap(bounds.exactCenterX(), bounds.exactCenterY())
        await { monitor!!.hits == 1 }
        reader.onActivity {
            assertEquals(readerDocumentUrl, it.findViewById<WebView>(R.id.articleWebView).url)
            assertFalse(it.isFinishing)
        }
        assertSettings(reader)
    }

    @Test fun rotationPreservesUnreadAndReaderProtectionAndSystemBackFinishes() {
        val reader = launch()
        screenshot("reader-before-rotation")
        val old = AtomicReference<ArticleDetailActivity>()
        reader.onActivity { activity ->
            old.set(activity)
            activity.onOptionsItemSelected(activity.findViewById<Toolbar>(R.id.toolbar).menu.findItem(R.id.menu_mark_unread))
        }
        await { !runBlocking { repository.getArticleById(articleId)!! }.isRead }
        reader.onActivity { activity ->
            activity.requestedOrientation = if (activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        await {
            var changed = false
            reader.onActivity { changed = it !== old.get() }
            changed
        }
        awaitLoaded(reader)
        screenshot("reader-after-rotation")
        assertSettings(reader)
        assertFalse(runBlocking { repository.getArticleById(articleId)!! }.isRead)
        assertTrue(archive(reader).contains("SAFE_READER_CONTENT"))
        reader.onActivity {
            assertEquals("Reader security fixture", it.findViewById<TextView>(R.id.articleTitle).text.toString())
            assertEquals(it.getString(R.string.app_name), it.supportActionBar!!.title.toString())
        }
        pressBackUnconditionally()
        await { reader.state == Lifecycle.State.DESTROYED }
    }

    private fun launch(): ActivityScenario<ArticleDetailActivity> {
        val reader = ActivityScenario.launch<ArticleDetailActivity>(Intent(app, ArticleDetailActivity::class.java)
            .putExtra("article_id", articleId))
        scenario = reader
        awaitLoaded(reader)
        return reader
    }

    private fun awaitLoaded(reader: ActivityScenario<ArticleDetailActivity>) {
        var state = "No WebView state observed"
        try {
            await {
                var loaded = false
                reader.onActivity {
                    val view = it.findViewById<WebView>(R.id.articleWebView)
                    state = "url=${view.url}, originalUrl=${view.originalUrl}, progress=${view.progress}, height=${view.contentHeight}, expected=$readerDocumentUrl"
                    loaded = view.url == readerDocumentUrl && view.progress == 100 && view.contentHeight > 0
                }
                loaded
            }
        } catch (failure: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("Reader load checkpoint: $state", failure)
        }
        val rendered = CountDownLatch(1)
        reader.onActivity { activity ->
            val view = activity.findViewById<WebView>(R.id.articleWebView)
            view.postVisualStateCallback(1, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) {
                    // This callback promises the NEXT draw, not that pixels are already presented.
                    if (Build.VERSION.SDK_INT >= 29 && view.isHardwareAccelerated) {
                        view.viewTreeObserver.registerFrameCommitCallback { rendered.countDown() }
                        view.invalidate()
                    } else {
                        view.postOnAnimation { view.postOnAnimation { rendered.countDown() } }
                    }
                }
            })
        }
        assertTrue("Reader must commit its loaded document to a frame", rendered.await(15, TimeUnit.SECONDS))
    }

    private fun screenshot(name: String) {
        if (InstrumentationRegistry.getArguments().getString("reader_screenshots") != "true") return
        instrumentation.waitForIdleSync()
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            File(app.filesDir, "$name.png").outputStream().use {
                assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun findRenderedLink(node: AccessibilityNodeInfo?, depth: Int = 0): AccessibilityNodeInfo? {
        if (node == null || depth > 25) return null
        val bounds = android.graphics.Rect().also { node.getBoundsInScreen(it) }
        val matchesLabel = node.text?.toString() == "External fixture" ||
            node.contentDescription?.toString() == "External fixture"
        if (matchesLabel && node.isClickable && node.isVisibleToUser && !bounds.isEmpty) return node
        for (index in 0 until node.childCount) {
            findRenderedLink(node.getChild(index), depth + 1)?.let { return it }
        }
        return null
    }

    private fun assertSettings(reader: ActivityScenario<ArticleDetailActivity>) {
        reader.onActivity { activity ->
            val view = activity.findViewById<WebView>(R.id.articleWebView)
            val settings = view.settings
            assertFalse(settings.javaScriptEnabled)
            assertFalse(settings.allowFileAccess)
            assertFalse(settings.allowContentAccess)
            assertFalse(settings.allowFileAccessFromFileURLs)
            assertFalse(settings.allowUniversalAccessFromFileURLs)
            assertFalse(settings.javaScriptCanOpenWindowsAutomatically)
            assertFalse(settings.supportMultipleWindows())
            assertEquals(WebSettings.MIXED_CONTENT_NEVER_ALLOW, settings.mixedContentMode)
            if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
                // Keep this a test failure while allowing independent MHTML/image checks to execute.
                errors.checkSucceeds {
                    assertTrue(
                        "Safe Browsing must remain enabled (provider=${WebView.getCurrentWebViewPackage()?.packageName})",
                        WebSettingsCompat.getSafeBrowsingEnabled(settings)
                    )
                }
            }
        }
    }

    private fun archive(reader: ActivityScenario<ArticleDetailActivity>): String {
        val file = File.createTempFile("reader-render-", ".mht", app.cacheDir).also { ownedFiles += it }
        val saved = CountDownLatch(1)
        val path = AtomicReference<String>()
        reader.onActivity { activity ->
            activity.findViewById<WebView>(R.id.articleWebView).saveWebArchive(file.absolutePath, false) {
                path.set(it); saved.countDown()
            }
        }
        assertTrue("Real WebView must save its rendered document", saved.await(15, TimeUnit.SECONDS))
        assertNotNull(path.get())
        // Chromium serializes HTML as quoted-printable in MHTML; no JavaScript is enabled to inspect it.
        val raw = file.readText().replace("=\r\n", "").replace("=\n", "")
        return Regex("=([0-9A-Fa-f]{2})").replace(raw) { it.groupValues[1].toInt(16).toChar().toString() }
    }

    private fun tap(x: Float, y: Float) {
        val downTime = android.os.SystemClock.uptimeMillis()
        val down = android.view.MotionEvent.obtain(downTime, downTime, android.view.MotionEvent.ACTION_DOWN, x, y, 0)
        down.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
        val up = android.view.MotionEvent.obtain(downTime, downTime + 50, android.view.MotionEvent.ACTION_UP, x, y, 0)
        up.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
        try {
            assertTrue("Touch down must be injected", instrumentation.uiAutomation.injectInputEvent(down, true))
            assertTrue("Touch up must be injected", instrumentation.uiAutomation.injectInputEvent(up, true))
        } finally {
            down.recycle()
            up.recycle()
        }
    }

    private fun request(destination: String, mainFrame: Boolean) = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(destination)
        override fun isForMainFrame() = mainFrame
        override fun isRedirect() = false
        override fun hasGesture() = true
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = emptyMap<String, String>()
    }

    private fun await(condition: () -> Boolean) = runBlocking {
        withTimeout(15_000) { while (!condition()) delay(25) }
    }
}
