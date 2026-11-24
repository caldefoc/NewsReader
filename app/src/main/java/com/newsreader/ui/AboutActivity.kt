package com.newsreader.ui

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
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
            NewsReader is a private RSS and Atom feed reader for Android.

            Features:
            • Read feeds from sources you add
            • Organize feeds into categories
            • Mark articles read or unread and keep favorites
            • Offline reading for articles you choose to download, with a bounded image cache and a clear placeholder when a picture is not available
            • Dark mode support
            • OPML import and export through the system file picker
            • Background updates with local notifications

            What is new in 1.0:
            • Safer article rendering: scripts are removed and links open in your browser
            • Reliable background sync that follows your update and network settings
            • Android 16 (API 36) target with edge-to-edge screens

            NewsReader has no accounts, ads, analytics, or developer-operated server.

            © 2026 CaldeFoc
        """.trimIndent()

        findViewById<View>(R.id.privacyPolicyButton).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(R.string.privacy_policy_button)
                .setMessage(R.string.privacy_policy_body)
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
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
