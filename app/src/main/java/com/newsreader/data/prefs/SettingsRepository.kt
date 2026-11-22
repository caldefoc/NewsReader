package com.newsreader.data.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager

/**
 * The one typed view over the default preference file. The Settings screen is the only writer, so every
 * consumer reads through here instead of opening a preference file of its own.
 */
class SettingsRepository(private val prefs: SharedPreferences) {

    constructor(context: Context) : this(PreferenceManager.getDefaultSharedPreferences(context))

    val updateIntervalMillis: Long
        get() = (prefs.getString(KEY_UPDATE_INTERVAL, DEFAULT_INTERVAL_TEXT) ?: DEFAULT_INTERVAL_TEXT)
            .toLongOrNull()?.coerceAtLeast(MIN_INTERVAL_MILLIS) ?: DEFAULT_INTERVAL_MILLIS

    val autoUpdateEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_UPDATE, true)

    val updateOnStart: Boolean
        get() = prefs.getBoolean(KEY_UPDATE_ON_START, true)

    val wifiOnly: Boolean
        get() = prefs.getBoolean(KEY_WIFI_ONLY, false)

    val notificationsEnabled: Boolean
        get() = prefs.getBoolean(KEY_NOTIFICATIONS_ENABLED, true)

    val darkMode: Boolean
        get() = prefs.getBoolean(KEY_DARK_MODE, false)

    val keepFavorites: Boolean
        get() = prefs.getBoolean(KEY_KEEP_FAVORITES, true)

    /**
     * Upper bound for the app-owned image cache, in megabytes. Read once when Glide starts, so a change
     * applies on the next process start; the Settings summary says so rather than implying live resize.
     */
    val imageCacheSizeMb: Int
        get() = (prefs.getString(KEY_IMAGE_CACHE_SIZE, DEFAULT_IMAGE_CACHE_SIZE_TEXT)
            ?: DEFAULT_IMAGE_CACHE_SIZE_TEXT)
            .trim()
            .toIntOrNull()
            ?.coerceIn(MIN_IMAGE_CACHE_MB, MAX_IMAGE_CACHE_MB)
            ?: DEFAULT_IMAGE_CACHE_MB

    val scheduledHour: Int
        get() = prefs.getInt(KEY_SCHEDULED_HOUR, 0)

    val scheduledMinute: Int
        get() = prefs.getInt(KEY_SCHEDULED_MINUTE, 0)

    /**
     * Whether the user has actually picked a scheduled time. Neither key is declared in
     * `preferences.xml`, so `setDefaultValues` never writes them and their presence is the only signal
     * that distinguishes "scheduled for 00:00" from "never configured".
     */
    val scheduledTimeSet: Boolean
        get() = prefs.contains(KEY_SCHEDULED_HOUR) || prefs.contains(KEY_SCHEDULED_MINUTE)

    /** True once the one-time legacy WorkManager cleanup has run on this install. */
    val isWorkScheduleReconciled: Boolean
        get() = prefs.getBoolean(KEY_WORK_RECONCILED_V2, false)

    fun markWorkScheduleReconciled() {
        prefs.edit().putBoolean(KEY_WORK_RECONCILED_V2, true).apply()
    }

    /** Null is the "Never" entry: read articles are kept instead of aged out. */
    val cacheKeepDays: Int?
        get() = keepDaysOrNull(KEY_CACHE_KEEP_DAYS, DEFAULT_CACHE_KEEP_DAYS_TEXT)

    val autoCleanupDays: Int?
        get() = keepDaysOrNull(KEY_AUTO_CLEANUP_DAYS, DEFAULT_AUTO_CLEANUP_DAYS_TEXT)

    private fun keepDaysOrNull(key: String, defaultText: String): Int? {
        val stored = prefs.getString(key, defaultText) ?: defaultText
        if (stored == NEVER) return null
        return stored.toIntOrNull() ?: defaultText.toIntOrNull()
    }

    companion object {
        private const val KEY_DARK_MODE = "dark_mode"
        private const val KEY_UPDATE_INTERVAL = "update_interval"
        private const val KEY_UPDATE_ON_START = "update_on_start"
        private const val KEY_AUTO_UPDATE = "auto_update"
        private const val KEY_SCHEDULED_HOUR = "scheduled_hour"
        private const val KEY_SCHEDULED_MINUTE = "scheduled_minute"
        private const val KEY_WIFI_ONLY = "wifi_only"
        private const val KEY_NOTIFICATIONS_ENABLED = "notifications_enabled"
        private const val KEY_CACHE_KEEP_DAYS = "cache_keep_days"
        private const val KEY_AUTO_CLEANUP_DAYS = "auto_cleanup_days"
        private const val KEY_KEEP_FAVORITES = "keep_favorites"
        private const val KEY_IMAGE_CACHE_SIZE = "image_cache_size"

        private const val DEFAULT_INTERVAL_TEXT = "3600000"
        private const val DEFAULT_INTERVAL_MILLIS = 3_600_000L
        private const val MIN_INTERVAL_MILLIS = 15 * 60 * 1000L
        private const val DEFAULT_CACHE_KEEP_DAYS_TEXT = "7"
        private const val DEFAULT_AUTO_CLEANUP_DAYS_TEXT = "never"
        private const val NEVER = "never"

        /** Bounds chosen so a typo cannot disable the cache or reserve the whole device. */
        const val MIN_IMAGE_CACHE_MB = 10
        const val MAX_IMAGE_CACHE_MB = 1_000

        private const val DEFAULT_IMAGE_CACHE_SIZE_TEXT = "100"
        private const val DEFAULT_IMAGE_CACHE_MB = 100

        private const val KEY_LEGACY_MIGRATED = "legacy_settings_migrated"
        private const val KEY_WORK_RECONCILED_V2 = "work_reconciled_v2"
        private val LEGACY_BOOLEAN_KEYS = setOf(KEY_WIFI_ONLY, KEY_NOTIFICATIONS_ENABLED, KEY_AUTO_UPDATE)

        fun migrateLegacy(context: Context) {
            val defaults = PreferenceManager.getDefaultSharedPreferences(context)
            if (defaults.getBoolean(KEY_LEGACY_MIGRATED, false)) return
            migrateFrom(defaults, context.getSharedPreferences("settings", Context.MODE_PRIVATE))
        }

        /**
         * Copies the values an older build wrote to the `settings` file. The destination key is only
         * touched when it is still absent, and each value is converted from the runtime type it has in
         * the legacy file: the interval was stored as a Long there and has to arrive as the String the
         * ListPreference owns.
         */
        fun migrateFrom(defaults: SharedPreferences, legacy: SharedPreferences) {
            if (defaults.getBoolean(KEY_LEGACY_MIGRATED, false)) return
            val editor = defaults.edit()
            for ((key, value) in legacy.all) {
                if (defaults.contains(key)) continue
                when {
                    key == KEY_UPDATE_INTERVAL && value is Number -> editor.putString(key, value.toString())
                    key == KEY_UPDATE_INTERVAL && value is String -> editor.putString(key, value)
                    key in LEGACY_BOOLEAN_KEYS && value is Boolean -> editor.putBoolean(key, value)
                }
            }
            editor.putBoolean(KEY_LEGACY_MIGRATED, true).apply()
        }
    }
}
