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
        
        findViewById<TextView>(R.id.titleText).text = getString(R.string.about_product_name)
        findViewById<TextView>(R.id.versionText).text =
            getString(R.string.about_version, BuildConfig.VERSION_NAME)
        findViewById<TextView>(R.id.aboutText).text = getString(R.string.about_body)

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
        supportActionBar?.title = getString(R.string.about_title)
    }
    
    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
