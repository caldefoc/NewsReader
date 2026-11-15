package com.newsreader.ui

import android.app.TimePickerDialog
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.lifecycleScope
import androidx.preference.*
import androidx.preference.PreferenceManager
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.prefs.SettingsRepository
import com.newsreader.work.CleanupWorker
import com.newsreader.work.SyncScheduler
import com.newsreader.service.OpmlManager
import kotlinx.coroutines.launch
import java.util.Calendar

class SettingsFragment : PreferenceFragmentCompat(), 
    SharedPreferences.OnSharedPreferenceChangeListener {
    
    private lateinit var repository: com.newsreader.data.repository.NewsRepository

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        try {
            // Load preferences - defaults are already set in Application.onCreate()
            setPreferencesFromResource(R.xml.preferences, rootKey)
            
            repository = (requireActivity().application as NewsReaderApplication).repository
            
            setupPreferences()
        } catch (e: Exception) {
            android.util.Log.e("SettingsFragment", "Error loading preferences", e)
            Toast.makeText(requireContext(), "Error loading settings: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
    
    override fun onResume() {
        super.onResume()
        preferenceScreen.sharedPreferences?.registerOnSharedPreferenceChangeListener(this)
    }

    private fun setupPreferences() {
        // Set summary providers for ListPreferences to avoid null pointer exceptions
        findPreference<ListPreference>("update_interval")?.let { pref ->
            pref.summaryProvider = Preference.SummaryProvider<ListPreference> { preference ->
                try {
                    listPreferenceSummary(preference.value, preference.entries, preference.entryValues)
                } catch (e: Exception) {
                    NOT_SET_SUMMARY
                }
            }
        }
        
        findPreference<ListPreference>("cache_keep_days")?.let { pref ->
            pref.summaryProvider = Preference.SummaryProvider<ListPreference> { preference ->
                try {
                    listPreferenceSummary(preference.value, preference.entries, preference.entryValues)
                } catch (e: Exception) {
                    NOT_SET_SUMMARY
                }
            }
        }
        
        findPreference<ListPreference>("auto_cleanup_days")?.let { pref ->
            pref.summaryProvider = Preference.SummaryProvider<ListPreference> { preference ->
                try {
                    listPreferenceSummary(preference.value, preference.entries, preference.entryValues)
                } catch (e: Exception) {
                    NOT_SET_SUMMARY
                }
            }
        }
        
        // Theme preference
        findPreference<SwitchPreferenceCompat>("dark_mode")?.setOnPreferenceChangeListener { _, newValue ->
            val darkMode = newValue as Boolean
            
            android.util.Log.d("SettingsFragment", "Dark mode toggled to: $darkMode")
            
            // Apply theme immediately
            val nightMode = if (darkMode) {
                AppCompatDelegate.MODE_NIGHT_YES
            } else {
                AppCompatDelegate.MODE_NIGHT_NO
            }
            AppCompatDelegate.setDefaultNightMode(nightMode)
            
            // Force immediate recreation without delay
            try {
                // Recreate all activities in the stack
                requireActivity().recreate()
            } catch (e: Exception) {
                android.util.Log.e("SettingsFragment", "Error recreating activity", e)
            }
            
            true
        }
        
        // Scheduled update time
        findPreference<Preference>("scheduled_update_time")?.setOnPreferenceClickListener {
            showTimePicker()
            true
        }
        
        // Import OPML
        findPreference<Preference>("import_opml")?.setOnPreferenceClickListener {
            importOpml()
            true
        }
        
        // Export OPML
        findPreference<Preference>("export_opml")?.setOnPreferenceClickListener {
            exportOpml()
            true
        }
        
        // Clean cache
        findPreference<Preference>("clean_cache")?.setOnPreferenceClickListener {
            cleanCache()
            true
        }
        
        // Manage feeds - launch dedicated screen
        findPreference<Preference>("manage_feeds")?.setOnPreferenceClickListener {
            startActivity(Intent(requireContext(), ManageFeedsActivity::class.java))
            true
        }
        
        // Manage categories - launch dedicated screen
        findPreference<Preference>("manage_categories")?.setOnPreferenceClickListener {
            startActivity(Intent(requireContext(), ManageCategoriesActivity::class.java))
            true
        }
    }

    private fun showTimePicker() {
        val calendar = Calendar.getInstance()
        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        val minute = calendar.get(Calendar.MINUTE)
        val ctx = requireContext()
        
        TimePickerDialog(ctx, { _, selectedHour, selectedMinute ->
            val prefs = PreferenceManager.getDefaultSharedPreferences(requireContext())
            prefs.edit().putInt("scheduled_hour", selectedHour)
                .putInt("scheduled_minute", selectedMinute)
                .apply()
            
            val timeString = String.format("%02d:%02d", selectedHour, selectedMinute)
            findPreference<Preference>("scheduled_update_time")?.summary = timeString
        }, hour, minute, true).show()
    }

    private fun importOpml() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        startActivityForResult(Intent.createChooser(intent, "Select OPML file"), 100)
    }

    private fun exportOpml() {
        val ctx = requireContext()
        lifecycleScope.launch {
            try {
                val feeds = repository.getAllFeedsSync()
                val categories = repository.getAllCategoriesSync()
                val filePath = OpmlManager.exportOpml(feeds, categories)
                if (filePath != null) {
                    Toast.makeText(ctx, "OPML exported to Downloads folder\n$filePath", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(ctx, "Failed to export OPML", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                android.util.Log.e("SettingsFragment", "Error exporting OPML", e)
                Toast.makeText(ctx, "Failed to export OPML: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun cleanCache() {
        val ctx = requireContext()
        lifecycleScope.launch {
            try {
                val settings = SettingsRepository(ctx)
                val keepDays = settings.cacheKeepDays
                if (keepDays == null) {
                    Toast.makeText(ctx, "Cache cleanup is disabled (Keep Read Items = Never)", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                // Same entry point the daily CleanupWorker uses, so the button cannot keep a different set
                // of rows from what the automatic schedule would have kept.
                CleanupWorker.cleanupNow(repository, keepDays, settings.keepFavorites)
                Toast.makeText(ctx, "Cache cleaned", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                android.util.Log.e("SettingsFragment", "Error cleaning cache", e)
                Toast.makeText(ctx, "Error cleaning cache: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 100 && data != null) {
            val ctx = requireContext()
            val uri = data.data
            if (uri == null) {
                Toast.makeText(ctx, "No OPML file selected", Toast.LENGTH_SHORT).show()
                return
            }
            lifecycleScope.launch {
                try {
                    val result = OpmlManager.importOpml(ctx, uri, repository)
                    Toast.makeText(
                        ctx,
                        OpmlManager.formatImportSummary(result),
                        Toast.LENGTH_LONG
                    ).show()
                } catch (e: Exception) {
                    android.util.Log.e("SettingsFragment", "Error importing OPML", e)
                    Toast.makeText(ctx, "Failed to import OPML: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        // The switches on this screen are the schedule's input. Without this the interval a user picks
        // would only take effect at the next reboot, because nothing else re-reads it.
        if (key !in SCHEDULING_KEYS) return
        val ctx = context ?: return
        SyncScheduler(ctx.applicationContext, SettingsRepository(ctx)).reconcile()
    }

    override fun onPause() {
        super.onPause()
        preferenceScreen.sharedPreferences?.unregisterOnSharedPreferenceChangeListener(this)
    }

    companion object {
        private const val NOT_SET_SUMMARY = "Not set"

        /** Preferences that change what background work should exist, and so require a reconcile. */
        private val SCHEDULING_KEYS = setOf(
            "auto_update",
            "update_interval",
            "wifi_only",
            "scheduled_hour",
            "scheduled_minute",
            // Auto Cleanup now owns a real daily worker, so switching it to or off Never has to reach
            // the schedule immediately instead of waiting for the next launch or reboot.
            "auto_cleanup_days"
        )

        /**
         * Mirrors ListPreference.findIndexOfValue, which compares the stored value against the entry
         * values from the last one backwards, so the summary stays what the dialog would tick.
         */
        internal fun listPreferenceSummary(
            value: String?,
            entries: Array<out CharSequence>?,
            entryValues: Array<out CharSequence>?
        ): CharSequence {
            val index = entryValues?.indexOfLast { it == value } ?: -1
            return if (index >= 0 && entries != null && index < entries.size) entries[index] else NOT_SET_SUMMARY
        }
    }
}
