package com.newsreader.ui

import android.graphics.Rect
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
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import com.google.android.material.appbar.AppBarLayout
import com.newsreader.BuildConfig
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.model.Article
import com.newsreader.ui.adapter.ArticleAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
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
    fun finalArticleClearsAddFeedFabWhenScrolledToEnd() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            activity.setContentView(R.layout.activity_main)
            val recyclerView = activity.findViewById<RecyclerView>(R.id.articlesRecyclerView)
            recyclerView.layoutManager = LinearLayoutManager(activity)
            recyclerView.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun getItemCount(): Int = 30

                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
                    object : RecyclerView.ViewHolder(
                        LayoutInflater.from(parent.context).inflate(R.layout.item_article, parent, false)
                    ) {}

                override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                    holder.itemView.findViewById<TextView>(R.id.articleTitle).text = "Article ${position + 1}"
                    holder.itemView.findViewById<TextView>(R.id.articleDescription).text = "Description"
                    holder.itemView.findViewById<TextView>(R.id.articleSource).text = "Source"
                    holder.itemView.findViewById<TextView>(R.id.articleDate).text = "Today"
                }
            }

            val root = activity.findViewById<View>(R.id.root)
            root.measure(
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY)
            )
            root.layout(0, 0, 800, 1600)
            recyclerView.scrollBy(0, Int.MAX_VALUE)

            val lastArticle = recyclerView.findViewHolderForAdapterPosition(29)!!.itemView
            val articleBounds = Rect().also(lastArticle::getGlobalVisibleRect)
            val fabBounds = Rect().also(
                activity.findViewById<View>(R.id.fabAddFeed)::getGlobalVisibleRect
            )
            assertFalse("List must be scrolled to its actual end", recyclerView.canScrollVertically(1))
            assertTrue(
                "Final article bottom ${articleBounds.bottom} overlaps Add Feed FAB top ${fabBounds.top}; " +
                    "list bottom ${recyclerView.bottom}, padding bottom ${recyclerView.paddingBottom}",
                articleBounds.bottom <= fabBounds.top
            )
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun addFeedHintsUseConciseLabels() {
        val context = RuntimeEnvironment.getApplication()
        assertEquals("Feed Name", context.getString(R.string.feed_name_hint))
        assertEquals("Display Name", context.getString(R.string.feed_display_name_hint))
        assertEquals("Feed URL", context.getString(R.string.feed_url_hint))
    }

    @Test
    fun feedFiltersStayOnOneLineWithAnAccessibleHeartAtDoubleFontScale() {
        RuntimeEnvironment.setFontScale(2f)
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            activity.setContentView(R.layout.activity_main)
            val root = activity.findViewById<View>(R.id.root)
            val density = activity.resources.displayMetrics.density
            val width = (360 * density).toInt()
            val height = (800 * density).toInt()
            root.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
            )
            root.layout(0, 0, width, height)

            val filterBar = activity.findViewById<android.view.ViewGroup>(R.id.filterChipGroup)
            val filterGroup = activity.findViewById<android.view.ViewGroup>(R.id.articleFilterChipGroup)
            val favorites = activity.findViewById<com.google.android.material.chip.Chip>(R.id.filterFavorites)
            val sortId = activity.resources.getIdentifier("sortOrderButton", "id", activity.packageName)
            assertNotEquals("Sort must be visible in the filter row", 0, sortId)
            val sort = activity.findViewById<android.widget.ImageButton>(sortId)
            assertNotNull(sort)
            assertEquals(2, filterBar.childCount)
            assertEquals(
                maxOf(filterGroup.height, sort.height) + filterBar.paddingTop + filterBar.paddingBottom,
                filterBar.height
            )
            assertTrue("Sort must follow Favorites", sort.left >= filterGroup.right)
            assertTrue("Sort must fit inside the row", sort.right <= filterBar.width - filterBar.paddingRight)
            assertEquals("", favorites.text.toString())
            assertEquals(activity.getString(R.string.chip_favorites), favorites.contentDescription)
            assertNotNull(favorites.chipIcon)
            assertFalse(favorites.isCheckedIconVisible)
            val uncheckedIcon = favorites.chipIconTint!!.getColorForState(
                intArrayOf(-android.R.attr.state_checked), 0
            )
            val checkedIcon = favorites.chipIconTint!!.getColorForState(
                intArrayOf(android.R.attr.state_checked), 0
            )
            val uncheckedBackground = favorites.chipBackgroundColor!!.getColorForState(
                intArrayOf(-android.R.attr.state_checked), 0
            )
            val checkedBackground = favorites.chipBackgroundColor!!.getColorForState(
                intArrayOf(android.R.attr.state_checked), 0
            )
            assertNotEquals("Heart must contrast with the unchecked chip", uncheckedBackground, uncheckedIcon)
            assertNotEquals("Heart must contrast with the checked chip", checkedBackground, checkedIcon)
            assertNotEquals("Heart tint must reflect selection", uncheckedIcon, checkedIcon)
        } finally {
            controller.pause().stop().destroy()
            RuntimeEnvironment.setFontScale(1f)
        }
    }

    @Test
    fun articleCardShowsFullTitleAtLargeFontScale() {
        RuntimeEnvironment.setFontScale(2f)
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            val card = LayoutInflater.from(activity).inflate(R.layout.item_article, FrameLayout(activity), false)
            val title = card.findViewById<TextView>(R.id.articleTitle)
            title.text = "Lammens howler denies Man Utd victory against Sporting in incident-packed game"

            val density = activity.resources.displayMetrics.density
            val width = (360 * density).toInt()
            val height = (791 * density).toInt()
            card.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST)
            )
            card.layout(0, 0, width, card.measuredHeight)

            assertEquals(
                "Article title must not be ellipsized at 200% font scale",
                0,
                title.layout.getEllipsisCount(title.layout.lineCount - 1)
            )
        } finally {
            controller.pause().stop().destroy()
            RuntimeEnvironment.setFontScale(1f)
        }
    }

    @Test
    fun articleDetailShowsFullTitleAndMetadataAtLargeFontScale() {
        RuntimeEnvironment.setFontScale(2f)
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            activity.setContentView(R.layout.activity_article_detail)

            val title = activity.findViewById<TextView>(R.id.articleTitle)
            val source = activity.findViewById<TextView>(R.id.articleSource)
            val date = activity.findViewById<TextView>(R.id.articleDate)
            title.text = "The making of Band Aid's iconic Christmas hit 42 years on"
            source.text = "BBC%20News"
            date.text = "25 Nov 2024, 06:00"

            val root = activity.findViewById<View>(R.id.root)
            val density = activity.resources.displayMetrics.density
            val width = (392 * density).toInt()
            val height = (791 * density).toInt()
            root.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
            )
            root.layout(0, 0, width, height)

            for (label in listOf("title" to title, "source" to source, "date" to date)) {
                assertEquals(
                    "${label.first} must not be ellipsized at 200% font scale",
                    0,
                    label.second.layout.getEllipsisCount(label.second.layout.lineCount - 1)
                )
            }
        } finally {
            controller.pause().stop().destroy()
            RuntimeEnvironment.setFontScale(1f)
        }
    }

    @Test
    fun appBarAndArticleCardsUseTheSameReadableRolesInLightAndDarkModes() {
        for (night in listOf(false, true)) {
            val application = RuntimeEnvironment.getApplication()
            val configuration = android.content.res.Configuration(application.resources.configuration).apply {
                uiMode = if (night) {
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
                } else {
                    android.content.res.Configuration.UI_MODE_NIGHT_NO
                }
            }
            val context = android.view.ContextThemeWrapper(
                application.createConfigurationContext(configuration),
                R.style.Theme_NewsReader
            )
            val card = LayoutInflater.from(context)
                .inflate(R.layout.item_article, FrameLayout(context), false)
                as com.google.android.material.card.MaterialCardView

            assertEquals("App bar must remain brand green; night=$night", 0xFF4CAF50.toInt(), themeColor(context, com.google.android.material.R.attr.colorPrimary))
            assertEquals("Toolbar icons stay white; night=$night", 0xFFFFFFFF.toInt(), themeColor(context, com.google.android.material.R.attr.colorOnPrimary))
            assertEquals(themeColor(context, com.google.android.material.R.attr.colorSurface), card.cardBackgroundColor.defaultColor)
            assertEquals(
                "Title must use the surface foreground; night=$night",
                themeColor(context, com.google.android.material.R.attr.colorOnSurface),
                card.findViewById<TextView>(R.id.articleTitle).currentTextColor
            )
            for (id in listOf(R.id.articleDescription, R.id.articleSource, R.id.articleDate)) {
                assertEquals(
                    "Secondary text must use the readable variant role; night=$night",
                    themeColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant),
                    card.findViewById<TextView>(id).currentTextColor
                )
            }
        }
    }

    @Test
    fun mainActivityDoesNotOverrideTheApplicationsGlobalNightMode() {
        val source = File(MAIN_ACTIVITY_SOURCE).readText()
        assertFalse(
            "MainActivity must follow AppCompatDelegate.setDefaultNightMode from the Application and Settings",
            source.contains("delegate.localNightMode")
        )
    }

    private fun themeColor(context: android.content.Context, attribute: Int): Int {
        val value = android.util.TypedValue()
        assertTrue(context.theme.resolveAttribute(attribute, value, true))
        return value.data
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
        const val MAIN_ACTIVITY_SOURCE = "src/main/java/com/newsreader/ui/MainActivity.kt"
    }
}
