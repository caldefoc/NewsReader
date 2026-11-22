package com.newsreader.data.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.ui.SettingsFragment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Every setting is stored by the Settings screen in the default preference file, so the repository is
 * exercised against that same real file rather than against a mocked preference surface: the values
 * under test are exactly the ones a user's `SharedPreferences` XML would hold.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class)
class SettingsRepositoryTest {

    private lateinit var application: NewsReaderApplication
    private lateinit var defaults: SharedPreferences
    private lateinit var repository: SettingsRepository

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        defaults = PreferenceManager.getDefaultSharedPreferences(application)
        defaults.edit().clear().apply()
        repository = SettingsRepository(defaults)
    }

    @Test
    fun everyValueWrittenToTheDefaultFileIsObserved() {
        defaults.edit()
            .putString("update_interval", "7200000")
            .putBoolean("auto_update", false)
            .putBoolean("update_on_start", false)
            .putBoolean("wifi_only", true)
            .putBoolean("notifications_enabled", false)
            .putBoolean("dark_mode", true)
            .putBoolean("keep_favorites", false)
            .putInt("scheduled_hour", 7)
            .putInt("scheduled_minute", 45)
            .putString("cache_keep_days", "14")
            .putString("auto_cleanup_days", "3")
            .apply()

        assertEquals(7_200_000L, repository.updateIntervalMillis)
        assertFalse(repository.autoUpdateEnabled)
        assertFalse(repository.updateOnStart)
        assertTrue(repository.wifiOnly)
        assertFalse(repository.notificationsEnabled)
        assertTrue(repository.darkMode)
        assertFalse(repository.keepFavorites)
        assertEquals(7, repository.scheduledHour)
        assertEquals(45, repository.scheduledMinute)
        assertEquals(14, repository.cacheKeepDays)
        assertEquals(3, repository.autoCleanupDays)
    }

    @Test
    fun absentKeysFallBackToThePreferenceDefaults() {
        assertFalse(repository.darkMode)
        assertFalse(repository.wifiOnly)
        assertTrue(repository.autoUpdateEnabled)
        assertTrue(repository.updateOnStart)
        assertTrue(repository.notificationsEnabled)
        assertTrue(repository.keepFavorites)
        assertEquals(3_600_000L, repository.updateIntervalMillis)
        assertEquals(7, repository.cacheKeepDays)
        assertNull(repository.autoCleanupDays)
    }

    @Test
    fun imageCacheSizeIsBoundedAndFallsBackToTheDefault() {
        assertEquals(100, repository.imageCacheSizeMb)

        defaults.edit().putString("image_cache_size", "1").apply()
        assertEquals(SettingsRepository.MIN_IMAGE_CACHE_MB, repository.imageCacheSizeMb)

        defaults.edit().putString("image_cache_size", "99999").apply()
        assertEquals(SettingsRepository.MAX_IMAGE_CACHE_MB, repository.imageCacheSizeMb)

        defaults.edit().putString("image_cache_size", "not a number").apply()
        assertEquals(100, repository.imageCacheSizeMb)

        defaults.edit().putString("image_cache_size", "250").apply()
        assertEquals(250, repository.imageCacheSizeMb)
    }

    @Test
    fun intervalBelowThePeriodicFloorIsClampedToFifteenMinutes() {
        defaults.edit().putString("update_interval", "60000").apply()

        assertEquals(900_000L, repository.updateIntervalMillis)
    }

    @Test
    fun unparseableIntervalFallsBackToOneHour() {
        defaults.edit().putString("update_interval", "abc").apply()

        assertEquals(3_600_000L, repository.updateIntervalMillis)
    }

    @Test
    fun keepDaysNeverIsReportedAsNoDeadlineInsteadOfThrowing() {
        defaults.edit()
            .putString("cache_keep_days", "never")
            .putString("auto_cleanup_days", "never")
            .apply()

        assertNull(repository.cacheKeepDays)
        assertNull(repository.autoCleanupDays)
    }

    @Test
    fun repositoryBuiltFromAContextReadsTheDefaultFile() {
        defaults.edit().putBoolean("wifi_only", true).apply()

        assertTrue(SettingsRepository(application).wifiOnly)
    }

    @Test
    fun legacyValuesLandInTheDefaultFileWithTheirDestinationTypes() {
        val legacy = emptyPrefs("probe_legacy")
        legacy.edit()
            .putBoolean("wifi_only", true)
            .putBoolean("notifications_enabled", false)
            .putBoolean("auto_update", false)
            .putLong("update_interval", 7_200_000L)
            .apply()
        val migratedDefaults = emptyPrefs("probe_defaults")

        SettingsRepository.migrateFrom(migratedDefaults, legacy)

        assertEquals("7200000", migratedDefaults.all["update_interval"])
        assertEquals(true, migratedDefaults.all["wifi_only"])
        assertEquals(false, migratedDefaults.all["notifications_enabled"])
        assertEquals(false, migratedDefaults.all["auto_update"])
        assertEquals(7_200_000L, SettingsRepository(migratedDefaults).updateIntervalMillis)
        assertTrue(migratedDefaults.getBoolean("legacy_settings_migrated", false))
    }

    @Test
    fun migrationKeepsValuesTheDefaultFileAlreadyHolds() {
        val legacy = emptyPrefs("probe_legacy").also {
            it.edit().putBoolean("wifi_only", true).putLong("update_interval", 7_200_000L).apply()
        }
        val migratedDefaults = emptyPrefs("probe_defaults").also {
            it.edit().putBoolean("wifi_only", false).putString("update_interval", "900000").apply()
        }

        SettingsRepository.migrateFrom(migratedDefaults, legacy)

        assertEquals(false, migratedDefaults.all["wifi_only"])
        assertEquals("900000", migratedDefaults.all["update_interval"])
    }

    @Test
    fun migrationRunsOnceAndNeverRewritesAfterwards() {
        val legacy = emptyPrefs("probe_legacy")
        legacy.edit().putBoolean("wifi_only", true).apply()
        val migratedDefaults = emptyPrefs("probe_defaults")

        SettingsRepository.migrateFrom(migratedDefaults, legacy)
        legacy.edit().putBoolean("wifi_only", false).putBoolean("auto_update", false).apply()
        SettingsRepository.migrateFrom(migratedDefaults, legacy)

        assertTrue(migratedDefaults.getBoolean("wifi_only", false))
        assertFalse("auto_update must not be re-copied after the flag is set",
            migratedDefaults.contains("auto_update"))
    }

    @Test
    fun migrationIgnoresKeysTheDefaultFileNeverStores() {
        val legacy = emptyPrefs("probe_legacy")
        legacy.edit().putInt("image_cache_size", 250).putString("some_old_key", "x").apply()
        val migratedDefaults = emptyPrefs("probe_defaults")

        SettingsRepository.migrateFrom(migratedDefaults, legacy)

        assertFalse(migratedDefaults.contains("image_cache_size"))
        assertFalse(migratedDefaults.contains("some_old_key"))
    }

    @Test
    fun migrateLegacyReadsTheRealLegacyFile() {
        val legacy = application.getSharedPreferences("settings", Context.MODE_PRIVATE)
        legacy.edit().clear().apply()
        legacy.edit().putLong("update_interval", 43_200_000L).apply()
        defaults.edit().clear().apply()

        SettingsRepository.migrateLegacy(application)

        assertEquals("43200000", PreferenceManager.getDefaultSharedPreferences(application).all["update_interval"])
        assertEquals(43_200_000L, SettingsRepository(application).updateIntervalMillis)
    }

    @Test
    fun everyListPreferenceDefaultRendersItsEntryLabel() {
        // readAgain is the only way to make androidx re-write the resource defaults inside one test
        // process, which is exactly what a first install gets from Application.onCreate.
        PreferenceManager.setDefaultValues(application, R.xml.preferences, true)
        val stamped = PreferenceManager.getDefaultSharedPreferences(application)

        listPreferences.forEach { preference ->
            val stored = stamped.getString(preference.key, null)

            assertNotNull("${preference.key} needs a default in the file", stored)
            assertEquals(preference.xmlDefault, stored)
            val summary = SettingsFragment.listPreferenceSummary(
                stored, preference.entries, preference.entryValues, "Not set"
            )
            assertNotEquals("${preference.key} summary", "Not set", summary.toString())
            assertEquals(preference.labelOf(preference.xmlDefault), summary.toString())
        }

        assertEquals(3_600_000L, SettingsRepository(stamped).updateIntervalMillis)
        assertEquals(7, SettingsRepository(stamped).cacheKeepDays)
        assertNull(SettingsRepository(stamped).autoCleanupDays)
    }

    @Test
    fun theEntryLabelsUnderTestAreTheShippedResources() {
        listPreferences.forEach { preference ->
            val shipped = application.resources.getStringArray(preference.entriesRes).toList()
            assertEquals("${preference.key} entries", shipped, preference.entries.map { it.toString() })
        }
    }

    @Test
    fun aValueMissingFromEntryValuesReportsNotSet() {
        val preference = listPreferences.first()

        assertEquals(
            "Not set",
            SettingsFragment.listPreferenceSummary(
                "12345", preference.entries, preference.entryValues, "Not set"
            ).toString()
        )
        assertEquals(
            "Not set",
            SettingsFragment.listPreferenceSummary(
                null, preference.entries, preference.entryValues, "Not set"
            ).toString()
        )
    }

    private fun emptyPrefs(name: String): SharedPreferences =
        application.getSharedPreferences(name, Context.MODE_PRIVATE).also { it.edit().clear().apply() }

    private class ListPreferenceFixture(
        val key: String,
        val entriesRes: Int,
        val xmlDefault: String,
        val entries: Array<CharSequence>,
        val entryValues: Array<CharSequence>
    ) {
        fun labelOf(value: String): String = entries[entryValues.indexOf(value)].toString()
    }

    private val cacheEntries = arrayOf<CharSequence>("1 day", "3 days", "1 week", "2 weeks", "4 weeks", "Never")
    private val cacheValues = arrayOf<CharSequence>("1", "3", "7", "14", "28", "never")

    private val listPreferences = listOf(
        ListPreferenceFixture(
            "update_interval",
            R.array.update_intervals,
            "3600000",
            arrayOf<CharSequence>(
                "15 minutes", "30 minutes", "1 hour", "2 hours", "4 hours", "12 hours", "24 hours"
            ),
            arrayOf<CharSequence>("900000", "1800000", "3600000", "7200000", "14400000", "43200000", "86400000")
        ),
        ListPreferenceFixture(
            "cache_keep_days", R.array.cache_keep_options, "7", cacheEntries, cacheValues
        ),
        ListPreferenceFixture(
            "auto_cleanup_days", R.array.cache_keep_options, "never", cacheEntries, cacheValues
        )
    )
}
