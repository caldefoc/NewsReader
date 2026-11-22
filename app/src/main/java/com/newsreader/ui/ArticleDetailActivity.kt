package com.newsreader.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.download.DownloadStore
import com.newsreader.data.model.Article
import com.newsreader.data.model.DownloadItem
import com.newsreader.data.model.DownloadKind
import com.newsreader.data.model.ReaderContent
import com.newsreader.service.RssParser
import com.newsreader.service.reader.HtmlSanitizer
import com.newsreader.service.reader.ReadabilityExtractor
import com.newsreader.util.NetworkStatus
import com.newsreader.work.DownloadScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File

class ArticleDetailActivity : AppCompatActivity() {
    private lateinit var repository: com.newsreader.data.repository.NewsRepository
    private var articleId: Long = -1
    private var articleLink: String = ""
    private var articleTitle: String = ""
    private var isFavorite: Boolean = false
    private lateinit var webView: WebView
    private lateinit var downloadStore: DownloadStore
    private var downloadedMedia: DownloadItem? = null
    @Volatile private var offline: Boolean = false
    private var readerDestroyed = false
    private var currentArticle: Article? = null
    private var bodySignature: String? = null
    private var markReadOnFirstLoad = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_article_detail)
        applyEdgeToEdge(R.id.root, R.id.appBarLayout)
        
        repository = (application as NewsReaderApplication).repository
        downloadStore = (application as NewsReaderApplication).downloadStore
        articleId = intent.getLongExtra("article_id", -1)
        offline = !NetworkStatus.isOnline(this)
        updateOfflineLabel()
        
        setupToolbar()
        webView = findViewById(R.id.articleWebView)
        configureWebView()
        markReadOnFirstLoad = savedInstanceState == null
        observeArticle()
    }

    override fun onResume() {
        super.onResume()
        val nowOffline = !NetworkStatus.isOnline(this)
        if (nowOffline != offline) {
            // Connectivity returned or dropped: re-render so the WebView swaps between live and
            // cache-only loading, and the offline label matches the device state.
            offline = nowOffline
            updateOfflineLabel()
            bodySignature = null
            currentArticle?.let { renderBodyIfNeeded(it) }
        }
    }

    private fun updateOfflineLabel() {
        findViewById<TextView>(R.id.offlineStatusText)?.visibility =
            if (offline) View.VISIBLE else View.GONE
    }

    @Suppress("DEPRECATION")
    private fun configureWebView() {
        webView.settings.apply {
            javaScriptEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            loadWithOverviewMode = true
            useWideViewPort = true
            if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
                WebSettingsCompat.setSafeBrowsingEnabled(this, true)
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                // The legacy callback has no frame metadata; only HTTP(S) can leave the reader.
                openInBrowser(url)
                return true
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (request.isForMainFrame) openInBrowser(request.url.toString())
                return true
            }

            override fun shouldInterceptRequest(view: WebView, url: String): WebResourceResponse? =
                blockedResource(url, isImageUrl(url))

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url.toString()
                val acceptsImages = request.requestHeaders
                    ?.get("Accept")
                    ?.contains("image", ignoreCase = true) == true
                return blockedResource(url, isImageUrl(url) || acceptsImages)
            }
        }
    }

    private fun blockedResource(url: String, isImage: Boolean): WebResourceResponse? {
        // While offline an <img> must never reach the network: serve an unambiguous placeholder
        // instead. This applies even to otherwise-valid HTTPS URLs.
        if (offline && isImage) {
            return WebResourceResponse("image/png", null, ByteArrayInputStream(OFFLINE_PLACEHOLDER_PNG))
        }
        return if (HtmlSanitizer.validatedArticleUrl(url) != null) {
            null
        } else {
            WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
        }
    }

    private fun isImageUrl(url: String): Boolean {
        val path = Uri.parse(url).path?.lowercase() ?: return false
        return IMAGE_EXTENSIONS.any { path.endsWith(it) }
    }

    private fun setupToolbar() {
        val toolbar = findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setTitle(R.string.app_name)
    }

    /**
     * The detail screen reads the same Room row the list observes instead of taking a one-shot
     * snapshot. Marking an article read here therefore updates the list behind it, and a sync that
     * repairs the title or body is reflected without re-entering the screen.
     */
    private fun observeArticle() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                repository.observeArticleById(articleId).collect { article ->
                    if (article == null) return@collect
                    currentArticle = article
                    applyArticleMetadata(article)
                    if (markReadOnFirstLoad) {
                        markReadOnFirstLoad = false
                        if (!article.isRead) repository.updateReadStatus(article.id, true)
                    }
                    renderBodyIfNeeded(article)
                }
            }
        }
    }

    private fun applyArticleMetadata(article: Article) {
        articleTitle = article.title
        articleLink = article.link
        isFavorite = article.isFavorite
        findViewById<TextView>(R.id.articleTitle).text = article.title
        invalidateOptionsMenu()

        lifecycleScope.launch {
            val feed = repository.getFeedById(article.feedId)
            if (currentArticle?.id != article.id) return@launch
            findViewById<TextView>(R.id.articleSource).text =
                feed?.getEffectiveDisplayName() ?: getString(R.string.unknown_source)
            findViewById<TextView>(R.id.articleDate).text = formatDate(article.pubDate)
        }
        lifecycleScope.launch {
            downloadedMedia = downloadStore.completedForArticle(article.id)
                .firstOrNull { item ->
                    item.kind == DownloadKind.MEDIA &&
                        item.localPath?.let { path -> File(path).isFile } == true
                }
            invalidateOptionsMenu()
        }
    }

    /**
     * Read/favorite toggles re-emit the same row; only a change to the rendered fields (or to
     * connectivity) should reload the WebView. The signature deliberately omits `isRead` and
     * `isFavorite`, which are user state, not article body.
     */
    private fun renderBodyIfNeeded(article: Article) {
        val signature = listOf(
            article.id,
            article.feedId,
            article.link,
            article.content.length,
            article.content.hashCode(),
            article.description.length,
            article.description.hashCode(),
            offline
        ).joinToString("|")
        if (signature == bodySignature) return
        bodySignature = signature
        loadBody(article)
    }

    private fun loadBody(article: Article) {
        val renderSignature = bodySignature
        lifecycleScope.launch {
            val feed = repository.getFeedById(article.feedId)
            ensureActive()
            if (readerDestroyed || currentArticle?.id != article.id) return@launch

            // Existing summary/description wins; only when the feed enables full-text fetching and
            // supplied no body do we extract a reader document. Reader text lives in its own table
            // (`reader_content`) and is never written into the feed-owned `content` column.
            val readerRequested = feed?.retrieveFullText == true &&
                article.link.isNotEmpty() && article.content.isEmpty() && article.description.isEmpty()
            val storedReader = if (readerRequested) {
                repository.getReaderContent(article.id)?.html?.takeIf { html -> html.isNotEmpty() }
            } else {
                null
            }
            ensureActive()

            val readerHtml = storedReader ?: if (readerRequested && !offline) {
                val fullContent = RssParser().fetchFullContent(article.link)
                ensureActive()
                if (fullContent.isEmpty()) {
                    null
                } else {
                    val document = withContext(Dispatchers.Default) {
                        ReadabilityExtractor.extract(fullContent, article.link)
                    }
                    ensureActive()
                    if (document == null || document.html.isEmpty()) {
                        null
                    } else {
                        // Persist only the sanitized extraction, never the original page HTML.
                        repository.saveReaderContent(
                            ReaderContent(
                                articleId = article.id,
                                title = document.title,
                                byline = document.byline,
                                html = document.html,
                                fetchedAt = System.currentTimeMillis()
                            )
                        )
                        ensureActive()
                        document.html
                    }
                }
            } else {
                null
            }

            // Fallback chain: reader HTML -> summary -> description -> explicit empty state.
            val rawContent = readerHtml
                ?: article.content.takeIf { body -> body.isNotEmpty() }
                ?: article.description.takeIf { body -> body.isNotEmpty() }
                ?: noArticleTextBody(article.link)
            val sanitized = withContext(Dispatchers.Default) {
                HtmlSanitizer.sanitize(rawContent, article.link)
            }
            ensureActive()
            if (!readerDestroyed && bodySignature == renderSignature) {
                webView.loadDataWithBaseURL(HtmlSanitizer.validatedArticleUrl(article.link),
                    wrapHtml(sanitized), "text/html", "UTF-8", null)
            }
        }
    }

    private fun wrapHtml(content: String): String {
        // Check if dark mode is enabled
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        val darkMode = prefs.getBoolean("dark_mode", false)
        
        val backgroundColor = if (darkMode) "#121212" else "#FFFFFF"
        val textColor = if (darkMode) "#FFFFFF" else "#000000"
        val linkColor = if (darkMode) "#BB86FC" else "#6200EE"
        // Offline images are replaced by an interception-time placeholder. Reserving a visible box
        // keeps the layout stable and makes the missing picture obvious instead of silently blank.
        val imageStyle = if (offline) {
            "img { max-width: 100%; height: auto; min-width: 100%; min-height: 120px; " +
                "background-color: #E0E0E0; border: 1px solid #BDBDBD; }"
        } else {
            "img { max-width: 100%; height: auto; }"
        }
        
        return """
            <!DOCTYPE html>
            <html>
            <head>
                <meta name="viewport" content="width=device-width, initial-scale=1.0">
                <style>
                    body { 
                        font-family: sans-serif; 
                        padding: 16px; 
                        line-height: 1.6; 
                        background-color: $backgroundColor;
                        color: $textColor;
                    }
                    $imageStyle
                    a { color: $linkColor; }
                </style>
            </head>
            <body>
                $content
            </body>
            </html>
        """.trimIndent()
    }

    private fun formatDate(timestamp: Long): String {
        if (timestamp == 0L) return "Undated"

        val date = java.util.Date(timestamp)
        return java.text.SimpleDateFormat("MMM dd, yyyy 'at' HH:mm", java.util.Locale.getDefault()).format(date)
    }

    /**
     * Explicit empty state when no reader text, summary or description exists. The original-page link
     * is embedded in the content so the escape hatch stays visible after scrolling; the toolbar's
     * open-in-browser action remains available as well.
     */
    private fun noArticleTextBody(link: String): String {
        val safeLink = HtmlSanitizer.validatedArticleUrl(link)
        val openAction = if (safeLink != null) {
            "<p><a href=\"$safeLink\">Open original page</a></p>"
        } else {
            ""
        }
        return "<p>No article text is available for this article.</p>$openAction"
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.article_detail_menu, menu)
        // Update favorite icon based on current state
        menu.findItem(R.id.menu_favorite)?.setIcon(
            if (isFavorite) android.R.drawable.btn_star_big_on
            else android.R.drawable.btn_star_big_off
        )
        menu.findItem(R.id.menu_play_download)?.isVisible = downloadedMedia != null
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                onBackPressedDispatcher.onBackPressed()
                true
            }
            R.id.menu_share -> {
                shareArticle()
                true
            }
            R.id.menu_open_browser -> {
                openInBrowser()
                true
            }
            R.id.menu_download -> {
                // The explicit user action Stage 8 is allowed to act on. Sync never reaches this path.
                lifecycleScope.launch {
                    val count = DownloadScheduler.enqueueArticle(this@ArticleDetailActivity, articleId)
                    Toast.makeText(
                        this@ArticleDetailActivity,
                        if (count > 0) {
                            getString(R.string.download_queued, count)
                        } else {
                            getString(R.string.download_nothing)
                        },
                        Toast.LENGTH_SHORT
                    ).show()
                }
                true
            }
            R.id.menu_play_download -> {
                playDownloadedMedia()
                true
            }
            R.id.menu_mark_read -> {
                lifecycleScope.launch {
                    repository.updateReadStatus(articleId, true)
                }
                true
            }
            R.id.menu_mark_unread -> {
                lifecycleScope.launch {
                    repository.updateReadStatus(articleId, false)
                }
                true
            }
            R.id.menu_favorite -> {
                lifecycleScope.launch {
                    val newStatus = !isFavorite
                    repository.updateFavoriteStatus(articleId, newStatus)
                    isFavorite = newStatus
                    invalidateOptionsMenu() // Update star icon

                    // Show toast feedback
                    val message = if (newStatus) "Added to favorites" else "Removed from favorites"
                    Toast.makeText(this@ArticleDetailActivity, message, Toast.LENGTH_SHORT).show()
                }
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    /**
     * Hands the app-owned downloaded file to an external player through the FileProvider rather
     * than a world-readable path. The read grant is limited to the launched activity.
     */
    private fun playDownloadedMedia() {
        val item = downloadedMedia
        val path = item?.localPath
        val file = if (path != null) File(path) else null
        if (item == null || file == null || !file.isFile) {
            Toast.makeText(this, R.string.downloaded_media_missing, Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, item.mimeType.ifBlank { "*/*" })
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(intent, getString(R.string.play_downloaded_media_chooser)))
        } catch (_: IllegalArgumentException) {
            // The file lives outside the configured FileProvider roots.
            Toast.makeText(this, R.string.downloaded_media_missing, Toast.LENGTH_SHORT).show()
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_media_player, Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareArticle() {
        val shareIntent = Intent(Intent.ACTION_SEND)
        shareIntent.type = "text/plain"
        shareIntent.putExtra(Intent.EXTRA_SUBJECT, articleTitle)
        shareIntent.putExtra(Intent.EXTRA_TEXT, "$articleTitle\n$articleLink")
        startActivity(Intent.createChooser(shareIntent, getString(R.string.share_article)))
    }

    private fun openInBrowser(url: String = articleLink) {
        if (readerDestroyed || isFinishing) return
        val safeUrl = HtmlSanitizer.validatedArticleUrl(url)
        if (safeUrl == null) {
            Toast.makeText(this, "This link cannot be opened safely.", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "No browser is available to open this link.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() {
        readerDestroyed = true
        // Lifecycle's automatic cancellation occurs in super; cancel before destroying the view.
        lifecycleScope.cancel()
        if (::webView.isInitialized) {
            webView.stopLoading()
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.destroy()
        }
        super.onDestroy()
    }

    private companion object {
        private val IMAGE_EXTENSIONS =
            listOf(".png", ".jpg", ".jpeg", ".gif", ".webp", ".bmp", ".svg", ".avif")

        // 16x16 neutral gray PNG shown in place of any image while offline.
        private const val OFFLINE_PLACEHOLDER_PNG_BASE64 =
            "iVBORw0KGgoAAAANSUhEUgAAABAAAAAQCAIAAACQkWg2AAAAFElEQVR4nGN4QCJgGNUwqmH4agAAP1ugH4pGJvwAAAAASUVORK5CYII="

        private val OFFLINE_PLACEHOLDER_PNG: ByteArray by lazy {
            Base64.decode(OFFLINE_PLACEHOLDER_PNG_BASE64, Base64.DEFAULT)
        }
    }
}
