package com.newsreader.ui

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.newsreader.BuildConfig
import com.newsreader.R

class AboutActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_about)
        applyEdgeToEdge(R.id.root, R.id.appBarLayout)
        
        setupToolbar()
        
        findViewById<TextView>(R.id.titleText).text = "NewsReader"
        findViewById<TextView>(R.id.versionText).text = "Version ${BuildConfig.VERSION_NAME}"
        findViewById<TextView>(R.id.aboutText).text = """
            NewsReader is a simple and efficient RSS feed reader for Android.
            
            Features:
            • Read RSS feeds from multiple sources
            • Organize feeds into categories
            • Mark articles as read/unread
            • Favorite articles for later
            • Dark mode support
            • OPML import/export
            
            © 2026 CaldeFoc
        """.trimIndent()
    }
    
    private fun setupToolbar() {
        val toolbar = findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "About"
    }
    
    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
