package com.newsreader.ui

import android.content.SharedPreferences
import androidx.preference.ListPreference
import androidx.preference.PreferenceManager
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What the Settings screen actually *shows* for each list preference.
 *
 * This is the test the Stage 3 audit was missing. It asserted the summary through
 * `SettingsRepositoryTest.listPreferenceSummary` — a pure helper fed a hand-written table of values —
 * and passed, while the real screen rendered "Not set" for `update_interval` and `cache_keep_days`. The
 * cause was in `arrays.xml`: a plain `<array>` made numeric items `TYPE_INT_DEC`, which the text API
 * `ListPreference` uses cannot read, so `entryValues` came back as nulls. Only "Never", being text,
 * worked.
 *
 * Asserting through the fragment is the point: it resolves `entries`/`entryValues` from the shipped
 * resources exactly as the dialog does, so it cannot pass on a table the test made up.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class)
class SettingsSummaryTest {

    private lateinit var prefs: SharedPreferences

    @Before
    fun setUp() {
        val application = ApplicationProvider.getApplicationContext<NewsReaderApplication>()
        prefs = PreferenceManager.getDefaultSharedPreferences(application)
        prefs.edit().clear()
            .putString("update_interval", "7200000")
            .putString("cache_keep_days", "14")
            .putString("auto_cleanup_days", "3")
            .apply()
    }

    @Test
    fun everyListPreferenceShowsItsStoredValueInsteadOfNotSet() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val fragment = activity.supportFragmentManager
                    .findFragmentById(R.id.settingsContainer) as SettingsFragment

                assertRenders(fragment, "update_interval", "2 hours")
                assertRenders(fragment, "cache_keep_days", "2 weeks")
                assertRenders(fragment, "auto_cleanup_days", "3 days")
            }
        }
    }

    /**
     * The dialog stores `entryValues[index]` when the user picks a row. If those values are null the
     * pick cannot persist at all, which is the same defect seen from the writing side rather than the
     * reading side.
     */
    @Test
    fun theValuesBehindEveryEntryAreRealStrings() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val fragment = activity.supportFragmentManager
                    .findFragmentById(R.id.settingsContainer) as SettingsFragment

                listPrefs.forEach { key ->
                    val preference = fragment.findPreference<ListPreference>(key)!!
                    val values = preference.entryValues
                    val entries = preference.entries
                    assertEquals("$key entry/entryValues count", entries.size, values.size)
                    values.forEachIndexed { index, value ->
                        assertNotNull(
                            "$key[$index] must be a readable value, not null: was ${entries[index]}",
                            value
                        )
                    }
                    assertEquals(
                        "$key: every entry value must resolve",
                        values.size,
                        values.count { it != null }
                    )
                }
            }
        }
    }

    private fun assertRenders(fragment: SettingsFragment, key: String, expected: String) {
        val preference = fragment.findPreference<ListPreference>(key)!!
        assertEquals(
            "$key: value='${preference.value}' stored='${prefs.getString(key, null)}'" +
                " entryValues=${preference.entryValues?.joinToString("|")}" +
                " — rendered summary:",
            expected,
            preference.summary?.toString()
        )
    }

    private companion object {
        val listPrefs = listOf("update_interval", "cache_keep_days", "auto_cleanup_days")
    }
}
