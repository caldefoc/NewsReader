package com.newsreader.ui

import android.content.SharedPreferences
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.preference.PreferenceManager
import com.newsreader.R

class SettingsActivity : AppCompatActivity() {
    
    private lateinit var prefs: SharedPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        // Apply dark mode BEFORE super.onCreate()
        prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val darkMode = prefs.getBoolean("dark_mode", false)
        android.util.Log.d("SettingsActivity", "onCreate - Dark mode from prefs: $darkMode")
        
        val nightMode = if (darkMode) {
            AppCompatDelegate.MODE_NIGHT_YES
        } else {
            AppCompatDelegate.MODE_NIGHT_NO
        }
        delegate.localNightMode = nightMode
        
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        applyEdgeToEdge(R.id.root, R.id.appBarLayout)
        
        setupToolbar()
        if (savedInstanceState == null) {
            setupPreferences()
        }
    }

    private fun setupToolbar() {
        val toolbar = findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    private fun setupPreferences() {
        supportFragmentManager.beginTransaction()
            .replace(R.id.settingsContainer, SettingsFragment())
            .commit()
    }
    
    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
