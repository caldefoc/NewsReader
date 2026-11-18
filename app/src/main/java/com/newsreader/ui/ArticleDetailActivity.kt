package com.newsreader.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.service.RssParser
import kotlinx.coroutines.launch

class ArticleDetailActivity : AppCompatActivity() {
    private lateinit var repository: com.newsreader.data.repository.NewsRepository
    private var articleId: Long = -1
    private var articleLink: String = ""
    private var articleTitle: String = ""
    private var isFavorite: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_article_detail)
        
        repository = (application as NewsReaderApplication).repository
        articleId = intent.getLongExtra("article_id", -1)
        
        setupToolbar()
        setupShareFab()
        loadArticle(markRead = savedInstanceState == null)
    }
    
    private fun setupShareFab() {
        findViewById<com.google.android.material.floatingactionbutton.FloatingActionButton>(R.id.fabShare)
            .setOnClickListener {
                shareArticle()
            }
    }

    private fun setupToolbar() {
        val toolbar = findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    private fun loadArticle(markRead: Boolean) {
        lifecycleScope.launch {
            val article = repository.getArticleById(articleId)
            article?.let {
                if (markRead) repository.updateReadStatus(it.id, true)
                articleTitle = it.title
                articleLink = it.link
                isFavorite = it.isFavorite
                supportActionBar?.title = it.title
                invalidateOptionsMenu() // Update menu icons
                
                findViewById<android.widget.TextView>(R.id.articleTitle).text = it.title
                
                val feed = repository.getFeedById(it.feedId)
                findViewById<android.widget.TextView>(R.id.articleSource).text = feed?.getEffectiveDisplayName() ?: "Unknown"
                findViewById<android.widget.TextView>(R.id.articleDate).text = formatDate(it.pubDate)
                
                val webView = findViewById<android.webkit.WebView>(R.id.articleWebView)
                webView.settings.javaScriptEnabled = true
                webView.settings.loadWithOverviewMode = true
                webView.settings.useWideViewPort = true
                webView.webViewClient = WebViewClient()
                
                // Load content
                val content = if (it.content.isNotEmpty()) {
                    wrapHtml(it.title, it.content)
                } else if (it.description.isNotEmpty()) {
                    wrapHtml(it.title, it.description)
                } else {
                    // Fetch full content if needed
                    val feedForContent = repository.getFeedById(it.feedId)
                    if (feedForContent?.retrieveFullText == true && it.link.isNotEmpty()) {
                        val fullContent = RssParser().fetchFullContent(it.link)
                        if (fullContent.isNotEmpty()) {
                            repository.updateContent(it.id, fullContent)
                            wrapHtml(it.title, fullContent)
                        } else {
                            wrapHtml(it.title, it.description)
                        }
                    } else {
                        wrapHtml(it.title, it.description)
                    }
                }
                
                webView.loadDataWithBaseURL(null, content, "text/html", "UTF-8", null)
            }
        }
    }

    private fun wrapHtml(title: String, content: String): String {
        // Check if dark mode is enabled
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        val darkMode = prefs.getBoolean("dark_mode", false)
        
        val backgroundColor = if (darkMode) "#121212" else "#FFFFFF"
        val textColor = if (darkMode) "#FFFFFF" else "#000000"
        val linkColor = if (darkMode) "#BB86FC" else "#6200EE"
        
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
                    img { max-width: 100%; height: auto; }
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

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.article_detail_menu, menu)
        // Update favorite icon based on current state
        menu.findItem(R.id.menu_favorite)?.setIcon(
            if (isFavorite) android.R.drawable.btn_star_big_on
            else android.R.drawable.btn_star_big_off
        )
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                finish()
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
                    val article = repository.getArticleById(articleId)
                    article?.let {
                        val newStatus = !it.isFavorite
                        repository.updateFavoriteStatus(articleId, newStatus)
                        isFavorite = newStatus
                        invalidateOptionsMenu() // Update star icon
                        
                        // Show toast feedback
                        val message = if (newStatus) "Added to favorites" else "Removed from favorites"
                        android.widget.Toast.makeText(this@ArticleDetailActivity, message, android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun shareArticle() {
        val shareIntent = Intent(Intent.ACTION_SEND)
        shareIntent.type = "text/plain"
        shareIntent.putExtra(Intent.EXTRA_SUBJECT, articleTitle)
        shareIntent.putExtra(Intent.EXTRA_TEXT, "$articleTitle\n$articleLink")
        startActivity(Intent.createChooser(shareIntent, getString(R.string.share_article)))
    }

    private fun openInBrowser() {
        if (articleLink.isNotEmpty()) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(articleLink))
            startActivity(intent)
        }
    }
}
