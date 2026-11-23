package com.newsreader.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.widget.NestedScrollView
import androidx.preference.Preference
import androidx.test.core.app.ActivityScenario
import com.google.android.material.appbar.AppBarLayout
import com.newsreader.BuildConfig
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.model.Article
import com.newsreader.ui.adapter.ArticleAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class)
class ReleaseReadinessLayoutTest {

    @Test
    fun aboutVersionIsDerivedFromBuildConfig() {
        ActivityScenario.launch(AboutActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertEquals(
                    "Version ${BuildConfig.VERSION_NAME}",
                    activity.findViewById<TextView>(R.id.versionText).text.toString()
                )
            }
        }

        val source = File(ABOUT_ACTIVITY_SOURCE).readText()
        assertTrue(
            "AboutActivity must read the generated version instead of duplicating it",
            source.contains("BuildConfig.VERSION_NAME")
        )
    }

    @Test
    fun aboutAdvertisesOfflineReadingNowThatItWorks() {
        ActivityScenario.launch(AboutActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertTrue(
                    activity.findViewById<TextView>(R.id.aboutText).text.contains(
                        "Offline reading",
                        ignoreCase = true
                    )
                )
            }
        }
    }

    @Test
    fun settingsContentIsConstrainedBelowAppBar() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertContentFillsSpaceBelowAppBar(
                    activity,
                    activity.findViewById(R.id.settingsContainer)
                )
            }
        }
    }

    @Test
    fun aboutContentIsConstrainedBelowAppBarWithoutMarginHack() {
        ActivityScenario.launch(AboutActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val appBar = appBar(activity)
                val root = appBar.parent as ConstraintLayout
                val scrollView = root.children().filterIsInstance<NestedScrollView>().single()
                assertContentFillsSpaceBelowAppBar(activity, scrollView)
                val contentParams = scrollView.getChildAt(0).layoutParams as ViewGroup.MarginLayoutParams
                assertEquals(0, contentParams.topMargin)
            }
        }
    }

    /**
     * The image cache bound stayed hidden while nothing consumed it. `NewsReaderGlideModule` now
     * reads it and configures a size-capped disk cache, so the setting must be reachable again.
     */
    @Test
    fun imageCacheSizeIsVisibleNowThatTheLoaderHonoursIt() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val fragment = activity.supportFragmentManager
                    .findFragmentById(R.id.settingsContainer) as SettingsFragment
                val preference = fragment.findPreference<Preference>("image_cache_size")
                assertNotNull(preference)
                assertTrue(
                    "NewsReaderGlideModule reads image_cache_size, so it must be reachable",
                    preference!!.isVisible
                )
            }
        }
    }

    @Test
    fun downloadStorageControlsAreVisible() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val fragment = activity.supportFragmentManager
                    .findFragmentById(R.id.settingsContainer) as SettingsFragment
                val usage = fragment.findPreference<Preference>("downloads_usage")
                val remove = fragment.findPreference<Preference>("remove_downloads")
                assertNotNull(usage)
                assertNotNull(remove)
                assertTrue("downloads_usage reports a real statistic", usage!!.isVisible)
                assertTrue("remove_downloads clears what Stage 8 owns", remove!!.isVisible)
            }
        }
    }

    /**
     * The inverse of the case above, and it flipped deliberately: `auto_cleanup_days` was hidden while
     * nothing read it, and Stage 3 hid it for that reason. It now drives `CleanupWorker` on a real daily
     * schedule, so hiding it would be the new lie — a working setting the user cannot reach. Asserting
     * visibility here keeps the pair honest whichever way the implementation moves.
     */
    @Test
    fun autoCleanupIsVisibleNowThatItDrivesARealSchedule() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val fragment = activity.supportFragmentManager
                    .findFragmentById(R.id.settingsContainer) as SettingsFragment
                val preference = fragment.findPreference<Preference>("auto_cleanup_days")
                assertNotNull(preference)
                assertTrue(
                    "auto_cleanup_days drives CleanupWorker, so it must be reachable",
                    preference!!.isVisible
                )
            }
        }
    }

    /**
     * The pair is asserted separately because they moved in opposite directions: Stage 7 shipped real
     * full-text extraction, so hiding `checkRetrieveFullText` would strand a working setting, while
     * `checkDownloadAllPictures` still has no image-fetching consumer and must stay out of the UI.
     */
    @Test
    fun perFeedControlsMatchTheirImplementations() {
        ActivityScenario.launch(AboutActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val view = LayoutInflater.from(activity).inflate(R.layout.dialog_add_feed, null)
                assertEquals(
                    "retrieveFullText extracts reader_content, so it must be reachable",
                    View.VISIBLE,
                    view.findViewById<CheckBox>(R.id.checkRetrieveFullText).visibility
                )
                assertEquals(
                    View.GONE,
                    view.findViewById<CheckBox>(R.id.checkDownloadAllPictures).visibility
                )
            }
        }
    }

    @Test
    fun articleListDisplaysUndatedForZeroTimestamp() {
        ActivityScenario.launch(AboutActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val adapter = ArticleAdapter(onItemClick = {}, onFavoriteClick = {})
                val holder = adapter.onCreateViewHolder(FrameLayout(activity), 0)

                holder.bind(
                    Article(
                        feedId = 1L,
                        title = "Unknown publication date",
                        link = "https://example.com/undated",
                        pubDate = 0L
                    )
                )

                assertEquals(
                    "Undated",
                    holder.itemView.findViewById<TextView>(R.id.articleDate).text.toString()
                )
            }
        }
    }

    @Test
    fun articleDetailDisplaysUndatedForZeroTimestamp() {
        val activity = Robolectric.buildActivity(ArticleDetailActivity::class.java).get()
        val formatDate = ArticleDetailActivity::class.java.getDeclaredMethod(
            "formatDate",
            Long::class.javaPrimitiveType
        )
        formatDate.isAccessible = true

        assertEquals("Undated", formatDate.invoke(activity, 0L))
    }

    private fun assertContentFillsSpaceBelowAppBar(activity: AppCompatActivity, content: View) {
        val appBar = appBar(activity)
        assertNotEquals(View.NO_ID, appBar.id)
        val params = content.layoutParams as ConstraintLayout.LayoutParams
        assertEquals(appBar.id, params.topToBottom)
        assertEquals(ConstraintLayout.LayoutParams.PARENT_ID, params.bottomToBottom)
        assertEquals(0, params.height)
    }

    private fun appBar(activity: AppCompatActivity): AppBarLayout =
        activity.findViewById<Toolbar>(R.id.toolbar).parent as AppBarLayout

    private fun ViewGroup.children(): Sequence<View> = sequence {
        for (index in 0 until childCount) yield(getChildAt(index))
    }

    private companion object {
        const val ABOUT_ACTIVITY_SOURCE = "src/main/java/com/newsreader/ui/AboutActivity.kt"
    }
}
