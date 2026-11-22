package com.newsreader.ui

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.preference.*
import androidx.preference.PreferenceManager
import androidx.work.WorkManager
import com.bumptech.glide.Glide
import com.newsreader.NewsReaderApplication
import com.newsreader.NewsReaderGlideModule
import com.newsreader.R
import com.newsreader.data.prefs.SettingsRepository
import com.newsreader.work.CleanupWorker
import com.newsreader.work.DownloadWorker
import com.newsreader.work.SyncScheduler
import com.newsreader.service.NotificationService
import com.newsreader.service.OpmlManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class SettingsFragment : PreferenceFragmentCompat(), 
    SharedPreferences.OnSharedPreferenceChangeListener {
    
    private lateinit var repository: com.newsreader.data.repository.NewsRepository
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        setNotificationsEnabled(granted)
    }
    // Registered unconditionally and in a fixed order so a picker result still reaches its callback
    // after the activity is recreated while the picker is open.
    private val exportOpmlPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/xml")) { uri ->
        if (uri != null) exportOpmlTo(uri)
    }
    private val importOpmlPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importOpmlFrom(uri)
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        try {
            // Load preferences - defaults are already set in Application.onCreate()
            setPreferencesFromResource(R.xml.preferences, rootKey)
            
            repository = (requireActivity().application as NewsReaderApplication).repository
            
            setupPreferences()
        } catch (e: Exception) {
            android.util.Log.e("SettingsFragment", "Error loading preferences", e)
            Toast.makeText(
                requireContext(),
                getString(R.string.settings_load_error, e.message.orEmpty()),
                Toast.LENGTH_LONG
            ).show()
        }
    }
    
    override fun onResume() {
        super.onResume()
        preferenceScreen.sharedPreferences?.registerOnSharedPreferenceChangeListener(this)
        refreshNotificationState()
        updateDownloadUsage()
    }

    private fun setupPreferences() {
        findPreference<SwitchPreferenceCompat>("notifications_enabled")?.let { preference ->
            preference.isPersistent = false
            preference.setOnPreferenceChangeListener { _, value ->
                if (value == true && !hasNotificationPermission()) {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    setNotificationsEnabled(value as Boolean)
                }
                false
            }
        }
        findPreference<Preference>("notification_settings")?.setOnPreferenceClickListener {
            val ctx = requireContext()
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
            }
            startActivity(intent)
            true
        }

        // Set summary providers for ListPreferences to avoid null pointer exceptions
        findPreference<ListPreference>("update_interval")?.let { pref ->
            pref.summaryProvider = Preference.SummaryProvider<ListPreference> { preference ->
                try {
                    listPreferenceSummary(
                        preference.value,
                        preference.entries,
                        preference.entryValues,
                        getString(R.string.not_set)
                    )
                } catch (e: Exception) {
                    getString(R.string.not_set)
                }
            }
        }
        
        findPreference<ListPreference>("cache_keep_days")?.let { pref ->
            pref.summaryProvider = Preference.SummaryProvider<ListPreference> { preference ->
                try {
                    listPreferenceSummary(
                        preference.value,
                        preference.entries,
                        preference.entryValues,
                        getString(R.string.not_set)
                    )
                } catch (e: Exception) {
                    getString(R.string.not_set)
                }
            }
        }
        
        findPreference<ListPreference>("auto_cleanup_days")?.let { pref ->
            pref.summaryProvider = Preference.SummaryProvider<ListPreference> { preference ->
                try {
                    listPreferenceSummary(
                        preference.value,
                        preference.entries,
                        preference.entryValues,
                        getString(R.string.not_set)
                    )
                } catch (e: Exception) {
                    getString(R.string.not_set)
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

        // Stage 8: the size bound now configures Glide's LRU disk cache at start-up.
        findPreference<EditTextPreference>("image_cache_size")?.let { pref ->
            pref.summaryProvider = Preference.SummaryProvider<EditTextPreference> {
                getString(
                    R.string.image_cache_restart,
                    SettingsRepository(requireContext()).imageCacheSizeMb
                )
            }
            pref.setOnPreferenceChangeListener { _, newValue ->
                val megabytes = (newValue as? String)?.trim()?.toIntOrNull()
                val valid = megabytes != null &&
                    megabytes in SettingsRepository.MIN_IMAGE_CACHE_MB..SettingsRepository.MAX_IMAGE_CACHE_MB
                if (!valid) {
                    Toast.makeText(
                        requireContext(),
                        getString(
                            R.string.image_cache_invalid,
                            SettingsRepository.MIN_IMAGE_CACHE_MB,
                            SettingsRepository.MAX_IMAGE_CACHE_MB
                        ),
                        Toast.LENGTH_SHORT
                    ).show()
                }
                valid
            }
        }

        findPreference<Preference>("remove_downloads")?.setOnPreferenceClickListener {
            confirmRemoveDownloads()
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

    private fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun setNotificationsEnabled(enabled: Boolean) {
        preferenceManager.sharedPreferences?.edit()?.putBoolean("notifications_enabled", enabled)?.apply()
        refreshNotificationState()
    }

    private fun refreshNotificationState() {
        val ctx = requireContext()
        val preference = findPreference<SwitchPreferenceCompat>("notifications_enabled") ?: return
        val hasPermission = hasNotificationPermission()
        val systemEnabled = NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        val channelEnabled = NotificationService.isChannelEnabled(ctx)
        val appEnabled = SettingsRepository(ctx).notificationsEnabled
        preference.isChecked = appEnabled && hasPermission && systemEnabled && channelEnabled
        preference.summary = when {
            !hasPermission -> getString(R.string.notifications_permission_missing)
            !systemEnabled -> getString(R.string.notifications_system_disabled)
            !channelEnabled -> getString(R.string.notifications_channel_disabled)
            !appEnabled -> getString(R.string.notifications_app_disabled)
            else -> getString(R.string.pref_notifications_summary)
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
            
            val timeString = getString(R.string.scheduled_time_format, selectedHour, selectedMinute)
            findPreference<Preference>("scheduled_update_time")?.summary = timeString
        }, hour, minute, true).show()
    }

    private fun importOpml() {
        // Providers disagree on the MIME type they report for .opml, so accept anything and let the
        // parser decide whether the picked document is really OPML.
        importOpmlPicker.launch(arrayOf("*/*"))
    }

    private fun exportOpml() {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        exportOpmlPicker.launch("newsreader_export_$stamp.opml")
    }

    private fun exportOpmlTo(uri: Uri) {
        val ctx = requireContext()
        lifecycleScope.launch {
            try {
                val feeds = repository.getAllFeedsSync()
                val categories = repository.getAllCategoriesSync()
                OpmlManager.exportOpml(ctx, uri, feeds, categories)
                Toast.makeText(ctx, R.string.opml_exported, Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("SettingsFragment", "OPML export failed", e)
                Toast.makeText(ctx, R.string.opml_export_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun importOpmlFrom(uri: Uri) {
        val ctx = requireContext()
        lifecycleScope.launch {
            try {
                val result = OpmlManager.importOpml(ctx, uri, repository)
                Toast.makeText(
                    ctx,
                    OpmlManager.formatImportSummary(result),
                    Toast.LENGTH_LONG
                ).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("SettingsFragment", "OPML import failed", e)
                Toast.makeText(ctx, R.string.opml_import_failed, Toast.LENGTH_LONG).show()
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
                    Toast.makeText(ctx, R.string.cache_cleanup_disabled, Toast.LENGTH_SHORT).show()
                    return@launch
                }
                // Same entry point the daily CleanupWorker uses, so the button cannot keep a different set
                // of rows from what the automatic schedule would have kept.
                CleanupWorker.cleanupNow(repository, keepDays, settings.keepFavorites)
                Toast.makeText(ctx, R.string.cache_cleaned, Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                android.util.Log.e("SettingsFragment", "Error cleaning cache", e)
                Toast.makeText(
                    ctx,
                    getString(R.string.cache_clean_failed, e.message.orEmpty()),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    /** Shows the completed-download total the DownloadStore can account for, not a guess from files. */
    private fun updateDownloadUsage() {
        val ctx = context ?: return
        val app = ctx.applicationContext as? NewsReaderApplication ?: return
        val preference = findPreference<Preference>("downloads_usage") ?: return
        lifecycleScope.launch {
            try {
                val used = app.downloadStore.currentUsageBytes()
                preference.summary = getString(
                    R.string.downloads_usage_summary,
                    Formatter.formatShortFileSize(ctx, used)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                preference.summary = getString(R.string.unavailable)
            }
        }
    }

    private fun confirmRemoveDownloads() {
        val ctx = requireContext()
        AlertDialog.Builder(ctx)
            .setTitle(R.string.remove_downloads_confirm_title)
            .setMessage(R.string.remove_downloads_confirm_message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.remove_downloads) { _, _ -> performRemoveDownloads() }
            .show()
    }

    /**
     * Deletes only what Stage 8 owns: queued work, downloaded media, DownloadStore rows, and Glide's disk
     * and memory caches. Article rows, read/unread flags and favorites are deliberately not touched.
     */
    private fun performRemoveDownloads() {
        val ctx = context ?: return
        val app = ctx.applicationContext as? NewsReaderApplication ?: return
        lifecycleScope.launch {
            try {
                // Cancel first: a running fetch must not recreate a file after its row was deleted.
                WorkManager.getInstance(ctx.applicationContext)
                    .cancelAllWorkByTag(DownloadWorker.DOWNLOAD_WORK_TAG)
                val removed = app.downloadStore.removeAll()
                withContext(Dispatchers.IO) {
                    Glide.get(ctx.applicationContext).clearDiskCache()
                    deleteCacheDirectory(File(ctx.cacheDir, NewsReaderGlideModule.IMAGE_CACHE_DIRECTORY))
                    // Also drop any orphaned file the row sweep could not name, so "remove" really empties
                    // the directory rather than leaving stale media behind.
                    deleteCacheDirectory(app.downloadStore.storageDirectory)
                }
                // clearMemory must run on the main thread; withContext has returned by now.
                Glide.get(ctx.applicationContext).clearMemory()
                Toast.makeText(
                    ctx,
                    resources.getQuantityString(
                        R.plurals.remove_downloads_done,
                        removed,
                        removed
                    ),
                    Toast.LENGTH_SHORT
                ).show()
                updateDownloadUsage()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("SettingsFragment", "Remove downloads failed", e)
                Toast.makeText(ctx, R.string.remove_downloads_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun deleteCacheDirectory(directory: File) {
        directory.listFiles()?.forEach { child -> child.deleteRecursively() }
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        if (key == "image_cache_size") {
            // The stored value, not the dialog text, is what the next process will read.
            findPreference<Preference>("image_cache_size")?.notifyChanged()
            return
        }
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
            entryValues: Array<out CharSequence>?,
            notSet: CharSequence
        ): CharSequence {
            val index = entryValues?.indexOfLast { it == value } ?: -1
            return if (index >= 0 && entries != null && index < entries.size) entries[index] else notSet
        }
    }
}
