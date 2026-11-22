package com.newsreader.ui

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.newsreader.data.model.Feed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The main screen's sync status line.
 *
 * This exists because of a real crash: on a freshly installed app the feed list is empty, and the line
 * was built with `List.maxOf`, which throws `NoSuchElementException` on an empty list. Every launch
 * without a feed died. No JVM test noticed, because every test that drove the UI supplied data — the
 * device did.
 *
 * `@Config` is pinned to the plain application class so the preferences file is never touched by
 * `NewsReaderApplication.onCreate`; the function under test is pure apart from `DateUtils` and the
 * string resources it resolves.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MainActivitySyncStatusTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun anEmptyFeedListIsSilentRatherThanACrash() {
        assertNull(
            "a fresh install has no feeds; the status line must be absent, not throw",
            MainActivity.syncStatusLine(emptyList(), context)
        )
    }

    @Test
    fun feedsThatHaveNeverSyncedAreSilent() {
        assertNull(
            MainActivity.syncStatusLine(
                listOf(feed(name = "Fresh"), feed(name = "Also fresh")),
                context
            )
        )
    }

    @Test
    fun aSingleFailingFeedIsNamedWithItsReason() {
        val line = MainActivity.syncStatusLine(
            listOf(feed(name = "Broken", lastSyncError = "That address is not a valid URL")),
            context
        )

        assertEquals("Broken: That address is not a valid URL", line)
    }

    @Test
    fun severalFailingFeedsAreSummarisedInsteadOfListed() {
        val line = MainActivity.syncStatusLine(
            listOf(
                feed(name = "One", lastSyncError = "timeout"),
                feed(name = "Two", lastSyncError = "timeout"),
                feed(name = "Three", lastSyncError = "timeout")
            ),
            context
        )

        assertEquals("3 feeds could not be synced. See Manage Feeds.", line)
    }

    @Test
    fun aFailureOutranksAFreshTimestamp() {
        val line = MainActivity.syncStatusLine(
            listOf(
                feed(name = "Working", lastUpdateTime = System.currentTimeMillis()),
                feed(name = "Broken", lastUpdateTime = System.currentTimeMillis(), lastSyncError = "gone")
            ),
            context
        )

        // "Updated just now" next to a feed that is currently failing is the lie this ordering prevents.
        assertEquals("Broken: gone", line)
    }

    @Test
    fun aSuccessfulSyncReportsRelativeToTheNewestFeed() {
        val line = MainActivity.syncStatusLine(
            listOf(
                feed(name = "Old", lastUpdateTime = System.currentTimeMillis() - 86_400_000L),
                feed(name = "New", lastUpdateTime = System.currentTimeMillis())
            ),
            context
        )

        assertTrue("expected an 'Updated …' line, was $line", line.toString().startsWith("Updated "))
    }

    private fun feed(
        name: String,
        lastUpdateTime: Long = 0L,
        lastSyncError: String? = null
    ) = Feed(
        name = name,
        url = "https://example.com/${name.lowercase()}.xml",
        lastUpdateTime = lastUpdateTime,
        lastSyncError = lastSyncError
    )
}
